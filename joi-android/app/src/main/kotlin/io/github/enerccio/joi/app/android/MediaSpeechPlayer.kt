package io.github.enerccio.joi.app.android

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.app.core.SpeechPlaying
import io.github.enerccio.joi.protocol.AudioChunk
import java.io.File

/**
 * Plays the pieces of her speech one after the other as they come (the server renders the next while one plays). Each piece is a small
 * file (wav or mp3) written to the cache and played by a `MediaPlayer`; her mouth is told through the bridge (the page reads it from the
 * same bytes). Called on the main thread.
 */
class MediaSpeechPlayer(private val folder: File, private val bridge: RendererBridge?) : SpeechPlaying {
    private val queue = ArrayDeque<Pair<Int, File>>()
    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private var numbers = 0
    override var onFinished: (() -> Unit)? = null

    init {
        folder.mkdirs()
        folder.listFiles()?.forEach { it.delete() }
    }

    override fun enqueue(chunk: AudioChunk) {
        numbers += 1
        val ext = if (chunk.mimeType.contains("wav")) "wav" else if (chunk.mimeType.contains("ogg")) "ogg" else "mp3"
        val file = File(folder, "piece-$numbers.$ext")
        file.writeBytes(chunk.data)
        queue.addLast(numbers to file)
        bridge?.speech(numbers, chunk)
        if (player == null) playNext()
    }

    /** Barge-in: what she was saying is dropped. */
    override fun stop() {
        queue.forEach { it.second.delete() }
        queue.clear()
        release()
        bridge?.speechStopped()
    }

    private fun release() {
        player?.let {
            it.setOnCompletionListener(null)
            runCatching { it.stop() }
            it.release()
        }
        player = null
        playingFile?.delete()
        playingFile = null
    }

    private fun playNext() {
        val wasPlaying = player != null
        release()
        val next = queue.removeFirstOrNull()
        if (next == null) {
            if (wasPlaying) {
                bridge?.speechStopped()
                onFinished?.invoke()
            }
            return
        }
        val (number, file) = next
        try {
            val media = MediaPlayer()
            media.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            media.setDataSource(file.path)
            media.setOnCompletionListener { playNext() }
            media.setOnErrorListener { _, what, extra ->
                Log.w("joi", "a piece of her speech could not play ($what, $extra)")
                playNext()
                true
            }
            media.prepare()
            player = media
            playingFile = file
            media.start()
            bridge?.speechStarted(number)
        } catch (e: Exception) {
            Log.w("joi", "a piece of her speech could not play", e)
            file.delete()
            playNext() // a piece that cannot be played is skipped
        }
    }
}
