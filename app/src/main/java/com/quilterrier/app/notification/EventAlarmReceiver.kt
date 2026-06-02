package com.quilterrier.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.quilterrier.app.data.repository.EventRepository
import com.quilterrier.app.data.repository.PetRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

class EventAlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_EVENT_TRIGGER = "com.quilterrier.app.ACTION_EVENT_TRIGGER"
        const val ACTION_EVENT_DISMISS = "com.quilterrier.app.ACTION_EVENT_DISMISS"
        const val EXTRA_EVENT_ID = "extra_event_id"
        const val EXTRA_EVENT_TITLE = "extra_event_title"
        const val EXTRA_PET_ID = "extra_pet_id"
        const val EXTRA_PET_NAME = "extra_pet_name"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: return
        val eventTitle = intent.getStringExtra(EXTRA_EVENT_TITLE) ?: ""
        val petId = intent.getStringExtra(EXTRA_PET_ID) ?: ""

        when (intent.action) {
            ACTION_EVENT_TRIGGER -> {
                val result = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val eventRepo = GlobalContext.get().get<EventRepository>()
                        val petRepo = GlobalContext.get().get<PetRepository>()
                        // Si el evento ya no existe en BD (alarma huérfana tras migración/reinstalación), descartar silenciosamente
                        val event = eventRepo.getById(eventId) ?: return@launch
                        val pet = if (petId.isNotEmpty()) petRepo.getById(petId) else null
                        NotificationHelper.showEventNotification(context, eventId, eventTitle, pet)
                    } finally {
                        result.finish()
                    }
                }
            }

            ACTION_EVENT_DISMISS -> {
                NotificationHelper.cancelNotification(context, eventId)
            }
        }
    }
}
