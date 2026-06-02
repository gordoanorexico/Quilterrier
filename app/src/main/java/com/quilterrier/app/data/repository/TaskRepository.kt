package com.quilterrier.app.data.repository

import android.content.Context
import com.quilterrier.app.data.PetTask
import com.quilterrier.app.data.datasource.TaskDataSource
import com.quilterrier.app.data.result.AppResult
import com.quilterrier.app.data.result.DataError
import com.quilterrier.app.data.result.safeDbCall
import com.quilterrier.app.notification.AlarmScheduler
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Single source of truth for [PetTask] data.
 *
 * **Responsibilities:**
 * - Exposes reactive [Flow]s and one-shot reads to [PetViewModel].
 * - Wraps every write in [safeDbCall] to convert Room exceptions into typed [DataError.Database].
 * - Calls [AlarmScheduler] as part of write operations so the ViewModel has no direct scheduler
 *   dependency.
 * - Guards against virtual-task IDs (`virtual~` prefix) reaching the DB.
 * - Encapsulates [scheduleNextOccurrence] logic (previously in [TaskCompletionHelper]).
 * - Encapsulates complex series update logic (previously [updateTaskSeriesInternal] in ViewModel).
 */
class TaskRepository internal constructor(
    private val localSource: TaskDataSource,
    private val context: Context
) {

    companion object {
        private const val VIRTUAL_PREFIX = "virtual~"
    }

    // ── Observation flows ─────────────────────────────────────────────────────

    /** All non-template (visible) tasks. */
    fun observeAll(): Flow<List<PetTask>> = localSource.observeAll()

    /** Template parent tasks that have a recurrence rule. */
    fun observeRecurringParents(): Flow<List<PetTask>> = localSource.observeRecurringParents()

    // ── One-shot reads ────────────────────────────────────────────────────────

    /** Raw lookup by ID — includes templates. */
    suspend fun getById(id: String): PetTask? = localSource.getById(id)

    suspend fun getSubTasksByParent(parentId: String): List<PetTask> =
        localSource.getSubTasksByParent(parentId)

    suspend fun getSubTaskByParentAndTimestamp(parentId: String, timestamp: Long): PetTask? =
        localSource.getSubTaskByParentAndTimestamp(parentId, timestamp)

    suspend fun getCompletedSubTasksCountByParent(parentId: String): Int =
        localSource.getCompletedSubTasksCountByParent(parentId)

    /** All non-template tasks (for backup export and [AlarmScheduler.rescheduleAll]). */
    suspend fun getTasksOnce(): List<PetTask> = localSource.getAllOnce()

    /** Recurring template parents (for [DailyTaskCreationWorker]). */
    suspend fun getRecurringParentsOnce(): List<PetTask> = localSource.getRecurringParentsOnce()

    /** Pet name lookup used internally and by [DailyTaskCreationWorker]. */
    suspend fun getPetNameById(petId: String): String = localSource.getPetNameById(petId)

    /**
     * Returns a [Map]<petId, name> built from a single bulk query.
     * Use in batch-scheduling paths to replace N [getPetNameById] calls with one.
     */
    suspend fun getAllPetNameMap(): Map<String, String> = localSource.getAllPetNameMap()

    // ── Low-level writes ──────────────────────────────────────────────────────

    /**
     * Persists [task] and schedules its alarm if eligible.
     *
     * Template tasks (`isTemplate = true`) are never alarm-scheduled — they are hidden
     * parent rows that represent the recurrence config only.
     *
     * [AlarmScheduler.schedule] handles all eligibility checks internally:
     * - Skips tasks without a timestamp.
     * - Skips tasks whose timestamp falls at midnight (date-only tasks).
     * - Skips tasks whose timestamp is in the past.
     */
    suspend fun insert(task: PetTask, petName: String = ""): AppResult<Unit, DataError.Database> =
        safeDbCall {
            localSource.insert(task)
            if (!task.isTemplate) {
                AlarmScheduler.schedule(context, task, petName)
            }
        }

    /**
     * Cancels the alarm for [taskId] and then deletes the row.
     *
     * Returns [AppResult.Error] with [DataError.VirtualIdPersistenceAttempt] if [taskId] starts
     * with `virtual~`. Virtual tasks live only in memory — they do not exist in Room.
     */
    suspend fun deleteById(taskId: String): AppResult<Unit, DataError> {
        if (taskId.startsWith(VIRTUAL_PREFIX))
            return AppResult.Error(DataError.VirtualIdPersistenceAttempt)
        AlarmScheduler.cancel(context, taskId)
        return safeDbCall { localSource.deleteById(taskId) }
    }

    /** Delete all non-completed sub-tasks of [parentId] (used when editing a series). */
    suspend fun deleteSubTasksPendingByParent(parentId: String): AppResult<Unit, DataError.Database> =
        safeDbCall { localSource.deleteSubTasksPendingByParent(parentId) }

    // ── High-level write operations ───────────────────────────────────────────

    /**
     * Encapsulates the full `deleteTask()` logic from PetViewModel:
     * - If [task] is part of a recurring series (has a parentTaskId, or is a template itself),
     *   cancels alarms for all pending sub-tasks, then cascade-deletes the parent.
     * - If [task] is a standalone task, cancels its alarm and deletes it.
     */
    suspend fun deleteTaskWithSeries(task: PetTask): AppResult<Unit, DataError.Database> {
        val parentId = task.parentTaskId ?: if (task.isTemplate) task.id else null
        return if (parentId != null) {
            val subs = localSource.getSubTasksByParent(parentId)
            subs.filter { !it.isCompleted }.forEach { AlarmScheduler.cancel(context, it.id) }
            safeDbCall { localSource.deleteById(parentId) }
        } else {
            AlarmScheduler.cancel(context, task.id)
            safeDbCall { localSource.deleteById(task.id) }
        }
    }

    /**
     * Toggles completion for [task], updating the alarm state accordingly.
     *
     * - Completing: stamps today's date if the task has no timestamp, cancels the alarm,
     *   and schedules the next occurrence if this is a recurring sub-task.
     * - Un-completing: reschedules the alarm.
     */
    suspend fun toggleCompletion(task: PetTask): AppResult<Unit, DataError.Database> {
        val nowCompleted = !task.isCompleted
        val updatedTask = if (nowCompleted && task.timestamp == null) {
            task.copy(
                isCompleted = true,
                timestamp = LocalDate.now()
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            )
        } else {
            task.copy(isCompleted = nowCompleted)
        }

        val result = safeDbCall { localSource.insert(updatedTask) }
        if (result is AppResult.Success) {
            if (nowCompleted) {
                AlarmScheduler.cancel(context, task.id)
                if (updatedTask.parentTaskId != null) {
                    val petName = localSource.getPetNameById(task.petId)
                    scheduleNextOccurrence(updatedTask, petName)
                }
            } else {
                val petName = localSource.getPetNameById(task.petId)
                AlarmScheduler.schedule(context, updatedTask, petName)
            }
        }
        return result
    }

    /**
     * Encapsulates the full `updateTaskSeriesInternal()` logic from PetViewModel.
     *
     * The caller (PetViewModel) is responsible for:
     * 1. Resolving the target task (including parent resolution for sub-task edits).
     * 2. Resolving directory-entry links via [DirectoryRepository.getEntryById].
     *
     * All other orchestration (alarm cancellation, sub-task deletion/recreation, template
     * update, recurrence → standalone conversion) is handled here.
     */
    suspend fun updateSeries(
        target: PetTask,
        title: String,
        categoryId: String,
        timestamp: Long?,
        recurrentValue: Int?,
        recurrentUnit: String?,
        repeatEndDate: Long?,
        repeatMaxCount: Int?,
        time1Minutes: Int?,
        time2Minutes: Int?,
        time3Minutes: Int?,
        notes: String?,
        photoUri: String?,
        linkUri: String?,
        showOnLockScreen: Boolean,
        attachedFileUri: String?,
        attachedFileName: String?,
        personDirectoryEntryId: Long?,
        placeDirectoryEntryId: Long?,
        legacyDirectoryEntryId: Long?,
        productId: Long?
    ): AppResult<Unit, DataError.Database> = safeDbCall {
        val petName = localSource.getPetNameById(target.petId)
        val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val resolvedProductId = productId ?: target.productId

        if (target.isTemplate) {
            // Cancel alarms + delete all pending sub-tasks
            val pendingSubs = localSource.getSubTasksByParent(target.id)
            for (t in pendingSubs) if (!t.isCompleted) AlarmScheduler.cancel(context, t.id)
            localSource.deleteSubTasksPendingByParent(target.id)

            if (recurrentValue != null && recurrentUnit != null) {
                // Update template parent
                localSource.insert(
                    target.copy(
                        title = title, categoryId = categoryId, timestamp = timestamp,
                        recurrentValue = recurrentValue, recurrentUnit = recurrentUnit,
                        repeatEndDate = repeatEndDate, repeatMaxCount = repeatMaxCount,
                        time1Minutes = time1Minutes, time2Minutes = time2Minutes, time3Minutes = time3Minutes,
                        personDirectoryEntryId = personDirectoryEntryId,
                        placeDirectoryEntryId = placeDirectoryEntryId,
                        directoryEntryId = legacyDirectoryEntryId,
                        productId = resolvedProductId,
                        linkUri = linkUri?.trim()?.takeIf { it.isNotEmpty() } ?: target.linkUri,
                        notes = notes, photoUri = photoUri, showOnLockScreen = showOnLockScreen,
                        attachedFileUri = attachedFileUri, attachedFileName = attachedFileName
                    )
                )
                // Recreate sub-tasks from the selected date through today
                if (timestamp != null) {
                    val baseDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
                    val today = LocalDate.now()
                    val slots = listOfNotNull(time1Minutes, time2Minutes, time3Minutes).ifEmpty { listOf(null) }
                    val endDateLocal = repeatEndDate?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate()
                    }
                    var currentDate = baseDate
                    while (!currentDate.isAfter(today) || currentDate == baseDate) {
                        if (endDateLocal != null && currentDate.isAfter(endDateLocal)) break
                        if (repeatMaxCount != null) {
                            val done = localSource.getCompletedSubTasksCountByParent(target.id)
                            if (done >= repeatMaxCount) break
                        }
                        for (minutes in slots) {
                            val slotTs = if (minutes != null)
                                currentDate.atStartOfDay(ZoneId.systemDefault()).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()
                            else
                                currentDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            if (localSource.getSubTaskByParentAndTimestamp(target.id, slotTs) == null) {
                                val isCompleted = slotTs < todayStart
                                val sub = PetTask(
                                    id = UUID.randomUUID().toString(), petId = target.petId,
                                    parentTaskId = target.id, isTemplate = false,
                                    title = title, timestamp = slotTs, categoryId = categoryId,
                                    personDirectoryEntryId = personDirectoryEntryId,
                                    placeDirectoryEntryId = placeDirectoryEntryId,
                                    directoryEntryId = legacyDirectoryEntryId,
                                    productId = resolvedProductId,
                                    linkUri = linkUri?.trim()?.takeIf { it.isNotEmpty() } ?: target.linkUri,
                                    isCompleted = isCompleted, showOnLockScreen = showOnLockScreen
                                )
                                localSource.insert(sub)
                                if (!isCompleted) AlarmScheduler.schedule(context, sub, petName)
                            }
                        }
                        currentDate = advanceDate(currentDate, recurrentValue, recurrentUnit)
                    }
                }
            } else {
                // Changed: recurring → standalone. Delete template (CASCADE removes sub-tasks).
                localSource.deleteById(target.id)
                val isCompleted = if (timestamp != null) timestamp < todayStart else false
                val standalone = PetTask(
                    id = UUID.randomUUID().toString(), petId = target.petId,
                    isTemplate = false, title = title, timestamp = timestamp,
                    categoryId = categoryId, isCompleted = isCompleted, notes = notes,
                    photoUri = photoUri,
                    personDirectoryEntryId = personDirectoryEntryId,
                    placeDirectoryEntryId = placeDirectoryEntryId,
                    directoryEntryId = legacyDirectoryEntryId,
                    productId = resolvedProductId,
                    linkUri = linkUri?.trim()?.takeIf { it.isNotEmpty() } ?: target.linkUri,
                    showOnLockScreen = showOnLockScreen,
                    attachedFileUri = attachedFileUri, attachedFileName = attachedFileName
                )
                localSource.insert(standalone)
                if (!isCompleted) AlarmScheduler.schedule(context, standalone, petName)
            }
        } else {
            // Currently standalone
            if (recurrentValue != null && recurrentUnit != null) {
                // Convert standalone → recurring series
                localSource.deleteById(target.id)
                AlarmScheduler.cancel(context, target.id)
                // Delegate to saveRecurringTask to avoid duplicating the creation loop
                saveRecurringTask(
                    petId = target.petId, petName = petName, title = title,
                    categoryId = categoryId, timestamp = timestamp,
                    recurrentValue = recurrentValue, recurrentUnit = recurrentUnit,
                    repeatEndDate = repeatEndDate, repeatMaxCount = repeatMaxCount,
                    time1Minutes = time1Minutes, time2Minutes = time2Minutes, time3Minutes = time3Minutes,
                    linkUri = linkUri?.trim()?.takeIf { it.isNotEmpty() } ?: target.linkUri,
                    showOnLockScreen = showOnLockScreen,
                    attachedFileUri = attachedFileUri, attachedFileName = attachedFileName,
                    notes = notes, photoUri = photoUri,
                    personDirectoryEntryId = personDirectoryEntryId,
                    placeDirectoryEntryId = placeDirectoryEntryId,
                    directoryEntryId = legacyDirectoryEntryId,
                    productId = resolvedProductId
                )
            } else {
                // Update standalone in place
                val isCompleted = if (timestamp != null) timestamp < todayStart else false
                val updated = target.copy(
                    title = title, categoryId = categoryId, timestamp = timestamp,
                    isCompleted = isCompleted, notes = notes, photoUri = photoUri,
                    personDirectoryEntryId = personDirectoryEntryId,
                    placeDirectoryEntryId = placeDirectoryEntryId,
                    directoryEntryId = legacyDirectoryEntryId,
                    productId = resolvedProductId,
                    linkUri = linkUri?.trim()?.takeIf { it.isNotEmpty() } ?: target.linkUri,
                    showOnLockScreen = showOnLockScreen,
                    attachedFileUri = attachedFileUri, attachedFileName = attachedFileName
                )
                localSource.insert(updated)
                AlarmScheduler.cancel(context, target.id)
                if (!isCompleted) AlarmScheduler.schedule(context, updated, petName)
            }
        }
    }

    /**
     * Creates the template parent + initial sub-tasks for a new recurring task.
     * Called both from PetViewModel.addTask() (via ViewModel orchestration) and
     * from [updateSeries] when converting standalone → recurring.
     *
     * Note: When called from PetViewModel, the task IDs and [petName] are already
     * resolved; when called internally from [updateSeries], they are resolved here.
     */
    internal suspend fun saveRecurringTask(
        petId: String,
        petName: String,
        title: String,
        categoryId: String,
        timestamp: Long?,
        recurrentValue: Int,
        recurrentUnit: String,
        repeatEndDate: Long?,
        repeatMaxCount: Int?,
        time1Minutes: Int?,
        time2Minutes: Int?,
        time3Minutes: Int?,
        notes: String?,
        photoUri: String?,
        linkUri: String?,
        showOnLockScreen: Boolean,
        attachedFileUri: String?,
        attachedFileName: String?,
        personDirectoryEntryId: Long?,
        placeDirectoryEntryId: Long?,
        directoryEntryId: Long?,
        productId: Long?,
        firstSubTaskId: String = UUID.randomUUID().toString()
    ) {
        val parentId = UUID.randomUUID().toString()
        val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        localSource.insert(
            PetTask(
                id = parentId, petId = petId, parentTaskId = null, isTemplate = true,
                title = title, timestamp = timestamp, categoryId = categoryId,
                isCompleted = false, notes = notes, photoUri = photoUri,
                recurrentValue = recurrentValue, recurrentUnit = recurrentUnit,
                repeatEndDate = repeatEndDate, repeatMaxCount = repeatMaxCount,
                time1Minutes = time1Minutes, time2Minutes = time2Minutes, time3Minutes = time3Minutes,
                personDirectoryEntryId = personDirectoryEntryId,
                placeDirectoryEntryId = placeDirectoryEntryId,
                directoryEntryId = directoryEntryId,
                productId = productId,
                linkUri = linkUri,
                showOnLockScreen = showOnLockScreen,
                attachedFileUri = attachedFileUri, attachedFileName = attachedFileName
            )
        )
        if (timestamp != null) {
            val baseDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
            val today = LocalDate.now()
            val timeSlots = listOfNotNull(time1Minutes, time2Minutes, time3Minutes).ifEmpty { listOf(null) }
            val endDateLocal = repeatEndDate?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate()
            }
            var usedFirstSubId = false
            var currentDate = baseDate
            while (!currentDate.isAfter(today) || currentDate == baseDate) {
                if (endDateLocal != null && currentDate.isAfter(endDateLocal)) break
                if (repeatMaxCount != null) {
                    val done = localSource.getCompletedSubTasksCountByParent(parentId)
                    if (done >= repeatMaxCount) break
                }
                for (minutes in timeSlots) {
                    val slotTs = if (minutes != null)
                        currentDate.atStartOfDay(ZoneId.systemDefault()).plusMinutes(minutes.toLong()).toInstant().toEpochMilli()
                    else
                        currentDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    val subId = if (!usedFirstSubId) { usedFirstSubId = true; firstSubTaskId } else UUID.randomUUID().toString()
                    val isCompleted = slotTs < todayStart
                    val sub = PetTask(
                        id = subId, petId = petId, parentTaskId = parentId,
                        isTemplate = false, title = title, timestamp = slotTs,
                        categoryId = categoryId, isCompleted = isCompleted,
                        personDirectoryEntryId = personDirectoryEntryId,
                        placeDirectoryEntryId = placeDirectoryEntryId,
                        directoryEntryId = directoryEntryId,
                        productId = productId,
                        linkUri = linkUri,
                        showOnLockScreen = showOnLockScreen
                    )
                    localSource.insert(sub)
                    if (!isCompleted) AlarmScheduler.schedule(context, sub, petName)
                }
                currentDate = advanceDate(currentDate, recurrentValue, recurrentUnit)
            }
        }
    }

    /**
     * Schedules the next occurrence of a recurring task after it has been completed.
     *
     * Encapsulates the logic previously in [TaskCompletionHelper.scheduleNextOccurrence].
     * Called from [toggleCompletion] and from [AlarmReceiver] (via [TaskCompletionHelper]).
     */
    suspend fun scheduleNextOccurrence(task: PetTask, petName: String) {
        val parentTaskId = task.parentTaskId ?: return
        val parent = localSource.getById(parentTaskId) ?: return
        val rv = parent.recurrentValue ?: return
        val ru = parent.recurrentUnit ?: return
        val sourceTimestamp = task.timestamp ?: parent.timestamp ?: return

        if (parent.repeatMaxCount != null) {
            val done = localSource.getCompletedSubTasksCountByParent(parentTaskId)
            if (done >= parent.repeatMaxCount) return
        }

        val currentDate = Instant.ofEpochMilli(sourceTimestamp)
            .atZone(ZoneId.systemDefault()).toLocalDate()

        val timeSlots = listOfNotNull(parent.time1Minutes, parent.time2Minutes, parent.time3Minutes)
        val taskMinutes = if (timeSlots.isNotEmpty()) {
            val taskMinsFromTs = Instant.ofEpochMilli(sourceTimestamp)
                .atZone(ZoneId.systemDefault()).toLocalTime()
                .let { t -> t.hour * 60 + t.minute }
            timeSlots.minByOrNull { kotlin.math.abs(it - taskMinsFromTs) } ?: taskMinsFromTs
        } else {
            Instant.ofEpochMilli(sourceTimestamp)
                .atZone(ZoneId.systemDefault()).toLocalTime()
                .let { t -> t.hour * 60 + t.minute }
        }

        val nextDate = advanceDate(currentDate, rv, ru)
        val nextTs = nextDate.atStartOfDay(ZoneId.systemDefault())
            .plusMinutes(taskMinutes.toLong()).toInstant().toEpochMilli()

        if (parent.repeatEndDate != null) {
            val endDate = Instant.ofEpochMilli(parent.repeatEndDate)
                .atZone(ZoneId.of("UTC")).toLocalDate()
            if (nextDate.isAfter(endDate)) return
        }

        if (localSource.getSubTaskByParentAndTimestamp(parentTaskId, nextTs) != null) return

        val next = PetTask(
            id = UUID.randomUUID().toString(),
            petId = task.petId,
            parentTaskId = parentTaskId,
            isTemplate = false,
            title = task.title,
            timestamp = nextTs,
            categoryId = task.categoryId,
            personDirectoryEntryId = task.personDirectoryEntryId ?: parent.personDirectoryEntryId,
            placeDirectoryEntryId = task.placeDirectoryEntryId ?: parent.placeDirectoryEntryId,
            directoryEntryId = task.directoryEntryId ?: parent.directoryEntryId,
            productId = task.productId ?: parent.productId,
            isCompleted = false
        )
        localSource.insert(next)
        AlarmScheduler.schedule(context, next, petName)
    }

    // ── Backup support ────────────────────────────────────────────────────────

    /** Bulk-inserts tasks during a backup restore. Called only by BackupImporter. */
    suspend fun bulkInsertTasks(tasks: List<PetTask>) {
        tasks.forEach { localSource.insert(it) }
    }

    // ── Daily task creation ───────────────────────────────────────────────────

    /**
     * Creates today's sub-task occurrences for every recurring parent whose recurrence
     * rule fires on today's date, and schedules their alarms.
     *
     * Encapsulates the logic previously in [DailyTaskCreationWorker.doWork] and moves it
     * into the Repository layer where it belongs per Clean Architecture.
     *
     * **Performance:** pre-fetches completed-counts, today's existing sub-tasks, and the
     * pet-name map in 3 bulk queries (instead of N per-parent DAO calls).
     */
    suspend fun processDailyTaskCreation() {
        val today = LocalDate.now()
        val todayStartMillis = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val tomorrowStartMillis = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val parents = localSource.getRecurringParentsOnce()
        if (parents.isEmpty()) return

        // Pre-fetch — 3 queries instead of 3N
        val completedCountsMap = localSource.getCompletedSubTasksCountsByAllParents()
            .associate { it.parentId to it.count }
        val todaySubTasks = localSource.getSubTasksInRange(todayStartMillis, tomorrowStartMillis)
            .groupBy { it.parentTaskId ?: "" }
        val petNameMap = localSource.getAllPetNameMap()

        for (parent in parents) {
            val rv = parent.recurrentValue ?: continue
            val ru = parent.recurrentUnit ?: continue

            // Check end-date condition
            if (parent.repeatEndDate != null) {
                val endDate = Instant.ofEpochMilli(parent.repeatEndDate)
                    .atZone(ZoneId.of("UTC")).toLocalDate()
                if (today.isAfter(endDate)) continue
            }

            // Check max-count condition (use pre-fetched map; absent = 0)
            if (parent.repeatMaxCount != null) {
                val done = completedCountsMap[parent.id] ?: 0
                if (done >= parent.repeatMaxCount) continue
            }

            // Recurrence anchor = parent's own timestamp (= first occurrence date)
            val startTimestamp = parent.timestamp ?: continue
            val startDate = Instant.ofEpochMilli(startTimestamp)
                .atZone(ZoneId.systemDefault()).toLocalDate()

            // Don't create on startDate — the first sub-task was created by addTask()
            if (!isTodayARecurrenceDate(startDate, today, rv, ru)) continue

            val petName = petNameMap[parent.petId] ?: ""
            val timeSlots = listOfNotNull(parent.time1Minutes, parent.time2Minutes, parent.time3Minutes)
            // Build a set of timestamps already created today for this parent (fast duplicate check)
            val existingTs = todaySubTasks[parent.id]?.mapTo(mutableSetOf()) { it.timestamp } ?: emptySet()

            if (timeSlots.isEmpty()) {
                // Date-only task — one sub-task per day at midnight
                if (todayStartMillis !in existingTs) {
                    localSource.insert(
                        PetTask(
                            id = UUID.randomUUID().toString(), petId = parent.petId,
                            parentTaskId = parent.id, isTemplate = false,
                            title = parent.title, timestamp = todayStartMillis,
                            categoryId = parent.categoryId,
                            personDirectoryEntryId = parent.personDirectoryEntryId,
                            placeDirectoryEntryId  = parent.placeDirectoryEntryId,
                            directoryEntryId       = parent.directoryEntryId,
                            productId              = parent.productId,
                            isCompleted = false
                        )
                    )
                    // Date-only tasks have midnight timestamps → AlarmScheduler skips them (correct)
                }
            } else {
                for (minutes in timeSlots) {
                    val ts = today.atStartOfDay(ZoneId.systemDefault())
                        .plusMinutes(minutes.toLong()).toInstant().toEpochMilli()
                    if (ts !in existingTs) {
                        val newTask = PetTask(
                            id = UUID.randomUUID().toString(), petId = parent.petId,
                            parentTaskId = parent.id, isTemplate = false,
                            title = parent.title, timestamp = ts,
                            categoryId = parent.categoryId,
                            personDirectoryEntryId = parent.personDirectoryEntryId,
                            placeDirectoryEntryId  = parent.placeDirectoryEntryId,
                            directoryEntryId       = parent.directoryEntryId,
                            productId              = parent.productId,
                            isCompleted = false
                        )
                        localSource.insert(newTask)
                        AlarmScheduler.schedule(context, newTask, petName)
                    }
                }
            }
        }
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    private fun advanceDate(date: LocalDate, value: Int, unit: String): LocalDate =
        when (unit) {
            "DAYS"   -> date.plusDays(value.toLong())
            "WEEKS"  -> date.plusWeeks(value.toLong())
            "MONTHS" -> date.plusMonths(value.toLong())
            "YEARS"  -> date.plusYears(value.toLong())
            else     -> date.plusDays(value.toLong())
        }

    /**
     * Returns true if [today] is a valid recurrence date for a series starting on [startDate].
     * The start date itself returns false — the first instance is created by addTask().
     *
     * Mirrors the private top-level function in [DailyTaskCreationWorker] (now superseded).
     */
    private fun isTodayARecurrenceDate(
        startDate: LocalDate,
        today: LocalDate,
        value: Int,
        unit: String
    ): Boolean {
        if (!today.isAfter(startDate)) return false
        return when (unit) {
            "DAYS"   -> ChronoUnit.DAYS.between(startDate, today) % value == 0L
            "WEEKS"  -> ChronoUnit.DAYS.between(startDate, today) % (value * 7L) == 0L
            "MONTHS" -> ChronoUnit.MONTHS.between(startDate, today) % value == 0L &&
                        today.dayOfMonth == startDate.dayOfMonth
            "YEARS"  -> ChronoUnit.YEARS.between(startDate, today) % value == 0L &&
                        today.monthValue == startDate.monthValue &&
                        today.dayOfMonth == startDate.dayOfMonth
            else -> false
        }
    }
}
