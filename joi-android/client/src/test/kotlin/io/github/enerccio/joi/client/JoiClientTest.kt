package io.github.enerccio.joi.client

import io.github.enerccio.joi.protocol.AuthMethod
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.URI
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JoiClientTest {
    private val server = URI("https://joi.example.com")

    private fun tokens(access: String, refresh: String) =
        """{"access_token":"$access","token_type":"Bearer","expires_in":3600,"refresh_token":"$refresh"}"""

    private fun temp(text: String): File = File.createTempFile("joi", ".jpg").apply { writeText(text); deleteOnExit() }

    @Test fun aCallCarriesTheTokenAndTheAnswerDecodes() = runBlocking<Unit> {
        val http = FakeHttp { 200 to """{"login":"peter","name":"Peter","method":"token"}""" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "joi_abc")), http)
        val me = client.me()
        assertEquals("peter", me.login)
        assertEquals(AuthMethod.TOKEN, me.method)
        assertEquals("/api/v1/me", http.recorded.first().path)
        assertEquals("Bearer joi_abc", http.recorded.first().authorization)
    }

    @Test fun anImageIsUploadedAsTheBodyOfItsFile() = runBlocking<Unit> {
        val http = FakeHttp { 200 to """{"id":"i1","mimeType":"image/jpeg","size":3,"width":10,"height":20}""" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "joi_abc")), http)
        val upload = client.uploadImage("j 1", temp("abc"))
        assertEquals("i1", upload.id)
        assertEquals(10, upload.width)
        val call = http.recorded[0]
        assertEquals("POST", call.method)
        assertEquals("/api/v1/jois/j%201/images", call.path)
        assertEquals("application/octet-stream", call.contentType)
        assertEquals("abc", call.body)
    }

    @Test fun anImageTheServerRefusesIsItsError() = runBlocking<Unit> {
        val http = FakeHttp { 400 to """{"code":"bad_image","message":"This is not an image the server reads"}""" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "t")), http)
        val error = assertFailsWith<ServerError> { client.uploadImage("j1", temp("x")) }
        assertEquals(ServerError(400, "bad_image", "This is not an image the server reads"), error)
    }

    @Test fun infoNeedsNoCredentials() = runBlocking<Unit> {
        val http = FakeHttp { 200 to """{"protocol":"1.8","server":"joi-server","version":"0.1.0","auth":{"methods":["none"],"oauth":null}}""" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "joi_abc")), http)
        val info = client.info()
        assertEquals(listOf(AuthMethod.NONE), info.auth.methods)
        assertNull(http.recorded.first().authorization)
    }

    @Test fun theServersOwnPathComesFirst() = runBlocking<Unit> {
        val http = FakeHttp { 200 to """{"jois":[]}""" }
        val client = JoiClient(URI("https://example.com/joi/"), MemoryCredentialStore(Credentials(token = "t")), http)
        client.jois()
        assertEquals("/joi/api/v1/jois", http.recorded.first().path)
        assertEquals("wss://example.com/joi/api/v1/node", client.nodeSocket.toString())
        assertEquals("ws://10.0.2.2:8091/api/v1/node", JoiClient(URI("http://10.0.2.2:8091"), MemoryCredentialStore(), http).nodeSocket.toString())
    }

    @Test fun anErrorIsTheServersError() = runBlocking<Unit> {
        val http = FakeHttp { call -> if (call.path.endsWith("/body")) 404 to """{"code":"no_body","message":"She has no body"}""" else 500 to "<html>" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "t")), http)
        assertNull(client.body("j1"))
        assertEquals(ServerError(500, "http_500", "HTTP 500"), assertFailsWith<ServerError> { client.joi("j1") })
    }

    @Test fun theBodyIsOfThisNodesProfile() = runBlocking<Unit> {
        val http = FakeHttp { 404 to """{"code":"no_body","message":"none"}""" }
        JoiClient(server, MemoryCredentialStore(Credentials(token = "t")), http, nodeId = "n 1").body("j1")
        assertEquals("/api/v1/jois/j1/body?node=n%201", http.recorded.first().path)
    }

    @Test fun aPathPartIsEscaped() = runBlocking<Unit> {
        val http = FakeHttp { 200 to """{"messages":[],"more":false}""" }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "t")), http)
        client.history("a/b?c", limit = 5, before = "m 1")
        assertEquals("/api/v1/jois/a%2Fb%3Fc/chat?limit=5&before=m%201", http.recorded.first().path)
    }

    @Test fun after401TheRefreshTokenMakesANewPairAndTheCallIsMadeAgain() = runBlocking<Unit> {
        val store = MemoryCredentialStore(Credentials(accessToken = "old", refreshToken = "r1", accessExpires = Instant.now().plusSeconds(3600)))
        val http = FakeHttp { call ->
            when {
                call.path == "/oauth/token" -> 200 to tokens("new", "r2")
                call.authorization == "Bearer new" -> 200 to """{"jois":[]}"""
                else -> 401 to """{"code":"unauthorized","message":"no"}"""
            }
        }
        val client = JoiClient(server, store, http)
        client.jois()
        assertEquals(listOf("/api/v1/jois", "/oauth/token", "/api/v1/jois"), http.recorded.map { it.path })
        assertEquals("client_id=joi-android&grant_type=refresh_token&refresh_token=r1", http.recorded[1].body)
        assertEquals("r2", store.load().refreshToken)
        assertEquals("Bearer new", store.load().authorization)
    }

    @Test fun anAccessTokenThatEndedIsMadeAgainBeforeTheCall() = runBlocking<Unit> {
        val store = MemoryCredentialStore(Credentials(accessToken = "old", refreshToken = "r1", accessExpires = Instant.now().plusSeconds(10)))
        val http = FakeHttp { call -> if (call.path == "/oauth/token") 200 to tokens("new", "r2") else 200 to """{"jois":[]}""" }
        JoiClient(server, store, http).jois()
        assertEquals(listOf("/oauth/token", "/api/v1/jois"), http.recorded.map { it.path })
        assertEquals("Bearer new", http.recorded[1].authorization)
    }

    @Test fun callsMadeTogetherRefreshOnce() = runBlocking<Unit> {
        val store = MemoryCredentialStore(Credentials(accessToken = "old", refreshToken = "r1", accessExpires = Instant.now().plusSeconds(3600)))
        val http = FakeHttp { call ->
            when {
                call.path == "/oauth/token" -> 200 to tokens("new", "r2")
                call.authorization == "Bearer new" -> 200 to """{"jois":[]}"""
                else -> 401 to """{"code":"unauthorized","message":"no"}"""
            }
        }
        val client = JoiClient(server, store, http)
        (0 until 4).map { async(kotlinx.coroutines.Dispatchers.Default) { client.jois() } }.awaitAll()
        // a second refresh would have used the refresh token the first one replaced
        assertEquals(1, http.recorded.count { it.path == "/oauth/token" })
    }

    @Test fun aRefreshThatFailsEndsThePairing() = runBlocking<Unit> {
        val store = MemoryCredentialStore(Credentials(accessToken = "old", refreshToken = "r1", accessExpires = Instant.now().plusSeconds(3600)))
        val http = FakeHttp { call ->
            if (call.path == "/oauth/token") 400 to """{"error":"invalid_grant","error_description":"Used"}""" else 401 to """{"code":"unauthorized","message":"no"}"""
        }
        val client = JoiClient(server, store, http)
        assertEquals(ServerError(400, "invalid_grant", "Used"), assertFailsWith<ServerError> { client.jois() })
        assertNull(store.load().authorization)
        assertFalse(client.signedIn)
    }

    @Test fun pairingAsksForACodeAndPollsUntilTheUserApproves() = runBlocking<Unit> {
        val store = MemoryCredentialStore()
        val polls = AtomicInteger()
        val http = FakeHttp { call ->
            if (call.path == "/oauth/device_authorization") {
                200 to """{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"https://h/?device","verification_uri_complete":"https://h/?device=WDJB-MJHT","expires_in":600,"interval":1}"""
            } else if (polls.getAndIncrement() < 2) {
                400 to """{"error":"authorization_pending"}"""
            } else {
                200 to tokens("a1", "r1")
            }
        }
        val client = JoiClient(server, store, http, clientName = "Joi on a phone")
        val grant = client.startDeviceGrant()
        assertEquals("WDJB-MJHT", grant.userCode)
        assertEquals("client_id=joi-android&client_name=Joi%20on%20a%20phone", http.recorded[0].body)
        assertFalse(client.pollDeviceGrant(grant.deviceCode))
        assertFalse(client.pollDeviceGrant(grant.deviceCode))
        assertTrue(client.pollDeviceGrant(grant.deviceCode))
        assertTrue(http.recorded[1].body.contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
        assertEquals("r1", store.load().refreshToken)
        assertTrue(client.signedIn)
    }

    @Test fun aPairingOfferIsGivenAndAskedAboutAtOnce() = runBlocking<Unit> {
        val store = MemoryCredentialStore()
        val http = FakeHttp { call ->
            if (call.path == "/oauth/device_authorization") {
                200 to """{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"https://h/?device","verification_uri_complete":"https://h/?device=WDJB-MJHT","expires_in":600,"interval":60}"""
            } else {
                200 to tokens("a1", "r1")
            }
        }
        val client = JoiClient(server, store, http)
        val grant = client.startDeviceGrant(offer = "off-er_1")
        assertEquals("client_id=joi-android&client_name=Joi%20Android&pairing_offer=off-er_1", http.recorded[0].body)
        // the interval is a minute, and the first ask does not wait for it
        client.waitForApproval(grant, askAtOnce = true)
        assertEquals("r1", store.load().refreshToken)
    }

    @Test fun tokensThatCouldNotBeKeptAreNoPairing() = runBlocking<Unit> {
        val refusing = object : CredentialStore {
            override fun load() = Credentials()
            override fun save(credentials: Credentials) {}
            override val saveFailure = "the Keystore refused the credentials"
        }
        val client = JoiClient(server, refusing, FakeHttp { 200 to tokens("a1", "r1") })
        assertEquals("credentials_not_kept", assertFailsWith<ServerError> { client.pollDeviceGrant("dc") }.code)
    }

    @Test fun aRefusedCodeThrows() = runBlocking<Unit> {
        val client = JoiClient(server, MemoryCredentialStore(), FakeHttp { 400 to """{"error":"access_denied","error_description":"The user said no"}""" })
        assertEquals(ServerError(400, "access_denied", "The user said no"), assertFailsWith<ServerError> { client.pollDeviceGrant("dc") })
    }

    @Test fun approvingATaskPostsItsAnswer() = runBlocking<Unit> {
        val task = """{"id":"t1","title":"Weather","tool":"web_search","status":"done","question":"?","created":"2026-11-20T10:00:00Z"}"""
        val http = FakeHttp { 200 to task }
        val client = JoiClient(server, MemoryCredentialStore(Credentials(token = "t")), http)
        client.approveTask("j1", "t1", always = true)
        client.denyTask("j1", "t1", reason = "Not now")
        assertEquals("/api/v1/jois/j1/tasks/t1/approve", http.recorded[0].path)
        assertEquals("""{"always":true}""", http.recorded[0].body)
        assertEquals("/api/v1/jois/j1/tasks/t1/deny", http.recorded[1].path)
        assertEquals("""{"reason":"Not now"}""", http.recorded[1].body)
    }
}
