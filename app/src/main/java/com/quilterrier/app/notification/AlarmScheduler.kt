package com.quilterrier.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.quilterrier.app.data.PetTask
import com.quilterrier.app.data.repository.EventRepository
import com.quilterrier.app.data.repository.TaskRepository
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

object AlarmScheduler {

    /**
     * Reprograma todas las alarmas de tareas y eventos pendientes desde los repositorios.
     *
     * **Optimizaciones de rendimiento:**
     * - Permiso `canScheduleExactAlarms()` comprobado UNA vez antes de los bucles.
     * - `packageManager.getLaunchIntentForPackage()` llamado UNA vez — el PendingIntent
     *   resultante se reutiliza en todas las llamadas a [schedule] y
     *   [EventAlarmScheduler.schedule].
     * - Pet names y EventGroups obtenidos en 4 consultas a la BD en lugar de N+1.
     *
     * Lógica equivalente a lo que hace [BootRescheduleWorker] al arrancar el dispositivo,
     * pero expuesta como función reutilizable para poder invocarla también
     * después de restaurar un respaldo (sin necesidad de reiniciar el dispositivo).
     *
     * No re-encola los workers diarios (eso es responsabilidad del llamador si corresponde).
     */
    suspend fun rescheduleAll(
        context: Context,
        taskRepo: TaskRepository,
        eventRepo: EventRepository
    ) {
        val alarmManager =
            context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Single permission check — bail early if SCHEDULE_EXACT_ALARM is not granted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) return

        // Single PackageManager IPC call for the entire batch
        val showPendingIntent = buildShowPendingIntent(context)

        val now = System.currentTimeMillis()

        // Batch fetch — 4 DB queries total instead of N+1
        val petNameMap   = taskRepo.getAllPetNameMap()
        val eventGroupMap = eventRepo.getAllEventGroupsMap()

        // ── Tasks ─────────────────────────────────────────────────────────────
        taskRepo.getTasksOnce()
            .filter { task ->
                !task.isCompleted &&
                task.timestamp != null &&
                task.timestamp > now &&
                Instant.ofEpochMilli(task.timestamp)
                    .atZone(ZoneId.systemDefault())
                    .toLocalTime() != LocalTime.MIDNIGHT
            }
            .forEach { task ->
                val petName = petNameMap[task.petId] ?: ""
                schedule(context, task, petName, showPendingIntent)
            }

        // ── Events ────────────────────────────────────────────────────────────
        // Eventos de grupo almacenan title=null; el título vive en EventGroup
        eventRepo.getAllEventsOnce()
            .filter { event -> event.reminderMinutes != null }
            .forEach { event ->
                val petName = petNameMap[event.petId] ?: ""
                val displayTitle = event.title
                    ?: eventGroupMap[event.eventGroupId]?.title
                    ?: ""
                EventAlarmScheduler.schedule(
                    context,
                    event.copy(title = displayTitle),
                    petName,
                    showPendingIntent
                )
            }
    }

    /**
     * Builds the "show app" [PendingIntent] used as the AlarmClockInfo show-intent.
     *
     * Extracted so callers performing batch scheduling can call this ONCE and pass the
     * result into [schedule] / [EventAlarmScheduler.schedule] to avoid repeating the
     * [PackageManager.getLaunchIntentForPackage] IPC call for every alarm.
     */
    fun buildShowPendingIntent(context: Context): PendingIntent {
        val showIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        return PendingIntent.getActivity(
            context,
            0,
            showIntent ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /**
     * Schedules an exact alarm for [task] if it has an explicit time (not midnight).
     * Uses setAlarmClock() which wakes the device even in Doze mode.
     *
     * @param showPendingIntent Pre-built show PendingIntent from [buildShowPendingIntent].
     *   When provided, the [canScheduleExactAlarms] permission check is skipped (caller
     *   is responsible for verifying the permission before the batch). When null, both
     *   the permission check and the PackageManager call are performed locally — suitable
     *   for single-alarm scheduling outside of batch paths (e.g., from Repository writes).
     */
    fun schedule(
        context: Context,
        task: PetTask,
        petName: String = "",
        showPendingIntent: PendingIntent? = null
    ) {
        val timestamp = task.timestamp ?: return

        // Only schedule tasks with an explicit time (not pure-date tasks stored at midnight)
        val localTime = Instant.ofEpochMilli(timestamp)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
        if (localTime == LocalTime.MIDNIGHT) return

        // Don't schedule alarms for tasks already in the past
        if (timestamp <= System.currentTimeMillis()) return

        val alarmManager =
            context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Permission check: skipped when showPendingIntent is provided (caller already verified)
        if (showPendingIntent == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) {
            // Permission not granted — skip silently. MainActivity handles the UX prompt.
            return
        }

        val triggerIntent = buildTriggerPendingIntent(context, task.id, task.title, task.petId, petName)
        val resolvedShowIntent = showPendingIntent ?: buildShowPendingIntent(context)

        alarmManager.setAlarmClock(
            AlarmManager.AlarmClockInfo(timestamp, resolvedShowIntent),
            triggerIntent
        )
    }

    /**
     * Schedules a snooze alarm for [taskId] in 10 minutes.
     */
    fun scheduleSnooze(
        context: Context,
        taskId: String,
        taskTitle: String,
        petId: String = "",
        petName: String = "",
        triggerAt: Long = System.currentTimeMillis() + 10 * 60 * 1000L
    ) {
        val alarmManager =
            context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) return

        alarmManager.setAlarmClock(
            AlarmManager.AlarmClockInfo(triggerAt, buildShowPendingIntent(context)),
            buildTriggerPendingIntent(context, taskId, taskTitle, petId, petName)
        )
    }

    fun cancel(context: Context, taskId: String) {
        // FLAG_NO_CREATE recupera el PendingIntent existente sin modificar sus extras.
        // FLAG_UPDATE_CURRENT (usado antes) sobreescribía petId/petName con cadenas vacías,
        // lo que causaba notificaciones con "Mascota" si la alarma se disparaba en ese instante.
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        (context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
            .cancel(pendingIntent)
    }

    private fun buildTriggerPendingIntent(
        context: Context,
        taskId: String,
        taskTitle: String,
        petId: String = "",
        petName: String = ""
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            putExtra(AlarmReceiver.EXTRA_TASK_TITLE, taskTitle)
            putExtra(AlarmReceiver.EXTRA_PET_ID, petId)
            putExtra(AlarmReceiver.EXTRA_PET_NAME, petName)
        }
        return PendingIntent.getBroadcast(
            context,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
