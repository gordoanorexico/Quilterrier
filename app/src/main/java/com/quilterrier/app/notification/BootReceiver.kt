package com.quilterrier.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives [Intent.ACTION_BOOT_COMPLETED] and delegates all rescheduling work to
 * [BootRescheduleWorker] via WorkManager.
 *
 * The receiver itself does nothing beyond enqueuing the worker, which means:
 *  - No [goAsync] is needed — the enqueue call is fast and synchronous.
 *  - No unmanaged [CoroutineScope] is required.
 *  - WorkManager guarantees execution even if the process is killed shortly after boot.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        BootRescheduleWorker.enqueue(context)
    }
}
