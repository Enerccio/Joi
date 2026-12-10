package io.github.enerccio.joi.app.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.enerccio.joi.app.body.AvatarModel
import io.github.enerccio.joi.app.body.ClientBodySource
import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.app.voice.Dictating
import io.github.enerccio.joi.app.voice.VoiceTrigger
import io.github.enerccio.joi.client.CredentialStore
import io.github.enerccio.joi.client.Credentials
import io.github.enerccio.joi.client.HttpTransport
import io.github.enerccio.joi.client.JoiClient
import io.github.enerccio.joi.client.NodeConnection
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.protocol.AuthMethod
import io.github.enerccio.joi.protocol.DeviceAuthorization
import io.github.enerccio.joi.protocol.Hello
import io.github.enerccio.joi.protocol.JoiProtocolInfo
import io.github.enerccio.joi.protocol.Manifest
import io.github.enerccio.joi.protocol.NodePart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.UUID

/** What the app takes from the phone, so that [AppModel] is tried without one. */
interface Platform {
    /** What the server lists the device under ("Joi on Pixel 9"). */
    val deviceName: String
    /** Where her body's files are kept. */
    val bodyCache: File
    val transport: HttpTransport
    val images: ImagePreparing
    /** Her voice; it tells her mouth what it plays through the bridge. */
    fun makeSpeech(bridge: RendererBridge): SpeechPlaying?
    /** The user's speech as text, on the device; null when the phone has no recognizer. */
    fun makeDictation(): Dictating?
    /** The wake word (`phrase`) is listened for now (`true`) or not: the app keeps its foreground service while it is. */
    fun wakeListening(on: Boolean, phrase: String) {}
}

/** The app's top: which server, the pairing, and once it is paired the chat with her. The same as the iOS app's `AppModel`. */
class AppModel(
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val store: CredentialStore,
    private val platform: Platform,
    val trigger: VoiceTrigger = VoiceTrigger(),
) {
    sealed interface Phase {
        /** Asks for the server's address. */
        data object Setup : Phase
        /** Waiting for something: connecting, loading. */
        data class Working(val what: String) : Phase
        /** The user approves this code in the server's UI. */
        data class Pairing(val grant: DeviceAuthorization) : Phase
        /** The server is on plain http: the user is warned before pairing, and pairs anyway ([pairUnencrypted]) or cancels. */
        data class Unencrypted(val host: String) : Phase
        data class Ready(val chat: ChatModel, val avatar: AvatarModel) : Phase
    }

    companion object {
        const val SERVER = "joi.server"
        /** The server the credentials of the store were made by (they are sent to no other). */
        const val CREDENTIALS_SERVER = "joi.credentialsServer"
        const val NODE_ID = "joi.nodeId"
        /** Whether the chat is laid over her body (upright only), kept on the phone. */
        const val CHAT_OVER_HER = "joi.chatOverHer"

        /**
         * The node's short name from the device's (`Pixel 9` → `pixel-9`), as the protocol takes it (`^[a-z][a-z0-9_-]{0,31}$`):
         * two phones of the user's are told apart in her Profiles tab and in her tools. `phone` when nothing is left of it.
         */
        fun nodeName(device: String): String {
            val folded = java.text.Normalizer.normalize(device, java.text.Normalizer.Form.NFD).lowercase()
            val name = StringBuilder()
            for (c in folded) {
                when {
                    c in 'a'..'z' || c in '0'..'9' -> name.append(c)
                    c == '\'' || c == '\u2019' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
                    name.isNotEmpty() && name.last() != '-' -> name.append('-')
                }
            }
            var result = name.toString()
            if (result.isNotEmpty() && result.first() !in 'a'..'z') result = "phone-$result"
            result = result.take(32).trimEnd('-')
            return if (result.isEmpty() || result == "localhost") "phone" else result
        }

        /** The server and the offer of a pairing link (`joi://pair?server=...&offer=...`), null when it is not one. */
        fun pairing(link: String): Pair<URI, String>? {
            val uri = try {
                URI(link)
            } catch (e: Exception) {
                return null
            }
            if (uri.scheme?.lowercase() != "joi" || uri.host != "pair") return null
            val query = uri.rawQuery ?: return null
            val items = query.split('&').mapNotNull {
                val parts = it.split('=', limit = 2)
                if (parts.size == 2) parts[0] to java.net.URLDecoder.decode(parts[1], "UTF-8") /* the Charset overload is API 33 */ else null
            }.toMap()
            val server = items["server"]?.let { url(it) } ?: return null
            val offer = items["offer"] ?: return null
            if (offer.isEmpty() || !offer.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
            return server to offer
        }

        /** `joi.example.com` is `https://joi.example.com`; an address with its scheme is taken as it is. */
        fun url(text: String): URI? {
            var t = text.trim()
            if (t.isEmpty()) return null
            if (!t.contains("://")) t = "https://$t"
            val uri = try {
                URI(t)
            } catch (e: Exception) {
                return null
            }
            if (uri.host == null || uri.scheme !in setOf("http", "https")) return null
            return uri
        }

        /** The addresses plain http stays on the device (or the emulator's Mac): no warning for them. */
        private val LOOPBACK = setOf("localhost", "127.0.0.1", "::1", "[::1]", "10.0.2.2")

        /** Whether what is sent to the server can be read on the way: plain http to anything but this device. */
        fun unencrypted(server: URI): Boolean =
            server.scheme.equals("http", ignoreCase = true) && server.host?.lowercase() !in LOOPBACK

        /** Whether credentials made by the server `owner` (its address as kept, null for not known) may be sent to `server`. */
        fun credentials(owner: String?, server: URI): Boolean = owner == server.toString()
    }

    var phase: Phase by mutableStateOf(Phase.Setup)
        private set
    var serverText by mutableStateOf(settings.getString(SERVER) ?: "")
    var error by mutableStateOf<String?>(null)
        private set

    /** *Chat over her*: upright, her body fills the screen and the chat is see-through bubbles over her lower half. */
    var chatOverHer: Boolean
        get() = overHer
        set(value) {
            overHer = value
            settings.putBoolean(CHAT_OVER_HER, value)
        }
    private var overHer by mutableStateOf(settings.getBoolean(CHAT_OVER_HER))

    private var client: JoiClient? = null
    private var job: Job? = null
    /** The pairing offer of a QR code scanned with the camera, for the next run. */
    private var offer: String? = null
    /** The user's answer to the warning of [Phase.Unencrypted]. */
    private var unencryptedAnswer: CompletableDeferred<Unit>? = null

    /** The app starts: a server that it signed in to before goes on to the chat, else it asks. */
    fun launch() {
        if (phase != Phase.Setup || serverText.isEmpty() || settings.getString(SERVER) == null) return
        connect()
    }

    /** Connects to `serverText`: pairs when the server needs it. */
    fun connect() {
        job?.cancel()
        offer = null
        job = scope.launch { run() }
    }

    /**
     * The app was opened by a link: `joi://pair?server=...&offer=...` is the QR code of the server's *Pair a phone* screen. The server is
     * taken as the user's, and the server's screen approves the phone: no code to type. Returns whether it was such a link.
     */
    fun open(link: String): Boolean {
        val (server, offer) = pairing(link) ?: return false
        job?.cancel()
        (phase as? Phase.Ready)?.let { ready -> scope.launch { ready.chat.stop() } }
        // a different server (or the same, paired again) starts from nothing
        store.save(Credentials())
        settings.putString(SERVER, null)
        serverText = server.toString()
        this.offer = offer
        job = scope.launch { run() }
        return true
    }

    /**
     * A QR code read by the app's scanner: a pairing link pairs as [open] does; a web address (a code of the server's address alone) goes into the
     * field to connect to. Anything else is not the server's, and says so. Returns whether it was taken.
     */
    fun scanned(text: String): Boolean {
        if (open(text)) return true
        val t = text.trim()
        if ((t.startsWith("https://", ignoreCase = true) || t.startsWith("http://", ignoreCase = true)) && url(t) != null) {
            serverText = t
            error = null
            return true
        }
        error = "That code is not one of a Joi server: scan the code of User Settings → Access → Pair a phone."
        return false
    }

    /** Pairs with the server on plain http after the warning of [Phase.Unencrypted]. */
    fun pairUnencrypted() {
        unencryptedAnswer?.complete(Unit)
    }

    fun cancel() {
        job?.cancel()
        phase = Phase.Setup
    }

    /** Forgets the pairing and the server's address (the server keeps the device listed until it is revoked there). */
    fun signOut() {
        job?.cancel()
        (phase as? Phase.Ready)?.let { ready -> scope.launch { ready.chat.stop() } }
        trigger.attach(null)
        store.save(Credentials())
        settings.putString(SERVER, null)
        settings.putString(CREDENTIALS_SERVER, null)
        client = null
        phase = Phase.Setup
    }

    private suspend fun run() {
        error = null
        val server = url(serverText)
        if (server == null) {
            error = "That is not an address of a server."
            phase = Phase.Setup
            return
        }
        val host = server.host ?: server.toString()
        phase = Phase.Working("Connecting to $host")
        // the credentials are those of one server: another one (typed after an error, or in place of the one paired) would get its token
        val owner = settings.getString(CREDENTIALS_SERVER) ?: settings.getString(SERVER)
        if (!credentials(owner, server)) {
            store.save(Credentials())
            settings.putString(CREDENTIALS_SERVER, null)
        }
        val client = JoiClient(server, store, platform.transport, clientName = "Joi on ${platform.deviceName}", nodeId = nodeId)
        this.client = client
        try {
            val info = client.info()
            if (!client.signedIn && AuthMethod.NONE !in info.auth.methods) {
                if (AuthMethod.OAUTH !in info.auth.methods) {
                    throw ServerError(0, "no_pairing", "This server takes tokens only; the app pairs by the device grant (OAuth).")
                }
                // plain http: the pairing and her token can be read on the way, so the user says so first (Cancel ends the job)
                if (unencrypted(server)) {
                    val answer = CompletableDeferred<Unit>()
                    unencryptedAnswer = answer
                    phase = Phase.Unencrypted(host)
                    answer.await()
                    unencryptedAnswer = null
                }
                // an offer is used once: the server's screen approves the phone by it, and no code is shown to type
                val offer = this.offer
                this.offer = null
                val grant = client.startDeviceGrant(offer)
                phase = if (offer == null) Phase.Pairing(grant) else Phase.Working("Pairing with $host")
                client.waitForApproval(grant, askAtOnce = offer != null)
                settings.putString(CREDENTIALS_SERVER, server.toString())
            }
            phase = Phase.Working("Signing in")
            client.me()
            settings.putString(SERVER, server.toString())
            phase = chat(client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (phase is Phase.Ready) return
            error = describe(e)
            phase = Phase.Setup
        }
    }

    private suspend fun chat(client: JoiClient): Phase.Ready {
        val joi = client.jois().jois.firstOrNull() ?: throw ServerError(0, "no_joi", "The server has no assistant yet.")
        // the animations chosen for her: what her body does while she sleeps, waits and speaks
        val info = runCatching { client.joi(joi.id) }.getOrNull()
        val avatar = AvatarModel(scope, platform.bodyCache)
        val hello = Hello(
            protocol = JoiProtocolInfo.NODE_VERSION, nodeId = nodeId, name = nodeName(platform.deviceName), kind = "phone", software = "joi-android 0.1",
            joi = joi.id, parts = listOf(NodePart.TOOLS, NodePart.AUDIO_IN, NodePart.AUDIO_OUT),
        )
        val connection = NodeConnection(client.nodeSocket, hello, Manifest(version = 1, os = "android", tools = listOf(ChatModel.FILE_OFFER_TOOL)), authorizer = { client.authorization() })
        val speech = platform.makeSpeech(avatar.bridge)
        val model = ChatModel(
            scope, joi.id, joi.name, ClientHistory(client), ConnectionLink(connection), speech, avatar.bridge, info?.animations,
            platform.makeDictation(), settings, platform.images, onWakeListening = { platform.wakeListening(it, "Hey ${joi.name}") },
        )
        model.setCanSeeImages(info?.images ?: false)
        // her stance plays when the body shown has it
        avatar.bridge.onShown = { model.bodyShown() }
        // *Talk to Joi* (the launcher's shortcut, joi://talk) starts the microphone
        trigger.attach({ model.voice?.start() })
        val bodies = ClientBodySource(client)
        model.onServerEvent = { name ->
            // the server tells that her body or her settings changed
            when (name) {
                "body" -> avatar.load(bodies, joi.id)
                "joi" -> scope.launch {
                    val again = runCatching { client.joi(joi.id) }.getOrNull()
                    model.setRoles(again?.animations)
                    model.setCanSeeImages(again?.images ?: false)
                }
            }
        }
        model.onPartKept = { avatar.load(bodies, joi.id) }
        // her offers of files are shown on the chat; the tool answers at once
        connection.setToolHandler { call -> withContext(Dispatchers.Main) { model.handleTool(call) } }
        avatar.load(bodies, joi.id)
        scope.launch { model.start() }
        return Phase.Ready(model, avatar)
    }

    private val nodeId: String
        get() = settings.getString(NODE_ID) ?: UUID.randomUUID().toString().also { settings.putString(NODE_ID, it) }
}
