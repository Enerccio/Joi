package io.github.enerccio.joi.client

import kotlinx.coroutines.delay
import java.net.URI
import java.util.Collections

/** A server that answers by a closure and remembers what it was asked. */
class FakeHttp(private val handler: (Call) -> Pair<Int, String>) : HttpTransport {
    data class Call(val method: String, val path: String, val authorization: String?, val contentType: String?, val body: String)

    private val calls = Collections.synchronizedList(mutableListOf<Call>())

    val recorded: List<Call> get() = synchronized(calls) { calls.toList() }

    override suspend fun send(request: HttpRequest): HttpResponse {
        val url = URI(request.url)
        val body = request.bodyFile?.readText() ?: request.body?.decodeToString() ?: ""
        val call = Call(request.method, url.rawPath + (url.rawQuery?.let { "?$it" } ?: ""), request.headers["Authorization"], request.headers["Content-Type"], body)
        calls.add(call)
        val (status, answer) = handler(call)
        // a call takes a moment, so that calls made together do overlap
        delay(20)
        return HttpResponse(status, answer.encodeToByteArray())
    }
}
