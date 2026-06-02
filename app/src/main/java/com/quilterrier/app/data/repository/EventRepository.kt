package com.quilterrier.app.data.repository

import android.content.Context
import com.quilterrier.app.R
import com.quilterrier.app.data.EventGroup
import com.quilterrier.app.data.PetEvent
import com.quilterrier.app.data.RepeatMode
import com.quilterrier.app.data.advanceDate
import com.quilterrier.app.data.buildDeadlineGhosts
import com.quilterrier.app.data.datasource.EventDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import com.quilterrier.app.notification.EventAlarmScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Single source of truth for [PetEvent] and [EventGroup] data.
 *
 * **Responsibilities:**
 * - Exposes reactive [Flow]s and one-shot reads to [PetViewModel].
 * - Wraps every write in [safeDbCall] to convert Room exceptions into typed
 *   [DataError.Database].
 * - Calls [EventAlarmScheduler] as part of write operations so the ViewModel has
 *   no direct scheduler dependency.
 * - Guards against ghost event IDs (`ghost~` prefix) reaching the DB.
 * - Encapsulates [syncBirthdayGroup] logic (previously in PetViewModel).
 * - Encapsulates [scheduleNextAutoRepeatEvent] logic (previously private in PetViewModel).
 */
class EventRepository internal constructor(
    private val localSource: EventDataSource,
    private val context: Context
) {

    companion object {
        private const val GHOST_PREFIX = "ghost~"
    }

    // ── Observation flows ─────────────────────────────────────────────────────

    /** All stored events (real only — no ghost projections). */
    fun observeAll(): Flow<List<PetEvent>> = localSource.observeAll()

    /** All event groups. */
    fun observeEventGroups(): Flow<List<EventGroup>> = localSource.observeEventGroups()

    /**
     * Synthetic ghost projections for DEADLINE groups — combined from DB flows.
     * These events are never stored in the database.
     */
    fun observeGhostDeadlineEvents(): Flow<List<PetEvent>> =
        combine(localSource.observeEventGroups(), localSource.observeAll()) { groups, events ->
            buildDeadlineGhosts(groups, events)
        }

    /**
     * Upcoming events (today and future) including ghost DEADLINE projections.
     * Sorted by effective time (date + timeMinutes offset).
     */
    fun observeUpcomingEvents(): Flow<List<PetEvent>> =
        combine(localSource.observeAll(), observeGhostDeadlineEvents()) { events, ghosts ->
            val todayStart = LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val upcomingReal = events.filter { it.date >= todayStart }
            (upcomingReal + ghosts)
                .sortedBy { it.date + (it.timeMinutes?.let { m -> m * 60_000L } ?: 0L) }
        }

    /** Past real events only — ghost projections excluded. */
    fun observePastEvents(): Flow<List<PetEvent>> = localSource.observeAll()
        .map { events ->
            val todayStart = LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            events.filter { it.date < todayStart }
                .sortedByDescending { it.date + (it.timeMinutes?.let { m -> m * 60_000L } ?: 0L) }
        }

    // ── One-shot reads ────────────────────────────────────────────────────────

    suspend fun getById(id: String): PetEvent? = localSource.getById(id)

    suspend fun getEventGroupById(id: String): EventGroup? = localSource.getEventGroupById(id)

    suspend fun getEventsByGroupOnce(groupId: String): List<PetEvent> =
        localSource.getEventsByGroupOnce(groupId)

    suspend fun getEventGroupsForPetOnce(petId: String): List<EventGroup> =
        localSource.getEventGroupsForPetOnce(petId)

    /** All events (one-shot, for backup export and [AlarmScheduler.rescheduleAll]). */
    suspend fun getAllEventsOnce(): List<PetEvent> = localSource.getAllEventsOnce()

    /** All event groups (one-shot, for backup export). */
    suspend fun getAllEventGroupsOnce(): List<EventGroup> = localSource.getAllEventGroupsOnce()

    /** Event groups with a repeat rule (one-shot, for [DailyEventCreationWorker]). */
    suspend fun getRepeatEventGroupsOnce(): List<EventGroup> = localSource.getRepeatEventGroupsOnce()

    /** Pet name lookup — used internally and by [DailyEventCreationWorker]. */
    suspend fun getPetNameById(petId: String): String = localSource.getPetNameById(petId)

    /**
     * Returns a [Map]<petId, name> built from a single bulk query.
     * Use in batch-scheduling paths to replace N [getPetNameById] calls with one.
     */
    suspend fun getAllPetNameMap(): Map<String, String> = localSource.getAllPetNameMap()

    /**
     * Returns a [Map]<groupId, [EventGroup]> for all event groups in one query.
     * Used by [AlarmScheduler.rescheduleAll] to resolve group titles without N+1 queries.
     */
    suspend fun getAllEventGroupsMap(): Map<String, EventGroup> =
        localSource.getAllEventGroupsOnce().associateBy { it.id }

    // ── Event writes ──────────────────────────────────────────────────────────

    /**
     * Inserts [event] and schedules its alarm.
     *
     * For events belonging to an [EventGroup] with [RepeatMode.AUTO_REPEAT], also
     * calls [scheduleNextAutoRepeatEvent] — which is a no-op if the newly inserted
     * event itself is already a future event (the common case for normal insertions).
     */
    suspend fun insertEvent(
        event: PetEvent,
        petName: String
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        localSource.insert(event)
        val displayTitle = resolveDisplayTitle(event)
        EventAlarmScheduler.schedule(context, event.copy(title = displayTitle), petName)

        if (event.eventGroupId != null) {
            val group = localSource.getEventGroupById(event.eventGroupId) ?: return@safeDbCall
            if (group.repeatMode == RepeatMode.AUTO_REPEAT &&
                group.repeatValue != null && group.repeatUnit != null
            ) {
                scheduleNextAutoRepeatEvent(group, petName)
            }
        }
    }

    /**
     * Cancels the existing alarm for [event], persists the update, then reschedules.
     */
    suspend fun updateEvent(
        event: PetEvent,
        petName: String
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        EventAlarmScheduler.cancel(context, event.id)
        localSource.update(event)
        val displayTitle = resolveDisplayTitle(event)
        EventAlarmScheduler.schedule(context, event.copy(title = displayTitle), petName)
    }

    /**
     * Cancels the alarm for [eventId] and then deletes the row.
     *
     * Returns [AppResult.Error] with [DataError.VirtualIdPersistenceAttempt] if [eventId]
     * starts with `ghost~`. Ghost events are projections only — they do not exist in Room.
     */
    suspend fun deleteEventById(eventId: String): AppResult<Unit, DataError> {
        if (eventId.startsWith(GHOST_PREFIX))
            return AppResult.Error(DataError.VirtualIdPersistenceAttempt)
        EventAlarmScheduler.cancel(context, eventId)
        return safeDbCall { localSource.deleteById(eventId) }
    }

    // ── Event group writes ────────────────────────────────────────────────────

    suspend fun insertEventGroup(group: EventGroup): AppResult<Unit, DataError.Database> =
        safeDbCall { localSource.insertEventGroup(group) }

    suspend fun updateEventGroup(group: EventGroup): AppResult<Unit, DataError.Database> =
        safeDbCall { localSource.updateEventGroup(group) }

    suspend fun deleteEventGroupById(groupId: String): AppResult<Unit, DataError.Database> =
        safeDbCall { localSource.deleteEventGroupById(groupId) }

    /**
     * Cancels alarms for all events in [groupId], then atomically deletes the events
     * and the group itself.
     */
    suspend fun deleteEventGroupCascade(groupId: String): AppResult<Unit, DataError.Database> =
        safeDbCall {
            val events = localSource.getEventsByGroupOnce(groupId)
            events.forEach { EventAlarmScheduler.cancel(context, it.id) }
            localSource.deleteEventGroupCascade(groupId)
        }

    // ── Complex operations ────────────────────────────────────────────────────

    /**
     * Keeps the auto-repeat annual birthday [EventGroup] in sync with the pet's [birthDate].
     *
     * - [birthDate] == null → deletes the group (and its events) if one exists.
     * - New pet → creates group + first upcoming birthday event.
     * - Edit birthDate → updates title (if name changed) and replaces any future event
     *   whose date no longer matches the next due birthday.
     */
    suspend fun syncBirthdayGroup(petId: String, petName: String, birthDate: Long?) {
        val existingGroup = localSource.getBirthdayGroupForPet(petId)

        if (birthDate == null) {
            if (existingGroup != null) {
                val groupEvents = localSource.getEventsByGroupOnce(existingGroup.id)
                groupEvents.forEach { EventAlarmScheduler.cancel(context, it.id) }
                localSource.deleteEventGroupCascade(existingGroup.id)
            }
            return
        }

        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val birthLocalDate = Instant.ofEpochMilli(birthDate).atZone(zone).toLocalDate()
        var nextBirthday = birthLocalDate.withYear(today.year)
        if (!nextBirthday.isAfter(today)) nextBirthday = nextBirthday.plusYears(1)
        val nextBirthdayMillis = nextBirthday.atStartOfDay(zone).toInstant().toEpochMilli()

        val newTitle = context.getString(R.string.birthday_group_title, petName)

        if (existingGroup == null) {
            val groupId = UUID.randomUUID().toString()
            localSource.insertEventGroup(
                EventGroup(
                    id = groupId,
                    petId = petId,
                    title = newTitle,
                    categoryId = "cat_cumpleanos",
                    repeatMode = RepeatMode.AUTO_REPEAT,
                    repeatValue = 1,
                    repeatUnit = "YEARS"
                )
            )
            localSource.insert(
                PetEvent(
                    id = UUID.randomUUID().toString(),
                    petId = petId,
                    eventGroupId = groupId,
                    title = null,
                    date = nextBirthdayMillis,
                    categoryId = null
                )
            )
        } else {
            if (existingGroup.title != newTitle) {
                localSource.updateEventGroup(existingGroup.copy(title = newTitle))
            }

            val groupEvents = localSource.getEventsByGroupOnce(existingGroup.id)
            val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val futureEvent = groupEvents.filter { it.date >= todayStart }.minByOrNull { it.date }

            if (futureEvent == null || futureEvent.date != nextBirthdayMillis) {
                if (futureEvent != null) {
                    EventAlarmScheduler.cancel(context, futureEvent.id)
                    localSource.deleteById(futureEvent.id)
                }
                localSource.insert(
                    PetEvent(
                        id = UUID.randomUUID().toString(),
                        petId = petId,
                        eventGroupId = existingGroup.id,
                        title = null,
                        date = nextBirthdayMillis,
                        categoryId = null
                    )
                )
            }
        }
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /** Bulk-inserts events during a backup restore. Called only by BackupImporter. */
    suspend fun bulkInsertEvents(events: List<PetEvent>) {
        events.forEach { localSource.insert(it) }
    }

    /** Bulk-inserts event groups during a backup restore. Called only by BackupImporter. */
    suspend fun bulkInsertEventGroups(groups: List<EventGroup>) {
        groups.forEach { localSource.insertEventGroup(it) }
    }

    // ── Daily event creation ──────────────────────────────────────────────────

    /**
     * Creates the next AUTO_REPEAT event occurrence for each repeat group that does not
     * yet have a future event, and schedules its alarm.
     *
     * Encapsulates the logic previously in [DailyEventCreationWorker.doWork] and moves it
     * into the Repository layer where it belongs per Clean Architecture.
     *
     * **Performance:** pre-fetches all group events and the pet-name map in 2 bulk queries
     * (instead of N+1 individual [getEventsByGroupOnce] / [getPetNameById] calls).
     */
    suspend fun processDailyEventCreation() {
        val today     = LocalDate.now()
        val todayStart = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val groups = localSource.getRepeatEventGroupsOnce()
        if (groups.isEmpty()) return

        // Pre-fetch — 2 queries instead of 2N
        val allGroupEvents = localSource.getEventsForRepeatGroupsOnce()
            .groupBy { it.eventGroupId }
        val petNameMap = localSource.getAllPetNameMap()

        for (group in groups) {
            val rv = group.repeatValue ?: continue
            val ru = group.repeatUnit ?: continue

            when (group.repeatMode) {
                RepeatMode.AUTO_REPEAT -> {
                    val groupEvents = allGroupEvents[group.id] ?: emptyList()
                    // If a future event already exists, nothing to do
                    if (groupEvents.any { it.date >= todayStart }) continue

                    val latestEvent = groupEvents.maxByOrNull { it.date } ?: continue
                    val latestDate = Instant.ofEpochMilli(latestEvent.date)
                        .atZone(ZoneId.systemDefault()).toLocalDate()

                    // Advance until we reach today or later (today is a valid creation date)
                    var nextDate = advanceDate(latestDate, rv, ru)
                    while (nextDate.isBefore(today)) {
                        nextDate = advanceDate(nextDate, rv, ru)
                    }

                    val nextMillis = nextDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val petName = petNameMap[group.petId] ?: ""
                    val newEvent = PetEvent(
                        id = UUID.randomUUID().toString(),
                        petId = group.petId,
                        eventGroupId = group.id,
                        title = null,
                        date = nextMillis,
                        categoryId = null,
                        personDirectoryEntryId = latestEvent.personDirectoryEntryId,
                        placeDirectoryEntryId  = latestEvent.placeDirectoryEntryId,
                        directoryEntryId       = latestEvent.directoryEntryId,
                        productId              = latestEvent.productId
                    )
                    localSource.insert(newEvent)
                    EventAlarmScheduler.schedule(context, newEvent.copy(title = group.title), petName)
                }
                else -> { /* NONE and DEADLINE groups are handled by ghost projection */ }
            }
        }
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    /**
     * Creates the next AUTO_REPEAT occurrence for [group] if there is no future
     * event already in the group. Advances from the latest event in the group
     * until the projected date is strictly today or later.
     *
     * Uses [localSource] directly (not the public [insertEvent]) to avoid
     * unintended recursion in the AUTO_REPEAT trigger path.
     */
    internal suspend fun scheduleNextAutoRepeatEvent(group: EventGroup, petName: String) {
        val todayStart = LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val groupEvents = localSource.getEventsByGroupOnce(group.id)

        // If there is already a future event (>= today), nothing to do
        if (groupEvents.any { it.date >= todayStart }) return

        val latestEvent = groupEvents.maxByOrNull { it.date } ?: return
        val latestDate = Instant.ofEpochMilli(latestEvent.date)
            .atZone(ZoneId.systemDefault()).toLocalDate()

        var nextDate = advanceDate(latestDate, group.repeatValue!!, group.repeatUnit!!)
        val today = LocalDate.now()
        while (nextDate.isBefore(today)) {
            nextDate = advanceDate(nextDate, group.repeatValue, group.repeatUnit)
        }

        val nextMillis = nextDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val newEvent = PetEvent(
            id = UUID.randomUUID().toString(),
            petId = group.petId,
            eventGroupId = group.id,
            title = null,
            date = nextMillis,
            categoryId = null,
            personDirectoryEntryId = latestEvent.personDirectoryEntryId,
            placeDirectoryEntryId = latestEvent.placeDirectoryEntryId,
            directoryEntryId = latestEvent.directoryEntryId,
            productId = latestEvent.productId
        )
        localSource.insert(newEvent)
        EventAlarmScheduler.schedule(context, newEvent.copy(title = group.title), petName)
    }

    /**
     * Resolves the display title for [event]:
     * - If the event has a non-null [PetEvent.title], use it directly.
     * - Otherwise fall back to the group title (for group events that store title=null).
     * - Returns empty string if neither is available.
     */
    private suspend fun resolveDisplayTitle(event: PetEvent): String =
        event.title
            ?: event.eventGroupId?.let { localSource.getEventGroupById(it)?.title }
            ?: ""
}
