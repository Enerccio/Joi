package io.github.enerccio.joi.client

import io.github.enerccio.joi.client.body.FileHash
import io.github.enerccio.joi.protocol.FileOffer
import io.github.enerccio.joi.protocol.ApiError
import io.github.enerccio.joi.protocol.AuthProtocolInfo
import io.github.enerccio.joi.protocol.BodyInfo
import io.github.enerccio.joi.protocol.ChatHistory
import io.github.enerccio.joi.protocol.ChatReply
import io.github.enerccio.joi.protocol.ChatRequest
import io.github.enerccio.joi.protocol.DeviceAuthorization
import io.github.enerccio.joi.protocol.Download
import io.github.enerccio.joi.protocol.ImageUpload
import io.github.enerccio.joi.protocol.JoiInfo
import io.github.enerccio.joi.protocol.JoiJson
import io.github.enerccio.joi.protocol.JoiList
import io.github.enerccio.joi.protocol.JoiProtocolInfo
import io.github.enerccio.joi.protocol.Me
import io.github.enerccio.joi.protocol.OAuthError
import io.github.enerccio.joi.protocol.ServerInfo
import io.github.enerccio.joi.protocol.TaskApproval
import io.github.enerccio.joi.protocol.TaskDenial
import io.github.enerccio.joi.protocol.TaskInfo
import io.github.enerccio.joi.protocol.TaskList
import io.github.enerccio.joi.protocol.TokenResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import java.io.File
import java.net.URI
import java.time.Instant

/**
 * The HTTP API of a Joi server and the pairing (the OAuth device grant, RFC 8628), as the reference node's `ServerClient` and the iOS
 * app's `JoiClient` do them.
 *
 * An OAuth access token that ends is made again from the refresh token before a call, and after a 401; there is **one refresh at a
 * time** (a second one would use up the refresh token the first one already replaced, which ends the pairing).
 *
 * @param server its address (`https://joi.example.com`, or on a path), without the path of the API.
 * @param clientId what the server lists the device under (the OAuth `client_id`).
 * @param clientName what the user sees when they approve it.
 * @param nodeId the node id of this device, so the body it reads is the one of its profile; null for the default profile's.
 */
public class JoiClient(
    public val server: URI,
    private val store: CredentialStore,
    private val transport: HttpTransport = OkHttpTransport(),
    private val clientId: String = "joi-android",
    private val clientName: String = "Joi Android",
    private val nodeId: String? = null,
    private val now: () -> Instant = Instant::now,
) {
    private val refreshLock = Mutex()
    private var refreshing: CompletableDeferred<Unit>? = null

    /** The node WebSocket's address (`ws://` or `wss://`). */
    public val nodeSocket: URI
        get() = URI(if (server.scheme == "https") "wss" else "ws", server.rawAuthority, trimmedPath + JoiProtocolInfo.NODE, null, null)

    // ---------------------------------------------------------------- the calls

    /** What the server is and how to authenticate (needs no credentials). */
    public suspend fun info(): ServerInfo = get(JoiProtocolInfo.API, authorized = false)

    public suspend fun me(): Me = get(JoiProtocolInfo.API + "/me")

    public suspend fun jois(): JoiList = get(JoiProtocolInfo.API + "/jois")

    public suspend fun joi(id: String): JoiInfo = get(JoiProtocolInfo.API + "/jois/" + escaped(id))

    /** Her latest `limit` exchanges, oldest first; `before` (an id of the answer before) pages back. */
    public suspend fun history(joi: String, limit: Int = 50, before: String? = null): ChatHistory {
        var query = "?limit=$limit"
        if (before != null) query += "&before=" + escaped(before)
        return get(JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/chat" + query)
    }

    /** The body she is in, null for none. */
    public suspend fun body(joi: String): BodyInfo? = try {
        val node = nodeId?.let { "?node=" + escaped(it) } ?: ""
        get<BodyInfo>(JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/body" + node)
    } catch (e: ServerError) {
        if (e.status == 404 && e.code == "no_body") null else throw e
    }

    /** One turn over HTTP, answered whole (a node uses the WebSocket). */
    public suspend fun chat(joi: String, request: ChatRequest): ChatReply =
        call("POST", JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/chat", request, serializer<ChatRequest>(), serializer())

    /**
     * An image of the user for her (since 1.11), streamed from `file`; the server reads it by its content, turns it upright and scales it
     * down. The id in the answer goes into `Say.images`. 413 / 400 `bad_image` when it is too large or no image.
     */
    public suspend fun uploadImage(joi: String, file: File): ImageUpload {
        val path = JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/images"
        val used = authorization()
        var response = sendFile(path, file, used)
        if (response.status == 401 && refreshAfter(used)) {
            response = sendFile(path, file, store.load().authorization)
        }
        if (response.status !in 200..299) throw apiError(response)
        return JoiJson.decodeFromString(ImageUpload.serializer(), response.body.decodeToString())
    }

    private suspend fun sendFile(path: String, file: File, authorization: String?): HttpResponse {
        val headers = buildMap {
            authorization?.let { put("Authorization", it) }
            put("Accept", "application/json")
            put("Content-Type", "application/octet-stream")
        }
        // a photo takes longer than a call of JSON
        return transport.send(HttpRequest("POST", url(path), headers, bodyFile = file, timeoutSeconds = 120))
    }

    /** Her tasks, the newest first; `status` (`waiting`...) limits them. */
    public suspend fun tasks(joi: String, status: String? = null): TaskList =
        get(JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/tasks" + (status?.let { "?status=" + escaped(it) } ?: ""))

    /** Allows a task of hers that waits; with `always` the tool from now on. A task that was answered already is a 409 (`conflict`). */
    public suspend fun approveTask(joi: String, task: String, always: Boolean = false): TaskInfo =
        call("POST", JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/tasks/" + escaped(task) + "/approve",
            if (always) TaskApproval(always = true) else null, TaskApproval.serializer(), TaskInfo.serializer())

    /** Does not allow a task of hers that waits; she is told, with the reason when there is one. */
    public suspend fun denyTask(joi: String, task: String, reason: String? = null): TaskInfo =
        call("POST", JoiProtocolInfo.API + "/jois/" + escaped(joi) + "/tasks/" + escaped(task) + "/deny",
            reason?.let { TaskDenial(reason = it) }, TaskDenial.serializer(), TaskInfo.serializer())

    // ---------------------------------------------------------------- files

    /**
     * A file the server offers (her `.joim`, her `.joia`), kept in `cache` under its SHA-256 (`<hash>.joim`): the one that is there
     * already is not downloaded again. The download goes to a file (never memory) and is checked against the hash before it is kept.
     */
    public suspend fun download(file: Download, cache: File): File {
        val hash = file.sha256.lowercase()
        if (hash.length != 64 || !hash.all { it in '0'..'9' || it in 'a'..'f' }) {
            // it names a file of the cache: anything but a hash could lead out of it
            throw ServerError(0, "bad_hash", "The server gave no SHA-256 for ${file.url}")
        }
        val parts = try {
            URI(file.url)
        } catch (e: Exception) {
            throw ServerError(0, "bad_url", "Not an address: ${file.url}")
        }
        val ext = (parts.path ?: "").substringAfterLast('/').filter { it in 'a'..'z' }
        val target = File(cache, hash + "." + ext.ifEmpty { "bin" })
        if (target.isFile && target.length() == file.size) return target
        cache.mkdirs()
        // the server names a file by the address it was reached at: here only its path and query count
        val path = (parts.rawPath ?: "") + (parts.rawQuery?.let { "?$it" } ?: "")
        val temp = tempFile(cache, ".part")
        try {
            val used = authorization()
            var status = fetch(path, used, temp)
            if (status == 401 && refreshAfter(used)) {
                status = fetch(path, store.load().authorization, temp)
            }
            if (status != 200) {
                val start = temp.inputStream().use { it.readNBytes(4096) }
                throw apiError(HttpResponse(status, start))
            }
            if (FileHash.sha256(temp) != hash) {
                throw ServerError(0, "bad_hash", "The file of ${file.url} is not what the server said")
            }
            target.delete()
            if (!temp.renameTo(target)) throw ServerError(0, "io", "Could not keep ${target.name}")
            return target
        } finally {
            temp.delete()
        }
    }

    /**
     * A file she offered ([FileOffer], since 1.22), downloaded with the app's credentials into a folder of its own under [folder], by its
     * name (no folders): the app then lets the user save it where they choose. The download goes to a file, never memory.
     */
    public suspend fun offeredFile(offer: FileOffer, folder: File): File {
        if (!offer.path.startsWith(JoiProtocolInfo.API + "/jois/") || offer.path.contains("..")) {
            throw ServerError(0, "bad_url", "Not an address of an offer: ${offer.path}")
        }
        folder.mkdirs()
        val temp = tempFile(folder, ".part")
        try {
            val used = authorization()
            var status = fetch(offer.path, used, temp)
            if (status == 401 && refreshAfter(used)) {
                status = fetch(offer.path, store.load().authorization, temp)
            }
            if (status != 200) {
                val start = temp.inputStream().use { it.readNBytes(4096) }
                throw apiError(HttpResponse(status, start))
            }
            val dir = File(folder, offer.offer.filter { it.isLetterOrDigit() }.ifEmpty { "offer" })
            dir.mkdirs()
            val target = File(dir, safeName(offer.name))
            target.delete()
            if (!temp.renameTo(target)) throw ServerError(0, "io", "Could not keep ${target.name}")
            return target
        } finally {
            temp.delete()
        }
    }

    private suspend fun fetch(path: String, authorization: String?, into: File): Int =
        transport.download(HttpRequest("GET", url(path), authorization?.let { mapOf("Authorization" to it) } ?: emptyMap(), timeoutSeconds = 120), into)

    // ---------------------------------------------------------------- credentials

    /** The `Authorization` header now, after making an access token that ends again; null for none. */
    public suspend fun authorization(): String? {
        val credentials = store.load()
        if (credentials.token == null && credentials.refreshToken != null &&
            (credentials.accessToken == null || now().isAfter((credentials.accessExpires ?: Instant.MIN).minusSeconds(60)))
        ) {
            refresh()
        }
        return store.load().authorization
    }

    /** Whether the app has credentials (it is paired, or has a token). */
    public val signedIn: Boolean get() = store.load().authorization != null

    /** Forgets the credentials (the user signs out; the server keeps the device listed until they revoke it). */
    public fun signOut() {
        store.save(Credentials())
    }

    // ---------------------------------------------------------------- pairing

    /**
     * Asks for a code the user approves in the server's UI (User Settings → Access → Connect a device, or the link it shows).
     *
     * @param offer the pairing offer of a QR code the server's screen showed (Pair a phone): that screen approves the device by itself.
     */
    public suspend fun startDeviceGrant(offer: String? = null): DeviceAuthorization {
        val form = buildMap {
            put("client_id", clientId)
            put("client_name", clientName)
            offer?.let { put("pairing_offer", it) }
        }
        val response = post(AuthProtocolInfo.DEVICE_AUTHORIZATION, form)
        if (response.status != 200) throw oauthError(response)
        return JoiJson.decodeFromString(DeviceAuthorization.serializer(), response.body.decodeToString())
    }

    /** Asks once whether the user approved the code: true when the tokens are kept, false while it waits; a refused or expired code throws. */
    public suspend fun pollDeviceGrant(deviceCode: String): Boolean {
        val response = post(AuthProtocolInfo.TOKEN, mapOf("grant_type" to AuthProtocolInfo.DEVICE_CODE_GRANT, "device_code" to deviceCode, "client_id" to clientId))
        if (response.status == 200) {
            keep(JoiJson.decodeFromString(TokenResponse.serializer(), response.body.decodeToString()))
            return true
        }
        val error = oauthError(response)
        if (error.code == "authorization_pending" || error.code == "slow_down") return false
        throw error
    }

    /**
     * Polls as often as the server wants (`interval`, longer after `slow_down`) until the user approves or the code ends. Cancel the
     * coroutine to stop.
     *
     * @param askAtOnce asks before the first wait too (a pairing offer: the server approves it as soon as its screen sees the device).
     * @param second what a second of the wait is (tests make it short).
     */
    public suspend fun waitForApproval(grant: DeviceAuthorization, askAtOnce: Boolean = false, second: Long = 1000) {
        var interval = maxOf(1, grant.interval)
        val end = now().plusSeconds(grant.expiresIn)
        var first = askAtOnce
        while (now().isBefore(end)) {
            if (first) first = false else delay(interval * second)
            if (pollDeviceGrant(grant.deviceCode)) return
        }
        throw ServerError(400, "expired_token", "The code was not approved in time")
    }

    // ---------------------------------------------------------------- the machinery

    private val trimmedPath: String get() = (server.rawPath ?: "").trimEnd('/')

    // the server's own path (a reverse proxy under /joi) comes first
    private fun url(path: String): String = server.toString().trimEnd('/') + path

    private suspend inline fun <reified T> get(path: String, authorized: Boolean = true): T =
        call<Unit, T>("GET", path, null, null, serializer(), authorized)

    private suspend fun <B, T> call(method: String, path: String, body: B?, bodySerializer: KSerializer<B>?, answer: KSerializer<T>, authorized: Boolean = true): T {
        // an access token that ended is made again before the call, not after its 401
        val used = if (authorized) authorization() else null
        var response = exchange(method, path, body, bodySerializer, used)
        if (response.status == 401 && authorized && refreshAfter(used)) {
            response = exchange(method, path, body, bodySerializer, store.load().authorization)
        }
        if (response.status !in 200..299) throw apiError(response)
        return JoiJson.decodeFromString(answer, response.body.decodeToString())
    }

    private suspend fun <B> exchange(method: String, path: String, body: B?, bodySerializer: KSerializer<B>?, authorization: String?): HttpResponse {
        val headers = buildMap {
            authorization?.let { put("Authorization", it) }
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
        }
        val bytes = if (body != null && bodySerializer != null) JoiJson.encodeToString(bodySerializer, body).encodeToByteArray() else null
        return transport.send(HttpRequest(method, url(path), headers, bytes))
    }

    private suspend fun post(path: String, form: Map<String, String>): HttpResponse {
        val body = form.entries.sortedBy { it.key }.joinToString("&") { escapeForm(it.key) + "=" + escapeForm(it.value) }
        return transport.send(
            HttpRequest(
                "POST", url(path), mapOf("Content-Type" to "application/x-www-form-urlencoded", "Accept" to "application/json"),
                body.encodeToByteArray(),
            ),
        )
    }

    /** After a 401 to a call made with `used`: refreshes, unless another call did meanwhile. Returns whether to make the call again. */
    private suspend fun refreshAfter(used: String?): Boolean {
        if (store.load().refreshToken == null) return false
        if (store.load().authorization == used) refresh()
        return true
    }

    /** One refresh at a time: whoever comes while one runs waits for that one. */
    private suspend fun refresh() {
        var mine = false
        val running = refreshLock.withLock {
            refreshing ?: CompletableDeferred<Unit>().also {
                refreshing = it
                mine = true
            }
        }
        if (!mine) return running.await()
        try {
            refreshNow()
            running.complete(Unit)
        } catch (e: Throwable) {
            running.completeExceptionally(e)
            throw e
        } finally {
            refreshLock.withLock { refreshing = null }
        }
    }

    private suspend fun refreshNow() {
        val credentials = store.load()
        val refreshToken = credentials.refreshToken ?: return
        val response = post(AuthProtocolInfo.TOKEN, mapOf("grant_type" to AuthProtocolInfo.REFRESH_TOKEN_GRANT, "refresh_token" to refreshToken, "client_id" to clientId))
        if (response.status != 200) {
            // the pair is no longer good: the user pairs the app again
            store.save(credentials.copy(accessToken = null, refreshToken = null, accessExpires = null))
            throw oauthError(response)
        }
        keep(JoiJson.decodeFromString(TokenResponse.serializer(), response.body.decodeToString()))
    }

    private fun keep(tokens: TokenResponse) {
        store.save(Credentials(accessToken = tokens.accessToken, refreshToken = tokens.refreshToken, accessExpires = now().plusSeconds(tokens.expiresIn)))
        // tokens that are not kept are no pairing: say so now, not as a 401 on the next call
        store.saveFailure?.let { throw ServerError(0, "credentials_not_kept", "Pairing worked, but $it.") }
    }

    private fun apiError(response: HttpResponse): ServerError = try {
        val error = JoiJson.decodeFromString(ApiError.serializer(), response.body.decodeToString())
        ServerError(response.status, error.code, error.message)
    } catch (e: Exception) {
        ServerError(response.status, "http_${response.status}", "HTTP ${response.status}")
    }

    private fun oauthError(response: HttpResponse): ServerError = try {
        val error = JoiJson.decodeFromString(OAuthError.serializer(), response.body.decodeToString())
        ServerError(response.status, error.error, error.errorDescription ?: "HTTP ${response.status}")
    } catch (e: Exception) {
        ServerError(response.status, "http_${response.status}", "HTTP ${response.status}")
    }

    internal companion object {
        private const val UNRESERVED = "-._~"

        private fun percent(text: String, keep: (Char) -> Boolean): String = buildString {
            for (byte in text.encodeToByteArray()) {
                val c = (byte.toInt() and 0xff).toChar()
                if (c.code < 128 && keep(c)) append(c) else append("%" + "%02X".format(byte.toInt() and 0xff))
            }
        }

        /** A part of a path: everything but the unreserved characters is escaped (an id with `/` or `?` stays one part). */
        fun escaped(part: String): String = percent(part) { it.isLetterOrDigit() || it in UNRESERVED || it in "!$'()*,;:@" }

        fun escapeForm(part: String): String = percent(part) { it.isLetterOrDigit() || it in UNRESERVED }
    }
}

/** A file's name to keep: no folders or control characters, no leading dots, never empty. */
public fun safeName(name: String): String {
    val clean = name.map { if (it.isISOControl() || it in "/\\:") '_' else it }.joinToString("").trim().trimStart('.')
    return if (clean.isEmpty()) "file" else clean.takeLast(200)
}
