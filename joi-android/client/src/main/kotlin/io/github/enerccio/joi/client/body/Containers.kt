package io.github.enerccio.joi.client.body

import io.github.enerccio.joi.protocol.JoiJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** What reading a `.joim` or a `.joia` can fail on. */
public class ContainerError(message: String) : Exception(message)

/**
 * The sections of a `.joim` / `.joia` (`joim.md`, `joia.md` in joi-protocol): kind (4 ASCII), length (u64), SHA-256 (32), data; numbers
 * big-endian. Read as a stream: a section's data is hashed as it is copied, never whole in memory (a model is hundreds of megabytes).
 *
 * @param profile whether a byte of profile follows the version (a `.joim` has one, a `.joia` not).
 */
internal class SectionStream(file: File, magic: Int, name: String, supportedMajor: Int, profile: Boolean) : AutoCloseable {
    class Head(val kind: String, val length: Long, val hash: ByteArray)

    private val input = DataInputStream(file.inputStream().buffered(FileHash.BLOCK))
    val major: Int
    val minor: Int
    val profile: Int?

    init {
        try {
            val head = exactly(if (profile) 9 else 8, name, first = true)
            val read = ((head[0].toInt() and 0xff) shl 24) or ((head[1].toInt() and 0xff) shl 16) or ((head[2].toInt() and 0xff) shl 8) or (head[3].toInt() and 0xff)
            if (read != magic) throw ContainerError("not a $name")
            major = ((head[4].toInt() and 0xff) shl 8) or (head[5].toInt() and 0xff)
            minor = ((head[6].toInt() and 0xff) shl 8) or (head[7].toInt() and 0xff)
            if (major > supportedMajor) throw ContainerError("the file is of a newer format ($major.$minor): update Joi to read it")
            this.profile = if (profile) head[8].toInt() and 0xff else null
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    override fun close() = input.close()

    private fun exactly(count: Int, name: String, first: Boolean = false): ByteArray {
        val out = ByteArray(count)
        var done = 0
        while (done < count) {
            val n = input.read(out, done, count - done)
            if (n < 0) throw ContainerError(if (first && done < 4) "not a $name" else "the $name ends too soon")
            done += n
        }
        return out
    }

    /** The next section's head, null at the end of the file. */
    fun next(): Head? {
        val first = input.read()
        if (first < 0) return null
        val rest = exactly(3 + 8 + 32, "file")
        val kind = (byteArrayOf(first.toByte()) + rest.copyOfRange(0, 3)).decodeToString()
        var length = 0L
        for (i in 3 until 11) length = (length shl 8) or (rest[i].toLong() and 0xff)
        if (length < 0) throw ContainerError("a damaged section: $kind")
        return Head(kind, length, rest.copyOfRange(11, 43))
    }

    /** A section that is small (the metadata), whole and checked. */
    fun data(head: Head, limit: Long = 64L * 1024 * 1024): ByteArray {
        if (head.length > limit) throw ContainerError("the section ${head.kind} is too large")
        val bytes = exactly(head.length.toInt(), "file")
        if (!MessageDigest.getInstance("SHA-256").digest(bytes).contentEquals(head.hash)) {
            throw ContainerError("the section ${head.kind} is damaged (its hash differs)")
        }
        return bytes
    }

    /** A section copied into a file, checked as it goes; a damaged one leaves no file. */
    fun copy(head: Head, destination: File) {
        destination.delete()
        var good = false
        try {
            destination.outputStream().use { out ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(FileHash.BLOCK)
                var left = head.length
                while (left > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) throw ContainerError("the section ${head.kind} ends too soon")
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                    left -= n
                }
                if (!digest.digest().contentEquals(head.hash)) throw ContainerError("the section ${head.kind} is damaged (its hash differs)")
            }
            good = true
        } finally {
            if (!good) destination.delete()
        }
    }

    fun skip(head: Head) {
        var left = head.length
        while (left > 0) {
            val n = input.skip(left)
            if (n <= 0) {
                if (input.read() < 0) throw ContainerError("the section ${head.kind} ends too soon")
                left--
            } else {
                left -= n
            }
        }
    }
}

/** A `.joim`: a model with what was decided on it. Only its VRM is of use to the app (the toggles come from the server's `BodyInfo`). */
public object JoimFile {
    public const val MAGIC: Int = 0x1DEA1A10
    public const val SUPPORTED_MAJOR: Int = 1

    public class Contents(public val meta: JsonElement?, public val hasModel: Boolean)

    /** Reads the file; its model is copied into `model` (checked against its hash). */
    public fun read(file: File, model: File): Contents = SectionStream(file, MAGIC, "Joi model file", SUPPORTED_MAJOR, profile = true).use { stream ->
        var meta: JsonElement? = null
        var hasModel = false
        while (true) {
            val head = stream.next() ?: break
            when {
                head.kind == "META" -> meta = Cbor.decode(stream.data(head))
                head.kind == "VRM " && !hasModel -> {
                    stream.copy(head, model)
                    hasModel = true
                }
                else -> stream.skip(head)
            }
        }
        Contents(meta, hasModel)
    }
}

/** One step of an animation: a clip, played by itself, as `joia.md` says. */
@Serializable
public data class JoiaStep(
    val clip: String,
    val loop: Boolean? = null,
    val speed: Double? = null,
    val inPlace: Boolean? = null,
    val reverse: Boolean? = null,
    /** A unit quaternion `[x, y, z, w]`. */
    val rotation: List<Double>? = null,
    /** An offset `[x, y, z]` in metres, in the model's space, after the rotation. */
    val translation: List<Double>? = null,
    /** Seconds of crossfade from the step before. */
    val blend: Double? = null,
)

@Serializable
public data class JoiaAnimation(
    val uuid: String,
    val name: String? = null,
    val loop: Boolean? = null,
    val steps: List<JoiaStep>? = null,
    /** How her eyes are while it plays: `closed`, `half` or `wide`; none for her own. */
    val eyes: String? = null,
    /** The face it shows: `happy`, `sad`, `angry`, `relaxed` or `surprised`; none for her mood's. */
    val expression: String? = null,
)

@Serializable
public data class JoiaClip(
    val uuid: String,
    val name: String? = null,
    /** Seconds. */
    val duration: Double? = null,
)

/** A `.joia`: animations with their clips. */
public object JoiaFile {
    public const val MAGIC: Int = 0x1DEA1AC7
    public const val SUPPORTED_MAJOR: Int = 1

    public data class Contents(val animations: List<JoiaAnimation>, val clips: List<JoiaClip>)

    /** Reads the file; the clip with the index (the order of the metadata) is copied to the file `clipFile` gives for it, or skipped for null. */
    public fun read(file: File, clipFile: (Int, JoiaClip) -> File?): Contents =
        SectionStream(file, MAGIC, "Joi animations file", SUPPORTED_MAJOR, profile = false).use { stream ->
            var animations = emptyList<JoiaAnimation>()
            var clips = emptyList<JoiaClip>()
            var haveMeta = false
            var index = 0
            while (true) {
                val head = stream.next() ?: break
                when {
                    head.kind == "META" && !haveMeta -> {
                        val meta = Cbor.decode(stream.data(head)) as? JsonObject ?: throw ContainerError("the metadata is not an object")
                        animations = meta["animations"].takeUnless { it == null || it == JsonNull }
                            ?.let { JoiJson.decodeFromJsonElement(ListSerializer(JoiaAnimation.serializer()), it) } ?: emptyList()
                        clips = meta["clips"].takeUnless { it == null || it == JsonNull }
                            ?.let { JoiJson.decodeFromJsonElement(ListSerializer(JoiaClip.serializer()), it) } ?: emptyList()
                        haveMeta = true
                    }
                    head.kind == "VRMA" -> {
                        if (!haveMeta) throw ContainerError("a clip before the metadata")
                        if (index >= clips.size) throw ContainerError("more clips than the metadata names")
                        val destination = clipFile(index, clips[index])
                        if (destination != null) stream.copy(head, destination) else stream.skip(head)
                        index++
                    }
                    else -> stream.skip(head)
                }
            }
            if (!haveMeta) throw ContainerError("the file has no metadata")
            if (index != clips.size) throw ContainerError("fewer clips than the metadata names")
            Contents(animations, clips)
        }
}
