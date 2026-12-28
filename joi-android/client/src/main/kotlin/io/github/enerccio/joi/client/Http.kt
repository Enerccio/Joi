package io.github.enerccio.joi.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One HTTP call: the body is bytes, a file (never held in memory whole: an image of the user), or none. */
public class HttpRequest(
    public val method: String,
    public val url: String,
    public val headers: Map<String, String> = emptyMap(),
    public val body: ByteArray? = null,
    public val bodyFile: File? = null,
    public val timeoutSeconds: Long = 30,
)

public class HttpResponse(public val status: Int, public val body: ByteArray)

/** The HTTP calls, so that tests have none of the network. */
public interface HttpTransport {
    public suspend fun send(request: HttpRequest): HttpResponse

    /** A call whose answer is written to `into` (the caller owns the file) instead of held in memory: a model is hundreds of megabytes. Returns the status. */
    public suspend fun download(request: HttpRequest, into: File): Int {
        val response = send(request)
        into.writeBytes(response.body)
        return response.status
    }
}

/** OkHttp as the transport. */
public class OkHttpTransport(private val client: OkHttpClient = OkHttpClient()) : HttpTransport {

    override suspend fun send(request: HttpRequest): HttpResponse = execute(request) { response ->
        HttpResponse(response.code, response.body.bytes())
    }

    override suspend fun download(request: HttpRequest, into: File): Int = execute(request) { response ->
        into.outputStream().use { out -> response.body.byteStream().use { it.copyTo(out, 1 shl 16) } }
        response.code
    }

    private suspend fun <T> execute(request: HttpRequest, read: (Response) -> T): T {
        val body: RequestBody? = when {
            request.bodyFile != null -> request.bodyFile.asRequestBody(request.headers["Content-Type"]?.toMediaTypeOrNull())
            request.body != null -> request.body.toRequestBody(request.headers["Content-Type"]?.toMediaTypeOrNull())
            request.method == "POST" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val call = client.newBuilder().callTimeout(request.timeoutSeconds, TimeUnit.SECONDS).readTimeout(request.timeoutSeconds, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(request.url).headers(request.headers.toHeaders()).method(request.method, body).build())
        val response = suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) = continuation.resume(response)
            })
        }
        return withContext(Dispatchers.IO) { response.use(read) }
    }
}

/** The server answered with an error: `code` is the API's (`not_found`, `no_body`...) or OAuth's (`authorization_pending`...), else `http_<status>`. */
public data class ServerError(val status: Int, val code: String, override val message: String) : Exception("$status $code: $message")

internal fun tempFile(folder: File? = null, suffix: String = ".download"): File =
    File(folder ?: File(System.getProperty("java.io.tmpdir")), UUID.randomUUID().toString() + suffix)
