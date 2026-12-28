package io.github.enerccio.joi.app.android

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.media.AudioManager
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.app.core.AppModel
import io.github.enerccio.joi.app.core.ImagePreparing
import io.github.enerccio.joi.app.core.Platform
import io.github.enerccio.joi.app.core.SpeechPlaying
import io.github.enerccio.joi.app.voice.Dictating
import io.github.enerccio.joi.client.HttpTransport
import io.github.enerccio.joi.client.OkHttpTransport
import kotlinx.coroutines.MainScope
import java.io.File

/** The app: one [AppModel] for the process (it outlives the activity, which a rotation makes again), and the phone's side of it. */
class JoiApplication : Application() {
    lateinit var model: AppModel
        private set

    /** Asks the user for the microphone: set by the activity while it is shown. */
    var askMicrophone: (suspend () -> Boolean)? = null

    override fun onCreate() {
        super.onCreate()
        val app = this
        val platform = object : Platform {
            override val deviceName: String = Build.MODEL
            override val bodyCache = File(cacheDir, "joi-body")
            override val transport: HttpTransport = OkHttpTransport()
            override val images: ImagePreparing = AndroidImagePreparer(File(cacheDir, "prepared"))
            override fun makeSpeech(bridge: RendererBridge): SpeechPlaying = MediaSpeechPlayer(File(cacheDir, "speech"), bridge, getSystemService(AudioManager::class.java))
            override fun makeDictation(): Dictating = AndroidDictation(app) { askMicrophone?.invoke() ?: false }
            override fun wakeListening(on: Boolean, phrase: String) = ListeningService.set(app, on, phrase)
        }
        model = AppModel(MainScope(), AndroidSettings(this), KeystoreCredentialStore(this), platform)
        // the wake word may listen only while the phone charges: the battery's broadcasts tell the chat
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                (model.phase as? AppModel.Phase.Ready)?.chat?.wake?.setCharging(
                    status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
                )
            }
        }, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        // a microphone that could not be opened in the background is tried again in front
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                (model.phase as? AppModel.Phase.Ready)?.chat?.voice?.retryNow()
            }
        })
    }

    /** Whether the phone charges now (the wake word may listen only then). */
    fun charging(): Boolean {
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }
}
