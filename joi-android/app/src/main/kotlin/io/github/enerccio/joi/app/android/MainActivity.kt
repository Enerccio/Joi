package io.github.enerccio.joi.app.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.enerccio.joi.app.ui.JoiTheme
import io.github.enerccio.joi.app.ui.RootScreen
import kotlinx.coroutines.CompletableDeferred

/** The app's only activity: the Compose screens, the links that open it (`joi://pair`, `joi://talk`) and the permissions it asks for. */
class MainActivity : ComponentActivity() {
    private val app get() = application as JoiApplication
    private var microphone: CompletableDeferred<Boolean>? = null

    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphone?.complete(granted)
        microphone = null
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app.askMicrophone = { microphoneAllowed() }
        setContent {
            JoiTheme {
                RootScreen(
                    model = app.model,
                    charging = { app.charging() },
                    askNotifications = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
        }
        app.model.launch()
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onDestroy() {
        if (app.askMicrophone != null) app.askMicrophone = null
        microphone?.complete(false)
        super.onDestroy()
    }

    /** `joi://pair?server=...&offer=...` (the QR code of the server's *Pair a phone*) pairs; `joi://talk` (*Talk to Joi*) starts the microphone. */
    private fun handle(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "joi") return
        when (data.host) {
            "pair" -> app.model.open(data.toString())
            "talk" -> app.model.trigger.listen()
        }
        intent.data = null
    }

    private suspend fun microphoneAllowed(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        val waiter = CompletableDeferred<Boolean>()
        microphone?.complete(false)
        microphone = waiter
        askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        return waiter.await()
    }
}
