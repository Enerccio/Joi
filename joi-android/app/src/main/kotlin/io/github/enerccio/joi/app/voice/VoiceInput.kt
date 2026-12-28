package io.github.enerccio.joi.app.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a recognizer tells while the user talks. */
sealed interface DictationEvent {
    /** Everything heard so far (the whole text, not a piece of it). */
    data class Partial(val text: String) : DictationEvent
    /** The recognizer is done: the whole text (empty when nothing was said). */
    data class Final(val text: String) : DictationEvent
    /** It could not go on. */
    data class Failed(val why: String) : DictationEvent
}

/** A failure that does not mend itself (a permission refused, no recognizer on the phone): the wake word is not tried again. */
class DictationError(message: String) : Exception(message)

/** Turns the user's speech into text: the microphone and a recognizer (Android's, on the device). No audio leaves the phone. */
interface Dictating {
    /** Asks for the permissions (the first time), opens the microphone and starts recognizing; the events come until the end. */
    suspend fun begin(hints: List<String>): ReceiveChannel<DictationEvent>
    /** The user (or a pause) ended the speech: the microphone closes and the recognizer finishes with `Final`. */
    fun endAudio()
    /** Stops at once, nothing more comes. */
    fun cancel()
}

/**
 * Push-to-talk and the wake word: the user taps the microphone (or says "Hey Joi"), talks, and what they said goes to her as typed words
 * (`say` carries text, never audio). The recording ends at a pause (1.2 s by default), when the user taps again (it is sent at once) or
 * cancels (nothing is sent). Talking over her stops her. Nothing begins after 8 s of silence, and no talk takes more than 60 s.
 *
 * **The wake word** ([arm]): the microphone stays open and the recognizer's text is searched for "Hey <her name>" ([WakeWord]). What
 * follows it in the same breath is the message; the name alone waits 5 s for the words. The recognition is made again every 40 s, and
 * after an end or a failure after 1 s, 2 s, 4 s... up to 30 s. It stands still while her voice plays ([suspend]).
 *
 * The same state machine as the iOS app's `VoiceInput`; times are in milliseconds.
 */
class VoiceInput(
    private val scope: CoroutineScope,
    private val dictation: Dictating,
    private val send: suspend (String) -> Boolean,
    private val beforeListening: () -> Unit = {},
    private val pause: Long = 1200,
    private val waitForSpeech: Long = 8000,
    private val longest: Long = 60_000,
    private val finishWait: Long = 5000,
    private val wakeWait: Long = 5000,
    private val recycleAfter: Long = 40_000,
    private val restartDelay: Long = 200,
    private val backoffStep: Long = 1000,
) {
    enum class State {
        IDLE,
        /** The microphone is open and the wake word is waited for. */
        WAITING,
        /** The permissions are asked and the microphone opens. */
        STARTING,
        LISTENING,
        /** The recognizer finishes, then the words are sent. */
        FINISHING,
    }

    var state by mutableStateOf(State.IDLE)
        private set
    /** What is heard so far, while the user talks. */
    var heard by mutableStateOf("")
        private set
    /** Why nothing was said to her, null when something was. */
    var note by mutableStateOf<String?>(null)
        private set
    /** Words that were heard but not sent (the connection was down): for the user to keep in the text field. */
    var leftover by mutableStateOf<String?>(null)
        private set
    /** Whether the wake word is wanted ([arm]). */
    val armed: Boolean get() = phrases.isNotEmpty()

    /** Counts the talks: what an earlier one does late (a timer, a stream) is dropped. */
    private var session = 0
    private var reading: Job? = null
    private var quiet: Job? = null
    private var limit: Job? = null
    private var retry: Job? = null
    private var phrases: List<String> = emptyList()
    private var hints: List<String> = emptyList()
    private var suspended = false
    /** The talk began with the wake word: what the recognizer hears holds it, and the words are what follows. */
    private var woken = false
    /** How many times in a row the wake word's listening ended in a failure. */
    private var failures = 0

    // ---------------------------------------------------------------- the wake word

    /** Listens for one of the `phrases` ("hey Joi"); `hints` are what the recognizer should expect. An empty list is [disarm]. */
    fun arm(phrases: List<String>, hints: List<String> = emptyList()) {
        this.phrases = phrases
        this.hints = hints
        if (phrases.isEmpty()) {
            disarm()
            return
        }
        failures = 0
        if (state == State.IDLE) resumeWaiting()
    }

    fun disarm() {
        phrases = emptyList()
        retry?.cancel()
        retry = null
        if (state == State.WAITING) cancel(rearm = false)
    }

    /** Her voice plays: the wake word is not listened for (the microphone is closed) until it does not. */
    fun suspend(on: Boolean) {
        if (on == suspended) return
        suspended = on
        if (on) {
            retry?.cancel()
            retry = null
            if (state == State.WAITING) cancel(rearm = false)
        } else if (state == State.IDLE) {
            resumeWaiting()
        }
    }

    /** The app is in front again: a microphone that could not be opened in the background is tried at once. */
    fun retryNow() {
        if (state != State.IDLE || !wantsWaiting) return
        failures = 0
        resumeWaiting()
    }

    private val wantsWaiting: Boolean get() = phrases.isNotEmpty() && !suspended

    private fun resumeWaiting(after: Long = 0) {
        if (state != State.IDLE || !wantsWaiting) return
        retry?.cancel()
        if (after == 0L) {
            beginWaiting()
            return
        }
        retry = scope.launch {
            delay(after)
            beginWaiting()
        }
    }

    private fun beginWaiting() {
        if (state != State.IDLE || !wantsWaiting) return
        retry = null
        woken = false
        state = State.WAITING
        session += 1
        val mine = session
        reading = scope.launch { run(mine, waiting = true) }
    }

    private fun backoff(): Long = minOf(30_000L, (1L shl minOf(failures - 1, 6)) * backoffStep)

    /** The wake word's listening is over (an end, a failure, 40 s): a new one after a pause, longer after each failure in a row. */
    private fun recycle(failed: Boolean) {
        session += 1
        stopTimers()
        dictation.cancel()
        state = State.IDLE
        heard = ""
        woken = false
        if (!wantsWaiting) return
        if (failed) {
            failures += 1
            resumeWaiting(backoff())
        } else {
            resumeWaiting(restartDelay)
        }
    }

    // ---------------------------------------------------------------- the user

    /** The button: starts listening, or ends what is said now (it is sent at once). While the wake word is waited for, it starts the talk. */
    fun toggle() {
        when (state) {
            State.IDLE, State.WAITING -> start()
            State.LISTENING -> finish()
            State.STARTING, State.FINISHING -> Unit
        }
    }

    /** Starts a talk: the button, or *Talk to Joi*. While the wake word is waited for, that listening gives way to it. */
    fun start() {
        if (state == State.WAITING) cancel(rearm = false)
        if (state != State.IDLE) return
        retry?.cancel()
        retry = null
        note = null
        heard = ""
        leftover = null
        woken = false
        state = State.STARTING
        beforeListening()
        session += 1
        val mine = session
        reading = scope.launch { run(mine, waiting = false) }
    }

    /** Nothing is sent. The wake word, when it is on, is waited for again. */
    fun cancel() = cancel(rearm = true)

    private fun cancel(rearm: Boolean) {
        if (state == State.IDLE) return
        session += 1
        reading?.cancel()
        stopTimers()
        dictation.cancel()
        state = State.IDLE
        heard = ""
        woken = false
        if (rearm) resumeWaiting(restartDelay)
    }

    /** The text field takes the words that were not sent. */
    fun takeLeftover(): String? = leftover.also { leftover = null }

    /** What was said is over: the recognizer finishes with what it has. */
    fun finish() {
        if (state != State.LISTENING) return
        state = State.FINISHING
        stopTimers()
        dictation.endAudio()
        val mine = session
        // a recognizer that does not finish does not hold the words back
        quiet = after(finishWait, mine) { scope.launch { deliver(heard, mine) } }
    }

    // ---------------------------------------------------------------- the talk

    private suspend fun run(mine: Int, waiting: Boolean) {
        val events = try {
            dictation.begin(hints)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mine != session) return
            if (waiting) {
                // a refused permission does not mend itself; a microphone that is not free (a call, the background) does
                if (e is DictationError) {
                    phrases = emptyList()
                    end(e.message)
                } else {
                    recycle(failed = true)
                }
            } else {
                end(e.message ?: e.toString())
            }
            return
        }
        if (mine != session) {
            dictation.cancel() // cancelled while the microphone opened
            return
        }
        if (waiting) {
            failures = 0
            limit = after(recycleAfter, mine) { recycle(failed = false) }
        } else {
            state = State.LISTENING
            quiet = after(waitForSpeech, mine) { end("I did not hear anything.") }
            limit = after(longest, mine) { finish() }
        }
        for (event in events) {
            if (mine != session) return
            when (event) {
                is DictationEvent.Partial -> {
                    if (state == State.WAITING) {
                        WakeWord.remainder(event.text, phrases)?.let { wake(it, mine) }
                    } else if (state == State.LISTENING) {
                        val words = spoken(event.text) ?: continue
                        heard = words
                        // a pause after words ends them; a text still empty keeps the wait for the beginning
                        if (words.isNotBlank()) {
                            quiet?.cancel()
                            quiet = after(pause, mine) { finish() }
                        }
                    }
                }
                is DictationEvent.Final -> {
                    if (state == State.WAITING) {
                        // the recognizer ended while the wake word waited: it was in the last words, or the recognition is made again
                        val rest = WakeWord.remainder(event.text, phrases)
                        if (!rest.isNullOrEmpty()) {
                            woken = true
                            deliver(rest, mine)
                        } else {
                            recycle(failed = false)
                        }
                    } else {
                        deliver(spoken(event.text) ?: heard, mine)
                    }
                    return
                }
                is DictationEvent.Failed -> {
                    if (state == State.WAITING) recycle(failed = true) else end(event.why)
                    return
                }
            }
        }
        // the stream ended with nothing final
        if (mine != session || state == State.IDLE) return
        when (state) {
            State.WAITING -> recycle(failed = false)
            State.FINISHING -> deliver(heard, mine)
            else -> end(null)
        }
    }

    /** Her name was said: what follows it is the message, which begins now. */
    private fun wake(rest: String, mine: Int) {
        woken = true
        state = State.LISTENING
        heard = rest
        failures = 0
        beforeListening()
        limit?.cancel()
        limit = after(longest, mine) { finish() }
        quiet?.cancel()
        // the name alone: she waits a few seconds for the words, and then goes back to waiting
        quiet = if (rest.isEmpty()) after(wakeWait, mine) { recycle(failed = false) } else after(pause, mine) { finish() }
    }

    /** What the user said in a text the recognizer gave: after the wake word when the talk began with it (null: the recognizer changed its mind). */
    private fun spoken(text: String): String? = if (!woken) text else WakeWord.remainder(text, phrases)

    private suspend fun deliver(text: String, mine: Int) {
        if (mine != session || state == State.IDLE) return
        val words = text.trim()
        val viaWakeWord = woken
        stopTimers()
        dictation.cancel() // closes what is still open, nothing more comes from it
        session += 1 // the stream and the timers of this talk are over
        if (words.isEmpty()) {
            state = State.IDLE
            heard = ""
            woken = false
            // a note is for a button's talk: the wake word that heard nothing is its own business
            if (!viaWakeWord) note = "I did not hear anything."
            resumeWaiting(restartDelay)
            return
        }
        state = State.FINISHING
        heard = words
        if (!send(words)) leftover = words
        state = State.IDLE
        heard = ""
        woken = false
        resumeWaiting(restartDelay)
    }

    private fun end(note: String?) {
        session += 1
        stopTimers()
        dictation.cancel()
        state = State.IDLE
        heard = ""
        woken = false
        this.note = note
        // a button's talk that gave nothing: the wake word goes on, unless the failure was of the wake word's own
        if (note != null && note != "I did not hear anything.") failures += 1
        resumeWaiting(if (failures > 0) backoff() else restartDelay)
    }

    private fun stopTimers() {
        quiet?.cancel()
        limit?.cancel()
        quiet = null
        limit = null
    }

    /** Runs `action` after `time`, unless this talk is over or the job is cancelled before. */
    private fun after(time: Long, mine: Int, action: () -> Unit): Job = scope.launch {
        delay(time)
        if (mine == session) action()
    }
}
