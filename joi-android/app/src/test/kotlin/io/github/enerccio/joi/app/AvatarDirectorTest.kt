package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.body.AvatarDirector
import io.github.enerccio.joi.app.body.AvatarOutput
import io.github.enerccio.joi.protocol.ApiError
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.ChatReply
import io.github.enerccio.joi.protocol.JoiAnimations
import io.github.enerccio.joi.protocol.Usage
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Records what the director does. */
class RecordingOutput : AvatarOutput {
    val log = mutableListOf<String>()
    override fun play(animation: String?, loop: Boolean) {
        log += "play ${animation ?: "rest"}${if (loop) " loop" else ""}"
    }
    override fun text(turn: String, delta: String) {
        log += "text $delta"
    }
    override fun reply(turn: String, reply: ChatReply) {
        log += "reply ${reply.text}"
    }
    override fun speak(turn: String, chunk: AudioChunk) {
        log += "speak ${chunk.index}"
    }
    override fun done(turn: String?) {
        log += "done"
    }
    override fun failed(turn: String?, error: ApiError) {
        log += "failed ${error.message}"
    }
    override fun state(state: AvatarDirector.State) {
        log += "state $state"
    }
    /** What happened, without the states. */
    val actions: List<String> get() = log.filter { !it.startsWith("state") }
}

fun reply(text: String) = ChatReply(messageId = "m", text = text, usage = Usage(1, 1, 1, 1, 1))
fun chunk(index: Int) = AudioChunk(index = index.toLong(), text = "x", mimeType = "audio/wav", data = ByteArray(0))

class AvatarDirectorTest {
    private val out = RecordingOutput()
    private val roles = JoiAnimations(sleeping = "sleep", fallingAsleep = "fall", wakingUp = "wake", idle = listOf("idle1"), talking = listOf("talk1"))

    private fun director(roles: JoiAnimations? = null) = AvatarDirector(out, roles ?: this.roles, random = { 0 })

    @Test fun sheIsIdleWhenShown() {
        val d = director()
        d.start()
        assertEquals(listOf("play idle1 loop"), out.actions)
        assertEquals(AvatarDirector.State.IDLE, d.state)
    }

    @Test fun sheTalksWithHerVoiceAndIsIdleAgainWhenItEnds() {
        val d = director()
        d.start()
        d.expectSpeech(true)
        d.text("t1", "Hel")
        d.text("t1", "lo")
        assertEquals(listOf("play idle1 loop"), out.actions) // the words wait for the voice
        d.audio("t1", chunk(0))
        assertEquals(listOf("play idle1 loop", "text Hel", "text lo", "play talk1 loop", "speak 0"), out.actions)
        d.audio("t1", chunk(1))
        d.done("t1")
        assertEquals(AvatarDirector.State.TALKING, d.state) // her voice still plays
        d.speechEnded()
        assertEquals(AvatarDirector.State.IDLE, d.state)
        assertEquals("play idle1 loop", out.actions.last())
    }

    @Test fun withoutSpeechTheWordsComeAtOnceAndSheTalksUntilTheTurnEnds() {
        val d = director()
        d.start()
        d.expectSpeech(false)
        d.text("t1", "Hi")
        d.reply("t1", reply("Hi"))
        assertEquals(listOf("play idle1 loop", "text Hi", "reply Hi", "play talk1 loop"), out.actions)
        d.done("t1")
        assertEquals(listOf("done", "play idle1 loop"), out.actions.takeLast(2))
    }

    @Test fun aTurnThatEndsWithoutHerVoiceShowsTheWordsThen() {
        val d = director()
        d.start()
        d.expectSpeech(true)
        d.text("t1", "Hi")
        d.done("t1")
        assertEquals(listOf("play idle1 loop", "text Hi", "done"), out.actions)
    }

    @Test fun herFirstWakingUpHoldsHerWordsUntilTheAnimationsAreOver() {
        val d = director()
        d.start()
        d.turnStarted("s1", cause = "first_boot", speak = false)
        assertEquals(AvatarDirector.State.SLEEPING, d.state)
        d.text("s1", "I'm ")
        d.text("s1", "awake.")
        d.reply("s1", reply("I'm awake."))
        assertEquals(listOf("play idle1 loop", "play sleep loop"), out.actions)
        d.done("s1")
        assertEquals(AvatarDirector.State.WAKING_UP, d.state)
        assertEquals("play wake", out.actions.last())
        d.animationEnded()
        // awake: her words come, and the end of the turn as it came
        assertEquals(
            listOf("play idle1 loop", "play sleep loop", "play wake", "play idle1 loop", "text I'm ", "text awake.", "reply I'm awake.",
                "play talk1 loop", "done", "play idle1 loop"),
            out.actions,
        )
    }

    @Test fun withoutASleepingAnimationThereIsNothingToHold() {
        val d = director(JoiAnimations(idle = listOf("idle1"), talking = emptyList()))
        d.start()
        d.turnStarted("s1", cause = "first_boot", speak = false)
        d.text("s1", "Hi")
        assertEquals(listOf("play idle1 loop", "text Hi"), out.actions)
    }

    @Test fun aFailedHeldTurnShowsWhatCameAndSheWaits() {
        val d = director()
        d.start()
        d.turnStarted("s1", cause = "first_boot", speak = false)
        d.text("s1", "Half")
        d.failed("s1", ApiError(code = "x", message = "broke"))
        assertEquals(listOf("text Half", "failed broke", "play idle1 loop"), out.actions.takeLast(3))
        assertEquals(AvatarDirector.State.IDLE, d.state)
    }

    @Test fun aLostConnectionWakesHerAndShowsWhatShouldHaveBeenHeld() {
        val d = director()
        d.start()
        d.turnStarted("s1", cause = "first_boot", speak = false)
        d.text("s1", "Half")
        d.disconnected()
        assertEquals(AvatarDirector.State.IDLE, d.state)
        assertEquals(listOf("play idle1 loop", "text Half"), out.actions.takeLast(2))
    }

    @Test fun aGestureIsPlayedOnceAndWhatSheWasDoingGoesOn() {
        val d = director()
        d.start()
        d.gesture("wave", loop = false)
        assertEquals("play wave", out.actions.last())
        d.animationEnded()
        assertEquals("play idle1 loop", out.actions.last())
        d.gesture("dance", loop = true)
        assertEquals("play dance loop", out.actions.last())
    }

    @Test fun aGestureDoesNotInterruptSleepingOrWakingUp() {
        val d = director()
        d.start()
        d.fallAsleep()
        assertEquals(AvatarDirector.State.FALLING_ASLEEP, d.state)
        d.gesture("wave", loop = false)
        assertFalse("play wave" in out.actions)
        d.animationEnded()
        assertEquals(AvatarDirector.State.SLEEPING, d.state)
        d.gesture("wave", loop = false)
        assertFalse("play wave" in out.actions)
    }

    @Test fun whileAGestureOfHerOwnPlaysTheStateWaitsForItsEnd() {
        val d = director()
        d.start()
        d.gesture("wave", loop = false)
        d.expectSpeech(true)
        d.audio("t1", chunk(0))
        assertFalse("play talk1 loop" in out.actions) // the gesture is played to its end
        d.animationEnded()
        assertEquals("play talk1 loop", out.actions.last())
    }

    @Test fun idleAnimationsTakeTurnsAndNeverRepeatTheLastOne() {
        val d = AvatarDirector(out, JoiAnimations(idle = listOf("a", "b", "c"), talking = emptyList()), random = { 0 })
        d.start()
        d.expectSpeech(false)
        for (turn in listOf("t1", "t2", "t3")) {
            d.reply(turn, reply("x"))
            d.done(turn)
        }
        val idles = out.actions.filter { it.startsWith("play") && it.endsWith("loop") && it != "play rest loop" }
        // after `a`, the first of the others is `b`; with no talking animation she is at rest while she talks
        assertEquals("play a loop", idles.first())
        idles.zipWithNext().forEach { (before, after) -> assertFalse(before == after, "$before twice") }
    }

    @Test fun fallingAsleepWithoutTheAnimationSleepsAtOnce() {
        val d = director(JoiAnimations(sleeping = "sleep", idle = emptyList(), talking = emptyList()))
        d.fallAsleep()
        assertEquals(AvatarDirector.State.SLEEPING, d.state)
        assertEquals(listOf("play sleep loop"), out.actions)
    }

    @Test fun herStanceLoopsThroughHerTurnsInPlaceOfIdleAndTalkingUntilItEnds() {
        val d = director()
        d.start()
        d.stance("dance")
        assertEquals(listOf("play idle1 loop", "play dance loop"), out.actions)
        assertEquals("dance", d.stance)
        // she talks: her words and voice as always, the dance plays on
        d.expectSpeech(true)
        d.reply("t1", reply("Wheee"))
        d.audio("t1", chunk(0))
        assertEquals(AvatarDirector.State.TALKING, d.state)
        d.speechEnded()
        d.done("t1")
        assertEquals(AvatarDirector.State.IDLE, d.state)
        assertEquals(listOf("reply Wheee", "speak 0", "done"), out.actions.drop(2))
        // the stance wins over a gesture: none plays
        val before = out.actions.size
        d.gesture("wave", loop = false)
        assertEquals(before, out.actions.size)
        // asleep wins over it; awake she is back in it
        d.fallAsleep()
        d.animationEnded()
        assertEquals("play sleep loop", out.actions.last())
        d.turnStarted("s1", cause = AvatarDirector.FIRST_BOOT, speak = false)
        d.done("s1")
        d.animationEnded()
        assertEquals(listOf("play wake", "play dance loop"), out.actions.filter { it != "done" }.takeLast(2))
        // ending it goes back to idle; the same again changes nothing
        d.stance(null)
        assertEquals("play idle1 loop", out.actions.last())
        val count = out.actions.size
        d.stance(null)
        assertEquals(count, out.actions.size)
        // without a stance a gesture plays again
        d.gesture("wave", loop = false)
        assertEquals("play wave", out.actions.last())
    }
}
