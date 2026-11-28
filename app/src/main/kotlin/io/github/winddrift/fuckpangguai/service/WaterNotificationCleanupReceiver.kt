package io.github.winddrift.fuckpangguai.service

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat

class WaterNotificationCleanupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val active = manager.activeNotifications.firstOrNull {
                it.id == NotificationChannels.SESSION_NOTIFICATION_ID
            } ?: return
            val ongoing =
                active.notification.flags and Notification.FLAG_ONGOING_EVENT != 0
            if (!ongoing) {
                NotificationManagerCompat.from(context)
                    .cancel(NotificationChannels.SESSION_NOTIFICATION_ID)
            }
        }
    }
}
