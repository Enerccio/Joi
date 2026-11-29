package io.github.enerccio.joi.client

import io.github.enerccio.joi.client.NodeConnection.Event
import io.github.enerccio.joi.protocol.Hello
import io.github.enerccio.joi.protocol.Manifest
import io.github.enerccio.joi.protocol.NodeFrameData
import io.github.enerccio.joi.protocol.NodePart
import io.github.enerccio.joi.protocol.TextDelta
import io.github.enerccio.joi.protocol.ToolResult
import io.github.enerccio.joi.protocol.typedData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NodeConnectionTest {
    private fun make(server: FakeServer): NodeConnection {
        val hello = Hello(protocol = "1.8", nodeId = "n1", name = "phone", kind = "phone", software = "joi-android 0.1", joi = "j1", parts = listOf(NodePart.TOOLS))
        return NodeConnection(
            URI("wss://joi.example.com/api/v1/node"), hello, Manifest(version = 1, os = "android", tools = emptyList()),
            NodeConnection.Options(heartbeatUnit = 10, retryUnit = 10, welcomeTimeout = 200),
            authorizer = { "Bearer joia_x" }, makeChannel = { server.makeChannel() },
        )
    }

    @Test fun connectingSaysHelloThenTheManifest() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val welcome = connection.connect()
        assertEquals("j1", welcome.joi.id)
        val channel = assertNotNull(server.connection(0))
        val manifest = assertNotNull(channel.sent("manifest"))
        assertEquals(listOf("hello", "manifest"), channel.sent.map { it.type })
        assertEquals("hello", channel.sent[0].id)
        val hello = (channel.sent[0].typedData() as NodeFrameData.Hello).data
        assertEquals("n1", hello.nodeId)
        assertNull(hello.resumed)
        assertEquals(JsonPrimitive("android"), manifest.data?.get("os"))
        assertEquals(listOf<String?>("Bearer joia_x"), server.authorizations.toList())
        assertTrue(connection.isConnected())
        connection.close()
    }

    @Test fun noWelcomeInTimeIsAFailure() = runBlocking<Unit> {
        val server = FakeServer().apply { welcomes = false }
        val connection = make(server)
        assertFailsWith<WelcomeTimeout> { connection.connect() }
        assertFalse(connection.isConnected())
    }

    @Test fun aPingIsAnsweredWithAPong() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        connection.connect()
        val channel = assertNotNull(server.connection(0))
        channel.push("""{"type":"ping","id":"p9"}""")
        assertEquals("p9", assertNotNull(channel.sent("pong")).ref)
        connection.close()
    }

    @Test fun whatTheUserSaysIsSentAndHerAnswerComesAsEvents() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        val channel = assertNotNull(server.connection(0))
        assertEquals("t1", connection.say("Hi", speak = false))
        val say = assertNotNull(channel.sent("say"))
        assertEquals("t1", say.id)
        assertEquals("Hi", say.data?.get("text")?.jsonPrimitive?.content)
        channel.push("""{"type":"hologram","data":{"depth":3}}""") // a type of a newer version is not told
        channel.push("""{"type":"text","ref":"t1","data":{"delta":"Hel"}}""")
        channel.push("""{"type":"done","ref":"t1","data":{"messageId":"m1"}}""")
        val first = assertNotNull(log.next { it is Event.Received }) as Event.Received
        assertEquals("t1", first.incoming.ref)
        assertEquals(NodeFrameData.Text(TextDelta(delta = "Hel")), first.incoming.data)
        val done = assertNotNull(log.next(after = 1) { it is Event.Received }) as Event.Received
        assertTrue(done.incoming.data is NodeFrameData.Done)
        connection.close()
    }

    @Test fun aCallOfAToolIsAnsweredByTheHandler() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        connection.setToolHandler { call -> ToolResult(callId = call.callId, ok = true, content = "read ${call.arguments["path"]?.jsonPrimitive?.content}") }
        connection.connect()
        val channel = assertNotNull(server.connection(0))
        channel.push("""{"type":"tool_call","data":{"callId":"c1","tool":"read_file","arguments":{"path":"a.md"},"timeoutSeconds":60}}""")
        val result = assertNotNull(channel.sent("tool_result"))
        assertEquals("c1", result.data?.get("callId")?.jsonPrimitive?.content)
        assertEquals("read a.md", result.data?.get("content")?.jsonPrimitive?.content)
        connection.close()
    }

    @Test fun withoutAHandlerACallFails() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        connection.connect()
        val channel = assertNotNull(server.connection(0))
        channel.push("""{"type":"tool_call","data":{"callId":"c1","tool":"x","arguments":{},"timeoutSeconds":60}}""")
        val result = assertNotNull(channel.sent("tool_result"))
        assertEquals("false", result.data?.get("ok")?.jsonPrimitive?.content)
        assertEquals("unavailable", result.data?.get("error")?.jsonPrimitive?.content)
        connection.close()
    }

    @Test fun aLostConnectionIsMadeAgainTellingWhatWasLost() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        assertNotNull(server.connection(0)).drop(1006)
        assertNotNull(log.next { it is Event.Disconnected && it.code == 1006 })
        assertNotNull(log.next { it == Event.Retrying(1) })
        assertNotNull(log.next { it is Event.Reconnected })
        val second = assertNotNull(server.connection(1))
        val hello = (second.sent[0].typedData() as NodeFrameData.Hello).data
        assertEquals(true, hello.resumed)
        assertEquals(1006L, hello.resume?.closeCode)
        assertEquals("2026-11-22T09:00:00Z", hello.resume?.serverStartedAt)
        assertNotNull(hello.resume?.lostAt)
        assertNotNull(second.sent("manifest"))
        assertTrue(connection.isConnected())
        connection.close()
    }

    @Test fun aTryThatFailsIsTriedAgainLater() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        server.failOpens = 2
        assertNotNull(server.connection(0)).drop(1006)
        assertNotNull(log.next { it is Event.Reconnected })
        // the wait doubles with each try
        assertEquals(listOf(1, 2, 4), log.all.filterIsInstance<Event.Retrying>().map { it.seconds })
        connection.close()
    }

    @Test fun aCloseCodeOfRevokedIsTheEnd() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        assertNotNull(server.connection(0)).drop(4009, "revoked")
        assertEquals(Event.Closed(4009, "revoked"), log.next { it is Event.Closed })
        assertTrue(log.waitUntilFinished())
        assertEquals(1, server.connections.size) // it did not try again
        assertFailsWith<NotConnected> { connection.say("Hi") }
    }

    @Test fun aServerThatStopsAnsweringIsLeft() = runBlocking<Unit> {
        val server = FakeServer().apply { heartbeatSeconds = 1 }
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        assertNotNull(log.next { it is Event.Disconnected && it.code == 4008 })
        assertTrue(assertNotNull(server.connection(0)).sent.any { it.type == "ping" })
        assertNotNull(log.next { it is Event.Reconnected })
        connection.close()
    }

    @Test fun closingIsForGood() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        val log = EventLog(connection.events)
        connection.connect()
        connection.close()
        assertNotNull(log.next { it is Event.Closed && it.code == 1000 })
        assertEquals(1000, server.connections[0].closedWith?.first)
        assertFalse(connection.isConnected())
        assertFailsWith<NotConnected> { connection.say("Hi") }
    }

    @Test fun aChangedManifestIsSentAtOnce() = runBlocking<Unit> {
        val server = FakeServer()
        val connection = make(server)
        connection.connect()
        val channel = assertNotNull(server.connection(0))
        connection.setManifest(Manifest(version = 2, os = "android", tools = emptyList()))
        val manifests = channel.sent.filter { it.type == "manifest" }
        assertEquals(2, manifests.size)
        assertEquals("2", manifests[1].data?.get("version")?.jsonPrimitive?.content)
        connection.close()
    }
}
