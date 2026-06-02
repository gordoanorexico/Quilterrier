package com.quilterrier.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.quilterrier.app.data.repository.PetRepository
import com.quilterrier.app.data.repository.TaskRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TRIGGER = "com.quilterrier.app.ACTION_ALARM_TRIGGER"
        const val ACTION_COMPLETE = "com.quilterrier.app.ACTION_ALARM_COMPLETE"
        const val ACTION_SNOOZE = "com.quilterrier.app.ACTION_ALARM_SNOOZE"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_PET_ID = "extra_pet_id"
        const val EXTRA_PET_NAME = "extra_pet_name"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val taskTitle = intent.getStringExtra(EXTRA_TASK_TITLE) ?: ""
        val petId = intent.getStringExtra(EXTRA_PET_ID) ?: ""
        val petName = intent.getStringExtra(EXTRA_PET_NAME) ?: ""

        when (intent.action) {
            ACTION_TRIGGER -> {
                val result = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val taskRepo = GlobalContext.get().get<TaskRepository>()
                        val petRepo = GlobalContext.get().get<PetRepository>()
                        // Si la tarea ya no existe en BD (alarma huérfana tras migración/reinstalación), descartar silenciosamente
                        val task = taskRepo.getById(taskId) ?: return@launch
                        val pet = if (petId.isNotEmpty()) petRepo.getById(petId) else null
                        NotificationHelper.showTaskNotification(context, taskId, taskTitle, pet, task.showOnLockScreen)
                    } finally {
                        result.finish()
                    }
                }
            }

            ACTION_COMPLETE -> {
                val result = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val taskRepo = GlobalContext.get().get<TaskRepository>()
                        val task = taskRepo.getById(taskId)
                        if (task != null && !task.isCompleted) {
                            taskRepo.toggleCompletion(task)
                        }
                    } finally {
                        NotificationHelper.cancelNotification(context, taskId)
                        result.finish()
                    }
                }
            }

            ACTION_SNOOZE -> {
                NotificationHelper.cancelNotification(context, taskId)
                val result = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val snoozeTime = System.currentTimeMillis() + 10 * 60 * 1000L
                        val taskRepo = GlobalContext.get().get<TaskRepository>()
                        val task = taskRepo.getById(taskId)
                        if (task != null) {
                            taskRepo.insert(task.copy(timestamp = snoozeTime), petName)
                        }
                        val title = task?.title ?: taskTitle
                        AlarmScheduler.scheduleSnooze(context, taskId, title, petId, petName, snoozeTime)
                    } finally {
                        result.finish()
                    }
                }
            }
        }
    }
}
