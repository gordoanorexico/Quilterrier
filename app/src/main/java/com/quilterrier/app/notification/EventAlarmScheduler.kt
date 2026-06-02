package com.quilterrier.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.quilterrier.app.data.PetEvent
import java.time.ZoneId

object EventAlarmScheduler {

    /**
     * Schedules an exact alarm for [event]'s reminder.
     *
     * @param showPendingIntent Pre-built show PendingIntent from [AlarmScheduler.buildShowPendingIntent].
     *   When provided, the [canScheduleExactAlarms] permission check is skipped (caller is
     *   responsible for verifying the permission before the batch). When null, both the
     *   permission check and the PackageManager call are performed locally — suitable for
     *   single-alarm scheduling outside of batch paths (e.g., from Repository writes).
     */
    fun schedule(
        context: Context,
        event: PetEvent,
        petName: String = "",
        showPendingIntent: PendingIntent? = null
    ) {
        val reminderMinutes = event.reminderMinutes ?: return

        // Compute the absolute event time in millis
        val eventTimeMillis = if (event.timeMinutes != null) {
            event.date + event.timeMinutes * 60_000L
        } else {
            // All-day event: default reminder triggers at 8:00 AM of the event day
            val eventLocalDate = java.time.Instant.ofEpochMilli(event.date)
                .atZone(ZoneId.systemDefault()).toLocalDate()
            eventLocalDate.atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }

        val alarmTime = eventTimeMillis - reminderMinutes * 60_000L
        if (alarmTime <= System.currentTimeMillis()) return

        val alarmManager =
            context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Permission check: skipped when showPendingIntent is provided (caller already verified)
        if (showPendingIntent == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) return

        val triggerIntent = buildTriggerPendingIntent(context, event.id, event.title ?: "", event.petId, petName)
        val resolvedShowIntent = showPendingIntent ?: AlarmScheduler.buildShowPendingIntent(context)

        alarmManager.setAlarmClock(
            AlarmManager.AlarmClockInfo(alarmTime, resolvedShowIntent),
            triggerIntent
        )
    }

    fun cancel(context: Context, eventId: String) {
        // FLAG_NO_CREATE recupera el PendingIntent existente sin modificar sus extras.
        val intent = Intent(context, EventAlarmReceiver::class.java).apply {
            action = EventAlarmReceiver.ACTION_EVENT_TRIGGER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            eventId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        (context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
            .cancel(pendingIntent)
    }

    private fun buildTriggerPendingIntent(
        context: Context, eventId: String, eventTitle: String,
        petId: String = "", petName: String = ""
    ): PendingIntent {
        val intent = Intent(context, EventAlarmReceiver::class.java).apply {
            action = EventAlarmReceiver.ACTION_EVENT_TRIGGER
            putExtra(EventAlarmReceiver.EXTRA_EVENT_ID, eventId)
            putExtra(EventAlarmReceiver.EXTRA_EVENT_TITLE, eventTitle)
            putExtra(EventAlarmReceiver.EXTRA_PET_ID, petId)
            putExtra(EventAlarmReceiver.EXTRA_PET_NAME, petName)
        }
        return PendingIntent.getBroadcast(
            context,
            eventId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
