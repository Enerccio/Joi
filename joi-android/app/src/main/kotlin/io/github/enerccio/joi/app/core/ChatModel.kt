package io.github.enerccio.joi.app.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.enerccio.joi.app.body.AnimationPlayer
import io.github.enerccio.joi.app.body.AvatarDirector
import io.github.enerccio.joi.app.body.AvatarOutput
import io.github.enerccio.joi.app.voice.Dictating
import io.github.enerccio.joi.app.voice.VoiceInput
import io.github.enerccio.joi.app.voice.WakeWordController
import io.github.enerccio.joi.client.NodeConnection
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.client.safeName
import io.github.enerccio.joi.protocol.ApiError
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.ChatEntry
import io.github.enerccio.joi.protocol.ChatReply
import io.github.enerccio.joi.protocol.FileOffer
import io.github.enerccio.joi.protocol.Frame
import io.github.enerccio.joi.protocol.JoiJson
import io.github.enerccio.joi.protocol.ToolCall
import io.github.enerccio.joi.protocol.ToolDefinition
import io.github.enerccio.joi.protocol.ToolResult
import io.github.enerccio.joi.protocol.ToolTier
import io.github.enerccio.joi.protocol.JoiAnimations
import io.github.enerccio.joi.protocol.NodeFrameData
import io.github.enerccio.joi.protocol.OutfitSwitch
import io.github.enerccio.joi.protocol.PartSwitch
import io.github.enerccio.joi.protocol.PrivacyState
import io.github.enerccio.joi.protocol.TaskInfo
import io.github.enerccio.joi.protocol.outfit
import io.github.enerccio.joi.protocol.part
import io.github.enerccio.joi.protocol.greet
import io.github.enerccio.joi.protocol.privacy
import io.github.enerccio.joi.protocol.stop
import io.github.enerccio.joi.protocol.Stop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

data class ChatMessage(
    val role: Role,
    val text: String,
    /** The turn her words belong to, while they are written (`ref` of her frames). */
    val turn: String? = null,
    val streaming: Boolean = false,
    /** How many images the user sent with the words (since 1.11). */
    val imageCount: Int = 0,
    /** How many pictures her tools brought in the turn of her reply (`ChatEntry.toolImages`, since 1.16). */
    val toolImageCount: Int = 0,
    val id: String = UUID.randomUUID().toString(),
) {
    enum class Role {
        USER, JOI,
        /** Something that happened (the node connected, she woke up), or a note of the server. */
        NOTE,
        ERROR,
        /** The line after the last message a summary covers (since 1.16): she no longer gets the messages above it. */
        SUMMARY_BREAK,
    }
}

/**
 * The conversation: her history, what the user says, her answer as it is written, her voice, her body (what it does as her turns come and
 * go: [AvatarDirector]) and the state of the connection. The same as the iOS app's `ChatModel`; it runs on the main thread (`scope`).
 */
class ChatModel(
    private val scope: CoroutineScope,
    val joiId: String,
    val joiName: String,
    private val history: HistorySource,
    private val link: NodeLink,
    private val speech: SpeechPlaying? = null,
    private val player: AnimationPlayer? = null,
    roles: JoiAnimations? = null,
    dictation: Dictating? = null,
    settings: Settings = MemorySettings(),
    private val images: ImagePreparing = ImagePreparing { it },
    onWakeListening: (Boolean) -> Unit = {},
) : AvatarOutput {
    sealed interface Status {
        data object Connecting : Status
        data object Connected : Status
        /** The connection was lost; the next try is in this many seconds. */
        data class Reconnecting(val seconds: Int) : Status
        /** It could not connect, or it ended for good (revoked, replaced...). */
        data class Offline(val why: String) : Status
    }

    val messages = mutableStateListOf<ChatMessage>()
    @set:JvmName("assignStatus")
    var status: Status by mutableStateOf(Status.Connecting)
        private set
    var hasMoreHistory by mutableStateOf(false)
        private set
    /** The animation she holds as the server last said (`stance` frame, since 1.17), null for none. */
    var heldStance: String? = null
        private set
    private val director = AvatarDirector(this, roles)
    /** What she is doing now (her body's state). */
    var avatarState by mutableStateOf(AvatarDirector.State.IDLE)
        private set
    /** The part she is being put in another state for (its id), null when none: one change at a time. */
    var switchingPart by mutableStateOf<String?>(null)
        private set
    /** Her tasks that wait for the user's answer, the oldest first (the server's `task` frames, since 1.7). */
    val questions = mutableStateListOf<TaskInfo>()
    /** The files she offered (her `offer_file`, the node tool of the same name), newest last, until the user saves or dismisses them. */
    val fileOffers = mutableStateListOf<FileOffer>()
    /** The offer being downloaded. */
    var downloadingOffer by mutableStateOf<String?>(null)
        private set
    /** Why the last download or save failed. */
    var offerNote by mutableStateOf<String?>(null)
    /** The task being answered now (its id), null when none. */
    var answering by mutableStateOf<String?>(null)
        private set
    /** Why the last answer was not taken, null when it was. */
    var questionNote by mutableStateOf<String?>(null)
        private set
    /** The server kept a change of a part: her body is read again. */
    var onPartKept: (() -> Unit)? = null
    /** The outfit being put on (its id), null when none: it ends when the server tells that her body changed, or answers with an error. */
    var wearingOutfit by mutableStateOf<String?>(null)
        private set
    /** Why the last outfit was not put on, null when it was (or none was tried). */
    var outfitFailure by mutableStateOf<String?>(null)
        private set
    private var outfitRef: String? = null

    /**
     * Whether privacy mode is on, as the server last said (`privacy` frame, since 1.19): what is said is private and her turns run on a
     * private model. It changes only by the server's word, here or when it was switched elsewhere.
     */
    var privacyOn by mutableStateOf(false)
        private set

    /** The id of the switch of privacy mode the server has not answered, null when none. */
    private var privacyRef: String? = null
    private val partWaiters = mutableMapOf<String, CompletableDeferred<PartAnswer>>()
    private var partCounter = 0
    /** The server tells that something changed (`body`, `joi`: the app loads it again). */
    var onServerEvent: ((String) -> Unit)? = null
    private var eventJob: Job? = null
    /** The turn the user's last words started: only one at a time. */
    private var runningTurn by mutableStateOf<String?>(null)
    /** The newest stored message the chat shows (the last of the history, or her last reply): a catch-up looks for anything newer. */
    private var newestStored: String? = null
    /** A turn was running when the connection was lost: her reply is stored on the server, and is fetched when the connection is back. */
    private var missedTurn = false
    private var catchUp: Job? = null
    /** The pauses between the tries of a catch-up, in milliseconds: the server may still be finishing the turn. */
    internal var catchUpDelays: List<Long> = listOf(0, 2_000, 5_000, 10_000, 20_000, 40_000)
    private var started = false
    /** Whether she can look at an image (`JoiInfo.images`, since 1.11): the app offers no way to attach one when not. */
    @set:JvmName("assignCanSeeImages")
    var canSeeImages by mutableStateOf(false)
        private set
    /**
     * Files of the images waiting to be sent with the next words, typed (Send) or said (the microphone, the wake word): at most
     * [MAX_IMAGES], added with [attach]. They are the app's own copies: deleted once sent.
     */
    val pendingImages = mutableStateListOf<File>()
    /** The user is sending a message with images (they are uploaded first): one at a time. */
    var sending by mutableStateOf(false)
        private set
    /** Push-to-talk (null when the phone has no speech recognizer): the user's speech as typed words. */
    val voice: VoiceInput? = dictation?.let {
        // talking over her stops her; the words go as typed ones, with the images that wait, as Send's do
        VoiceInput(scope, it, send = { words -> sendWithPending(words) }, beforeListening = { stopSpeaking() })
    }
    /** The wake word "Hey <her name>" (null without a recognizer): the user's choices and when it is listened for. */
    val wake: WakeWordController? = voice?.let { WakeWordController(joiName, it, settings, onWakeListening) }

    companion object {
        /** The node tool the app offers her: the server calls it when she offers a file of her workspace (protocol 1.22). */
        val FILE_OFFER_TOOL = ToolDefinition(
            "offer_file", "Shows the user a file of your workspace they can save on this device. Do not call it: use your function offer_file, which calls it.",
            buildJsonObject { put("type", "object") }, ToolTier.ALLOW,
        )

        /** A size for people: 512 B, 2.4 MB. */
        fun sizeText(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val units = listOf("KB", "MB", "GB", "TB")
            var value = bytes.toDouble()
            var unit = -1
            while (value >= 1024 && unit < units.size - 1) {
                value /= 1024
                unit++
            }
            return String.format(java.util.Locale.ROOT, if (value < 10) "%.1f %s" else "%.0f %s", value, units[unit])
        }

        /** What goes with one message at most (`ChatRequest.MAX_IMAGES`). */
        const val MAX_IMAGES = 4

        /** How many messages of her history the chat starts with (the server's default since 1.16). */
        const val HISTORY_WINDOW = 500

        fun messages(entries: List<ChatEntry>): List<ChatMessage> {
            val out = mutableListOf<ChatMessage>()
            // the line goes after the last message a summary covers
            val lastSummarized = entries.indexOfLast { it.summarized == true }
            entries.forEachIndexed { index, entry ->
                when (entry.type) {
                    "user" -> {
                        val count = entry.images?.size ?: 0
                        // a message of only images may come with no text at all
                        val text = entry.text ?: ""
                        if (text.isNotEmpty() || count > 0) out.add(ChatMessage(ChatMessage.Role.USER, text, imageCount = count))
                    }
                    "log" -> entry.text?.let { out.add(ChatMessage(ChatMessage.Role.NOTE, it)) }
                    // an event she was told: what happened, and her answer to it
                    else -> out.add(ChatMessage(ChatMessage.Role.NOTE, eventNote(entry.event ?: entry.type)))
                }
                val pictures = entry.toolImages?.size ?: 0
                val reply = entry.reply
                if (!reply.isNullOrEmpty()) {
                    out.add(ChatMessage(ChatMessage.Role.JOI, reply, toolImageCount = pictures))
                } else if (pictures > 0) {
                    out.add(ChatMessage(ChatMessage.Role.JOI, "", toolImageCount = pictures))
                }
                if (index == lastSummarized) out.add(ChatMessage(ChatMessage.Role.SUMMARY_BREAK, "Summarized above: no longer sent to her"))
            }
            return out
        }

        /** An event the server told her (`node.first_boot`, `node.part_switched`...) as a line for the user. */
        fun eventNote(name: String): String {
            val kind = name.removePrefix("node.")
            return when (kind) {
                "connected" -> "Connected"
                "first_boot" -> "She wakes up for the first time"
                "summary_created" -> "She went over the past"
                "part_switched" -> "Her look was changed"
                "task_ended" -> "A task of hers ended"
                "looking_glass_entered" -> "Moved to the Looking Glass"
                "looking_glass_exited" -> "Back from the Looking Glass"
                else -> kind.replace('_', ' ').replace('.', ' ').replaceFirstChar { it.uppercase() }
            }
        }
    }

    init {
        speech?.onFinished = { director.speechEnded() }
        player?.onEnded = { director.animationEnded() }
    }

    private fun setStatus(value: Status) {
        status = value
        player?.setOffline(value != Status.Connected && value != Status.Connecting)
    }

    /** The server's answer to a part the user put in another state. */
    sealed interface PartAnswer {
        /** Kept on her body; `told` when her reaction is still to come (her turn follows). */
        data class Kept(val told: Boolean) : PartAnswer
        /** Her personality let her decide, and she did not allow it. */
        data class Refused(val reason: String?) : PartAnswer
        data class Failed(val why: String) : PartAnswer
    }

    /**
     * The user puts a part of her in another state. The server keeps it on the body and starts her turn about it; the answer is the only
     * thing that says it was kept. Only one at a time (a second one is `Failed` at once), and without an answer in 20 s it is `Failed`.
     */
    suspend fun switchPart(part: String, state: String): PartAnswer {
        if (switchingPart != null) return PartAnswer.Failed("Another change is on its way.")
        partCounter += 1
        val id = "p-$partCounter"
        switchingPart = part
        val waiter = CompletableDeferred<PartAnswer>()
        partWaiters[id] = waiter
        scope.launch {
            try {
                link.send(Frame.part(PartSwitch(part = part, state = state), id = id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                answerPart(id, PartAnswer.Failed(describe(e)))
            }
        }
        val timer = scope.launch {
            delay(20_000)
            answerPart(id, PartAnswer.Failed("The server did not answer."))
        }
        val answer = waiter.await()
        timer.cancel()
        switchingPart = null
        if (answer is PartAnswer.Kept) onPartKept?.invoke()
        return answer
    }

    /** The user puts an outfit of hers on (since 1.12): answered by the event `body` or an `error`; without an answer in 20 s it fails. */
    suspend fun wearOutfit(id: String) {
        if (wearingOutfit != null) return
        partCounter += 1
        val ref = "o-$partCounter"
        outfitRef = ref
        wearingOutfit = id
        outfitFailure = null
        try {
            link.send(Frame.outfit(OutfitSwitch(outfit = id), id = ref))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            endOutfit(ref, describe(e))
            return
        }
        scope.launch {
            delay(20_000)
            endOutfit(ref, "The server did not answer.")
        }
    }

    /**
     * Asks the server to turn privacy mode on or off (since 1.19). [privacyOn] follows the server's answer to every node; when the user
     * has no private chat model the answer is an error, shown in the chat.
     */
    suspend fun setPrivacy(on: Boolean) {
        partCounter += 1
        val ref = "v-$partCounter"
        privacyRef = ref
        try {
            link.send(Frame.privacy(PrivacyState(on = on), id = ref))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            privacyRef = null
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "Privacy mode was not switched: ${describe(e)}"))
        }
    }

    /** Whether there is something of hers to stop: a turn that runs, or her voice. */
    val canStop: Boolean get() = status == Status.Connected && (runningTurn != null || avatarState == AvatarDirector.State.TALKING)

    /** The user stops her: her voice at once, and the turn that runs (what it did not say is dropped; a stopped greeting stays due). */
    suspend fun stopHer() {
        stopSpeaking()
        val turn = runningTurn ?: return
        try {
            link.send(Frame.stop(Stop(turn = turn)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "Not stopped: ${describe(e)}"))
        }
    }

    /** The user asks her to greet them, with every event that waits for her (since 1.23): the server starts the turn. */
    suspend fun greetMe() {
        try {
            link.send(Frame.greet())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "She was not asked: ${describe(e)}"))
        }
    }

    private fun endOutfit(ref: String?, failure: String?) {
        if (ref == null || ref != outfitRef) return
        outfitRef = null
        wearingOutfit = null
        outfitFailure = failure
    }

    private fun answerPart(id: String?, answer: PartAnswer) {
        val waiter = id?.let { partWaiters.remove(it) } ?: return
        waiter.complete(answer)
    }

    enum class TaskAnswer { APPROVE, APPROVE_ALWAYS, DENY }

    /** The user answers a task of hers that waits. One at a time. A task that was answered elsewhere already (409) is simply taken back. */
    suspend fun answer(task: TaskInfo, answer: TaskAnswer) {
        if (answering != null) return
        answering = task.id
        questionNote = null
        try {
            when (answer) {
                TaskAnswer.APPROVE -> history.approveTask(joiId, task.id, always = false)
                TaskAnswer.APPROVE_ALWAYS -> history.approveTask(joiId, task.id, always = true)
                TaskAnswer.DENY -> history.denyTask(joiId, task.id, reason = null)
            }
            questions.removeAll { it.id == task.id }
        } catch (e: ServerError) {
            if (e.status == 409) questions.removeAll { it.id == task.id } else questionNote = describe(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            questionNote = describe(e)
        } finally {
            answering = null
        }
    }

    private fun take(task: TaskInfo) {
        if (task.status == "waiting") {
            if (questions.none { it.id == task.id }) questions.add(task)
        } else {
            questions.removeAll { it.id == task.id }
        }
    }

    fun setCanSeeImages(value: Boolean) {
        canSeeImages = value
    }

    /** The animations chosen in her dialog changed. */
    fun setRoles(roles: JoiAnimations?) = director.roles(roles)

    /** A body is shown (or her stance changed): she holds her stance when this body has its animation, else none. */
    fun bodyShown() {
        val stance = heldStance
        director.stance(if (stance != null && (player?.has(stance) != false)) stance else null)
    }

    /** Loads her history, starts listening to the connection and connects it. Call again to try again after `Offline`. */
    suspend fun start() {
        if (eventJob == null) {
            eventJob = scope.launch { link.events.collect { apply(it) } }
        }
        if (messages.isEmpty()) loadHistory()
        if (!started) {
            started = true
            director.start()
        }
        setStatus(Status.Connecting)
        try {
            link.connect()
            setStatus(Status.Connected)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setStatus(Status.Offline(describe(e)))
        }
    }

    suspend fun stop() {
        voice?.cancel()
        wake?.let { voice?.disarm() }
        eventJob?.cancel()
        eventJob = null
        speech?.stop()
        player?.onEnded = null
        link.close()
    }

    /**
     * The user says something. Nothing is kept for later when it is not connected: it fails and they say it again. `images` are files of
     * photos: each is made ready (upright, at most 1568 pixels, JPEG), uploaded and sent with the words (at most four); a message may have
     * only images. Returns whether it was sent (when not, the text is for the user to keep in the field and the reason is in the chat).
     */
    suspend fun send(text: String, images: List<File> = emptyList()): Boolean {
        val words = text.trim()
        if ((words.isEmpty() && images.isEmpty()) || sending) return false
        if (images.size > MAX_IMAGES) {
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "Not sent: at most $MAX_IMAGES images go with one message."))
            return false
        }
        val ids = mutableListOf<String>()
        if (images.isNotEmpty()) {
            if (!canSeeImages) {
                messages.add(ChatMessage(ChatMessage.Role.ERROR, "Not sent: $joiName cannot look at images (she has no model that sees)."))
                return false
            }
            sending = true
            try {
                for (image in images) {
                    val ready = this.images.prepare(image)
                    try {
                        ids.add(history.uploadImage(joiId, ready).id)
                    } finally {
                        if (ready != image) ready.delete()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.add(ChatMessage(ChatMessage.Role.ERROR, "Not sent: " + describe(e)))
                return false
            } finally {
                sending = false
            }
        }
        speech?.stop()
        director.speechEnded() // what she was saying is over
        director.expectSpeech(speech != null)
        messages.add(ChatMessage(ChatMessage.Role.USER, words, imageCount = ids.size))
        return try {
            val turn = link.say(words, speak = true, images = ids.ifEmpty { null })
            runningTurn = turn
            messages.add(ChatMessage(ChatMessage.Role.JOI, "", turn = turn, streaming = true))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "Not sent: " + describe(e)))
            false
        }
    }

    /** Adds an image to those waiting to be sent; false (the caller keeps or deletes the file) when [MAX_IMAGES] already wait. */
    fun attach(file: File): Boolean {
        if (pendingImages.size >= MAX_IMAGES) return false
        pendingImages.add(file)
        return true
    }

    /** Takes an image away from those waiting to be sent, and deletes the app's copy. */
    fun detach(file: File) {
        if (pendingImages.remove(file)) file.delete()
    }

    /**
     * The user's words, typed or said, with the images that wait ([pendingImages]): the same as [send], with the same limits. The
     * images leave the waiting row at once (those attached meanwhile stay) and are deleted once sent; when the message was not sent
     * they wait again. A message of only images goes when nothing is typed; a talk that heard nothing sends nothing ([VoiceInput]),
     * the images wait.
     */
    suspend fun sendWithPending(text: String): Boolean {
        val files = pendingImages.toList()
        if ((text.isBlank() && files.isEmpty()) || sending) return false
        pendingImages.clear()
        if (send(text, files)) {
            files.forEach { it.delete() }
            return true
        }
        pendingImages.addAll(0, files)
        return false
    }

    /** Barge-in: what she was saying is dropped. */
    fun stopSpeaking() {
        speech?.stop()
        director.speechEnded()
    }

    // ---------------------------------------------------------------- history

    private suspend fun loadHistory() {
        try {
            val page = history.history(joiId, HISTORY_WINDOW, null)
            messages.clear()
            messages.addAll(messages(page.messages))
            hasMoreHistory = page.more
            newestStored = page.messages.lastOrNull()?.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messages.add(ChatMessage(ChatMessage.Role.ERROR, "The history could not be loaded: " + describe(e)))
        }
    }

    // ---------------------------------------------------------------- what the connection tells

    fun apply(event: NodeConnection.Event) {
        when (event) {
            NodeConnection.Event.Connecting -> setStatus(Status.Connecting)
            is NodeConnection.Event.Disconnected, is NodeConnection.Event.Retrying -> {
                // the server tells again what waits when the connection is back, and what was answered meanwhile is not asked twice
                questions.clear()
                if (event is NodeConnection.Event.Retrying) setStatus(Status.Reconnecting(event.seconds))
                endRunningTurn("The connection was lost.")
            }
            is NodeConnection.Event.Reconnected -> {
                setStatus(Status.Connected)
                if (missedTurn) catchUpMissed()
            }
            is NodeConnection.Event.Closed -> {
                questions.clear()
                setStatus(Status.Offline(event.reason.ifEmpty { "Closed (${event.code})" }))
            }
            is NodeConnection.Event.Received -> apply(event.incoming)
        }
    }

    private fun apply(incoming: NodeConnection.Incoming) {
        val ref = incoming.ref
        when (val data = incoming.data) {
            is NodeFrameData.Turn -> {
                // a turn the server started (she woke up, the user is back): her words come with this id
                runningTurn = data.data.turn
                messages.add(ChatMessage(ChatMessage.Role.JOI, "", turn = data.data.turn, streaming = true))
                director.turnStarted(data.data.turn, data.data.cause, speak = speech != null)
            }
            is NodeFrameData.Text -> ref?.let { director.text(it, data.data.delta) }
            is NodeFrameData.Reply -> {
                newestStored = data.data.messageId
                ref?.let { director.reply(it, data.data) }
            }
            is NodeFrameData.Audio -> if (ref != null) director.audio(ref, data.data) else speech?.enqueue(data.data)
            is NodeFrameData.Done -> {
                newestStored = data.data.messageId
                director.done(ref)
            }
            is NodeFrameData.PartKept -> answerPart(ref, PartAnswer.Kept(data.data.told))
            is NodeFrameData.PartRefused -> answerPart(ref, PartAnswer.Refused(data.data.reason))
            is NodeFrameData.Error -> when {
                ref != null && partWaiters.containsKey(ref) -> answerPart(ref, PartAnswer.Failed(data.data.message))
                ref != null && ref == outfitRef -> endOutfit(ref, data.data.message)
                ref != null && ref == privacyRef -> {
                    // no private model: the mode stays as it is, and the user is told why
                    privacyRef = null
                    messages.add(ChatMessage(ChatMessage.Role.ERROR, data.data.message))
                }
                else -> director.failed(ref, data.data)
            }
            is NodeFrameData.Animation -> director.gesture(data.data.animation, data.data.loop ?: false)
            is NodeFrameData.Stance -> {
                heldStance = data.data.animation
                bodyShown()
            }
            is NodeFrameData.Mood -> player?.setMood(data.data)
            is NodeFrameData.Privacy -> {
                privacyOn = data.data.on
                privacyRef = null
            }
            is NodeFrameData.Expression -> player?.showExpression(data.data)
            is NodeFrameData.Event -> {
                // her body was read again: the outfit is on
                if (data.data.name == "body") endOutfit(outfitRef, null)
                // a turn this phone left running is stored now
                if (data.data.name == "history") {
                    missedTurn = true
                    catchUpMissed()
                }
                onServerEvent?.invoke(data.data.name)
            }
            is NodeFrameData.Task -> take(data.data)
            is NodeFrameData.Log -> messages.add(ChatMessage(ChatMessage.Role.NOTE, data.data.text))
            else -> Unit // the rest is the app's later stages
        }
    }

    // ---------------------------------------------------------------- what the director shows (her words come when her body lets them)

    override fun play(animation: String?, loop: Boolean) {
        player?.play(animation, loop)
    }

    override fun text(turn: String, delta: String) = withTurn(turn) { it.copy(text = it.text + delta) }

    override fun reply(turn: String, reply: ChatReply) = withTurn(turn) { it.copy(text = reply.text) }

    override fun speak(turn: String, chunk: AudioChunk) {
        speech?.enqueue(chunk)
    }

    override fun done(turn: String?) = finish(turn)

    override fun failed(turn: String?, error: ApiError) {
        finish(turn)
        messages.add(if (error.code == "stopped") ChatMessage(ChatMessage.Role.NOTE, "Stopped") else ChatMessage(ChatMessage.Role.ERROR, error.message))
    }

    override fun state(state: AvatarDirector.State) {
        avatarState = state
        // her voice is not heard as the wake word
        voice?.suspend(state == AvatarDirector.State.TALKING)
        // her eyes follow what she does: shut while she sleeps (slowly as she falls asleep), open again as she wakes up
        when (state) {
            AvatarDirector.State.SLEEPING -> player?.setEyes("closed", 0.4)
            AvatarDirector.State.FALLING_ASLEEP -> player?.setEyes("closed", 3.0)
            AvatarDirector.State.WAKING_UP -> player?.setEyes("auto", 1.5)
            else -> player?.setEyes("auto", 0.25)
        }
    }

    /** Her message of that turn (made when a frame comes first, as after a turn the server started). */
    private fun withTurn(turn: String, change: (ChatMessage) -> ChatMessage) {
        val index = messages.indexOfLast { it.role == ChatMessage.Role.JOI && it.turn == turn }
        if (index >= 0) {
            messages[index] = change(messages[index])
        } else {
            messages.add(change(ChatMessage(ChatMessage.Role.JOI, "", turn = turn, streaming = true)))
        }
    }

    private fun finish(turn: String?) {
        if (turn == null) return
        val index = messages.indexOfLast { it.turn == turn }
        if (index < 0) return
        val message = messages[index].copy(streaming = false)
        if (message.role == ChatMessage.Role.JOI && message.text.isEmpty() && message.toolImageCount == 0) {
            messages.removeAt(index) // she said nothing (a turn that was only a tool, or an event she did not answer)
        } else {
            messages[index] = message
        }
        if (runningTurn == turn) runningTurn = null
    }

    private fun endRunningTurn(note: String) {
        director.disconnected()
        partWaiters.keys.toList().forEach { answerPart(it, PartAnswer.Failed("The connection was lost.")) }
        endOutfit(outfitRef, "The connection was lost.")
        val turn = runningTurn ?: return
        finish(turn)
        messages.add(ChatMessage(ChatMessage.Role.NOTE, note))
        missedTurn = true
    }

    /**
     * After a turn was cut off by a lost connection: the history is read again until it has her stored reply (the server finishes the
     * turn without the phone, so it may come a while later), and the chat is shown as stored. Not while the user's next turn runs.
     */
    private fun catchUpMissed() {
        catchUp?.cancel()
        catchUp = scope.launch {
            for (pause in catchUpDelays) {
                if (pause > 0) delay(pause)
                if (!missedTurn) return@launch
                if (runningTurn != null || sending) continue
                val page = try {
                    history.history(joiId, HISTORY_WINDOW, null)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
                if (runningTurn != null || sending) continue
                val last = page.messages.lastOrNull()?.id
                if (last != null && last != newestStored) {
                    messages.clear()
                    messages.addAll(messages(page.messages))
                    hasMoreHistory = page.more
                    newestStored = last
                    missedTurn = false
                    return@launch
                }
            }
            missedTurn = false
        }
    }

    // ---------------------------------------------------------------- files she offers

    /** A call of a tool of this node: an offer of a file is shown and answered at once; anything else is not a tool here. */
    fun handleTool(call: ToolCall): ToolResult {
        if (call.tool != FILE_OFFER_TOOL.name) return ToolResult(call.callId, false, "This node has no tool ${call.tool}", "unknown_tool")
        val offer = runCatching { JoiJson.decodeFromJsonElement(FileOffer.serializer(), call.arguments) }.getOrNull()
        if (offer == null || !offer.path.startsWith("/api/")) {
            return ToolResult(call.callId, false, "Not an offer of a file: use the function offer_file.", "bad_arguments")
        }
        fileOffers.removeAll { it.offer == offer.offer }
        fileOffers.add(offer)
        return ToolResult(call.callId, true, "Shown to the user (${safeName(offer.name)}, ${sizeText(offer.size)}): they save it where they want, or dismiss it.")
    }

    /** Downloads an offer into [folder] (the app's cache), for the user to save; null when it failed ([offerNote] says why). */
    suspend fun download(offer: FileOffer, folder: File): File? {
        if (downloadingOffer != null) return null
        downloadingOffer = offer.offer
        offerNote = null
        return try {
            history.offeredFile(offer, folder)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            offerNote = describe(e)
            null
        } finally {
            downloadingOffer = null
        }
    }

    /** The user is done with an offer (saved it or does not want it). */
    fun dismiss(offer: FileOffer) {
        fileOffers.removeAll { it.offer == offer.offer }
        offerNote = null
    }
}
