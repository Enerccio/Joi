package io.github.enerccio.joi.app.body

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.enerccio.joi.app.core.describe
import io.github.enerccio.joi.client.JoiClient
import io.github.enerccio.joi.protocol.BodyInfo
import io.github.enerccio.joi.protocol.BodyOutfit
import io.github.enerccio.joi.protocol.BodyPart
import io.github.enerccio.joi.protocol.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** What loading her body needs of the server, so that its tests have none. */
interface BodySource {
    suspend fun body(joi: String): BodyInfo?
    suspend fun download(file: Download, cache: File): File
}

class ClientBodySource(private val client: JoiClient) : BodySource {
    override suspend fun body(joi: String) = client.body(joi)
    override suspend fun download(file: Download, cache: File) = client.download(file, cache)
}

/** Her body in the app: loaded from the server (her `.joim` and `.joia`, downloaded once and kept by their hashes), unpacked, and shown by the renderer page through the [bridge]. */
class AvatarModel(
    private val scope: CoroutineScope,
    private val cache: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    sealed interface Status {
        data class Loading(val what: String) : Status
        /** Her body is shown. */
        data object Shown : Status
        /** She has no body (a model was not chosen for her). */
        data object None : Status
        data class Failed(val why: String) : Status
    }

    var status: Status by mutableStateOf(Status.Loading("Looking for her body"))
        private set
    /** Whether the page has drawn her model (it takes a moment after it is shown: the model is decoded in the page). */
    var drawn by mutableStateOf(false)
        private set
    /** The parts of her body that can be switched, each in the state it is in. */
    var parts: List<BodyPart> by mutableStateOf(emptyList())
        private set
    /** Her outfits, the one she wears in this node's profile marked `worn` (since 1.12). */
    var outfits: List<BodyOutfit> by mutableStateOf(emptyList())
        private set
    val bridge = RendererBridge(scope)
    private var loading: Job? = null
    /** What is shown now (the hashes of her model's and animations' files): the same again is not shown again, only her toggles are set. */
    private var shownFiles: List<String?> = emptyList()

    init {
        bridge.onDrawn = { drawn = it }
    }

    /** Loads her body, and again when it changed (the server told). One load at a time: a new one ends the one before. */
    fun load(source: BodySource, joi: String) {
        loading?.cancel()
        loading = scope.launch { run(source, joi) }
    }

    /** For tests: waits for the load. */
    suspend fun loaded() {
        loading?.join()
    }

    private suspend fun run(source: BodySource, joi: String) {
        try {
            val info = source.body(joi)
            val joim = info?.model?.joim
            if (info == null || joim == null) {
                bridge.show(BodyFiles.NONE)
                drawn = false
                parts = emptyList()
                outfits = emptyList()
                shownFiles = emptyList()
                status = Status.None
                return
            }
            parts = info.parts
            outfits = info.outfits ?: emptyList()
            val files = listOf(joim.sha256, info.animations.joia?.sha256)
            if (status == Status.Shown && files == shownFiles) {
                // the same files: what changed is her parts and her toggles
                bridge.setToggles(info.toggles ?: emptyList())
                bridge.setColors(info.colors ?: emptyList())
                return
            }
            status = Status.Loading("Downloading her model (${size(joim.size)})")
            val joimFile = source.download(joim, cache)
            var joiaFile: File? = null
            info.animations.joia?.let {
                status = Status.Loading("Downloading her animations (${size(it.size)})")
                joiaFile = source.download(it, cache)
            }
            scope.ensureActive()
            status = Status.Loading("Unpacking")
            val joia = joiaFile
            val unpacked = withContext(io) { BodyFiles.unpack(joimFile, joia, cache) }
            // what she wore before is no longer needed
            val keep = listOfNotNull(joimFile, joia).flatMap { listOf(it.name, BodyFiles.stem(it)) }.toSet()
            withContext(io) { BodyFiles.clean(cache, keep) }
            bridge.show(unpacked)
            bridge.setToggles(info.toggles ?: emptyList())
            bridge.setColors(info.colors ?: emptyList())
            shownFiles = files
            status = Status.Shown
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = Status.Failed(describe(e))
        }
    }

    companion object {
        fun size(bytes: Long): String = when {
            bytes >= 1_000_000_000 -> String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)
            bytes >= 1_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1e6)
            bytes >= 1_000 -> String.format(Locale.ROOT, "%d KB", bytes / 1000)
            else -> "$bytes bytes"
        }
    }
}
