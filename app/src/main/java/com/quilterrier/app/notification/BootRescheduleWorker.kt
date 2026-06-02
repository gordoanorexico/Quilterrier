package com.quilterrier.app.notification

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.quilterrier.app.data.repository.EventRepository
import com.quilterrier.app.data.repository.TaskRepository
import org.koin.core.context.GlobalContext

/**
 * WorkManager worker responsible for rescheduling all alarms and re-enqueuing the daily
 * creation workers after a device reboot (or after any event that clears AlarmManager state,
 * such as restoring a backup).
 *
 * Replacing the raw [BootReceiver] coroutine with a [CoroutineWorker] provides:
 *  - **Guaranteed execution**: WorkManager retries if the process is killed mid-boot.
 *  - **Managed lifecycle**: No unmanaged CoroutineScope or dangling coroutines.
 *  - **ExistingWorkPolicy.KEEP**: A second reboot signal while rescheduling is already
 *    in progress does not cancel the ongoing work.
 */
class BootRescheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskRepo  = GlobalContext.get().get<TaskRepository>()
        val eventRepo = GlobalContext.get().get<EventRepository>()

        AlarmScheduler.rescheduleAll(applicationContext, taskRepo, eventRepo)

        // Re-enqueue the daily workers (KEEP: no-op if already scheduled)
        DailyTaskCreationWorker.enqueueNext(applicationContext)
        DailyEventCreationWorker.enqueueNext(applicationContext)

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "boot_reschedule"

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<BootRescheduleWorker>().build()
            )
        }
    }
}
