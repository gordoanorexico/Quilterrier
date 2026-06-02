package com.quilterrier.app.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.quilterrier.app.MainActivity
import com.quilterrier.app.R
import com.quilterrier.app.data.Pet
import com.quilterrier.app.ui.screens.AlarmTaskPopupActivity
import androidx.core.net.toUri
import androidx.core.graphics.toColorInt
import androidx.core.graphics.createBitmap

object NotificationHelper {

    const val CHANNEL_ID = "task_alarms"

    const val CHANNEL_EVENTS_ID = "event_reminders"

    fun createNotificationChannel(context: Context) {
        val taskChannel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.task_notifications_channel),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.task_notifications_desc)
            enableVibration(true)
            enableLights(true)
        }
        val eventChannel = NotificationChannel(
            CHANNEL_EVENTS_ID,
            context.getString(R.string.event_notifications_channel),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.event_notifications_desc)
            enableVibration(true)
            enableLights(true)
        }
        val manager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(taskChannel)
        manager.createNotificationChannel(eventChannel)
    }

    fun showTaskNotification(context: Context, taskId: String, taskTitle: String, pet: Pet? = null, showOnLockScreen: Boolean = false) {
        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
        if (!notificationManager.areNotificationsEnabled()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val petName = pet?.name ?: context.getString(R.string.notification_pet_name_fallback)
        val petId = pet?.id ?: "unknown_pet"
        val petBitmap = (pet?.thumbnailUri ?: pet?.imageUri ?: pet?.photoUri)?.let { uriString ->
            loadCircularBitmap(context, Uri.parse(uriString))
        } ?: pet?.colorHex?.let { colorHex ->
            createPawFallbackBitmap(context, colorHex)
        }

        // 1. Crear la Persona de la Mascota (Remitente)
        val petPersonBuilder = Person.Builder()
            .setName(petName)
            .setKey(petId)
            .setImportant(true)
        
        petBitmap?.let {
            petPersonBuilder.setIcon(IconCompat.createWithBitmap(it))
        }
        val petPerson = petPersonBuilder.build()

        // 2. Publicar el Shortcut (Obligatorio para que aparezca la foto a la izquierda)
        val shortcut = ShortcutInfoCompat.Builder(context, petId)
            .setShortLabel(petName)
            .setPerson(petPerson)
            .setLongLived(true)
            .setIntent(Intent(context, MainActivity::class.java).apply { action = Intent.ACTION_VIEW })
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)

        // Intents de la notificación
        val fullScreenIntent = Intent(context, AlarmTaskPopupActivity::class.java).apply {
            putExtra(AlarmTaskPopupActivity.EXTRA_TASK_ID, taskId)
            putExtra(AlarmTaskPopupActivity.EXTRA_PET_NAME, petName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            taskId.hashCode(),
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_COMPLETE
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
        }
        val completePendingIntent = PendingIntent.getBroadcast(
            context,
            "complete_${taskId}".hashCode(),
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SNOOZE
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            putExtra(AlarmReceiver.EXTRA_PET_ID, petId)
            putExtra(AlarmReceiver.EXTRA_PET_NAME, petName)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            "snooze_${taskId}".hashCode(),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canUseFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nManager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nManager.canUseFullScreenIntent()
        } else {
            true
        }

        // 3. Construir acciones con iconos reales (Wear OS los requiere para renderizar botones)
        val actionComplete = NotificationCompat.Action.Builder(
            R.drawable.ic_check,
            context.getString(R.string.action_complete),
            completePendingIntent
        ).build()

        val actionSnooze = NotificationCompat.Action.Builder(
            R.drawable.ic_snooze,
            context.getString(R.string.action_snooze),
            snoozePendingIntent
        ).build()

        // 4. WearableExtender: indica al Pixel Watch qué botones mostrar y con qué prioridad
        val wearableExtender = NotificationCompat.WearableExtender()
            .addAction(actionComplete)
            .addAction(actionSnooze)
            .setDismissalId(taskId)
        // petBitmap?.let { wearableExtender.background = it } // Deprecated in Wear OS 2.0+

        // 5. Configurar la Notificación con MessagingStyle
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_paw) // Aparecerá como un circulito pequeño sobre la foto
            .setShortcutId(petId)
            .setLocusId(LocusIdCompat(petId))
            .setStyle(
                NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.notification_sender_name)).build())
                    .addMessage(taskTitle, System.currentTimeMillis(), petPerson)
                    .setConversationTitle(petName)
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOngoing(false) // Las notificaciones ongoing NO se sincronizan a Wear OS por defecto
            .addAction(actionComplete)
            .addAction(actionSnooze)
            .extend(wearableExtender)

        builder.setContentIntent(fullScreenPendingIntent)
        if (showOnLockScreen && canUseFullScreen) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }

        notificationManager.notify(taskId.hashCode(), builder.build())
    }

    private fun loadCircularBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            opts.inSampleSize = calculateInSampleSize(opts, 128, 128)
            opts.inJustDecodeBounds = false
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            bitmap?.let { getCircleBitmap(it) }
        } catch (e: Exception) {
            null
        }
    }

    private fun calculateInSampleSize(
        opts: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val h = opts.outHeight
        val w = opts.outWidth
        var inSampleSize = 1
        if (h > reqHeight || w > reqWidth) {
            val halfH = h / 2
            val halfW = w / 2
            while (halfH / inSampleSize >= reqHeight && halfW / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun getCircleBitmap(bitmap: Bitmap): Bitmap {
        val size = if (bitmap.width < bitmap.height) bitmap.width else bitmap.height
        val output = createBitmap(size, size)
        val canvas = Canvas(output)

        val color = -0xbdbdbe
        val paint = Paint()
        val rect = Rect(0, 0, size, size)

        paint.isAntiAlias = true
        canvas.drawARGB(0, 0, 0, 0)
        paint.color = color
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, rect, rect, paint)
        return output
    }

    private fun createPawFallbackBitmap(context: Context, colorHex: String): Bitmap {
        val size = 128
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)

        val bgColor = try {
            colorHex.toColorInt()
        } catch (e: Exception) {
            Color.GRAY
        }

        // Draw solid circle with the pet's color
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = bgColor
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)

        // Draw the white paw icon centred inside the circle
        val drawable = context.getDrawable(R.drawable.ic_paw) ?: return bitmap
        val iconSize = (size * 0.65f).toInt()
        val iconOffset = (size - iconSize) / 2
        drawable.setBounds(iconOffset, iconOffset, iconOffset + iconSize, iconOffset + iconSize)
        drawable.draw(canvas)

        return bitmap
    }

    fun showEventNotification(context: Context, eventId: String, eventTitle: String, pet: Pet? = null) {
        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
        if (!notificationManager.areNotificationsEnabled()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val petName = pet?.name ?: context.getString(R.string.notification_pet_name_fallback)
        val petId = pet?.id ?: "unknown_pet"
        val petBitmap = (pet?.thumbnailUri ?: pet?.imageUri ?: pet?.photoUri)?.let { uriString ->
            loadCircularBitmap(context, uriString.toUri())
        } ?: pet?.colorHex?.let { colorHex ->
            createPawFallbackBitmap(context, colorHex)
        }

        val petPersonBuilder = Person.Builder()
            .setName(petName)
            .setKey(petId)
            .setImportant(true)
        petBitmap?.let { petPersonBuilder.setIcon(IconCompat.createWithBitmap(it)) }
        val petPerson = petPersonBuilder.build()

        val shortcut = ShortcutInfoCompat.Builder(context, petId)
            .setShortLabel(petName)
            .setPerson(petPerson)
            .setLongLived(true)
            .setIntent(Intent(context, MainActivity::class.java).apply { action = Intent.ACTION_VIEW })
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)

        // Dismiss action — only button on event notifications
        val dismissIntent = Intent(context, EventAlarmReceiver::class.java).apply {
            action = EventAlarmReceiver.ACTION_EVENT_DISMISS
            putExtra(EventAlarmReceiver.EXTRA_EVENT_ID, eventId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            "dismiss_${eventId}".hashCode(),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Tap intent opens the app
        val tapIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        val tapPendingIntent = PendingIntent.getActivity(
            context, eventId.hashCode(), tapIntent ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Construir acción con icono real (Wear OS lo requiere para renderizar el botón)
        val actionDismiss = NotificationCompat.Action.Builder(
            R.drawable.ic_check,
            context.getString(R.string.ok),
            dismissPendingIntent
        ).build()

        // WearableExtender: indica al Pixel Watch qué botones mostrar
        val wearableExtender = NotificationCompat.WearableExtender()
            .addAction(actionDismiss)
            .setDismissalId(eventId)
        // petBitmap?.let { wearableExtender.background = it } // Deprecated in Wear OS 2.0+

        val builder = NotificationCompat.Builder(context, CHANNEL_EVENTS_ID)
            .setSmallIcon(R.drawable.ic_paw)
            .setShortcutId(petId)
            .setLocusId(LocusIdCompat(petId))
            .setStyle(
                NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.notification_sender_name)).build())
                    .addMessage(eventTitle, System.currentTimeMillis(), petPerson)
                    .setConversationTitle(petName)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(tapPendingIntent)
            .addAction(actionDismiss)
            .extend(wearableExtender)

        notificationManager.notify(eventId.hashCode(), builder.build())
    }

    fun cancelNotification(context: Context, taskId: String) {
        NotificationManagerCompat.from(context.applicationContext).cancel(taskId.hashCode())
    }
}
