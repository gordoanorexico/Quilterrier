package com.quilterrier.app.notification

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.quilterrier.app.data.repository.TaskRepository
import org.koin.core.context.GlobalContext
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class DailyTaskCreationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskRepo = GlobalContext.get().get<TaskRepository>()
        taskRepo.processDailyTaskCreation()
        enqueueNext(applicationContext)
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "daily_task_creation"

        fun enqueueNext(context: Context) {
            val now = java.time.ZonedDateTime.now(ZoneId.systemDefault())
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(ZoneId.systemDefault())
                .plusMinutes(1)
            val delayMillis = ChronoUnit.MILLIS.between(now, nextMidnight)
            // KEEP: if already scheduled, do not cancel and recreate (avoids frame-skip on app open)
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<DailyTaskCreationWorker>()
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS).build()
            )
        }

        fun enqueueImmediate(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<DailyTaskCreationWorker>().build()
            )
        }
    }
}
