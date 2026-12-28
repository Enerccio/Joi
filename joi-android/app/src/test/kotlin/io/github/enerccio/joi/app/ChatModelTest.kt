package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.body.AnimationPlayer
import io.github.enerccio.joi.app.body.AvatarDirector
import io.github.enerccio.joi.app.core.AppModel
import io.github.enerccio.joi.app.core.ChatMessage.Role
import io.github.enerccio.joi.app.core.ChatModel
import io.github.enerccio.joi.app.core.ChatMessage
import io.github.enerccio.joi.app.core.HistorySource
import io.github.enerccio.joi.app.core.ImagePreparing
import io.github.enerccio.joi.app.core.MemorySettings
import io.github.enerccio.joi.app.core.NodeLink
import io.github.enerccio.joi.app.core.SpeechPlaying
import io.github.enerccio.joi.app.voice.VoiceInput
import io.github.enerccio.joi.client.ChannelClosed
import io.github.enerccio.joi.client.NodeConnection
import io.github.enerccio.joi.client.NotConnected
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.protocol.ApiError
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.ChatEntry
import io.github.enerccio.joi.protocol.ChatHistory
import io.github.enerccio.joi.protocol.ChatReply
import io.github.enerccio.joi.protocol.Done
import io.github.enerccio.joi.protocol.Frame
import io.github.enerccio.joi.protocol.ImageUpload
import io.github.enerccio.joi.protocol.JoiAnimations
import io.github.enerccio.joi.protocol.JoiSummary
import io.github.enerccio.joi.protocol.MoodState
import io.github.enerccio.joi.protocol.NodeFrameData
import io.github.enerccio.joi.protocol.PartKept
import io.github.enerccio.joi.protocol.PartRefused
import io.github.enerccio.joi.protocol.PlayAnimation
import io.github.enerccio.joi.protocol.PrivacyState
import io.github.enerccio.joi.protocol.ServerEvent
import io.github.enerccio.joi.protocol.StanceState
import io.github.enerccio.joi.protocol.TaskInfo
import io.github.enerccio.joi.protocol.TextDelta
import io.github.enerccio.joi.protocol.TurnStart
import io.github.enerccio.joi.protocol.Usage
import io.github.enerccio.joi.protocol.Welcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeLink : NodeLink {
    private val channel = Channel<NodeConnection.Event>(Channel.UNLIMITED)
    override val events: Flow<NodeConnection.Event> = channel.receiveAsFlow()
    val sentWords = mutableListOf<String>()
    val sentImageIds = mutableListOf<List<String>?>()
    val sentFrames = mutableListOf<Frame>()
    var connectError: Exception? = null
    var sayError: Exception? = null
    var closed = false
        private set

    override suspend fun connect(): Welcome {
        connectError?.let { throw it }
        return welcome("s1")
    }

    override suspend fun say(text: String, speak: Boolean?, images: List<String>?): String {
        sayError?.let { throw it }
        sentWords += text
        sentImageIds += images
        return "t${sentWords.size}"
    }

    override suspend fun send(frame: Frame) {
        sayError?.let { throw it }
        sentFrames += frame
    }

    override suspend fun close() {
        closed = true
    }

    fun tell(event: NodeConnection.Event) {
        channel.trySend(event)
    }
}

fun welcome(session: String) = Welcome(protocol = "1.8", server = "joi-server", version = "dev", session = session, joi = JoiSummary("j1", "Joi"), heartbeatSeconds = 30)

class FakeHistory(
    private val page: ChatHistory = ChatHistory(emptyList(), more = false),
    private val error: Exception? = null,
    private val uploadError: Exception? = null,
) : HistorySource {
    val uploaded = mutableListOf<File>()

    override suspend fun history(joi: String, limit: Int, before: String?): ChatHistory {
        error?.let { throw it }
        return page
    }

    override suspend fun uploadImage(joi: String, file: File): ImageUpload {
        uploadError?.let { throw it }
        uploaded += file
        return ImageUpload(id = "img-" + file.extension, mimeType = "image/jpeg", size = file.length(), width = 1, height = 1)
    }
}

class FakeSpeech : SpeechPlaying {
    val chunks = mutableListOf<AudioChunk>()
    var stops = 0
    override var onFinished: (() -> Unit)? = null
    override fun enqueue(chunk: AudioChunk) {
        chunks += chunk
    }
    override fun stop() {
        stops += 1
    }
}

class FakePlayer : AnimationPlayer {
    val played = mutableListOf<String>()
    var isOffline = false
        private set
    val eyes = mutableListOf<String>()
    val moods = mutableListOf<MoodState?>()
    override var onEnded: (() -> Unit)? = null
    /** The animations of the body shown; null for any. */
    var animations: Set<String>? = null
    override fun has(animation: String) = animations?.contains(animation) ?: true
    override fun setEyes(eyes: String, seconds: Double) {
        this.eyes += "$eyes $seconds"
    }
    override fun setMood(mood: MoodState?) {
        moods += mood
    }
    override fun play(animation: String?, loop: Boolean) {
        played += "${animation ?: "rest"}${if (loop) " loop" else ""}"
    }
    override fun setOffline(offline: Boolean) {
        isOffline = offline
    }
}

/** A photo made ready: a copy named .jpg, as the phone's preparer writes a JPEG. */
val jpegCopies = ImagePreparing { file -> File.createTempFile("ready", ".jpg").also { file.copyTo(it, overwrite = true) } }

fun photo(): File = File.createTempFile("photo", ".png").also { it.writeBytes(byteArrayOf(1, 2, 3)); it.deleteOnExit() }

fun frame(ref: String?, data: NodeFrameData) = NodeConnection.Event.Received(NodeConnection.Incoming(ref = ref, data = data))

@OptIn(ExperimentalCoroutinesApi::class)
class ChatModelTest {
    private val link = FakeLink()
    private val speech = FakeSpeech()

    private fun TestScope.model(history: HistorySource = FakeHistory(), withSpeech: Boolean = true) =
        ChatModel(backgroundScope, "j1", "Joi", history, link, speech = if (withSpeech) speech else null, images = jpegCopies)

    @Test fun whatTheUserSaysAloudStopsHerAndGoesAsTypedWords() = runTest {
        val dictation = FakeDictation()
        dictation.finalOnEnd = "good morning"
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeHistory(), link, speech = speech, dictation = dictation)
        chat.start()
        val voice = assertNotNull(chat.voice)
        voice.start()
        assertEquals(1, speech.stops) // she was talking: talking over her stops her
        until { voice.state == VoiceInput.State.LISTENING }
        dictation.hear("good morning")
        runCurrent()
        voice.finish()
        until { link.sentWords.isNotEmpty() }
        assertEquals(listOf("good morning"), link.sentWords)
        assertEquals(listOf(Role.USER, Role.JOI), chat.messages.map { it.role })
        assertEquals("good morning", chat.messages[0].text)
    }

    @Test fun noRecognizerNoMicrophone() = runTest {
        assertNull(model().voice)
        assertNull(model().wake)
    }

    @Test fun theWakeWordWaitsWhileSheTalks() = runTest {
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeHistory(), link, speech = speech, dictation = FakeDictation(), settings = MemorySettings())
        val wake = assertNotNull(chat.wake)
        assertTrue(wake.phrase == "Hey Joi" && !wake.enabled && chat.voice?.state == VoiceInput.State.IDLE)
        wake.setEnabled(true)
        val voice = assertNotNull(chat.voice)
        assertEquals(VoiceInput.State.WAITING, voice.state)
        // her voice is not heard as the wake word
        chat.state(AvatarDirector.State.TALKING)
        assertEquals(VoiceInput.State.IDLE, voice.state)
        chat.state(AvatarDirector.State.IDLE)
        assertEquals(VoiceInput.State.WAITING, voice.state)
    }

    @Test fun theHistoryIsTheStartOfTheChat() = runTest {
        val date = Instant.ofEpochSecond(1_800_000_000)
        val page = ChatHistory(
            listOf(
                ChatEntry(id = "m1", sentAt = date, type = "user", text = "Hi", reply = "Hello!"),
                ChatEntry(id = "m2", sentAt = date, type = "event", event = "node.first_boot", reply = "I'm awake."),
                ChatEntry(id = "m3", sentAt = date, type = "log", text = "Approved automatically: web_search"),
            ),
            more = true,
        )
        val chat = model(history = FakeHistory(page))
        chat.start()
        assertEquals(listOf(Role.USER, Role.JOI, Role.NOTE, Role.JOI, Role.NOTE), chat.messages.map { it.role })
        assertEquals(listOf("Hi", "Hello!", "She wakes up for the first time", "I'm awake.", "Approved automatically: web_search"), chat.messages.map { it.text })
        assertTrue(chat.hasMoreHistory)
        assertEquals(ChatModel.Status.Connected, chat.status)
    }

    @Test fun herAnswerIsWrittenAsItComesAndHerVoiceIsPlayed() = runTest {
        val chat = model()
        chat.start()
        chat.send("  What's up?  ")
        assertEquals(listOf("What's up?"), link.sentWords)
        assertEquals(listOf(Role.USER, Role.JOI), chat.messages.map { it.role })
        assertTrue(chat.messages[1].streaming && chat.messages[1].turn == "t1")

        // her words wait for her voice: the chat does not run ahead of what she says
        chat.apply(frame("t1", NodeFrameData.Text(TextDelta("Not "))))
        chat.apply(frame("t1", NodeFrameData.Text(TextDelta("much."))))
        assertEquals("", chat.messages[1].text)
        chat.apply(frame("t1", NodeFrameData.Reply(ChatReply(messageId = "m9", text = "Not much.", usage = Usage(1, 1, 1, 1, 1)))))
        chat.apply(frame("t1", NodeFrameData.Audio(AudioChunk(0, "Not much.", "audio/wav", byteArrayOf(1, 2)))))
        assertEquals("Not much.", chat.messages[1].text)
        chat.apply(frame("t1", NodeFrameData.Done(Done(messageId = "m9"))))
        assertFalse(chat.messages[1].streaming)
        assertEquals("Not much.", chat.messages[1].text)
        assertEquals(listOf(0L), speech.chunks.map { it.index })
    }

    @Test fun aTurnTheServerStartedIsShownToo() = runTest {
        val chat = model()
        chat.start()
        chat.apply(frame(null, NodeFrameData.Turn(TurnStart(turn = "s7", cause = "first_boot"))))
        chat.apply(frame("s7", NodeFrameData.Text(TextDelta("I'm awake."))))
        // no voice came: her words are shown when the turn ends
        chat.apply(frame("s7", NodeFrameData.Done(Done(messageId = "m1"))))
        assertEquals(listOf("I'm awake."), chat.messages.map { it.text })
        assertTrue(chat.messages[0].role == Role.JOI && !chat.messages[0].streaming)
    }

    @Test fun withoutSpeechHerWordsComeAsTheyAreWritten() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        chat.apply(frame(null, NodeFrameData.Turn(TurnStart(turn = "s7", cause = "first_boot"))))
        chat.apply(frame("s7", NodeFrameData.Text(TextDelta("I'm awake."))))
        assertEquals(listOf("I'm awake."), chat.messages.map { it.text })
        chat.apply(frame("s7", NodeFrameData.Done(Done(messageId = "m1"))))
        assertTrue(chat.messages[0].role == Role.JOI && !chat.messages[0].streaming)
    }

    @Test fun aTurnWithNoWordsLeavesNothingBehind() = runTest {
        val chat = model()
        chat.start()
        chat.send("Hi")
        chat.apply(frame("t1", NodeFrameData.Done(Done(messageId = "m1"))))
        assertEquals(listOf(Role.USER), chat.messages.map { it.role })
    }

    @Test fun aFailedTurnIsAnError() = runTest {
        val chat = model()
        chat.start()
        chat.send("Hi")
        chat.apply(frame("t1", NodeFrameData.Error(ApiError(code = "model_unavailable", message = "The model is down"))))
        assertEquals(listOf(Role.USER, Role.ERROR), chat.messages.map { it.role })
        assertEquals("The model is down", chat.messages[1].text)
    }

    @Test fun sayingWithoutAConnectionFailsAndIsNotKept() = runTest {
        link.sayError = NotConnected()
        val chat = model()
        chat.start()
        assertFalse(chat.send("Hi"))
        assertEquals(listOf(Role.USER, Role.ERROR), chat.messages.map { it.role })
        assertTrue(chat.messages[1].text.startsWith("Not sent"))
    }

    @Test fun anImageIsPreparedUploadedAndSentWithTheWords() = runTest {
        val history = FakeHistory()
        val chat = model(history = history)
        chat.setCanSeeImages(true)
        chat.start()
        val file = photo()
        assertTrue(chat.send("What is this?", listOf(file)))
        // uploaded as a JPEG (the preparer's), and its id goes with the words
        assertEquals(listOf("What is this?"), link.sentWords)
        assertEquals(listOf<List<String>?>(listOf("img-jpg")), link.sentImageIds)
        assertTrue(chat.messages[0].role == Role.USER && chat.messages[0].imageCount == 1)
        // the copy made ready is gone, the user's file is the caller's
        assertFalse(history.uploaded.single().exists())
        assertTrue(file.exists())
    }

    @Test fun aMessageMayHaveOnlyAnImage() = runTest {
        val chat = model()
        chat.setCanSeeImages(true)
        chat.start()
        assertTrue(chat.send("  ", listOf(photo())))
        assertEquals(listOf(""), link.sentWords)
    }

    @Test fun anImageIsNotSentWhenSheCannotLookAtOne() = runTest {
        val chat = model()
        chat.start()
        assertFalse(chat.send("Hi", listOf(photo())))
        assertTrue(link.sentWords.isEmpty())
        assertEquals(listOf(Role.ERROR), chat.messages.map { it.role })
    }

    @Test fun tooManyImagesAreNotSent() = runTest {
        val chat = model()
        chat.setCanSeeImages(true)
        chat.start()
        assertFalse(chat.send("Hi", List(5) { photo() }))
        assertTrue(link.sentWords.isEmpty())
    }

    @Test fun wordsSaidAloudTakeTheImagesThatWait() = runTest {
        val dictation = FakeDictation()
        dictation.finalOnEnd = "what is this"
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeHistory(), link, speech = speech, dictation = dictation, images = jpegCopies)
        chat.setCanSeeImages(true)
        chat.start()
        val file = photo()
        assertTrue(chat.attach(file))
        val voice = assertNotNull(chat.voice)
        voice.start()
        until { voice.state == VoiceInput.State.LISTENING }
        dictation.hear("what is this")
        runCurrent()
        voice.finish()
        until { link.sentWords.isNotEmpty() }
        assertEquals(listOf("what is this"), link.sentWords)
        assertEquals(listOf<List<String>?>(listOf("img-jpg")), link.sentImageIds)
        assertTrue(chat.messages[0].role == Role.USER && chat.messages[0].imageCount == 1)
        // nothing waits after, and the app's copy is gone
        assertTrue(chat.pendingImages.isEmpty())
        assertFalse(file.exists())
    }

    @Test fun theImagesThatWaitGoWithTypedWordsOrAlone() = runTest {
        val chat = model()
        chat.setCanSeeImages(true)
        chat.start()
        chat.attach(photo())
        chat.attach(photo())
        assertTrue(chat.sendWithPending("  "))
        assertEquals(listOf(""), link.sentWords)
        assertEquals(listOf<List<String>?>(listOf("img-jpg", "img-jpg")), link.sentImageIds)
        assertTrue(chat.pendingImages.isEmpty())
        // nothing to send: no words, no images
        assertFalse(chat.sendWithPending(" "))
        assertEquals(1, link.sentWords.size)
    }

    @Test fun atMostFourImagesWait() = runTest {
        val chat = model()
        repeat(ChatModel.MAX_IMAGES) { assertTrue(chat.attach(photo())) }
        assertFalse(chat.attach(photo()))
        assertEquals(ChatModel.MAX_IMAGES, chat.pendingImages.size)
        // one taken away is deleted, and makes room for another
        val first = chat.pendingImages.first()
        chat.detach(first)
        assertFalse(first.exists())
        assertTrue(chat.attach(photo()))
    }

    @Test fun theImagesWaitAgainWhenTheMessageWasNotSent() = runTest {
        val chat = model(history = FakeHistory(uploadError = ServerError(400, "bad_image", "Not an image")))
        chat.setCanSeeImages(true)
        chat.start()
        val file = photo()
        chat.attach(file)
        assertFalse(chat.sendWithPending("Hi"))
        assertEquals(listOf(file), chat.pendingImages.toList())
        assertTrue(file.exists())
    }

    @Test fun anImageTheServerRefusesIsNotSentAndTheReasonIsShown() = runTest {
        val chat = model(history = FakeHistory(uploadError = ServerError(400, "bad_image", "Not an image")))
        chat.setCanSeeImages(true)
        chat.start()
        assertFalse(chat.send("Hi", listOf(photo())))
        assertTrue(link.sentWords.isEmpty())
        assertEquals(listOf(Role.ERROR), chat.messages.map { it.role })
        assertEquals("Not sent: Not an image", chat.messages[0].text)
        assertFalse(chat.sending)
    }

    @Test fun theHistoryShowsHowManyImagesWentWithWords() {
        val entry = ChatEntry(id = "e1", sentAt = Instant.now(), type = "user", text = "", images = listOf("a", "b"))
        val messages = ChatModel.messages(listOf(entry))
        assertTrue(messages.size == 1 && messages[0].imageCount == 2)
    }

    @Test fun aLineFollowsTheLastSummarizedMessageAndHerRepliesCountTheirPictures() {
        val now = Instant.now()
        val entries = listOf(
            ChatEntry(id = "e1", sentAt = now, type = "user", text = "Look", reply = "A recipe.", toolImages = listOf("p1", "p2"), summarized = true),
            ChatEntry(id = "e2", sentAt = now, type = "user", text = "More", reply = "Soup.", summarized = true),
            ChatEntry(id = "e3", sentAt = now, type = "user", text = "Now?", reply = "Still soup."),
        )
        val messages = ChatModel.messages(entries)
        assertEquals(listOf(Role.USER, Role.JOI, Role.USER, Role.JOI, Role.SUMMARY_BREAK, Role.USER, Role.JOI), messages.map { it.role })
        assertEquals(2, messages[1].toolImageCount)
        assertEquals(0, messages[3].toolImageCount)
        // nothing summarized: no line
        assertFalse(ChatModel.messages(listOf(entries[2])).any { it.role == Role.SUMMARY_BREAK })
        assertEquals(500, ChatModel.HISTORY_WINDOW)
    }

    @Test fun emptyWordsAreNotSent() = runTest {
        val chat = model()
        chat.start()
        chat.send("   \n")
        assertTrue(chat.messages.isEmpty() && link.sentWords.isEmpty())
    }

    @Test fun aLostConnectionEndsTheTurnAndComesBack() = runTest {
        val chat = model()
        chat.start()
        chat.send("Hi")
        chat.apply(NodeConnection.Event.Disconnected(1006, "lost"))
        chat.apply(NodeConnection.Event.Retrying(2))
        assertEquals(ChatModel.Status.Reconnecting(2), chat.status)
        assertEquals(listOf(Role.USER, Role.NOTE), chat.messages.map { it.role }) // her empty message is gone, and the user is told
        chat.apply(NodeConnection.Event.Connecting)
        assertEquals(ChatModel.Status.Connecting, chat.status)
        chat.apply(NodeConnection.Event.Reconnected(welcome("s2")))
        assertEquals(ChatModel.Status.Connected, chat.status)
    }

    @Test fun aConnectionThatEndedForGoodIsOffline() = runTest {
        val chat = model()
        chat.start()
        chat.apply(NodeConnection.Event.Closed(4009, "revoked"))
        assertEquals(ChatModel.Status.Offline("revoked"), chat.status)
    }

    @Test fun aFailedConnectIsOfflineAndCanBeTriedAgain() = runTest {
        link.connectError = ChannelClosed(1006, "no network")
        val chat = model()
        chat.start()
        assertEquals(ChatModel.Status.Offline("no network"), chat.status)
        link.connectError = null
        chat.start()
        assertEquals(ChatModel.Status.Connected, chat.status)
    }

    @Test fun aHistoryThatFailsIsToldAndTheChatGoesOn() = runTest {
        val chat = model(history = FakeHistory(error = ServerError(500, "x", "broken")))
        chat.start()
        assertEquals(listOf(Role.ERROR), chat.messages.map { it.role })
        assertEquals(ChatModel.Status.Connected, chat.status)
    }

    @Test fun eventsComeThroughTheStreamToo() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        link.tell(frame(null, NodeFrameData.Turn(TurnStart(turn = "s1", cause = "x"))))
        link.tell(frame("s1", NodeFrameData.Text(TextDelta("Hello"))))
        until { chat.messages.firstOrNull()?.text == "Hello" }
        assertEquals("Hello", chat.messages.firstOrNull()?.text)
        chat.stop()
        assertTrue(link.closed)
    }

    @Test fun herBodyFollowsHerTurnsAndTheConnection() = runTest {
        val player = FakePlayer()
        val roles = JoiAnimations(sleeping = "sleep", wakingUp = "wake", idle = listOf("idle"), talking = listOf("talk"))
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeHistory(), link, speech = null, player = player, roles = roles)
        chat.start()
        assertEquals(listOf("idle loop"), player.played)
        // her first waking up: she sleeps while her words are written, they are shown when she is awake
        chat.apply(frame(null, NodeFrameData.Turn(TurnStart(turn = "s1", cause = "first_boot"))))
        chat.apply(frame("s1", NodeFrameData.Text(TextDelta("I'm awake."))))
        chat.apply(frame("s1", NodeFrameData.Done(Done(messageId = "m1"))))
        assertEquals(listOf("idle loop", "sleep loop", "wake"), player.played)
        assertEquals(listOf(""), chat.messages.map { it.text })
        assertEquals(AvatarDirector.State.WAKING_UP, chat.avatarState)
        // her eyes: open while she is idle, shut while she sleeps, opening as she wakes up
        assertEquals(listOf("auto 0.25", "closed 0.4", "auto 1.5"), player.eyes)
        player.onEnded?.invoke()
        assertEquals(listOf("I'm awake."), chat.messages.map { it.text })
        assertEquals(AvatarDirector.State.IDLE, chat.avatarState)
        // her mood, as the server says it, goes to her body
        val happy = MoodState(mood = "happy", name = "Happy", expression = "happy", weight = 0.7)
        chat.apply(frame(null, NodeFrameData.Mood(happy)))
        assertEquals(listOf<MoodState?>(happy), player.moods)
        // a gesture she chose
        chat.apply(frame(null, NodeFrameData.Animation(PlayAnimation(animation = "wave"))))
        assertEquals("wave", player.played.last())
        player.onEnded?.invoke()
        // her stance, when her body has it: it loops in place of idle; none ends it
        player.animations = setOf("idle", "dance")
        chat.apply(frame(null, NodeFrameData.Stance(StanceState(animation = "sit", name = "Sit"))))
        assertEquals("idle loop", player.played.last())
        assertEquals("sit", chat.heldStance)
        chat.apply(frame(null, NodeFrameData.Stance(StanceState(animation = "dance", name = "Dance"))))
        assertEquals("dance loop", player.played.last())
        chat.apply(frame(null, NodeFrameData.Stance(StanceState())))
        assertEquals("idle loop", player.played.last())
        player.animations = null
        // the server is gone: she is frozen
        chat.apply(NodeConnection.Event.Disconnected(1006, "lost"))
        chat.apply(NodeConnection.Event.Retrying(1))
        assertTrue(player.isOffline)
        chat.apply(NodeConnection.Event.Reconnected(welcome("s2")))
        assertFalse(player.isOffline)
    }

    /** Starts a change and waits until its frame is out; returns the answer and the frame's id. */
    private fun TestScope.startSwitch(chat: ChatModel): Pair<kotlinx.coroutines.Deferred<ChatModel.PartAnswer>, String> {
        val answer = async { chat.switchPart("mesh:Hat", "off") }
        until { link.sentFrames.isNotEmpty() }
        val frame = link.sentFrames.last()
        assertEquals("part", frame.type)
        return answer to assertNotNull(frame.id)
    }

    @Test fun aPartIsPutInAnotherStateAndTheServersAnswerSaysItWasKept() = runTest {
        var kept = 0
        val chat = model(withSpeech = false)
        chat.onPartKept = { kept += 1 }
        chat.start()
        val (answer, id) = startSwitch(chat)
        assertEquals("mesh:Hat", chat.switchingPart)
        // only one at a time
        assertEquals(ChatModel.PartAnswer.Failed("Another change is on its way."), chat.switchPart("mesh:Shoes", "off"))
        chat.apply(frame(id, NodeFrameData.PartKept(PartKept(part = "mesh:Hat", state = "off", told = true))))
        assertEquals(ChatModel.PartAnswer.Kept(told = true), answer.await())
        assertTrue(chat.switchingPart == null && kept == 1)
        assertTrue(chat.messages.isEmpty())
    }

    @Test fun herRefusalIsTheAnswer() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        val (answer, id) = startSwitch(chat)
        chat.apply(frame(id, NodeFrameData.PartRefused(PartRefused(part = "mesh:Hat", state = "off", reason = "Not in front of you."))))
        assertEquals(ChatModel.PartAnswer.Refused("Not in front of you."), answer.await())
    }

    @Test fun sheIsStoppedAndAskedToGreetTheUser() = runTest {
        val link = FakeLink()
        val chat = ChatModel(backgroundScope, "j1", "Joi", FakeHistory(), link)
        chat.start()
        assertFalse(chat.canStop)
        chat.apply(frame(null, NodeFrameData.Turn(TurnStart(turn = "s-1", cause = "connected"))))
        assertTrue(chat.canStop)
        chat.stopHer()
        assertEquals("stop", link.sentFrames.last().type)
        chat.apply(frame("s-1", NodeFrameData.Error(ApiError(code = "stopped", message = "The turn was stopped"))))
        assertFalse(chat.canStop)
        assertEquals("Stopped", chat.messages.last().text)
        assertEquals(ChatMessage.Role.NOTE, chat.messages.last().role)
        chat.greetMe()
        assertEquals("greet", link.sentFrames.last().type)
    }

    @Test fun aTurnThatWentOnWithoutThePhoneIsReadWhenItIsStored() = runTest {
        val pages = ArrayDeque(listOf(
            ChatHistory(emptyList(), more = false),
            ChatHistory(emptyList(), more = false),
            ChatHistory(listOf(ChatEntry(id = "m1", sentAt = Instant.now(), type = "user", text = "Explain", reply = "The whole answer.")), more = false),
        ))
        val history = object : HistorySource by FakeHistory() {
            override suspend fun history(joi: String, limit: Int, before: String?): ChatHistory = pages.removeFirst()
        }
        val chat = ChatModel(backgroundScope, "j1", "Joi", history, FakeLink())
        chat.start()
        chat.send("Explain")
        chat.apply(NodeConnection.Event.Retrying(1))
        chat.apply(NodeConnection.Event.Reconnected(welcome("s2")))
        testScheduler.advanceTimeBy(3_000)
        runCurrent()
        assertEquals(listOf("Explain", "The whole answer."), chat.messages.map { it.text })
    }

    @Test fun privacyModeIsSwitchedThroughTheServerAndShownAsItSays() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        assertFalse(chat.privacyOn)
        chat.setPrivacy(true)
        val sent = link.sentFrames.last()
        assertEquals("privacy", sent.type)
        // nothing changes until the server says so
        assertFalse(chat.privacyOn)
        chat.apply(frame(null, NodeFrameData.Privacy(PrivacyState(on = true))))
        assertTrue(chat.privacyOn)
        // refused (no private model): the user is told, the mode stays as the server said
        chat.setPrivacy(false)
        val id = link.sentFrames.last().id
        chat.apply(frame(id, NodeFrameData.Error(ApiError(code = "conflict", message = "No private model"))))
        assertTrue(chat.privacyOn)
        assertEquals("No private model", chat.messages.last().text)
        chat.apply(frame(null, NodeFrameData.Privacy(PrivacyState(on = false))))
        assertFalse(chat.privacyOn)
    }

    @Test fun anErrorOfThePartIsNotATurnsError() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        val (answer, id) = startSwitch(chat)
        chat.apply(frame(id, NodeFrameData.Error(ApiError(code = "bad_message", message = "No such state"))))
        assertEquals(ChatModel.PartAnswer.Failed("No such state"), answer.await())
        assertTrue(chat.messages.isEmpty())
    }

    @Test fun aLostConnectionEndsAChangeOfAPart() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        val (answer, _) = startSwitch(chat)
        chat.apply(NodeConnection.Event.Disconnected(1006, "lost"))
        assertEquals(ChatModel.PartAnswer.Failed("The connection was lost."), answer.await())
    }

    @Test fun aChangeOfAPartThatIsNotAnsweredFails() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        val (answer, _) = startSwitch(chat)
        sleep(20_001)
        assertEquals(ChatModel.PartAnswer.Failed("The server did not answer."), answer.await())
        assertNull(chat.switchingPart)
    }

    @Test fun anOutfitIsPutOnAndTheBodyEventSaysItWas() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        chat.wearOutfit("o2")
        val sent = link.sentFrames.last()
        assertEquals("outfit", sent.type)
        assertEquals(JsonPrimitive("o2"), sent.data?.get("outfit"))
        assertEquals("o2", chat.wearingOutfit)
        // one at a time
        chat.wearOutfit("o1")
        assertEquals(1, link.sentFrames.size)
        chat.apply(frame(null, NodeFrameData.Event(ServerEvent(name = "body", at = Instant.now()))))
        assertTrue(chat.wearingOutfit == null && chat.outfitFailure == null)
    }

    @Test fun anErrorOfTheOutfitIsItsFailureAndALostConnectionEndsIt() = runTest {
        val chat = model(withSpeech = false)
        chat.start()
        chat.wearOutfit("nope")
        val id = assertNotNull(link.sentFrames.last().id)
        chat.apply(frame(id, NodeFrameData.Error(ApiError(code = "bad_message", message = "Her body has no outfit nope"))))
        assertTrue(chat.wearingOutfit == null && chat.outfitFailure == "Her body has no outfit nope")
        assertTrue(chat.messages.isEmpty())
        chat.wearOutfit("o1")
        assertTrue(chat.wearingOutfit == "o1" && chat.outfitFailure == null)
        chat.apply(NodeConnection.Event.Disconnected(1006, "lost"))
        assertTrue(chat.wearingOutfit == null && chat.outfitFailure == "The connection was lost.")
    }

    @Test fun eventsHaveLinesForTheUser() {
        assertEquals("Connected", ChatModel.eventNote("node.connected"))
        assertEquals("Some new cause", ChatModel.eventNote("node.some_new_cause"))
    }

    @Test fun aServerEventIsToldToTheApp() = runTest {
        val chat = model(withSpeech = false)
        val names = mutableListOf<String>()
        chat.onServerEvent = { names += it }
        chat.apply(frame(null, NodeFrameData.Event(ServerEvent(name = "body", at = Instant.now()))))
        assertEquals(listOf("body"), names)
    }

    @Test fun aPairingLinkHasTheServerAndTheOffer() {
        val pairing = AppModel.pairing("joi://pair?server=http%3A%2F%2F192.168.1.5%3A8080&offer=aB-_9")
        assertEquals("http://192.168.1.5:8080", pairing?.first?.toString())
        assertEquals("aB-_9", pairing?.second)
        assertNull(AppModel.pairing("https://pair?server=x&offer=y")) // not of the app
        assertNull(AppModel.pairing("joi://other?server=x&offer=y"))
        assertNull(AppModel.pairing("joi://pair?server=joi.example.com")) // no offer
        assertNull(AppModel.pairing("joi://pair?server=joi.example.com&offer=a%20b")) // not a secret of the server
        assertNull(AppModel.pairing("joi://pair?server=ftp%3A%2F%2Fx&offer=y"))
    }

    @Test fun anAddressIsMadeIntoAnUrl() {
        assertEquals("https://joi.example.com", AppModel.url("joi.example.com")?.toString())
        assertEquals("http://192.168.1.5:8080", AppModel.url(" http://192.168.1.5:8080 ")?.toString())
        assertNull(AppModel.url("ftp://x"))
        assertNull(AppModel.url("  "))
    }
}

/** A source of tasks that records the answers. */
class FakeTasks : HistorySource {
    val recorded = mutableListOf<String>()
    var error: Exception? = null

    override suspend fun history(joi: String, limit: Int, before: String?) = ChatHistory(emptyList(), more = false)

    override suspend fun approveTask(joi: String, task: String, always: Boolean): TaskInfo {
        error?.let { throw it }
        recorded += "approve $task${if (always) " always" else ""}"
        return task(task, "running")
    }

    override suspend fun denyTask(joi: String, task: String, reason: String?): TaskInfo {
        error?.let { throw it }
        recorded += "deny $task"
        return task(task, "cancelled")
    }

    companion object {
        fun task(id: String, status: String) = TaskInfo(
            id = id, title = "Search the web", tool = "web_search", toolDescription = "Searches the web", status = status,
            question = "weather in Brno", created = Instant.now(),
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TaskQuestionTest {
    private val link = FakeLink()

    private fun TestScope.model(tasks: FakeTasks = FakeTasks()) = ChatModel(backgroundScope, "j1", "Joi", tasks, link)

    private fun task(id: String, status: String = "waiting") = frame(null, NodeFrameData.Task(FakeTasks.task(id, status)))

    @Test fun aTaskThatWaitsIsAskedOnceAndTakenBackWhenItIsAnswered() = runTest {
        val chat = model()
        chat.apply(task("a"))
        chat.apply(task("b"))
        chat.apply(task("a"))
        assertEquals(listOf("a", "b"), chat.questions.map { it.id })
        // answered somewhere else
        chat.apply(task("a", "running"))
        assertEquals(listOf("b"), chat.questions.map { it.id })
        // a task that does not wait is no question
        chat.apply(task("c", "running"))
        assertEquals(listOf("b"), chat.questions.map { it.id })
    }

    @Test fun approvingAndDenyingAreSentAndTakeTheQuestionBack() = runTest {
        val tasks = FakeTasks()
        val chat = model(tasks)
        chat.apply(task("a"))
        chat.apply(task("b"))
        chat.apply(task("c"))
        chat.answer(chat.questions[0], ChatModel.TaskAnswer.APPROVE)
        chat.answer(chat.questions[0], ChatModel.TaskAnswer.DENY)
        chat.answer(chat.questions[0], ChatModel.TaskAnswer.APPROVE_ALWAYS)
        assertEquals(listOf("approve a", "deny b", "approve c always"), tasks.recorded)
        assertTrue(chat.questions.isEmpty())
        assertNull(chat.questionNote)
    }

    @Test fun aTaskAnsweredElsewhereIsAConflictAndSimplyGoes() = runTest {
        val tasks = FakeTasks().apply { error = ServerError(409, "conflict", "Answered already") }
        val chat = model(tasks)
        chat.apply(task("a"))
        chat.answer(chat.questions[0], ChatModel.TaskAnswer.APPROVE)
        assertTrue(chat.questions.isEmpty())
        assertNull(chat.questionNote)
    }

    @Test fun aFailedAnswerKeepsTheQuestionAndSaysWhy() = runTest {
        val tasks = FakeTasks().apply { error = ServerError(500, "internal", "Broken") }
        val chat = model(tasks)
        chat.apply(task("a"))
        chat.answer(chat.questions[0], ChatModel.TaskAnswer.APPROVE)
        assertEquals(listOf("a"), chat.questions.map { it.id })
        assertNotNull(chat.questionNote)
        assertNull(chat.answering)
    }

    @Test fun aLostConnectionForgetsTheQuestions() = runTest {
        val chat = model()
        chat.apply(task("a"))
        chat.apply(NodeConnection.Event.Retrying(1))
        assertTrue(chat.questions.isEmpty())
    }
}
