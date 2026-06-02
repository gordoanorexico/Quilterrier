package com.quilterrier.app.data.repository

import com.quilterrier.app.data.PetTask
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val VIRTUAL_TASK_PREFIX = "virtual~"

data class VirtualTaskRef(
    val parentId: String,
    val timestamp: Long
)

fun buildVirtualTaskId(parentId: String, timestamp: Long): String {
    return "$VIRTUAL_TASK_PREFIX$parentId~$timestamp"
}

fun parseVirtualTaskId(taskId: String): VirtualTaskRef? {
    if (!taskId.startsWith(VIRTUAL_TASK_PREFIX)) return null
    val payload = taskId.removePrefix(VIRTUAL_TASK_PREFIX)
    val separator = payload.lastIndexOf('~')
    if (separator <= 0 || separator >= payload.lastIndex) return null

    val parentId = payload.substring(0, separator)
    val timestamp = payload.substring(separator + 1).toLongOrNull() ?: return null
    return VirtualTaskRef(parentId = parentId, timestamp = timestamp)
}

fun isVirtualRecurringTask(task: PetTask): Boolean {
    return task.id.startsWith(VIRTUAL_TASK_PREFIX)
}

fun buildProjectedRecurringTasks(
    selectedDate: LocalDate,
    visibleTasks: List<PetTask>,
    recurringParents: List<PetTask>,
    petId: String? = null
): List<PetTask> {
    val zoneId = ZoneId.systemDefault()
    val today = LocalDate.now(zoneId)
    if (!selectedDate.isAfter(today)) return emptyList()

    val existingTimestampsByParent = visibleTasks
        .filter { it.parentTaskId != null && it.timestamp != null }
        .groupBy(
            keySelector = { it.parentTaskId!! },
            valueTransform = { it.timestamp!! }
        )

    val projected = mutableListOf<PetTask>()

    for (parent in recurringParents) {
        if (petId != null && parent.petId != petId) continue

        val recurrenceValue = parent.recurrentValue ?: continue
        val recurrenceUnit = parent.recurrentUnit ?: continue
        val parentTimestamp = parent.timestamp ?: continue
        val startDate = Instant.ofEpochMilli(parentTimestamp).atZone(zoneId).toLocalDate()

        if (!isRecurrenceDate(startDate, selectedDate, recurrenceValue, recurrenceUnit)) continue

        if (parent.repeatEndDate != null) {
            val endDate = Instant.ofEpochMilli(parent.repeatEndDate)
                .atZone(ZoneId.of("UTC"))
                .toLocalDate()
            if (selectedDate.isAfter(endDate)) continue
        }

        if (parent.repeatMaxCount != null) {
            val occurrenceIndex: Long = when (recurrenceUnit) {
                "DAYS"   -> ChronoUnit.DAYS.between(startDate, selectedDate) / recurrenceValue + 1
                "WEEKS"  -> ChronoUnit.DAYS.between(startDate, selectedDate) / (recurrenceValue * 7L) + 1
                "MONTHS" -> ChronoUnit.MONTHS.between(startDate, selectedDate) / recurrenceValue + 1
                "YEARS"  -> ChronoUnit.YEARS.between(startDate, selectedDate) / recurrenceValue + 1
                else     -> 1L
            }
            if (occurrenceIndex > parent.repeatMaxCount) continue
        }

        val expectedTimestamps = expectedTimestampsForDate(parent, selectedDate, zoneId)
        val existingTimestamps = existingTimestampsByParent[parent.id].orEmpty().toSet()

        for (timestamp in expectedTimestamps) {
            if (timestamp in existingTimestamps) continue

            projected += PetTask(
                id = buildVirtualTaskId(parent.id, timestamp),
                petId = parent.petId,
                parentTaskId = parent.id,
                isTemplate = false,
                title = parent.title,
                timestamp = timestamp,
                categoryId = parent.categoryId,
                isCompleted = false,
                notes = parent.notes,
                photoUri = parent.photoUri,
                personDirectoryEntryId = parent.personDirectoryEntryId,
                placeDirectoryEntryId = parent.placeDirectoryEntryId,
                directoryEntryId = parent.directoryEntryId,
                productId = parent.productId,
                showOnLockScreen = parent.showOnLockScreen
            )
        }
    }

    return projected.sortedBy { it.timestamp ?: Long.MAX_VALUE }
}

fun expectedTimestampsForDate(parent: PetTask, date: LocalDate, zoneId: ZoneId): List<Long> {
    val slots = listOfNotNull(parent.time1Minutes, parent.time2Minutes, parent.time3Minutes)
    if (slots.isEmpty()) {
        return listOf(date.atStartOfDay(zoneId).toInstant().toEpochMilli())
    }

    return slots.map { minutes ->
        date.atStartOfDay(zoneId)
            .plusMinutes(minutes.toLong())
            .toInstant()
            .toEpochMilli()
    }
}

fun isRecurrenceDate(
    startDate: LocalDate,
    targetDate: LocalDate,
    value: Int,
    unit: String
): Boolean {
    if (targetDate.isBefore(startDate)) return false

    return when (unit) {
        "DAYS" -> ChronoUnit.DAYS.between(startDate, targetDate) % value == 0L
        "WEEKS" -> ChronoUnit.DAYS.between(startDate, targetDate) % (value * 7L) == 0L
        "MONTHS" -> ChronoUnit.MONTHS.between(startDate, targetDate) % value == 0L &&
            targetDate.dayOfMonth == startDate.dayOfMonth
        "YEARS" -> ChronoUnit.YEARS.between(startDate, targetDate) % value == 0L &&
            targetDate.monthValue == startDate.monthValue &&
            targetDate.dayOfMonth == startDate.dayOfMonth
        else -> false
    }
}

fun buildPendingIndicatorDatesForRange(
    startDate: LocalDate,
    endDate: LocalDate,
    visibleTasks: List<PetTask>,
    recurringParents: List<PetTask>,
    petId: String? = null
): Set<LocalDate> {
    val zoneId = ZoneId.systemDefault()
    val today = LocalDate.now(zoneId)
    val indicatorDates = mutableSetOf<LocalDate>()

    // 1. Existing incomplete real tasks
    for (task in visibleTasks) {
        if (!task.isCompleted && task.timestamp != null) {
            if (petId != null && task.petId != petId) continue
            val taskDate = Instant.ofEpochMilli(task.timestamp).atZone(zoneId).toLocalDate()
            if (!taskDate.isBefore(startDate) && !taskDate.isAfter(endDate)) {
                indicatorDates.add(taskDate)
            }
        }
    }

    // 2. Projected future tasks
    val totalDays = ChronoUnit.DAYS.between(startDate, endDate)
    if (totalDays < 0) return indicatorDates

    val existingTimestampsByParent = visibleTasks
        .filter { it.parentTaskId != null && it.timestamp != null }
        .groupBy(
            keySelector = { it.parentTaskId!! },
            valueTransform = { it.timestamp!! }
        )

    for (parent in recurringParents) {
        if (petId != null && parent.petId != petId) continue

        val recurrenceValue = parent.recurrentValue ?: continue
        val recurrenceUnit = parent.recurrentUnit ?: continue
        val parentTimestamp = parent.timestamp ?: continue
        val parentStartDate = Instant.ofEpochMilli(parentTimestamp).atZone(zoneId).toLocalDate()

        // Iterate through each day in the requested range
        for (i in 0..totalDays) {
            val currentDate = startDate.plusDays(i)
            // Recurring indicators only show for FUTURE dates (starting tomorrow)
            if (!currentDate.isAfter(today)) continue
            if (currentDate.isBefore(parentStartDate)) continue

            if (isRecurrenceDate(parentStartDate, currentDate, recurrenceValue, recurrenceUnit)) {
                if (parent.repeatEndDate != null) {
                    val repeatEnd = Instant.ofEpochMilli(parent.repeatEndDate).atZone(ZoneId.of("UTC")).toLocalDate()
                    if (currentDate.isAfter(repeatEnd)) continue
                }
                if (parent.repeatMaxCount != null) {
                    val occurrenceIndex: Long = when (recurrenceUnit) {
                        "DAYS"   -> ChronoUnit.DAYS.between(parentStartDate, currentDate) / recurrenceValue + 1
                        "WEEKS"  -> ChronoUnit.DAYS.between(parentStartDate, currentDate) / (recurrenceValue * 7L) + 1
                        "MONTHS" -> ChronoUnit.MONTHS.between(parentStartDate, currentDate) / recurrenceValue + 1
                        "YEARS"  -> ChronoUnit.YEARS.between(parentStartDate, currentDate) / recurrenceValue + 1
                        else     -> 1L
                    }
                    if (occurrenceIndex > parent.repeatMaxCount) continue
                }

                val expectedTimestamps = expectedTimestampsForDate(parent, currentDate, zoneId)
                val existingTimestamps = existingTimestampsByParent[parent.id].orEmpty().toSet()

                // If any expected slot for this day is NOT yet created in DB, it's a pending projection.
                if (expectedTimestamps.any { it !in existingTimestamps }) {
                    indicatorDates.add(currentDate)
                }
            }
        }
    }

    return indicatorDates
}
