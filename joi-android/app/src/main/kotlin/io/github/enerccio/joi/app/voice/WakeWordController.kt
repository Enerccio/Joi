package io.github.enerccio.joi.app.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.enerccio.joi.app.core.Settings
import java.time.Duration
import java.time.Instant

/**
 * The user's choices about the wake word, and when it is listened for: off until the user turns it on, and then (when they want) only
 * while the phone charges, since a microphone that is always open costs battery. It arms and disarms the [VoiceInput]; `onListening`
 * tells the app (which keeps a foreground service while it listens, so the microphone stays open in the background).
 */
class WakeWordController(
    private val name: String,
    private val voice: VoiceInput,
    private val settings: Settings,
    private val onListening: (Boolean) -> Unit = {},
) {
    companion object {
        const val ENABLED = "joi.wakeWord.enabled"
        const val ONLY_WHILE_CHARGING = "joi.wakeWord.onlyWhileCharging"
    }

    @set:JvmName("assignEnabled")

    var enabled by mutableStateOf(settings.getBoolean(ENABLED))
        private set
    @set:JvmName("assignOnlyWhileCharging")
    var onlyWhileCharging by mutableStateOf(settings.getBoolean(ONLY_WHILE_CHARGING))
        private set
    /** Whether the phone charges now (the app tells it from the battery's broadcasts). */
    @set:JvmName("assignCharging")
    var charging by mutableStateOf(true)
        private set
    /** The phrase to say ("Hey Joi"). */
    val phrase = "Hey $name"

    init {
        apply()
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        settings.putBoolean(ENABLED, value)
        apply()
    }

    fun setOnlyWhileCharging(value: Boolean) {
        onlyWhileCharging = value
        settings.putBoolean(ONLY_WHILE_CHARGING, value)
        apply()
    }

    fun setCharging(value: Boolean) {
        if (value == charging) return
        charging = value
        apply()
    }

    /** Whether the wake word is listened for now. */
    val listening: Boolean get() = enabled && (!onlyWhileCharging || charging)

    private fun apply() {
        if (listening) voice.arm(WakeWord.phrases(name), WakeWord.hints(name)) else voice.disarm()
        onListening(listening)
    }
}

/**
 * A request to listen from outside the chat (the launcher's shortcut *Talk to Joi*, the link `joi://talk` that the Assistant or a routine
 * opens): the chat takes it when it is there. An app that was not running has no chat yet; the request waits for it a few seconds.
 */
class VoiceTrigger {
    private var handler: (() -> Unit)? = null
    private var requested: Instant? = null

    companion object {
        /** How long a request waits for the chat (the app is starting, the user is signed in already). */
        val PATIENCE: Duration = Duration.ofSeconds(15)
    }

    /** The shortcut ran. */
    fun listen(now: Instant = Instant.now()) {
        val handler = handler
        if (handler != null) handler() else requested = now
    }

    /** The chat is there: it takes the request that waits, and the next ones as they come. `null` when it goes away. */
    fun attach(handler: (() -> Unit)?, now: Instant = Instant.now()) {
        this.handler = handler
        val asked = requested ?: return
        if (handler == null) return
        requested = null
        if (Duration.between(asked, now) <= PATIENCE) handler()
    }
}
