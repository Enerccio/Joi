package io.github.enerccio.joi.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.URI

/** The connection closed (or was lost): `code` is the WebSocket's close code, 1006 when there was none (the network). */
public class ChannelClosed(public val code: Int, public val reason: String = "") : Exception("closed $code $reason")

/** The text frames of a WebSocket, so that tests have no network and the connection's logic does not depend on OkHttp. */
public interface FrameChannel {
    /** Connects (the upgrade carries the `Authorization` header). Throws when it cannot. */
    public suspend fun open(url: URI, authorization: String?)
    public suspend fun send(text: String)

    /** The next text frame; throws [ChannelClosed] when the connection ends. */
    public suspend fun receive(): String
    public suspend fun close(code: Int, reason: String)
}

/** OkHttp's WebSocket as a [FrameChannel]. */
public class OkHttpWebSocketChannel(private val client: OkHttpClient = OkHttpClient()) : FrameChannel {
    private val incoming = Channel<String>(Channel.UNLIMITED)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var closed: ChannelClosed? = null

    override suspend fun open(url: URI, authorization: String?) {
        val opened = CompletableDeferred<Unit>()
        val request = Request.Builder().url(url.toString().replaceFirst("ws", "http")).apply {
            authorization?.let { header("Authorization", it) }
        }.build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                incoming.trySend(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                incoming.trySend(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                end(ChannelClosed(code, reason))
                webSocket.close(code.takeIf { it in 1000..4999 && it != 1005 && it != 1006 } ?: 1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end(ChannelClosed(code, reason))

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                // a refused upgrade (401...) is told by its status
                val failure = ChannelClosed(1006, response?.let { "HTTP ${it.code}" } ?: (t.message ?: "the network"))
                end(failure)
                opened.completeExceptionally(failure)
            }
        })
        opened.await()
    }

    private fun end(failure: ChannelClosed) {
        if (closed == null) closed = failure
        incoming.close(closed)
    }

    override suspend fun send(text: String) {
        val socket = socket ?: throw ChannelClosed(1006, "not open")
        if (!socket.send(text)) throw closed ?: ChannelClosed(1006, "not sent")
    }

    override suspend fun receive(): String = try {
        incoming.receive()
    } catch (e: ClosedReceiveChannelException) {
        throw closed ?: ChannelClosed(1006, "closed")
    }

    override suspend fun close(code: Int, reason: String) {
        socket?.close(code, reason.take(120))
        end(ChannelClosed(code, reason))
    }
}
