package io.github.enerccio.joi.client

import io.github.enerccio.joi.protocol.Hello
import io.github.enerccio.joi.protocol.JoiProtocolInfo
import io.github.enerccio.joi.protocol.Manifest
import io.github.enerccio.joi.protocol.NodePart
import io.github.enerccio.joi.protocol.ToolDefinition
import io.github.enerccio.joi.protocol.ToolTier
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Against a real server: `JOI_TEST_SERVER=http://127.0.0.1:8091 ./gradlew :client:test` (a server with `joi.api.no-auth`, as
 * `mvn jetty:run` has, or with `JOI_TEST_TOKEN`). A node that connects makes the server start her turn (a greeting), so use a copy of
 * the data, not the real one. Passes without doing anything when `JOI_TEST_SERVER` is not set.
 */
class IntegrationTest {
    private val server = System.getenv("JOI_TEST_SERVER").orEmpty()

    private fun client(): JoiClient {
        val token = System.getenv("JOI_TEST_TOKEN").orEmpty()
        return JoiClient(URI(server), MemoryCredentialStore(if (token.isEmpty()) Credentials() else Credentials(token = token)))
    }

    @Test fun theServerAnswersTheCallsAndTheAnswersDecode() = runBlocking<Unit> {
        if (server.isEmpty()) return@runBlocking
        val client = client()
        assertTrue(client.info().protocol.startsWith("1."))
        assertTrue(client.me().login.isNotEmpty())
        val first = assertNotNull(client.jois().jois.firstOrNull(), "the server has no assistant")
        assertEquals(first.id, client.joi(first.id).id)
        client.history(first.id, limit = 5)
        client.body(first.id)
        client.tasks(first.id)
    }

    @Test fun pairingAsksForACodeAndItIsPendingUntilTheUserApproves() = runBlocking<Unit> {
        if (server.isEmpty()) return@runBlocking
        val client = client()
        val grant = client.startDeviceGrant()
        assertTrue(grant.userCode.isNotEmpty() && grant.expiresIn > 0)
        assertTrue(grant.verificationUriComplete.contains(grant.userCode))
        assertFalse(client.pollDeviceGrant(grant.deviceCode))
    }

    @Test fun aNodeIsWelcomedAndTheServerTalksToIt() = runBlocking<Unit> {
        if (server.isEmpty()) return@runBlocking
        val client = client()
        val joi = assertNotNull(client.jois().jois.firstOrNull())
        val hello = Hello(protocol = JoiProtocolInfo.NODE_VERSION, nodeId = UUID.randomUUID().toString(), name = "android-test", kind = "phone",
            software = "joi-android tests", joi = joi.id, parts = listOf(NodePart.TOOLS))
        val tool = ToolDefinition(name = "ping_phone", description = "Tells that the phone is there", parameters = JsonObject(mapOf("type" to JsonPrimitive("object"))), tier = ToolTier.ALLOW)
        val connection = NodeConnection(client.nodeSocket, hello, Manifest(version = 1, os = "android", tools = listOf(tool)), authorizer = { client.authorization() })
        val log = EventLog(connection.events)
        val welcome = connection.connect()
        assertEquals(joi.id, welcome.joi.id)
        assertTrue(welcome.heartbeatSeconds > 0)
        // the server starts a turn for a first connection, and sends pings; a few seconds are enough to see it answer
        delay(3000)
        assertTrue(connection.isConnected())
        connection.close()
        assertNotNull(log.next { it is NodeConnection.Event.Closed })
    }
}
