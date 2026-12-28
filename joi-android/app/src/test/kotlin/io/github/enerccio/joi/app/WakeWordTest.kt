package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.core.ImageSizes
import io.github.enerccio.joi.app.core.MemorySettings
import io.github.enerccio.joi.app.voice.VoiceInput
import io.github.enerccio.joi.app.voice.VoiceTrigger
import io.github.enerccio.joi.app.voice.WakeWord
import io.github.enerccio.joi.app.voice.WakeWordController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WakeWordTest {
    private val phrases = WakeWord.phrases("Joi")

    @Test fun theMessageAfterTheNameIsWhatIsLeft() {
        assertEquals("what time is it", WakeWord.remainder("Hey Joi, what time is it", phrases))
        assertEquals("what time is it", WakeWord.remainder("hey joi what time is it", phrases))
        assertEquals("Turn the light on.", WakeWord.remainder("Hey, Joi! Turn the light on.", phrases))
    }

    @Test fun theNameAloneLeavesNothing() {
        assertEquals("", WakeWord.remainder("Hey Joi", phrases))
        assertEquals("", WakeWord.remainder("hey joi.", phrases))
    }

    @Test fun otherGreetingsAndAnythingBefore() {
        assertEquals("are you there", WakeWord.remainder("OK Joi are you there", phrases))
        assertEquals("", WakeWord.remainder("okay joi", phrases))
        assertEquals("and then", WakeWord.remainder("so I said hi Joi and then", phrases))
    }

    @Test fun noWakeWordNoMatch() {
        assertNull(WakeWord.remainder("what time is it", phrases))
        assertNull(WakeWord.remainder("Joi what time is it", phrases)) // her name without the greeting is not enough
        assertNull(WakeWord.remainder("hey joy", phrases))
        assertNull(WakeWord.remainder("they Joian", phrases)) // whole words only
        assertNull(WakeWord.remainder("", phrases))
        assertNull(WakeWord.remainder("hey joi", emptyList()))
    }

    @Test fun theFirstOneWinsAndAccentsDoNotMatter() {
        assertEquals("hey Joi again", WakeWord.remainder("Hey Joi hey Joi again", phrases))
        assertEquals("hello", WakeWord.remainder("Hey Zoë, hello", WakeWord.phrases("Zoe")))
    }

    @Test fun aNameOfTwoWords() {
        val phrases = WakeWord.phrases("Mary Ann")
        assertEquals("hi", WakeWord.remainder("hey mary ann, hi", phrases))
        assertNull(WakeWord.remainder("hey mary", phrases))
    }

    @Test fun phrasesAndHints() {
        assertEquals(emptyList(), WakeWord.phrases("  "))
        assertTrue("hey Joi" in WakeWord.phrases("Joi"))
        assertEquals(listOf("Hey Joi", "Joi"), WakeWord.hints("Joi"))
    }
}

class VoiceTriggerTest {
    @Test fun aRequestWaitsForTheChat() {
        val trigger = VoiceTrigger()
        var runs = 0
        val now = Instant.now()
        trigger.listen(now)
        trigger.attach({ runs += 1 }, now.plusSeconds(3))
        assertEquals(1, runs)
        // and the next ones are taken at once
        trigger.listen()
        assertEquals(2, runs)
    }

    @Test fun aRequestThatWaitedTooLongIsDropped() {
        val trigger = VoiceTrigger()
        var runs = 0
        val now = Instant.now()
        trigger.listen(now)
        trigger.attach({ runs += 1 }, now.plus(VoiceTrigger.PATIENCE).plusSeconds(1))
        assertEquals(0, runs)
        trigger.attach(null)
        trigger.listen() // nobody is there: it waits, nothing runs
        assertEquals(0, runs)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class WakeWordControllerTest {
    private val dictation = FakeDictation()
    private val settings = MemorySettings()

    private fun TestScope.voice() = VoiceInput(backgroundScope, dictation, send = { true }, restartDelay = 5, backoffStep = 5)

    @Test fun offUntilTheUserTurnsItOn() = runTest {
        val voice = voice()
        val listening = mutableListOf<Boolean>()
        val wake = WakeWordController("Joi", voice, settings) { listening += it }
        assertTrue(!wake.enabled && !wake.listening)
        assertEquals(VoiceInput.State.IDLE, voice.state)
        wake.setEnabled(true)
        assertEquals(VoiceInput.State.WAITING, voice.state)
        assertTrue(settings.getBoolean(WakeWordController.ENABLED))
        assertEquals(true, listening.last()) // the app keeps its service while it listens
        // the choice is kept
        val again = WakeWordController("Joi", voice(), settings)
        assertTrue(again.enabled)
        wake.setEnabled(false)
        assertEquals(VoiceInput.State.IDLE, voice.state)
        assertEquals(false, listening.last())
    }

    @Test fun onlyWhileChargingFollowsThePower() = runTest {
        val voice = voice()
        val wake = WakeWordController("Joi", voice, settings)
        wake.setEnabled(true)
        wake.setOnlyWhileCharging(true)
        wake.setCharging(false)
        assertFalse(wake.listening)
        assertEquals(VoiceInput.State.IDLE, voice.state)
        wake.setCharging(true)
        assertEquals(VoiceInput.State.WAITING, voice.state)
    }
}

class ImageSizesTest {
    @Test fun aLargePictureIsScaledToTheLongestSide() {
        assertEquals(1568 to 784, ImageSizes.fit(3200, 1600))
        assertEquals(784 to 1568, ImageSizes.fit(1600, 3200))
        // decoded at a half (1600 is still more than 1568), then scaled exactly
        assertEquals(2, ImageSizes.sampleSize(3200, 1600))
        assertEquals(4, ImageSizes.sampleSize(8000, 6000))
    }

    @Test fun aSmallPictureKeepsItsSize() {
        assertEquals(40 to 20, ImageSizes.fit(40, 20))
        assertEquals(1568 to 10, ImageSizes.fit(1568, 10))
        assertEquals(1, ImageSizes.sampleSize(40, 20))
        assertEquals(1, ImageSizes.sampleSize(3000, 100))
    }

    @Test fun aThinPictureKeepsAPixel() {
        assertEquals(1568 to 1, ImageSizes.fit(100_000, 2))
    }
}
