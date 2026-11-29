package io.github.enerccio.joi.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Base64

/** A frame of a type that carries data came without it. */
public class MissingFrameData(public val type: String) : SerializationException("the frame $type has no data")

/**
 * The JSON of the protocol: a field this version does not know is ignored (minor versions only add things), a null is not written
 * (the protocol takes a missing field and a null one alike), dates are ISO 8601 with fractional seconds or without, binary is Base64.
 */
public val JoiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

/** An ISO 8601 date-time as an [Instant]: written with fractions only when it has them. */
public object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return try {
            DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(text, Instant::from)
        } catch (e: DateTimeParseException) {
            throw SerializationException("not an ISO 8601 date: $text", e)
        }
    }

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeString(DateTimeFormatter.ISO_INSTANT.format(value))
    }
}

/** Binary as Base64. */
public object Base64Serializer : KSerializer<ByteArray> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Base64", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ByteArray = Base64.getDecoder().decode(decoder.decodeString())

    override fun serialize(encoder: Encoder, value: ByteArray) {
        encoder.encodeString(Base64.getEncoder().encodeToString(value))
    }
}

/** The data of the frame as a type (what the generated `typedData()` does for each type of frame). */
internal fun <T> Frame.decodeData(serializer: KSerializer<T>): T {
    val data = data ?: throw MissingFrameData(type)
    return JoiJson.decodeFromJsonElement(serializer, data)
}

/** A value as the data of a frame. */
internal fun <T> encodeData(serializer: KSerializer<T>, value: T): JsonObject =
    JoiJson.encodeToJsonElement(serializer, value) as? JsonObject ?: throw SerializationException("not an object")

/** The same value without the object keys that are null, and numbers compared by value (`1` and `1.0` alike). */
public fun JsonElement.normalized(): JsonElement = when (this) {
    is JsonObject -> JsonObject(filterValues { it != JsonNull }.mapValues { it.value.normalized() })
    is JsonArray -> JsonArray(map { it.normalized() })
    is JsonPrimitive -> if (!isString && this != JsonNull && content.toDoubleOrNull() != null && content != "true" && content != "false") {
        JsonPrimitive(content.toDouble())
    } else {
        this
    }
}
