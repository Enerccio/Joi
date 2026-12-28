package io.github.enerccio.joi.client

import io.github.enerccio.joi.protocol.Display
import io.github.enerccio.joi.protocol.Frame
import io.github.enerccio.joi.protocol.Hello
import io.github.enerccio.joi.protocol.JoiJson
import io.github.enerccio.joi.protocol.Manifest
import io.github.enerccio.joi.protocol.NodeFrameData
import io.github.enerccio.joi.protocol.Resume
import io.github.enerccio.joi.protocol.Say
import io.github.enerccio.joi.protocol.Stop
import io.github.enerccio.joi.protocol.ToolCall
import io.github.enerccio.joi.protocol.ToolResult
import io.github.enerccio.joi.protocol.Welcome
import io.github.enerccio.joi.protocol.display
import io.github.enerccio.joi.protocol.hello
import io.github.enerccio.joi.protocol.manifest
import io.github.enerccio.joi.protocol.ping
import io.github.enerccio.joi.protocol.pong
import io.github.enerccio.joi.protocol.say
import io.github.enerccio.joi.protocol.stop
import io.github.enerccio.joi.protocol.toolResult
import io.github.enerccio.joi.protocol.typedData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.URI
import java.time.Instant

/** Nothing was sent: there is no connection now. (She does not keep it for later: the user says it again when she is back.) */
public class NotConnected : Exception("not connected")
public class AlreadyConnected : Exception("already connected")
public class WelcomeTimeout : Exception("the server did not welcome the node in time")

/**
 * The app's end of the node WebSocket (`asyncapi.yaml`), as the reference node's `NodeSocket` and the iOS app's `NodeConnection` are:
 * `hello` and the manifest, her turns told as [events] as their frames come, tool calls answered by the tool handler, the heartbeat,
 * and connecting again (after 1 s, 2 s, 4 s... up to 30 s) with `hello.resumed` when the connection is lost.
 *
 * Its state is kept on one thread at a time (a dispatcher of parallelism 1), as an actor.
 *
 * @param url the node WebSocket ([JoiClient.nodeSocket]).
 * @param authorizer the `Authorization` header of each try (an access token that ended is made again: [JoiClient.authorization]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
public class NodeConnection(
    private val url: URI,
    private val hello: Hello,
    private var manifest: Manifest,
    private val options: Options = Options(),
    private val authorizer: suspend () -> String?,
    private val makeChannel: () -> FrameChannel = { OkHttpWebSocketChannel() },
) {
    public data class Options(
        /** What a second of the heartbeat is, in milliseconds (tests make it short). */
        val heartbeatUnit: Long = 1000,
        /** What a second of the wait before a new try is. */
        val retryUnit: Long = 1000,
        val maxRetrySeconds: Int = 30,
        val welcomeTimeout: Long = 15_000,
    )

    /** A frame of hers, with the ids it came with: `ref` is the turn it belongs to. */
    public data class Incoming(val id: String? = null, val ref: String? = null, val data: NodeFrameData)

    public sealed interface Event {
        /** A try to connect again begins. */
        public data object Connecting : Event

        /** The connection was lost: it connects again until it is back ([Reconnected]) or over ([Closed]). */
        public data class Disconnected(val code: Int, val reason: String) : Event

        /** The next try is in this many seconds. */
        public data class Retrying(val seconds: Int) : Event

        /** It is connected again (`hello` with `resumed`); a turn that ran when it was lost is lost. */
        public data class Reconnected(val welcome: Welcome) : Event

        /** Over for good: [close], or a close code after which it does not try again. */
        public data class Closed(val code: Int, val reason: String) : Event

        /** A frame of the server that is for the app (`ping`, `welcome` and `tool_call` are answered here; a type of a newer version is not told). */
        public data class Received(val incoming: Incoming) : Event
    }

    public companion object {
        /** The close codes after which it does not connect again: unauthorized, version, replaced, not found, revoked. */
        public val FINAL_CODES: Set<Int> = setOf(4001, 4002, 4003, 4004, 4009)

        internal fun encode(frame: Frame): String = JoiJson.encodeToString(Frame.serializer(), frame)
        internal fun decode(text: String): Frame = JoiJson.decodeFromString(Frame.serializer(), text)
    }

    private val output = Channel<Event>(Channel.UNLIMITED)

    /** What happens, in order; ends after [Event.Closed]. Collect it once. */
    public val events: Flow<Event> = output.receiveAsFlow()

    private val confined = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + confined)

    private var toolHandler: (suspend (ToolCall) -> ToolResult)? = null
    private var channel: FrameChannel? = null

    /** Each try to connect is a generation; what an older one says is ignored. */
    private var generation = 0
    private var endedGeneration = -1
    private var connected = false
    private var closing = false
    private var over = false
    private var attempting = false
    private var tries = 0
    private var lastHeard = System.nanoTime()
    private var turns = 0
    private var pings = 0
    private var readJob: Job? = null
    private var heartbeatJob: Job? = null
    private var retryJob: Job? = null

    /** What it knows of the connection it lost, told in the next hello. */
    private var serverStartedAt: String? = null
    private var lostAt: String? = null
    private var lostCode: Int? = null

    // ---------------------------------------------------------------- use

    /** Connects, and returns hers once the server welcomes it. Throws when it cannot (no try again: that is for a connection that was). */
    public suspend fun connect(): Welcome = withContext(confined) {
        if (over || connected) throw AlreadyConnected()
        open(hello, authorizer())
    }

    public suspend fun isConnected(): Boolean = withContext(confined) { connected }

    /** Answers the calls of her tools (`<node>__<tool>` are this node's tools in the manifest). */
    public suspend fun setToolHandler(handler: (suspend (ToolCall) -> ToolResult)?): Unit = withContext(confined) { toolHandler = handler }

    /** The user said something: returns the id of the turn her answer will refer to. */
    public suspend fun say(text: String, speak: Boolean? = null, reasoning: Boolean? = null, withEvents: Boolean? = null, images: List<String>? = null): String =
        withContext(confined) {
            turns += 1
            val id = "t$turns"
            sendNow(Frame.say(Say(text = text, speak = speak, reasoning = reasoning, withEvents = withEvents, images = images), id = id))
            id
        }

    /** Stops a turn of this node (null: the one that runs). */
    public suspend fun stop(turn: String? = null): Unit = send(Frame.stop(Stop(turn = turn)))

    /** Tells her where she is shown (the Looking Glass), as the server starts her turn about it. */
    public suspend fun display(lookingGlass: Boolean): Unit = send(Frame.display(Display(lookingGlass = lookingGlass)))

    /** The tools changed: sent at once when connected, and again after a reconnect. Give it a higher `version`. */
    public suspend fun setManifest(manifest: Manifest): Unit = withContext(confined) {
        this@NodeConnection.manifest = manifest
        if (connected) sendNow(Frame.manifest(manifest))
    }

    /** Sends any frame. */
    public suspend fun send(frame: Frame): Unit = withContext(confined) { sendNow(frame) }

    private suspend fun sendNow(frame: Frame) {
        val channel = channel
        if (!connected || channel == null) throw NotConnected()
        channel.send(encode(frame))
    }

    /** Tries to connect again now, without waiting for the next try (the user asked). Nothing when it is connected or over. */
    public suspend fun reconnectNow(): Unit = withContext(confined) {
        if (connected || closing || over || attempting || retryJob == null) return@withContext
        retryJob?.cancel()
        retryJob = null
        tries = 0
        scope.launch { attempt() }
    }

    /** Closes it for good. */
    public suspend fun close(): Unit = withContext(confined) {
        if (closing) return@withContext
        closing = true
        generation += 1
        retryJob?.cancel()
        readJob?.cancel()
        heartbeatJob?.cancel()
        connected = false
        val channel = channel
        this@NodeConnection.channel = null
        channel?.close(1000, "closed by the app")
        finish(1000, "closed by the app")
        scope.cancel()
    }

    // ---------------------------------------------------------------- connecting

    private suspend fun open(hello: Hello, authorization: String?): Welcome {
        generation += 1
        val gen = generation
        val channel = makeChannel()
        this.channel = channel
        try {
            channel.open(url, authorization)
            channel.send(encode(Frame.hello(hello, id = "hello")))
            val welcome = welcomed(channel)
            if (gen != generation || closing) throw ChannelClosed(1000, "closed")
            lastHeard = System.nanoTime()
            connected = true
            channel.send(encode(Frame.manifest(manifest)))
            serverStartedAt = welcome.serverStartedAt
            tries = 0
            readJob = scope.launch { read(channel, gen) }
            heartbeatJob = scope.launch { beat(gen, welcome.heartbeatSeconds.toInt()) }
            return welcome
        } catch (e: Throwable) {
            if (gen == generation) {
                this.channel = null
                connected = false
            }
            channel.close(1001, "no welcome")
            throw e
        }
    }

    /** Reads until the server's `welcome`; not in time, it is [WelcomeTimeout] (and the channel is closed). */
    private suspend fun welcomed(channel: FrameChannel): Welcome = try {
        withTimeout(options.welcomeTimeout) {
            var welcome: Welcome? = null
            while (welcome == null) {
                val frame = decode(channel.receive())
                // anything else before welcome is not for us (the server closes the connection when it refuses)
                welcome = (runCatching { frame.typedData() }.getOrNull() as? NodeFrameData.Welcome)?.data
            }
            welcome
        }
    } catch (e: TimeoutCancellationException) {
        channel.close(4008, "no welcome")
        throw WelcomeTimeout()
    }

    // ---------------------------------------------------------------- while connected

    private suspend fun read(channel: FrameChannel, gen: Int) {
        while (scope.isActive) {
            val text = try {
                channel.receive()
            } catch (closed: ChannelClosed) {
                ended(gen, closed.code, closed.reason)
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ended(gen, 1006, e.toString())
                return
            }
            received(text, gen)
        }
    }

    private fun received(text: String, gen: Int) {
        if (gen != generation) return
        val frame = runCatching { decode(text) }.getOrNull() ?: return
        lastHeard = System.nanoTime()
        val data = runCatching { frame.typedData() }.getOrNull() ?: return
        when (data) {
            // a type of a newer version is ignored; the tools of this node finish quickly, a long one would stop on tool_cancel
            is NodeFrameData.Unknown, is NodeFrameData.Welcome, is NodeFrameData.Pong, is NodeFrameData.ToolCancel -> Unit
            is NodeFrameData.Ping -> scope.launch { runCatching { sendNow(Frame.pong(ref = frame.id)) } }
            is NodeFrameData.ToolCall -> {
                val handler = toolHandler
                val call = data.data
                scope.launch {
                    val result = handler?.invoke(call) ?: ToolResult(callId = call.callId, ok = false, content = "This node has no tools", error = "unavailable")
                    runCatching { sendNow(Frame.toolResult(result)) }
                }
            }
            else -> output.trySend(Event.Received(Incoming(frame.id, frame.ref, data)))
        }
    }

    /** A ping now and then, and the end of a connection the server stopped answering on. */
    private suspend fun beat(gen: Int, seconds: Int) {
        val every = options.heartbeatUnit * maxOf(1, seconds / 2)
        val silent = options.heartbeatUnit * maxOf(2, seconds * 2)
        while (scope.isActive) {
            delay(every)
            if (gen != generation || !connected) return
            if ((System.nanoTime() - lastHeard) / 1_000_000 > silent) {
                val channel = channel
                ended(gen, 4008, "The server did not answer in time")
                channel?.close(4008, "silent")
                return
            }
            pings += 1
            runCatching { sendNow(Frame.ping(id = "ping-$pings")) }
        }
    }

    /** The connection of that generation ended (once; an older one's end is ignored). */
    private fun ended(gen: Int, code: Int, reason: String) {
        if (gen != generation || endedGeneration == gen) return
        endedGeneration = gen
        readJob?.cancel()
        heartbeatJob?.cancel()
        connected = false
        channel = null
        if (closing || code in FINAL_CODES) {
            finish(code, reason)
            return
        }
        lostAt = Instant.now().toString()
        lostCode = code
        output.trySend(Event.Disconnected(code, reason))
        scheduleRetry()
    }

    private fun finish(code: Int, reason: String) {
        if (over) return
        over = true
        output.trySend(Event.Closed(code, reason))
        output.close()
    }

    // ---------------------------------------------------------------- connecting again

    private fun scheduleRetry() {
        if (closing || over) return
        val seconds = minOf(options.maxRetrySeconds, 1 shl minOf(tries, 5))
        tries += 1
        output.trySend(Event.Retrying(seconds))
        val wait = options.retryUnit * seconds
        retryJob = scope.launch {
            delay(wait)
            attempt()
        }
    }

    /** A try to connect again: `hello` with what it knows of the connection it lost. */
    private suspend fun attempt() {
        if (closing || over || attempting) return
        attempting = true
        try {
            retryJob = null
            output.trySend(Event.Connecting)
            val again = hello.copy(resumed = true, resume = Resume(serverStartedAt = serverStartedAt, lostAt = lostAt, closeCode = lostCode?.toLong()))
            try {
                val welcome = open(again, authorizer())
                output.trySend(Event.Reconnected(welcome))
            } catch (closed: ChannelClosed) {
                if (closed.code in FINAL_CODES) finish(closed.code, closed.reason) else scheduleRetry()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                scheduleRetry()
            }
        } finally {
            attempting = false
        }
    }
}
