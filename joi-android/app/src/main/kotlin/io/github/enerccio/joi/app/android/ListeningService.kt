package io.github.enerccio.joi.app.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import io.github.enerccio.joi.app.R

/**
 * Keeps the app alive with its microphone while the wake word is listened for: a foreground service of the type microphone, with its
 * notification (Android's equivalent of the iOS app's background mode `audio`). The listening itself is the chat's `VoiceInput`; this only
 * lets it go on when the app is not in front.
 */
class ListeningService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val phrase = intent?.getStringExtra(PHRASE) ?: "Hey Joi"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.listening_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.listening_title, phrase))
            .setContentText(getString(R.string.listening_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // a microphone service cannot start from the background (Android 14): it starts when the app is in front again
            Log.w("joi", "the listening service could not start", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "listening"
        private const val PHRASE = "phrase"

        fun set(context: Context, on: Boolean, phrase: String) {
            val intent = Intent(context, ListeningService::class.java)
            if (on) {
                runCatching { context.startForegroundService(intent.putExtra(PHRASE, phrase)) }
                    .onFailure { Log.w("joi", "the listening service could not start", it) }
            } else {
                context.stopService(intent)
            }
        }
    }
}
