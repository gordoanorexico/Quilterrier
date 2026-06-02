package com.quilterrier.app.data

import android.content.Context
import com.quilterrier.app.data.repository.TaskRepository

object TaskCompletionHelper {

    /**
     * Schedules the next occurrence of a recurring task after it has been completed.
     *
     * Delegates entirely to [TaskRepository.scheduleNextOccurrence], which encapsulates
     * all recurrence logic. The [context] parameter is kept for call-site compatibility
     * but is no longer used here — the repository holds its own [Context] reference.
     *
     * [petName] must be passed by the caller (e.g. from intent extras in [AlarmReceiver])
     * to avoid an unnecessary DB round-trip when the name is already available.
     */
    suspend fun scheduleNextOccurrence(
        context: Context,
        taskRepo: TaskRepository,
        task: PetTask,
        petName: String = ""
    ) {
        taskRepo.scheduleNextOccurrence(task, petName)
    }
}
