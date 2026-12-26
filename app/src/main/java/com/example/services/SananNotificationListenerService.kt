package com.example.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.core.model.NotificationSummary

class SananNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationStore.setConnected(true)
        runCatching {
            val active = activeNotifications?.mapNotNull { mapNotification(it) } ?: emptyList()
            NotificationStore.replaceAll(active)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationStore.setConnected(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return // Skip SANAN's own persistent FGS notification
        mapNotification(sbn)?.let { NotificationStore.upsert(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        NotificationStore.removeByKey(sbn.key)
    }

    private fun mapNotification(sbn: StatusBarNotification): NotificationSummary? {
        if (sbn.packageName == packageName) return null
        val extras = sbn.notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return null

        val appLabel = runCatching {
            val appInfo = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        }.getOrDefault(sbn.packageName)

        return NotificationSummary(
            key = sbn.key,
            appName = appLabel,
            packageName = sbn.packageName,
            title = title.ifBlank { appLabel },
            text = text,
            postedAt = sbn.postTime
        )
    }
}
