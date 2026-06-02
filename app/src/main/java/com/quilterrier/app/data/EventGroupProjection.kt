package com.quilterrier.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Prefix used for ghost event IDs so the UI can identify them. */
const val GHOST_ID_PREFIX = "ghost~"

/** Returns true if this event was synthetically projected (not stored in the DB). */
fun isGhostEvent(event: PetEvent): Boolean = event.id.startsWith(GHOST_ID_PREFIX)

/**
 * Returns true if a ghost event's projected deadline has already passed.
 * Call only on events where [isGhostEvent] is true.
 */
fun isGhostOverdue(ghost: PetEvent, today: LocalDate = LocalDate.now(), zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
    val todayStart = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
    return ghost.date < todayStart
}

/**
 * Builds synthetic ghost [PetEvent] projections for every [EventGroup] whose
 * [RepeatMode] is [RepeatMode.DEADLINE].
 *
 * Rules:
 * - A ghost is only generated when the group has at least one real event.
 * - The projection date is calculated from the event with the **latest** [PetEvent.date]
 *   in the group (including future events — if a future occurrence is already scheduled,
 *   the ghost projects forward from it).
 * - If a real event already exists whose date is >= the projected ghost date, no ghost is
 *   generated (the group already has a newer occurrence that covers the period).
 * - Ghost IDs are `"ghost~{groupId}"` — never persist them.
 */
fun buildDeadlineGhosts(
    groups: List<EventGroup>,
    allEvents: List<PetEvent>
): List<PetEvent> {
    val eventsByGroup = allEvents.groupBy { it.eventGroupId }

    return groups
        .filter { it.repeatMode == RepeatMode.DEADLINE && it.repeatValue != null && it.repeatUnit != null }
        .mapNotNull { group ->
            val groupEvents = eventsByGroup[group.id] ?: return@mapNotNull null
            if (groupEvents.isEmpty()) return@mapNotNull null

            val latestEvent = groupEvents.maxByOrNull { it.date } ?: return@mapNotNull null

            val latestDate = Instant.ofEpochMilli(latestEvent.date)
                .atZone(ZoneId.systemDefault()).toLocalDate()

            val ghostDate = advanceDate(latestDate, group.repeatValue!!, group.repeatUnit!!)
            val ghostMillis = ghostDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

            // If there is already a real event at or after the projected date, no ghost needed
            if (groupEvents.any { it.date >= ghostMillis }) return@mapNotNull null

            PetEvent(
                id = "$GHOST_ID_PREFIX${group.id}",
                petId = group.petId,
                eventGroupId = group.id,
                title = null,  // inherits group.title in UI
                date = ghostMillis,
                timeMinutes = null,
                categoryId = group.categoryId,
                notes = null,
                photoUri = null,
                personDirectoryEntryId = latestEvent.personDirectoryEntryId,
                placeDirectoryEntryId = latestEvent.placeDirectoryEntryId,
                directoryEntryId = latestEvent.directoryEntryId,
                productId = latestEvent.productId,
                reminderMinutes = null
            )
        }
}

/**
 * Given an anchor [LocalDate], advances it by [value] steps of [unit]
 * ("DAYS", "MONTHS", or "YEARS").
 */
fun advanceDate(base: LocalDate, value: Int, unit: String): LocalDate = when (unit) {
    "DAYS"   -> base.plusDays(value.toLong())
    "MONTHS" -> base.plusMonths(value.toLong())
    else     -> base.plusYears(value.toLong())   // "YEARS"
}
