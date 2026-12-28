package io.github.enerccio.joi.app.body

import io.github.enerccio.joi.protocol.ApiError
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.ChatReply
import io.github.enerccio.joi.protocol.JoiAnimations
import kotlin.random.Random

/** What the director drives: the renderer and the speech, and the chat that shows her words. It tells back when they end. */
interface AvatarOutput {
    /** Plays one of the animations of her body's `.joia` (its id), null for her rest pose. */
    fun play(animation: String?, loop: Boolean)
    /** A piece of her reply as the model writes it. */
    fun text(turn: String, delta: String)
    /** Her reply is whole. */
    fun reply(turn: String, reply: ChatReply)
    /** A piece of her speech to play after the ones before; tell `speechEnded` when the last one played. */
    fun speak(turn: String, chunk: AudioChunk)
    /** Her turn is over: the words are all shown. */
    fun done(turn: String?)
    /** Her turn failed or was stopped. */
    fun failed(turn: String?, error: ApiError)
    /** She is in another state now. */
    fun state(state: AvatarDirector.State) {}
}

/**
 * What her body does as her turns come and go, with the animations chosen in her dialog (`JoiAnimations`): idle while she waits (one of
 * the idle ones, another each time), talking while she speaks, and her very first waking up (cause `first_boot`): she sleeps while the
 * server writes and renders her words, which are held back; when the turn is done she wakes up, and her words come once the waking-up
 * animation is over. A missing animation is skipped (her rest pose). When she speaks, her words wait for her voice: the text of a turn is
 * shown with its first piece of speech (or when the turn ends without one), so the chat doesn't run ahead of her.
 *
 * Her stance ([stance], the server's `stance` frame) is an animation she holds: while she has one, it loops in place of the idle and
 * talking ones. It wins over her gestures. Asleep, falling asleep and waking up win over it, and she is back in it when she is awake.
 *
 * The same logic as the reference node's `AvatarDirector` (Java) and the iOS app's.
 */
class AvatarDirector(
    private val output: AvatarOutput,
    roles: JoiAnimations? = null,
    private val random: (Int) -> Int = { Random.nextInt(it) },
) {
    enum class State { IDLE, SLEEPING, WAKING_UP, TALKING, FALLING_ASLEEP }

    companion object {
        /** The cause of her very first waking up (`TurnStart`). */
        const val FIRST_BOOT = "first_boot"
        private val NONE = JoiAnimations(idle = emptyList(), talking = emptyList())
    }

    private var roles: JoiAnimations = roles ?: NONE
    var state: State = State.IDLE
        private set
    private var lastIdle: String? = null
    private var lastTalking: String? = null
    /** The animation she holds, her stance; null for none. */
    var stance: String? = null
        private set
    private var current: String? = null
    /** A gesture of her own plays: the animation of her state waits for its end. */
    private var gesturing = false

    /** The first-boot turn held back while she sleeps, null for none. */
    private var held: String? = null
    private var heldFrames = mutableListOf<() -> Unit>()
    private var heldDone = false
    /** Her turn now, and whether its speech still plays. */
    private var speakingTurn: String? = null
    private var speechPlaying = false
    private var speechExpected = false
    /** The turn whose words wait for her voice, null for none, and its words. */
    private var unvoiced: String? = null
    private var unvoicedFrames = mutableListOf<() -> Unit>()
    /** The turn whose voice came. */
    private var voiced: String? = null

    /** The animations chosen in her dialog changed. */
    fun roles(roles: JoiAnimations?) {
        this.roles = roles ?: NONE
    }

    /** Her stance changed (`stance` frame): from now on it loops in place of the idle and talking animations; null ends it. */
    fun stance(animation: String?) {
        if (animation == stance) return
        stance = animation
        if (state == State.IDLE) {
            idle()
        } else if (state == State.TALKING) {
            enter(State.TALKING, stance ?: pick(roles.talking, lastTalking), loop = true)
            if (stance == null) lastTalking = current
        }
    }

    /** She is shown: idle. */
    fun start() = idle()

    // ---------------------------------------------------------------- her turns

    /** The user's words start a turn: she speaks when the node asked for speech. */
    fun expectSpeech(speak: Boolean) {
        speechExpected = speak
    }

    fun turnStarted(turn: String, cause: String?, speak: Boolean) {
        val sleeping = roles.sleeping
        if (cause == FIRST_BOOT && sleeping != null) {
            held = turn
            heldFrames = mutableListOf()
            heldDone = false
            enter(State.SLEEPING, sleeping, loop = true)
        }
        speechExpected = speak
    }

    fun text(turn: String, delta: String) {
        val show = { output.text(turn, delta) }
        if (hold(turn) { text(turn, delta) } || waitForVoice(turn, show)) return
        show()
    }

    fun reply(turn: String, reply: ChatReply) {
        val show = { output.reply(turn, reply) }
        // she starts talking with her voice
        if (hold(turn) { reply(turn, reply) } || waitForVoice(turn, show)) return
        show()
        talk(turn)
    }

    fun audio(turn: String, chunk: AudioChunk) {
        if (hold(turn) { audio(turn, chunk) }) return
        voiced = turn
        showUnvoiced()
        talk(turn)
        speechPlaying = true
        output.speak(turn, chunk)
    }

    fun done(turn: String?) {
        if (turn != null && turn == held) {
            heldDone = true
            wakeUp()
            return
        }
        showUnvoiced()
        output.done(turn)
        if (turn != null && turn == speakingTurn && (!speechExpected || !speechPlaying)) {
            // no speech (or none came): back to idle once the reply is shown
            speakingTurn = null
            idle()
        }
    }

    fun failed(turn: String?, error: ApiError) {
        if (turn != null && turn == held) {
            // she does not wake up into a failure: the words that came are shown, then she waits
            held = null
            heldDone = false
            replayHeld(turn)
        }
        showUnvoiced()
        output.failed(turn, error)
        if ((turn != null && turn == speakingTurn) || state == State.SLEEPING) {
            speakingTurn = null
            speechPlaying = false
            idle()
        }
    }

    /** The connection to the server was lost: her held words are shown (she does not stay asleep), and she waits unless her speech still plays. */
    fun disconnected() {
        val turn = held
        if (turn != null) {
            held = null
            heldDone = false
            idle()
            replayHeld(turn)
        }
        showUnvoiced()
        if (speakingTurn != null && !speechPlaying) {
            speakingTurn = null
            idle()
        }
    }

    /**
     * She plays an animation of her own choice on top of what she is doing: once, and then what she was doing goes on; or until something
     * else, when it loops. Not while she sleeps, wakes up or falls asleep, nor while she holds a stance.
     */
    fun gesture(animation: String?, loop: Boolean) {
        if (animation == null || stance != null || state == State.SLEEPING || state == State.WAKING_UP || state == State.FALLING_ASLEEP) return
        gesturing = !loop
        output.play(animation, loop)
    }

    /** The renderer finished an animation that does not loop. */
    fun animationEnded() {
        if (gesturing) {
            // back to what she is doing now (it may have changed while the gesture played)
            gesturing = false
            output.play(current, loop = true)
            return
        }
        if (state == State.WAKING_UP) {
            val turn = held
            held = null
            idle()
            replayHeld(turn)
        } else if (state == State.FALLING_ASLEEP) {
            enter(State.SLEEPING, roles.sleeping, loop = true)
        }
    }

    /** The last piece of her speech was played. */
    fun speechEnded() {
        speechPlaying = false
        if (state == State.TALKING) {
            speakingTurn = null
            idle()
        }
    }

    /** She goes to sleep. */
    fun fallAsleep() {
        val falling = roles.fallingAsleep
        if (falling != null) enter(State.FALLING_ASLEEP, falling, loop = false) else enter(State.SLEEPING, roles.sleeping, loop = true)
    }

    // ---------------------------------------------------------------- inside

    /** A frame of the held turn is kept for after she wakes up; true when it was. */
    private fun hold(turn: String, frame: () -> Unit): Boolean {
        if (turn != held) return false
        heldFrames.add(frame)
        return true
    }

    /** A frame of her words is kept until her voice comes; true when it was. */
    private fun waitForVoice(turn: String, frame: () -> Unit): Boolean {
        if (!speechExpected || turn == voiced) return false
        if (turn != unvoiced) {
            showUnvoiced()
            unvoiced = turn
        }
        unvoicedFrames.add(frame)
        return true
    }

    /** The words that waited for her voice. */
    private fun showUnvoiced() {
        unvoiced = null
        val frames = unvoicedFrames
        unvoicedFrames = mutableListOf()
        frames.forEach { it() }
    }

    private fun wakeUp() {
        val waking = roles.wakingUp
        if (waking != null) {
            enter(State.WAKING_UP, waking, loop = false)
        } else {
            val turn = held
            held = null
            idle()
            replayHeld(turn)
        }
    }

    /** Her held words now that she is awake, then the end of the turn as it came. */
    private fun replayHeld(turn: String?) {
        val frames = heldFrames
        heldFrames = mutableListOf()
        frames.forEach { it() }
        if (heldDone) {
            heldDone = false
            done(turn)
        }
    }

    private fun talk(turn: String) {
        speakingTurn = turn
        if (state != State.TALKING) {
            if (stance != null) {
                // she holds her stance while she talks: nothing new plays
                enterHeld(State.TALKING)
                return
            }
            enter(State.TALKING, pick(roles.talking, lastTalking), loop = true)
            lastTalking = current
        }
    }

    private fun idle() {
        if (stance != null) {
            enterHeld(State.IDLE)
            return
        }
        enter(State.IDLE, pick(roles.idle, lastIdle), loop = true)
        lastIdle = current
    }

    /** Idle or talking in her stance: it plays on (it is not started again when it already plays). */
    private fun enterHeld(next: State) {
        val stance = stance
        if (stance != null && stance == current && (state == State.IDLE || state == State.TALKING)) {
            state = next
            output.state(next)
        } else {
            enter(next, stance, loop = true)
        }
    }

    private fun enter(next: State, animation: String?, loop: Boolean) {
        state = next
        current = animation
        if (gesturing && loop && (next == State.IDLE || next == State.TALKING)) {
            // her gesture is played to its end, then this
            output.state(next)
            return
        }
        gesturing = false
        output.play(animation, loop)
        output.state(next)
    }

    /** One of the list, not the one played last when there is another; null for an empty list. */
    private fun pick(ids: List<String>, last: String?): String? {
        if (ids.isEmpty()) return null
        if (ids.size == 1) return ids[0]
        val others = ids.filter { it != last }
        return others[random(others.size)]
    }
}
