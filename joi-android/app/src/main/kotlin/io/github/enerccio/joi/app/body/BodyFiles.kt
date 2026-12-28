package io.github.enerccio.joi.app.body

import io.github.enerccio.joi.client.body.ContainerError
import io.github.enerccio.joi.client.body.JoiaAnimation
import io.github.enerccio.joi.client.body.JoiaFile
import io.github.enerccio.joi.client.body.JoimFile
import java.io.File

/**
 * Her body as the renderer reads it: the VRM out of her `.joim` and the clips out of her `.joia`, unpacked once into a folder of the cache
 * named by the files' hashes, with the animations of the `.joia`. Either file may be missing (no model, or no animations).
 */
data class BodyFiles(
    val model: File? = null,
    val animations: Map<String, JoiaAnimation> = emptyMap(),
    val clips: Map<String, File> = emptyMap(),
    /** A clip's length in seconds by its uuid, for the clips that say it. */
    val lengths: Map<String, Double> = emptyMap(),
) {
    companion object {
        /** No body: the renderer shows nothing. */
        val NONE = BodyFiles()

        private const val DONE = ".unpacked"

        /** Unpacks her files into `cache` (left as they are when an earlier run unpacked them). */
        fun unpack(joim: File?, joia: File?, cache: File): BodyFiles {
            var model: File? = null
            if (joim != null) {
                val dir = File(cache, stem(joim))
                model = File(dir, "model.vrm")
                if (!File(dir, DONE).exists()) {
                    dir.mkdirs()
                    if (!JoimFile.read(joim, model).hasModel) throw ContainerError("her model's file holds no model")
                    File(dir, DONE).createNewFile()
                }
            }
            val animations = mutableMapOf<String, JoiaAnimation>()
            val clips = mutableMapOf<String, File>()
            val lengths = mutableMapOf<String, Double>()
            if (joia != null) {
                val dir = File(cache, stem(joia))
                val unpacked = File(dir, DONE).exists()
                dir.mkdirs()
                val contents = JoiaFile.read(joia) { index, _ -> if (unpacked) null else File(dir, "$index.vrma") }
                contents.clips.forEachIndexed { index, clip ->
                    clips[clip.uuid] = File(dir, "$index.vrma")
                    clip.duration?.let { lengths[clip.uuid] = it }
                }
                contents.animations.forEach { animations[it.uuid] = it }
                if (!unpacked) File(dir, DONE).createNewFile()
            }
            return BodyFiles(model, animations, clips, lengths)
        }

        /** `<hash>.joim` is unpacked into `<hash>-joim`. */
        fun stem(file: File): String = file.nameWithoutExtension + "-" + file.extension.ifEmpty { "bin" }

        /** The files that are not of the bodies kept, deleted: the cache holds hashes of what she wore before. */
        fun clean(cache: File, keep: Set<String>) {
            for (file in cache.listFiles() ?: return) {
                val name = file.name
                if (name !in keep && (name.endsWith("-joim") || name.endsWith("-joia") || name.endsWith(".joim") || name.endsWith(".joia"))) {
                    file.deleteRecursively()
                }
            }
        }
    }
}

/** Her files for the web view's loader, which asks from threads of its own. */
class BodyFilesBox {
    @Volatile private var files = BodyFiles.NONE

    fun set(files: BodyFiles) {
        this.files = files
    }

    /** The file a path of the renderer's body names: `body/model.vrm`, `body/clip/<uuid>.vrma`; null for none. */
    fun file(path: String): File? {
        val files = files
        if (path == "body/model.vrm") return files.model
        if (path.startsWith("body/clip/") && path.endsWith(".vrma")) {
            return files.clips[path.removePrefix("body/clip/").removeSuffix(".vrma")]
        }
        return null
    }
}
