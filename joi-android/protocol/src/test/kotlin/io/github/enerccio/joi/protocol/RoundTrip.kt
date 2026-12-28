package io.github.enerccio.joi.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Decodes a sample of the server's JSON, encodes it again, and expects the same JSON (a null is a missing field). */
fun <T> roundTrip(serializer: KSerializer<T>, json: String) {
    val original = JoiJson.parseToJsonElement(json)
    val value = JoiJson.decodeFromString(serializer, json)
    val again: JsonElement = JoiJson.encodeToJsonElement(serializer, value)
    assertEquals(original.normalized(), again.normalized(), "${serializer.descriptor.serialName} came out different")
}

/** A frame of a type of this version has its data decoded as that type, not as `Unknown`. */
fun typedFrame(json: String) {
    val frame = JoiJson.decodeFromString(Frame.serializer(), json)
    assertFalse(frame.typedData() is NodeFrameData.Unknown, "the frame ${frame.type} is unknown")
}
