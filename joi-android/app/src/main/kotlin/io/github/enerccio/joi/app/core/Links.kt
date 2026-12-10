package io.github.enerccio.joi.app.core

import io.github.enerccio.joi.client.ChannelClosed
import io.github.enerccio.joi.client.JoiClient
import io.github.enerccio.joi.client.NodeConnection
import io.github.enerccio.joi.client.NotConnected
import io.github.enerccio.joi.client.ServerError
import io.github.enerccio.joi.client.WelcomeTimeout
import io.github.enerccio.joi.protocol.AudioChunk
import io.github.enerccio.joi.protocol.ChatHistory
import io.github.enerccio.joi.protocol.FileOffer
import io.github.enerccio.joi.protocol.Frame
import io.github.enerccio.joi.protocol.ImageUpload
import io.github.enerccio.joi.protocol.TaskInfo
import io.github.enerccio.joi.protocol.Welcome
import kotlinx.coroutines.flow.Flow
import java.io.File

/** What the chat needs of the node connection, so that its tests have no WebSocket. */
interface NodeLink {
    val events: Flow<NodeConnection.Event>
    suspend fun connect(): Welcome
    suspend fun say(text: String, speak: Boolean?, images: List<String>?): String
    suspend fun send(frame: Frame)
    suspend fun close()
}

class ConnectionLink(private val connection: NodeConnection) : NodeLink {
    override val events get() = connection.events
    override suspend fun connect() = connection.connect()
    override suspend fun say(text: String, speak: Boolean?, images: List<String>?) = connection.say(text, speak = speak, images = images)
    override suspend fun send(frame: Frame) = connection.send(frame)
    override suspend fun close() = connection.close()
}

/** Her history, images and tasks, so that the chat's tests have no server. */
interface HistorySource {
    suspend fun history(joi: String, limit: Int, before: String?): ChatHistory
    /** An image for her, streamed from `file`. */
    suspend fun uploadImage(joi: String, file: File): ImageUpload = throw ServerError(0, "no_images", "This source takes no images.")
    /** Allows a task of hers that waits; with `always` the tool from now on. */
    suspend fun approveTask(joi: String, task: String, always: Boolean): TaskInfo = throw ServerError(0, "no_tasks", "This source has no tasks.")
    /** Does not allow a task of hers that waits. */
    suspend fun denyTask(joi: String, task: String, reason: String?): TaskInfo = throw ServerError(0, "no_tasks", "This source has no tasks.")
    /** A file she offered, downloaded into a folder under [folder] (since 1.22). */
    suspend fun offeredFile(offer: FileOffer, folder: File): File = throw ServerError(0, "no_files", "This source has no files.")
}

class ClientHistory(private val client: JoiClient) : HistorySource {
    override suspend fun history(joi: String, limit: Int, before: String?) = client.history(joi, limit, before)
    override suspend fun uploadImage(joi: String, file: File) = client.uploadImage(joi, file)
    override suspend fun approveTask(joi: String, task: String, always: Boolean) = client.approveTask(joi, task, always)
    override suspend fun denyTask(joi: String, task: String, reason: String?) = client.denyTask(joi, task, reason)
    override suspend fun offeredFile(offer: FileOffer, folder: File) = client.offeredFile(offer, folder)
}

/** Plays her voice. */
interface SpeechPlaying {
    fun enqueue(chunk: AudioChunk)
    fun stop()
    /** Called when the last piece that was given has been played. */
    var onFinished: (() -> Unit)?
}

/** What the phone does with a photo before it sends it: upright, at most 1568 pixels, JPEG (a new file the caller deletes). */
fun interface ImagePreparing {
    fun prepare(file: File): File
}

/** An error as a line for the user. */
fun describe(error: Throwable): String = when (error) {
    is ServerError -> error.message
    is ChannelClosed -> error.reason.ifEmpty { "closed (${error.code})" }
    is NotConnected, is WelcomeTimeout -> "no connection"
    else -> error.message ?: error.toString()
}
