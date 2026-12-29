package io.github.enerccio.joi.app.body

import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.BodyColor
import io.github.enerccio.joi.protocol.BodyToggle
import io.github.enerccio.joi.protocol.JoiJson
import io.github.enerccio.joi.protocol.MoodState
import io.github.enerccio.joi.protocol.ShowExpression
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/** What plays her animations: the renderer. It tells back when an animation that does not loop is over. */
interface AnimationPlayer {
    /** Plays one of the animations of her `.joia` (its id), null for her rest pose: looping as made, or once. */
    fun play(animation: String?, loop: Boolean)
    /** The server is gone (`true`) or back: she is frozen and gray, or goes on. */
    fun setOffline(offline: Boolean)
    /** How her eyes are as her state says: `closed`, or `auto` (open and blinking), reached over that many seconds. */
    fun setEyes(eyes: String, seconds: Double) {}
    /** Her mood and how it shows on her face (the server's `mood` frame, null for none). */
    fun setMood(mood: MoodState?) {}
    /** An expression she shows for a few seconds (the server's `expression` frame, since 1.15). */
    fun showExpression(shown: ShowExpression) {}
    /** Called once an animation played with `play` that does not loop is over. */
    var onEnded: (() -> Unit)?
    /** Whether the body shown now has the animation (her stance plays only then). */
    fun has(animation: String): Boolean = true
}

/**
 * The messages of the renderer page (`joi-node/src/main/renderer/src/main.js`, its native mode) and the files it reads: the part of the
 * renderer that has no WebView, so that it is tried by tests. A view shows the page and gives [send] (what the page gets) and tells
 * [pageReady], [ended] and [modelLoaded] (what the page says); until then what is to be shown is kept and sent when the page asks.
 *
 * Like the node's `RendererServer` and the iOS app's bridge: the last model, play, toggles and offline messages are sent again to a page
 * that opens later, and an animation that does not loop also ends when the page does not tell within its length and a few seconds.
 */
class RendererBridge(private val scope: CoroutineScope) : AnimationPlayer {
    /** How much longer than its length an animation may take before it is taken as ended. */
    var graceSeconds = 3.0

    companion object {
        /** The length of an animation whose clips do not say theirs. */
        const val UNKNOWN_SECONDS = 10.0

        fun message(type: String, members: Map<String, JsonElement> = emptyMap()): JsonObject = JsonObject(members + ("type" to JsonPrimitive(type)))
    }

    override var onEnded: (() -> Unit)? = null
    /** Called when a body is shown ([show]): her stance is checked against its animations again. */
    var onShown: (() -> Unit)? = null
    /** Called when the page has her model (each time one is shown); `false` when a new one is on its way. */
    var onDrawn: ((Boolean) -> Unit)? = null
    /** Sends a message to the page (null while none is open). */
    var send: ((JsonObject) -> Unit)? = null
    /** Her files, as the web view's loader reads them (from any thread). */
    val files = BodyFilesBox()

    private var body = BodyFiles.NONE
    private var model: JsonObject? = null
    private var playMessage: JsonObject? = null
    private var togglesMessage: JsonObject? = null
    private var colorsMessage: JsonObject? = null
    private var offlineMessage: JsonObject? = null
    private var eyesMessage: JsonObject? = null
    private var moodMessage: JsonObject? = null
    private var playing = 0
    private var playingLoops = true
    private var watchdog: Job? = null
    private var modelCount = 0
    /** The animation she should be playing while it loops, played again once a body is shown. */
    private var wanted: String? = null

    /** The page is open and asks for what is to be shown. */
    fun pageReady() {
        listOfNotNull(model, togglesMessage, colorsMessage, playMessage, offlineMessage, eyesMessage, moodMessage).forEach { send?.invoke(it) }
    }

    /** Shows her body. */
    fun show(body: BodyFiles) {
        this.body = body
        files.set(body)
        playMessage = null
        if (body.model == null) {
            model = null
            broadcast(message("stop"))
            return
        }
        modelCount += 1
        onDrawn?.invoke(false)
        val message = message("model", mapOf("src" to JsonPrimitive("body/model.vrm?$modelCount")))
        model = message
        broadcast(message)
        wanted?.let { play(it, loop = true) }
        onShown?.invoke()
    }

    override fun has(animation: String): Boolean = body.animations[animation] != null

    /** Which parts of her model are shown, every toggle of it: a page applies it once her model is there. */
    fun setToggles(toggles: List<BodyToggle>) {
        val message = message("toggles", mapOf("toggles" to JoiJson.encodeToJsonElement(ListSerializer(BodyToggle.serializer()), toggles)))
        togglesMessage = message
        broadcast(message)
    }

    /** How the materials of her model are coloured; one not in it is as it comes. Nothing is sent while there never were any. */
    fun setColors(colors: List<BodyColor>) {
        if (colors.isEmpty() && colorsMessage == null) {
            return
        }
        val message = message("colors", mapOf("colors" to JoiJson.encodeToJsonElement(ListSerializer(BodyColor.serializer()), colors)))
        colorsMessage = message
        broadcast(message)
    }

    override fun setEyes(eyes: String, seconds: Double) {
        val message = message("eyes", mapOf("eyes" to JsonPrimitive(eyes), "ease" to JsonPrimitive(seconds)))
        eyesMessage = message
        broadcast(message)
    }

    override fun setMood(mood: MoodState?) {
        val members = mutableMapOf<String, JsonElement>()
        val key = mood?.mood
        if (mood != null && key != null) {
            members["mood"] = JsonPrimitive(key)
            mood.expression?.let {
                members["expression"] = JsonPrimitive(it)
                members["weight"] = JsonPrimitive(mood.weight ?: 0.5)
            }
            mood.eyes?.let { members["eyes"] = JsonPrimitive(it) }
        }
        val message = message("mood", members)
        moodMessage = message
        broadcast(message)
    }

    override fun showExpression(shown: ShowExpression) {
        val members = mutableMapOf<String, JsonElement>()
        shown.expression?.let {
            members["expression"] = JsonPrimitive(it)
            shown.weight?.let { w -> members["weight"] = JsonPrimitive(w) }
            shown.seconds?.let { s -> members["seconds"] = JsonPrimitive(s) }
        }
        // the open page only: it is over before a page that opens later would show it
        broadcast(message("expression", members))
    }

    override fun setOffline(offline: Boolean) {
        val message = message("offline", mapOf("offline" to JsonPrimitive(offline)))
        offlineMessage = message
        broadcast(message)
    }

    override fun play(animation: String?, loop: Boolean) {
        if (loop) wanted = animation
        playing += 1
        val id = playing
        playingLoops = loop
        watchdog?.cancel()
        val found = animation?.let { body.animations[it] }
        val steps = found?.steps
        if (found == null || steps.isNullOrEmpty()) {
            // her body has no such animation (or she has none): at rest, and an animation that does not loop is over at once
            playMessage = null
            broadcast(message("stop"))
            if (!loop) scope.launch { finish(id) }
            return
        }
        var seconds = 0.0
        val order = mutableListOf<String>()
        val json = mutableListOf<JsonElement>()
        for (step in steps) {
            val index = order.indexOf(step.clip).takeIf { it >= 0 } ?: run { order.add(step.clip); order.size - 1 }
            val members = mutableMapOf<String, JsonElement>(
                "src" to JsonPrimitive(index), "loop" to JsonPrimitive(if (loop) step.loop ?: false else false),
                "speed" to JsonPrimitive(step.speed ?: 1.0), "inPlace" to JsonPrimitive(step.inPlace ?: false),
                "reverse" to JsonPrimitive(step.reverse ?: false),
            )
            step.rotation?.let { r -> members["rotation"] = JsonArray(r.map { JsonPrimitive(it) }) }
            step.translation?.let { t -> members["translation"] = JsonArray(t.map { JsonPrimitive(it) }) }
            step.blend?.let { members["blend"] = JsonPrimitive(it) }
            json.add(JsonObject(members))
            val speed = (step.speed ?: 1.0).takeIf { it > 0 } ?: 1.0
            seconds += (body.lengths[step.clip] ?: UNKNOWN_SECONDS) / speed
        }
        val sequence = mutableMapOf<String, JsonElement>("steps" to JsonArray(json), "loop" to JsonPrimitive(loop))
        if (found.eyes != null || found.expression != null) {
            val face = mutableMapOf<String, JsonElement>()
            found.eyes?.let { face["eyes"] = JsonPrimitive(it) }
            found.expression?.let { face["expression"] = JsonPrimitive(it) }
            sequence["face"] = JsonObject(face)
        }
        val message = message(
            "play",
            mapOf("id" to JsonPrimitive(id), "clips" to JsonArray(order.map { JsonPrimitive("body/clip/$it.vrma") }), "sequence" to JsonObject(sequence)),
        )
        playMessage = message
        broadcast(message)
        if (!loop) {
            val wait = ((seconds + graceSeconds) * 1000).toLong()
            watchdog = scope.launch {
                delay(wait)
                finish(id)
            }
        }
    }

    /** A piece of her voice is coming (before it plays): the page reads her mouth from the sound. Not kept for a page that opens later. */
    fun speech(number: Int, chunk: AudioChunk) {
        broadcast(message("speech", mapOf("index" to JsonPrimitive(number), "data" to JsonPrimitive(Base64.getEncoder().encodeToString(chunk.data)))))
    }

    /** The piece of that number plays now: her mouth moves from here on. */
    fun speechStarted(number: Int) = broadcast(message("speech-start", mapOf("index" to JsonPrimitive(number))))

    /** Her speech is over or was stopped: her mouth closes. */
    fun speechStopped() = broadcast(message("speech-stop"))

    /** The page tells that her model is there. */
    fun modelLoaded() {
        onDrawn?.invoke(true)
    }

    /** The page tells that an animation that does not loop is over (`ended`), or could not play (`error`). */
    fun ended(id: Int) = finish(id)

    /** An animation ended (a page told, or the watchdog): told once, for what plays now and does not loop. */
    private fun finish(id: Int) {
        if (id != playing || playingLoops) return
        playingLoops = true
        watchdog?.cancel()
        onEnded?.invoke()
    }

    private fun broadcast(message: JsonObject) {
        send?.invoke(message)
    }
}
