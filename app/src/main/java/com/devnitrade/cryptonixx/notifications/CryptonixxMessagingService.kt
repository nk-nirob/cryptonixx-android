package com.devnitrade.cryptonixx.notifications
import com.devnitrade.cryptonixx.TokenStore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
/**
 * FCM entry point. Data payload contract (sent by the backend sender):
 *   title, body, url (trusted Cryptonixx URL), notificationId (dedupe key)
 * Notification payloads are displayed by Android automatically when the app
 * is background/closed; foreground messages arrive here and are shown once.
 */
class CryptonixxMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        TokenStore.save(this, token)
    }
    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val dedupeKey = message.data["notificationId"] ?: message.messageId ?: return
        val prefs = getSharedPreferences("cryptonixx_seen_notifications", MODE_PRIVATE)
        if (prefs.getBoolean(dedupeKey, false)) return
        prefs.edit().putBoolean(dedupeKey, true).apply()
        val title = message.data["title"] ?: message.notification?.title ?: "Cryptonixx"
        val body = message.data["body"] ?: message.notification?.body ?: ""
        NotificationHelper.show(this, dedupeKey.hashCode(), title, body, message.data["url"])
    }
}
