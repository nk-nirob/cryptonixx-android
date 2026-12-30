package com.devnitrade.cryptonixx
import android.content.Context
/** Local FCM token storage. The token is exposed to the trusted website
 *  through the JS bridge so the website (after Firebase Auth login) can
 *  associate it with the signed-in UID in Firestore. No credentials here. */
object TokenStore {
    private const val PREFS = "cryptonixx_device"
    private const val KEY_TOKEN = "fcm_token"
    fun save(context: Context, token: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TOKEN, token).apply()
    }
    fun read(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, null)
}
