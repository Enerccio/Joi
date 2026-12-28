package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.voice.DictationError
import io.github.enerccio.joi.app.voice.DictationEvent
import io.github.enerccio.joi.app.voice.Dictating
import io.github.enerccio.joi.app.voice.VoiceInput
import io.github.enerccio.joi.app.voice.VoiceInput.State
import io.github.enerccio.joi.app.voice.WakeWord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A recognizer that the test tells what it hears. */
class FakeDictation : Dictating {
    var beginError: Exception? = null
    var begun = 0
        private set
    var ended = 0
        private set
    var cancelled = 0
        private set
    private var channel: Channel<DictationEvent>? = null
    /** What `endAudio` makes the recognizer say last (null: nothing, as a recognizer that hangs). */
    var finalOnEnd: String? = null
    val hintsGiven = mutableListOf<List<String>>()

    override suspend fun begin(hints: List<String>): ReceiveChannel<DictationEvent> {
        begun += 1
        hintsGiven += hints
        beginError?.let { throw it }
        return Channel<DictationEvent>(Channel.UNLIMITED).also { channel = it }
    }

    override fun endAudio() {
        ended += 1
        val text = finalOnEnd ?: return
        channel?.trySend(DictationEvent.Final(text))
        channel?.close()
    }

    override fun cancel() {
        cancelled += 1
        channel?.close()
        channel = null
    }

    fun hear(text: String) {
        channel?.trySend(DictationEvent.Partial(text))
    }

    fun fail(why: String) {
        channel?.trySend(DictationEvent.Failed(why))
    }

    fun finalText(text: String) {
        channel?.trySend(DictationEvent.Final(text))
        channel?.close()
    }
}

/** Runs the virtual clock in small steps until `what` is true (at most 2 s of it). */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.until(what: () -> Boolean) {
    runCurrent()
    repeat(400) {
        if (what()) return
        advanceTimeBy(5)
        runCurrent()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.sleep(ms: Long) {
    advanceTimeBy(ms)
    runCurrent()
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceInputTest {
    private val dictation = FakeDictation()
    private val sent = mutableListOf<String>()
    private var stopped = 0
    private var accepts = true

    private fun TestScope.voice(pause: Long = 60, wait: Long = 5000, longest: Long = 30_000, finishWait: Long = 5000) =
        VoiceInput(backgroundScope, dictation, send = { sent += it; accepts }, beforeListening = { stopped += 1 },
            pause = pause, waitForSpeech = wait, longest = longest, finishWait = finishWait)

    @Test fun aPauseEndsTheTalkAndTheWordsAreSent() = runTest {
        val voice = voice()
        dictation.finalOnEnd = "what time is it"
        voice.start()
        assertEquals(State.STARTING, voice.state)
        assertEquals(1, stopped) // talking over her stops her
        until { voice.state == State.LISTENING }
        dictation.hear("what time")
        until { voice.heard == "what time" }
        dictation.hear("what time is it")
        until { sent.isNotEmpty() }
        assertEquals(listOf("what time is it"), sent)
        assertEquals(State.IDLE, voice.state)
        assertEquals("", voice.heard)
        assertNull(voice.note)
        assertEquals(1, dictation.ended)
    }

    @Test fun tappingAgainSendsAtOnce() = runTest {
        val voice = voice(pause = 30_000)
        dictation.finalOnEnd = "hello there"
        voice.toggle()
        until { voice.state == State.LISTENING }
        dictation.hear("hello")
        until { voice.heard == "hello" }
        voice.toggle()
        assertEquals(State.FINISHING, voice.state)
        until { sent.isNotEmpty() }
        assertEquals(listOf("hello there"), sent)
        assertEquals(State.IDLE, voice.state)
    }

    @Test fun cancelSendsNothing() = runTest {
        val voice = voice()
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.hear("never mind")
        until { voice.heard == "never mind" }
        voice.cancel()
        assertEquals(State.IDLE, voice.state)
        assertEquals("", voice.heard)
        sleep(150) // longer than the pause: no timer is left
        assertTrue(sent.isEmpty())
        assertEquals(0, dictation.ended)
    }

    @Test fun cancelWhileTheMicrophoneOpensClosesIt() = runTest {
        val voice = voice()
        voice.start()
        voice.cancel() // begin() has not answered yet
        sleep(100)
        assertEquals(State.IDLE, voice.state)
        assertTrue(dictation.cancelled >= 1)
        // a microphone opened late is closed again
        assertTrue(dictation.begun == 0 || dictation.cancelled >= 2)
        assertTrue(sent.isEmpty())
    }

    @Test fun silenceAtTheBeginningGivesUp() = runTest {
        val voice = voice(wait = 60)
        voice.start()
        until { voice.state == State.LISTENING }
        until { voice.state == State.IDLE }
        assertEquals("I did not hear anything.", voice.note)
        assertTrue(sent.isEmpty())
    }

    @Test fun nothingHeardAtTheEndIsNotSent() = runTest {
        val voice = voice()
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.finalText("  ")
        until { voice.state == State.IDLE }
        assertEquals("I did not hear anything.", voice.note)
        assertTrue(sent.isEmpty())
    }

    @Test fun aRefusedPermissionIsTheNote() = runTest {
        dictation.beginError = DictationError("Joi may not use the microphone.")
        val voice = voice()
        voice.start()
        until { voice.note != null }
        assertEquals(State.IDLE, voice.state)
        assertEquals("Joi may not use the microphone.", voice.note)
        // the next try starts clean
        dictation.beginError = null
        voice.start()
        assertNull(voice.note)
        until { voice.state == State.LISTENING }
        assertEquals(State.LISTENING, voice.state)
    }

    @Test fun aFailureEndsTheTalk() = runTest {
        val voice = voice()
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.fail("The recognizer stopped.")
        until { voice.state == State.IDLE }
        assertEquals("The recognizer stopped.", voice.note)
        assertTrue(sent.isEmpty())
    }

    @Test fun wordsThatWereNotSentWaitForTheUser() = runTest {
        accepts = false
        val voice = voice(pause = 30_000)
        dictation.finalOnEnd = "are you there"
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.hear("are you there")
        until { voice.heard == "are you there" }
        voice.finish()
        until { voice.leftover != null }
        assertEquals("are you there", voice.takeLeftover())
        assertNull(voice.takeLeftover())
        assertEquals(State.IDLE, voice.state)
    }

    @Test fun aRecognizerThatDoesNotFinishDoesNotHoldTheWordsBack() = runTest {
        val voice = voice(pause = 30_000, finishWait = 60)
        dictation.finalOnEnd = null // endAudio brings no final
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.hear("still here")
        until { voice.heard == "still here" }
        voice.finish()
        until { sent.isNotEmpty() }
        assertEquals(listOf("still here"), sent)
        assertEquals(State.IDLE, voice.state)
    }

    @Test fun aTalkThatGoesOnIsEnded() = runTest {
        val voice = voice(pause = 30_000, longest = 60)
        dictation.finalOnEnd = "a long story"
        voice.start()
        until { voice.state == State.LISTENING }
        dictation.hear("a long story")
        until { sent.isNotEmpty() }
        assertEquals(listOf("a long story"), sent)
    }

    @Test fun aSecondTalkIsNotStartedWhileOneRuns() = runTest {
        val voice = voice(pause = 30_000)
        voice.start()
        voice.start()
        until { voice.state == State.LISTENING }
        voice.start()
        runCurrent()
        assertEquals(1, dictation.begun)
    }

    // ---------------------------------------------------------------- the wake word

    private fun TestScope.armed(wakeWait: Long = 5000, recycle: Long = 30_000): VoiceInput {
        val voice = VoiceInput(backgroundScope, dictation, send = { sent += it; accepts }, beforeListening = { stopped += 1 },
            pause = 60, waitForSpeech = 5000, longest = 30_000, finishWait = 5000, wakeWait = wakeWait,
            recycleAfter = recycle, restartDelay = 10, backoffStep = 10)
        voice.arm(WakeWord.phrases("Joi"), WakeWord.hints("Joi"))
        return voice
    }

    @Test fun theWakeWordStartsTheTalkAndWhatFollowsIsTheMessage() = runTest {
        val voice = armed()
        assertEquals(State.WAITING, voice.state)
        until { dictation.begun == 1 }
        assertEquals(listOf(listOf("Hey Joi", "Joi")), dictation.hintsGiven)
        dictation.hear("what a nice day") // not for her
        dictation.hear("what a nice day hey Joi")
        until { voice.state == State.LISTENING }
        assertEquals("", voice.heard)
        dictation.hear("what a nice day hey Joi what time is it")
        until { voice.heard == "what time is it" }
        dictation.finalOnEnd = "what a nice day hey Joi what time is it"
        until { sent.isNotEmpty() } // the pause ends it
        assertEquals(listOf("what time is it"), sent) // without the wake word
        // and she listens for the wake word again
        until { dictation.begun == 2 }
        assertEquals(State.WAITING, voice.state)
        assertNull(voice.note)
    }

    @Test fun theNameAloneWaitsAFewSecondsForTheWords() = runTest {
        val voice = armed(wakeWait = 60)
        until { dictation.begun == 1 }
        dictation.hear("Hey Joi")
        until { voice.state == State.LISTENING }
        until { voice.state == State.WAITING && dictation.begun == 2 } // nothing came: back to waiting, no note
        assertEquals(2, dictation.begun)
        assertNull(voice.note)
        assertTrue(sent.isEmpty())
    }

    @Test fun theMessageInTheSameBreathAndAFinalWithTheWakeWord() = runTest {
        val voice = armed()
        until { dictation.begun == 1 }
        dictation.hear("Hey Joi turn it off")
        until { voice.heard == "turn it off" }
        dictation.finalOnEnd = "Hey Joi, turn it off."
        until { sent.isNotEmpty() }
        assertEquals(listOf("turn it off."), sent)
    }

    @Test fun theRecognitionIsMadeAgainWhenItEnds() = runTest {
        val voice = armed()
        until { dictation.begun == 1 }
        dictation.finalText("just talking")
        until { dictation.begun == 2 }
        assertEquals(State.WAITING, voice.state)
        assertTrue(sent.isEmpty())
    }

    @Test fun aFailureIsTriedAgainLater() = runTest {
        val voice = armed()
        until { dictation.begun == 1 }
        dictation.fail("interrupted")
        until { dictation.begun == 2 }
        assertEquals(State.WAITING, voice.state)
        assertNull(voice.note)
    }

    @Test fun aMicrophoneThatCannotBeOpenedIsTriedAgain() = runTest {
        dictation.beginError = IOException("audio")
        val voice = armed()
        until { dictation.begun >= 3 }
        dictation.beginError = null
        until { dictation.begun >= 4 && voice.state == State.WAITING }
        assertEquals(State.WAITING, voice.state)
        assertTrue(voice.armed)
    }

    @Test fun aRefusedPermissionDisarmsIt() = runTest {
        dictation.beginError = DictationError("Joi may not use the microphone.")
        val voice = armed()
        until { voice.note != null }
        assertFalse(voice.armed)
        assertEquals(State.IDLE, voice.state)
        assertEquals("Joi may not use the microphone.", voice.note)
        val begun = dictation.begun
        sleep(80)
        assertEquals(begun, dictation.begun)
    }

    @Test fun herVoiceIsNotListenedTo() = runTest {
        val voice = armed()
        until { voice.state == State.WAITING && dictation.begun == 1 }
        voice.suspend(true)
        assertEquals(State.IDLE, voice.state)
        assertTrue(dictation.cancelled >= 1) // the microphone is closed
        sleep(80)
        assertEquals(1, dictation.begun)
        voice.suspend(false)
        until { dictation.begun == 2 }
        assertEquals(State.WAITING, voice.state)
    }

    @Test fun theButtonTakesTheTalkOverFromTheWakeWord() = runTest {
        val voice = armed()
        until { voice.state == State.WAITING && dictation.begun == 1 }
        voice.toggle()
        assertEquals(State.STARTING, voice.state)
        assertEquals(1, stopped)
        until { voice.state == State.LISTENING }
        dictation.finalOnEnd = "by hand"
        dictation.hear("by hand")
        until { sent.isNotEmpty() }
        assertEquals(listOf("by hand"), sent)
        until { voice.state == State.WAITING } // and the wake word goes on
        assertEquals(State.WAITING, voice.state)
    }

    @Test fun talkToJoiTakesTheTalkOverFromTheWakeWord() = runTest {
        // the launcher's shortcut calls start(), not toggle(): it must not be ignored while the wake word is waited for
        val voice = armed()
        until { voice.state == State.WAITING && dictation.begun == 1 }
        voice.start()
        assertEquals(State.STARTING, voice.state)
        until { voice.state == State.LISTENING }
        dictation.finalOnEnd = "from the launcher"
        dictation.hear("from the launcher")
        until { sent.isNotEmpty() }
        assertEquals(listOf("from the launcher"), sent)
    }

    @Test fun cancellingATalkGoesBackToWaiting() = runTest {
        val voice = armed()
        until { dictation.begun == 1 }
        dictation.hear("hey Joi be quiet")
        until { voice.state == State.LISTENING }
        voice.cancel()
        assertTrue(sent.isEmpty())
        until { voice.state == State.WAITING && dictation.begun == 2 }
        assertEquals(2, dictation.begun)
    }

    @Test fun disarmingStopsIt() = runTest {
        val voice = armed()
        until { dictation.begun == 1 }
        voice.disarm()
        assertTrue(voice.state == State.IDLE && !voice.armed)
        sleep(80)
        assertEquals(1, dictation.begun)
    }

    @Test fun aRecognitionThatGoesOnForTooLongIsMadeAgain() = runTest {
        armed(recycle = 60)
        until { dictation.begun >= 2 }
        assertTrue(dictation.begun >= 2)
    }

    @Test fun theAppInFrontTriesTheMicrophoneAtOnce() = runTest {
        dictation.beginError = IOException("audio")
        val voice = armed()
        until { dictation.begun >= 3 }
        dictation.beginError = null
        val begun = dictation.begun
        voice.retryNow()
        runCurrent()
        assertTrue(dictation.begun > begun)
        assertEquals(State.WAITING, voice.state)
    }
}
