package com.devnitrade.cryptonixx
import android.app.Application
import com.devnitrade.cryptonixx.notifications.NotificationHelper
class CryptonixxApp : Application() {
    override fun onCreate() { super.onCreate(); NotificationHelper.createChannel(this) }
}
