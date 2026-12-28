package io.github.enerccio.joi.app

import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.app.core.AppModel
import io.github.enerccio.joi.app.core.ImagePreparing
import io.github.enerccio.joi.app.core.MemorySettings
import io.github.enerccio.joi.app.core.Platform
import io.github.enerccio.joi.app.core.SpeechPlaying
import io.github.enerccio.joi.app.voice.Dictating
import io.github.enerccio.joi.client.Credentials
import io.github.enerccio.joi.client.HttpRequest
import io.github.enerccio.joi.client.HttpResponse
import io.github.enerccio.joi.client.HttpTransport
import io.github.enerccio.joi.client.MemoryCredentialStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.URI
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** The phone, without one: no voice, no recognizer, photos as they are. */
class FakePlatform(override val transport: HttpTransport) : Platform {
    override val deviceName = "Test phone"
    override val bodyCache: File = BodyFixtures.temporaryFolder()
    override val images = ImagePreparing { it }
    override fun makeSpeech(bridge: RendererBridge): SpeechPlaying? = null
    override fun makeDictation(): Dictating? = null
}

/** A network where nothing answers. */
class NoNetwork : HttpTransport {
    val calls = mutableListOf<HttpRequest>()
    override suspend fun send(request: HttpRequest): HttpResponse {
        calls += request
        throw IOException("connection refused")
    }
}

/** A server that wants the device grant and never approves. */
class RecordingHttp : HttpTransport {
    val bodies = mutableListOf<String>()

    override suspend fun send(request: HttpRequest): HttpResponse {
        bodies += request.body?.decodeToString() ?: ""
        val (status, json) = when (URI(request.url).path) {
            "/api/v1" -> 200 to """{"protocol":"1.9","server":"joi-server","version":"0.1.0","auth":{"methods":["oauth"],"oauth":{"deviceAuthorization":"http://phone.test/oauth/device_authorization","token":"http://phone.test/oauth/token","verification":"http://phone.test/?device"}}}"""
            "/oauth/device_authorization" -> 200 to """{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"http://phone.test/?device","verification_uri_complete":"http://phone.test/?device=WDJB-MJHT","expires_in":600,"interval":60}"""
            else -> 400 to """{"error":"authorization_pending"}"""
        }
        return HttpResponse(status, json.encodeToByteArray())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppModelTest {

    @Test fun theNodeIsNamedAfterTheDevice() {
        assertEquals("pixel-9-pro", AppModel.nodeName("Pixel 9 Pro"))
        assertEquals("peters-galaxy", AppModel.nodeName("Peter\u2019s Galaxy"))
        assertEquals("zoes-phone", AppModel.nodeName("Zoë's phone"))
        assertEquals("phone-2201117tg", AppModel.nodeName("2201117TG"))
        assertEquals("phone", AppModel.nodeName("  "))
        assertEquals(32, AppModel.nodeName("a".repeat(40)).length)
    }

    @Test fun credentialsGoOnlyToTheServerThatMadeThem() {
        val paired = URI("https://joi.example.com")
        assertTrue(AppModel.credentials("https://joi.example.com", paired))
        assertFalse(AppModel.credentials("https://other.example.com", paired))
        assertFalse(AppModel.credentials(null, paired))
    }

    private fun TestScope.model(settings: MemorySettings, store: MemoryCredentialStore, transport: HttpTransport) =
        AppModel(backgroundScope, settings, store, FakePlatform(transport))

    @Test fun anotherServerStartsWithoutTheCredentialsOfThePairedOne() = runTest {
        val settings = MemorySettings()
        settings.putString(AppModel.SERVER, "https://joi.example.com")
        settings.putString(AppModel.CREDENTIALS_SERVER, "https://joi.example.com")
        val store = MemoryCredentialStore(Credentials(accessToken = "joia_secret", refreshToken = "joir_secret", accessExpires = Instant.now().plusSeconds(3600)))
        val network = NoNetwork()
        val model = model(settings, store, network)
        // a server where nothing answers: the credentials are dropped before anything is sent
        model.serverText = "http://127.0.0.1:9"
        model.connect()
        until { network.calls.isNotEmpty() }
        assertNull(store.load().authorization)
        assertNull(settings.getString(AppModel.CREDENTIALS_SERVER))
        assertTrue(network.calls.none { it.headers.containsKey("Authorization") })
        until { model.phase == AppModel.Phase.Setup }
        assertEquals("connection refused", model.error)
        model.cancel()
    }

    @Test fun chatOverHerIsKeptOnThePhone() = runTest {
        val settings = MemorySettings()
        val model = model(settings, MemoryCredentialStore(), NoNetwork())
        assertFalse(model.chatOverHer)
        model.chatOverHer = true
        assertTrue(model.chatOverHer)
        assertTrue(model(settings, MemoryCredentialStore(), NoNetwork()).chatOverHer)
    }

    @Test fun theSameServerKeepsItsCredentials() = runTest {
        val settings = MemorySettings()
        settings.putString(AppModel.SERVER, "http://127.0.0.1:9")
        val store = MemoryCredentialStore(Credentials(token = "joi_secret"))
        val network = NoNetwork()
        val model = model(settings, store, network)
        model.serverText = "http://127.0.0.1:9"
        model.connect()
        until { network.calls.isNotEmpty() }
        sleep(200)
        assertEquals("joi_secret", store.load().token)
        model.cancel()
    }

    @Test fun theAppStartsOnTheServerItWasSignedInToAndAsksOtherwise() = runTest {
        val network = NoNetwork()
        val fresh = model(MemorySettings(), MemoryCredentialStore(), network)
        fresh.launch()
        assertEquals(AppModel.Phase.Setup, fresh.phase)
        assertTrue(network.calls.isEmpty())
        val settings = MemorySettings().apply { putString(AppModel.SERVER, "http://127.0.0.1:9") }
        val known = model(settings, MemoryCredentialStore(), network)
        known.launch()
        until { network.calls.isNotEmpty() }
        assertEquals("http://127.0.0.1:9/api/v1", network.calls.first().url)
        known.cancel()
    }

    @Test fun whatIsNoAddressIsNotTried() = runTest {
        val network = NoNetwork()
        val model = model(MemorySettings(), MemoryCredentialStore(), network)
        model.serverText = "ftp://x"
        model.connect()
        until { model.error != null }
        assertEquals("That is not an address of a server.", model.error)
        assertTrue(network.calls.isEmpty())
    }

    @Test fun aPairingLinkHasTheServerAndTheOffer() {
        val pairing = AppModel.pairing("joi://pair?server=http%3A%2F%2F192.168.1.5%3A8080&offer=4F8fd2rhGAXnNlFtHbanQkk2AJ0")
        assertEquals("http://192.168.1.5:8080", pairing?.first.toString())
        assertEquals("4F8fd2rhGAXnNlFtHbanQkk2AJ0", pairing?.second)
        // not a link of the app, or not one to trust
        assertNull(AppModel.pairing("https://pair?server=http%3A%2F%2Fa&offer=x"))
        assertNull(AppModel.pairing("joi://other?server=http%3A%2F%2Fa&offer=x"))
        assertNull(AppModel.pairing("joi://pair?server=ftp%3A%2F%2Fa&offer=x"))
        assertNull(AppModel.pairing("joi://pair?server=http%3A%2F%2Fa&offer=a%20b"))
        assertNull(AppModel.pairing("joi://pair?server=http%3A%2F%2Fa"))
    }

    @Test fun theOfferOfALinkIsGivenToTheServerAndNoCodeIsShown() = runTest {
        val http = RecordingHttp()
        val settings = MemorySettings()
        val model = model(settings, MemoryCredentialStore(), http)
        assertTrue(model.open("joi://pair?server=http%3A%2F%2Fphone.test&offer=off-er_1"))
        // plain http: the user is warned first and pairs anyway
        until { model.phase is AppModel.Phase.Unencrypted }
        model.pairUnencrypted()
        until { http.bodies.any { it.contains("pairing_offer") } }
        assertTrue(http.bodies.any { it.contains("pairing_offer=off-er_1") })
        when (val phase = model.phase) {
            is AppModel.Phase.Working -> assertTrue(phase.what.contains("Pairing"), phase.what)
            else -> fail("a pairing by link waits for the server's screen, it shows no code: $phase ${model.error}")
        }
        assertEquals("http://phone.test", model.serverText)
        model.cancel()
    }

    @Test fun aScannedPairingCodePairsAndAnAddressGoesIntoTheField() = runTest {
        val http = RecordingHttp()
        val model = model(MemorySettings(), MemoryCredentialStore(), http)
        // the server's address alone: nothing starts, the user presses Connect
        assertTrue(model.scanned("https://joi.example.com"))
        assertEquals("https://joi.example.com", model.serverText)
        assertEquals(AppModel.Phase.Setup, model.phase)
        // a code of something else says so and leaves the field
        assertFalse(model.scanned("WIFI:S:home;T:WPA;P:secret;;"))
        assertEquals("https://joi.example.com", model.serverText)
        assertTrue(model.error!!.contains("Pair a phone"), model.error)
        // the pairing code pairs, as the link does
        assertTrue(model.scanned("joi://pair?server=http%3A%2F%2Fphone.test&offer=off-er_1"))
        until { model.phase is AppModel.Phase.Unencrypted }
        model.pairUnencrypted()
        until { http.bodies.any { it.contains("pairing_offer=off-er_1") } }
        assertEquals("http://phone.test", model.serverText)
        model.cancel()
    }

    @Test fun withoutAnOfferTheCodeIsShown() = runTest {
        val http = RecordingHttp()
        val model = model(MemorySettings(), MemoryCredentialStore(), http)
        model.serverText = "phone.test"
        model.connect()
        until { model.phase is AppModel.Phase.Pairing }
        val phase = model.phase
        assertTrue(phase is AppModel.Phase.Pairing && phase.grant.userCode == "WDJB-MJHT")
        assertFalse(http.bodies.any { it.contains("pairing_offer") })
        model.cancel()
        assertEquals(AppModel.Phase.Setup, model.phase)
    }

    @Test fun plainHttpIsWarnedOfBeforePairingAndCancelAsksNothing() = runTest {
        val http = RecordingHttp()
        val model = model(MemorySettings(), MemoryCredentialStore(), http)
        model.serverText = "http://192.168.1.5:8080"
        model.connect()
        until { model.phase is AppModel.Phase.Unencrypted }
        assertEquals("192.168.1.5", (model.phase as AppModel.Phase.Unencrypted).host)
        model.cancel()
        assertEquals(AppModel.Phase.Setup, model.phase)
        assertFalse(http.bodies.any { it.contains("client_id") }, "no pairing was asked for")
        // https and this device are not warned of
        assertFalse(AppModel.unencrypted(java.net.URI("https://joi.example.com")))
        assertFalse(AppModel.unencrypted(java.net.URI("http://localhost:8080")))
        assertFalse(AppModel.unencrypted(java.net.URI("http://10.0.2.2:8080")))
        assertTrue(AppModel.unencrypted(java.net.URI("http://joi.home")))
    }

        @Test fun signingOutForgetsTheServerAndTheCredentials() = runTest {
        val settings = MemorySettings().apply {
            putString(AppModel.SERVER, "https://joi.example.com")
            putString(AppModel.CREDENTIALS_SERVER, "https://joi.example.com")
        }
        val store = MemoryCredentialStore(Credentials(token = "joi_secret"))
        val model = model(settings, store, NoNetwork())
        model.signOut()
        assertNull(store.load().token)
        assertNull(settings.getString(AppModel.SERVER))
        assertNull(settings.getString(AppModel.CREDENTIALS_SERVER))
        assertEquals(AppModel.Phase.Setup, model.phase)
    }
}
