package com.devnitrade.cryptonixx.notifications
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.devnitrade.cryptonixx.MainActivity
import com.devnitrade.cryptonixx.R
import com.devnitrade.cryptonixx.UrlPolicy
object NotificationHelper {
    const val CHANNEL_ID = "cryptonixx_notifications"
    const val EXTRA_URL = "extra_target_url"
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "Cryptonixx notifications", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Announcements and alerts from Cryptonixx"
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }
    fun show(context: Context, id: Int, title: String, body: String, targetUrl: String?) {
        createChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_URL, UrlPolicy.safeTarget(targetUrl))
        }
        val pending = PendingIntent.getActivity(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifBlank { "Cryptonixx" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try { NotificationManagerCompat.from(context).notify(id, notification) } catch (e: SecurityException) { /* permission not granted */ }
    }
}
