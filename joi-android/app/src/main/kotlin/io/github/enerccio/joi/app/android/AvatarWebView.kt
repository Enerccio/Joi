package io.github.enerccio.joi.app.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.enerccio.joi.app.body.RendererBridge
import io.github.enerccio.joi.protocol.JoiJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.FileInputStream
import java.io.IOException

/**
 * Her body: the renderer page (three.js and three-vrm, `joi-node/src/main/renderer`, in the app's assets as `renderer/`) in a WebView. There
 * is no server: the page and her files are served at one origin, `https://appassets.androidplatform.net/` (the origin AndroidX gives to an
 * app's own files), by [shouldInterceptRequest][WebViewClient.shouldInterceptRequest]: the page from the assets, `body/model.vrm` and
 * `body/clip/<uuid>.vrma` streamed from the files the app unpacked. The app drives the page by calling `joiReceive` (what [RendererBridge]
 * sends) and the page tells through `window.joiAndroid.postMessage(json)`.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class AvatarWebView(context: Context, private val bridge: RendererBridge) : WebView(context) {

    companion object {
        const val ORIGIN = "https://appassets.androidplatform.net/"
        private const val TAG = "joi renderer"

        private fun type(path: String): String = when (path.substringAfterLast('.', "")) {
            "html" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "vrm", "vrma", "glb" -> "model/gltf-binary"
            "wasm" -> "application/wasm"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.substringAfterLast('.', "")) ?: "application/octet-stream"
        }
    }

    /** What the bridge sends to this page; the bridge has it until a newer page takes its place. */
    private val sender: (JsonObject) -> Unit =
        { message -> post { evaluateJavascript("window.joiReceive && window.joiReceive($message)", null) } }

    init {
        // Compose's AndroidView lays a view out as wrap_content: a WebView that wraps its content gives the page a viewport as high as
        // the content, which is none (the page is 100% high), and her canvas gets no height
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.rgb(17, 17, 20))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        if (io.github.enerccio.joi.app.BuildConfig.DEBUG) setWebContentsDebuggingEnabled(true)
        addJavascriptInterface(Messages(), "joiAndroid")
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.host != "appassets.androidplatform.net") return null
                var path = (url.path ?: "").trimStart('/')
                if (path.isEmpty()) path = "index.html"
                return serve(path)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        bridge.send = sender
        loadUrl(ORIGIN + "index.html")
    }

    /** The page's file, or one of hers, as a stream (a model is hundreds of megabytes: never read whole). */
    private fun serve(path: String): WebResourceResponse {
        val headers = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-cache")
        return try {
            val stream = if (path.startsWith("body/")) {
                bridge.files.file(path)?.takeIf { it.isFile }?.let { FileInputStream(it) }
            } else if (!path.contains("..")) {
                context.assets.open("renderer/$path")
            } else {
                null
            }
            if (stream == null) {
                WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null)
            } else {
                WebResourceResponse(type(path), if (type(path).startsWith("text/")) "utf-8" else null, 200, "OK", headers, stream)
            }
        } catch (e: IOException) {
            WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, null)
        }
    }

    /** Detaches the page from the bridge (the view goes away). */
    fun detach() {
        // a view that replaced this one (Compose makes the new one first, when the layout turns) keeps the bridge
        if (bridge.send === sender) bridge.send = null
        removeJavascriptInterface("joiAndroid")
        destroy()
    }

    /** What the page says; called on a thread of the WebView's, handed to the main thread. */
    private inner class Messages {
        @JavascriptInterface
        fun postMessage(json: String) {
            val message = runCatching { JoiJson.parseToJsonElement(json) as JsonObject }.getOrNull() ?: return
            val type = message["type"]?.jsonPrimitive?.content
            val id = message["id"]?.jsonPrimitive?.intOrNull
            post {
                when (type) {
                    "ready" -> bridge.pageReady()
                    "loaded" -> bridge.modelLoaded()
                    "ended" -> id?.let { bridge.ended(it) }
                    "error" -> {
                        Log.w(TAG, "animation $id could not play: ${message["message"]}")
                        id?.let { bridge.ended(it) }
                    }
                    "log" -> Log.i(TAG, message["message"]?.jsonPrimitive?.content ?: "")
                }
            }
        }
    }
}
