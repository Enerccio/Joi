package io.github.enerccio.joi.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** A copy of the client tests' fixtures (test source sets are not shared). Writes the files the server makes (`.joim`, `.joia`) the way `JoimFile` and `JoiaFile` in joi-protocol do, and CBOR for their metadata. */
object BodyFixtures {
    /** A map keeps its order: a list of pairs. */
    class Obj(vararg val members: Pair<String, Any?>)

    fun cbor(value: Any?): ByteArray {
        fun head(major: Int, n: Long): ByteArray = when {
            n < 24 -> byteArrayOf(((major shl 5) or n.toInt()).toByte())
            n < 256 -> byteArrayOf(((major shl 5) or 24).toByte(), n.toByte())
            n < 65536 -> byteArrayOf(((major shl 5) or 25).toByte(), (n shr 8).toByte(), n.toByte())
            else -> byteArrayOf(((major shl 5) or 26).toByte()) + be(n, 4)
        }
        return when (value) {
            is Boolean -> byteArrayOf(if (value) 0xF5.toByte() else 0xF4.toByte())
            is Int -> if (value >= 0) head(0, value.toLong()) else head(1, -1L - value)
            is Double -> byteArrayOf(0xFB.toByte()) + be(value.toRawBits(), 8)
            is String -> value.encodeToByteArray().let { head(3, it.size.toLong()) + it }
            is Obj -> value.members.fold(head(5, value.members.size.toLong())) { acc, (k, v) -> acc + cbor(k) + cbor(v) }
            is List<*> -> value.fold(head(4, value.size.toLong())) { acc, v -> acc + cbor(v) }
            else -> byteArrayOf(0xF6.toByte())
        }
    }

    fun be(value: Long, bytes: Int): ByteArray = ByteArray(bytes) { i -> (value shr ((bytes - 1 - i) * 8)).toByte() }

    fun sha(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun section(kind: String, data: ByteArray, hash: ByteArray? = null): ByteArray =
        kind.encodeToByteArray() + be(data.size.toLong(), 8) + (hash ?: sha(data)) + data

    fun joim(model: ByteArray, meta: Any = Obj("toggles" to emptyList<Any>()), extra: ByteArray = ByteArray(0), corrupt: Boolean = false): ByteArray =
        be(0x1DEA1A10, 4) + be(1, 2) + be(0, 2) + byteArrayOf(1) + section("META", cbor(meta)) + extra +
            section("VRM ", model, if (corrupt) ByteArray(32) else null)

    fun joia(clips: List<Pair<String, ByteArray>>, animations: List<Any>, extra: Boolean = false): ByteArray {
        val meta = Obj("animations" to animations, "clips" to clips.map { Obj("uuid" to it.first, "duration" to 1.5) })
        val out = ByteArrayOutputStream()
        out.write(be(0x1DEA1AC7, 4) + be(1, 2) + be(0, 2) + section("META", cbor(meta)))
        if (extra) out.write(section("XXXX", byteArrayOf(1, 2, 3)))
        for (clip in clips) out.write(section("VRMA", clip.second))
        return out.toByteArray()
    }

    fun temporaryFolder(): File = Files.createTempDirectory("joi-test-").toFile()

    fun hex(data: ByteArray): String = sha(data).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
