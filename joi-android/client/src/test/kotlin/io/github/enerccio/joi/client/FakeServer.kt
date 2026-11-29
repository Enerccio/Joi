package io.github.enerccio.joi.client

import io.github.enerccio.joi.protocol.Frame
import io.github.enerccio.joi.protocol.JoiJson
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Collections

/** The server's end of the connections a [NodeConnection] makes, scripted by the tests. It welcomes a hello by itself (unless told not to). */
class FakeServer {
    private val channels = Collections.synchronizedList(mutableListOf<FakeChannel>())
    /** The next tries to open fail with this many errors of the network. */
    @Volatile var failOpens = 0
    @Volatile var welcomes = true
    @Volatile var heartbeatSeconds = 30
    @Volatile var serverStartedAt: String? = "2026-11-22T09:00:00Z"
    val authorizations: MutableList<String?> = Collections.synchronizedList(mutableListOf())

    fun makeChannel(): FakeChannel = FakeChannel(this).also { channels.add(it) }

    val connections: List<FakeChannel> get() = synchronized(channels) { channels.toList() }

    @Synchronized fun opened(authorization: String?): Boolean {
        authorizations.add(authorization)
        if (failOpens > 0) {
            failOpens--
            return false
        }
        return true
    }

    /** The nth connection, waiting until it is made. */
    suspend fun connection(n: Int, timeout: Long = 3000): FakeChannel? = waitFor(timeout) { connections.getOrNull(n) }

    val welcome: String
        get() {
            val started = serverStartedAt?.let { ""","serverStartedAt":"$it"""" } ?: ""
            return """{"type":"welcome","ref":"hello","data":{"protocol":"1.8","server":"joi-server","version":"0.1.0","session":"s1","joi":{"id":"j1","name":"Joi"},"heartbeatSeconds":$heartbeatSeconds$started}}"""
        }
}

suspend fun <T> waitFor(timeout: Long = 3000, find: () -> T?): T? {
    val end = System.currentTimeMillis() + timeout
    while (System.currentTimeMillis() < end) {
        find()?.let { return it }
        delay(5)
    }
    return null
}

class FakeChannel(private val server: FakeServer) : FrameChannel {
    private val frames = Collections.synchronizedList(mutableListOf<Frame>())
    @Volatile var closedWith: Pair<Int, String>? = null
    private val incoming = Channel<String>(Channel.UNLIMITED)

    override suspend fun open(url: URI, authorization: String?) {
        if (!server.opened(authorization)) throw ChannelClosed(1006, "no network")
    }

    override suspend fun send(text: String) {
        val frame = JoiJson.decodeFromString(Frame.serializer(), text)
        frames.add(frame)
        if (frame.type == "hello" && server.welcomes) incoming.trySend(server.welcome)
    }

    override suspend fun receive(): String = incoming.receive()

    override suspend fun close(code: Int, reason: String) {
        closedWith = code to reason
        incoming.close(ChannelClosed(code, reason))
    }

    // the server's end

    fun push(json: String) {
        incoming.trySend(json)
    }

    /** The connection ends: the network (1006) or a close code of the server. */
    fun drop(code: Int = 1006, reason: String = "lost") {
        incoming.close(ChannelClosed(code, reason))
    }

    val sent: List<Frame> get() = synchronized(frames) { frames.toList() }

    /** The first frame of this type that was sent, waiting for it. */
    suspend fun sent(type: String, timeout: Long = 3000): Frame? = waitFor(timeout) { sent.firstOrNull { it.type == type } }
}

/** What a connection told, collected as it comes. */
class EventLog(events: Flow<NodeConnection.Event>) {
    private val collected = Collections.synchronizedList(mutableListOf<NodeConnection.Event>())
    @Volatile var finished = false
        private set

    init {
        CoroutineScope(Dispatchers.Default).launch {
            events.collect { collected.add(it) }
            finished = true
        }
    }

    val all: List<NodeConnection.Event> get() = synchronized(collected) { collected.toList() }

    /** The first event after `after` events that matches, waiting for it. */
    suspend fun next(after: Int = 0, timeout: Long = 3000, matches: (NodeConnection.Event) -> Boolean): NodeConnection.Event? =
        waitFor(timeout) { all.drop(after).firstOrNull(matches) }

    suspend fun waitUntilFinished(timeout: Long = 3000): Boolean = waitFor(timeout) { if (finished) true else null } == true
}
