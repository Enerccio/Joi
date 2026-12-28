package io.github.enerccio.joi.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the samples do not cover: a newer server's values, dates, frames that are built and frames that are wrong. */
class HandWrittenTests {

    @Test fun anEnumValueOfANewerServerIsKept() {
        val tier = JoiJson.decodeFromString(ToolTier.serializer(), "\"telepathy\"")
        assertEquals(ToolTier("telepathy"), tier)
        assertFalse(tier.isKnown)
        assertEquals(ToolTier.ASK, JoiJson.decodeFromString(ToolTier.serializer(), "\"ask\""))
        assertTrue(ToolTier.ASK.isKnown)
        assertEquals("\"deny\"", JoiJson.encodeToString(ToolTier.serializer(), ToolTier.DENY))
    }

    @Test fun aFrameOfAnUnknownTypeIsKeptNotFailed() {
        val frame = JoiJson.decodeFromString(Frame.serializer(), """{"type": "hologram", "data": {"depth": 3}}""")
        assertFalse(frame.messageType.isKnown)
        assertEquals(NodeFrameData.Unknown("hologram", JsonObject(mapOf("depth" to JsonPrimitive(3)))), frame.typedData())
    }

    @Test fun aKnownFrameWithoutItsDataThrows() {
        val frame = JoiJson.decodeFromString(Frame.serializer(), """{"type": "say"}""")
        assertFailsWith<MissingFrameData> { frame.typedData() }
    }

    @Test fun pingHasNoData() {
        val frame = JoiJson.decodeFromString(Frame.serializer(), """{"type": "ping", "id": "p1"}""")
        assertEquals(NodeFrameData.Ping, frame.typedData())
        assertEquals("p1", Frame.pong(ref = "p1").ref)
    }

    @Test fun aBuiltFrameCarriesItsDataAndComesBackTyped() {
        val frame = Frame.say(Say(text = "Hi", speak = false), id = "t1")
        assertEquals("say", frame.type)
        assertEquals("""{"type":"say","id":"t1","data":{"text":"Hi","speak":false}}""", JoiJson.encodeToString(Frame.serializer(), frame))
        assertEquals(NodeFrameData.Say(Say(text = "Hi", speak = false)), frame.typedData())
    }

    @Test fun datesWithAndWithoutFractionsKeepTheirForm() {
        roundTrip(ChatEntry.serializer(), """{"id":"m1","sentAt":"2026-11-18T19:00:00Z","type":"user"}""")
        roundTrip(ChatEntry.serializer(), """{"id":"m1","sentAt":"2026-11-18T19:00:00.250Z","type":"user"}""")
    }

    @Test fun theVersionIsTheServers() {
        assertTrue(JoiProtocolInfo.VERSION.startsWith("1."))
        assertEquals("/api/v1/node", JoiProtocolInfo.NODE)
    }
}
