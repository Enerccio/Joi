package io.github.enerccio.joi.client.body

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A small CBOR reader (RFC 8949) for the metadata of a `.joim` and a `.joia`: JSON as CBOR. A byte string is read as text, a tag is
 * read through, as `Cbor` in `joi-protocol` does. Maps with other keys than text are refused.
 */
public object Cbor {
    public class Failure(message: String) : Exception(message)

    /** Decodes one document; bytes after it are an error. */
    public fun decode(bytes: ByteArray): JsonElement {
        val reader = Reader(bytes)
        val value = reader.read(0)
        if (reader.position != bytes.size) throw Failure("bytes after the CBOR document")
        return value
    }

    private class Reader(val bytes: ByteArray) {
        var position = 0

        fun byte(): Int {
            if (position >= bytes.size) throw Failure("the CBOR ends too soon")
            return bytes[position++].toInt() and 0xff
        }

        fun take(count: Long): ByteArray {
            if (count < 0 || position + count > bytes.size) throw Failure("the CBOR ends too soon")
            val out = bytes.copyOfRange(position, position + count.toInt())
            position += count.toInt()
            return out
        }

        private fun number(count: Int): ULong = take(count.toLong()).fold(0UL) { acc, b -> (acc shl 8) or (b.toInt() and 0xff).toULong() }

        /** The argument of a head, null for an indefinite length. */
        fun unsigned(info: Int): ULong? = when (info) {
            in 0..23 -> info.toULong()
            24 -> byte().toULong()
            25 -> number(2)
            26 -> number(4)
            27 -> number(8)
            31 -> null
            else -> throw Failure("a damaged CBOR head")
        }

        fun read(depth: Int): JsonElement {
            if (depth >= 64) throw Failure("the CBOR is nested too deep")
            val head = byte()
            val major = head shr 5
            val info = head and 31
            return when (major) {
                0 -> {
                    val value = unsigned(info) ?: throw Failure("a damaged CBOR head")
                    if (value > Long.MAX_VALUE.toULong()) JsonPrimitive(value.toDouble()) else JsonPrimitive(value.toLong())
                }
                1 -> {
                    val value = unsigned(info) ?: throw Failure("a damaged CBOR head")
                    if (value > Long.MAX_VALUE.toULong()) JsonPrimitive(-1.0 - value.toDouble()) else JsonPrimitive(-1 - value.toLong())
                }
                2, 3 -> JsonPrimitive(text(info, major))
                4 -> {
                    val items = mutableListOf<JsonElement>()
                    val count = unsigned(info)
                    if (count != null) {
                        if (count > bytes.size.toULong()) throw Failure("the CBOR ends too soon")
                        repeat(count.toInt()) { items.add(read(depth + 1)) }
                    } else {
                        while (!stop()) items.add(read(depth + 1))
                    }
                    JsonArray(items)
                }
                5 -> {
                    val members = LinkedHashMap<String, JsonElement>()
                    fun member() {
                        val key = read(depth + 1)
                        if (key !is JsonPrimitive || !key.isString) throw Failure("a map key that is not text")
                        members[key.content] = read(depth + 1)
                    }
                    val count = unsigned(info)
                    if (count != null) {
                        if (count > bytes.size.toULong()) throw Failure("the CBOR ends too soon")
                        repeat(count.toInt()) { member() }
                    } else {
                        while (!stop()) member()
                    }
                    JsonObject(members)
                }
                6 -> {
                    unsigned(info)
                    read(depth + 1)
                }
                else -> when (info) {
                    20 -> JsonPrimitive(false)
                    21 -> JsonPrimitive(true)
                    22, 23 -> JsonNull
                    25 -> JsonPrimitive(half(number(2).toInt()))
                    26 -> JsonPrimitive(Float.fromBits(number(4).toInt()).toDouble())
                    27 -> JsonPrimitive(Double.fromBits(number(8).toLong()))
                    else -> throw Failure("a CBOR value that is not JSON")
                }
            }
        }

        /** The break of an indefinite item, consumed when it is next. */
        fun stop(): Boolean {
            if (position >= bytes.size) throw Failure("the CBOR ends too soon")
            if ((bytes[position].toInt() and 0xff) == 0xFF) {
                position++
                return true
            }
            return false
        }

        fun text(info: Int, major: Int): String {
            val length = unsigned(info)
            if (length != null) {
                if (length > bytes.size.toULong()) throw Failure("the CBOR ends too soon")
                return take(length.toLong()).decodeToString()
            }
            val out = java.io.ByteArrayOutputStream()
            while (!stop()) {
                val head = byte()
                val part = if (head shr 5 == major) unsigned(head and 31) else null
                if (part == null) throw Failure("a damaged CBOR string")
                if (part > bytes.size.toULong()) throw Failure("the CBOR ends too soon")
                out.write(take(part.toLong()))
            }
            return out.toByteArray().decodeToString()
        }

        /** An IEEE 754 half-precision float. */
        private fun half(bits: Int): Double {
            val sign = if (bits and 0x8000 != 0) -1.0 else 1.0
            val exponent = (bits shr 10) and 0x1f
            val fraction = bits and 0x3ff
            return sign * when (exponent) {
                0 -> fraction * Math.pow(2.0, -24.0)
                31 -> if (fraction == 0) Double.POSITIVE_INFINITY else Double.NaN
                else -> (1 + fraction / 1024.0) * Math.pow(2.0, exponent - 15.0)
            }
        }
    }
}
