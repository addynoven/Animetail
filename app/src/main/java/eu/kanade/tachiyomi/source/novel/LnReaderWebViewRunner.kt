package eu.kanade.tachiyomi.source.novel

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Executes compiled LNReader v3.0.0 CommonJS plugins inside a headless Android WebView (V8)
 * so ES2020+ Promises, async/await, and microtasks resolve natively, while routing HTTP calls
 * through Animetail's OkHttpClient via @JavascriptInterface on WebView's background bridge thread.
 */
class LnReaderWebViewRunner(
    private val context: Context,
    private val client: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Serializable
    private data class BridgeResponse(
        val ok: Boolean,
        val status: Int,
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    )

    suspend fun popularNovels(script: String, page: Int): List<LnNovelItem> {
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.popularNovels($page, { showLatestNovels: false, filters: plugin.filters || {} })",
        )
        return json.decodeFromString(raw)
    }

    suspend fun latestNovels(script: String, page: Int): List<LnNovelItem> {
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.popularNovels($page, { showLatestNovels: true, filters: plugin.filters || {} })",
        )
        return json.decodeFromString(raw)
    }

    suspend fun searchNovels(script: String, query: String, page: Int): List<LnNovelItem> {
        val escaped = json.encodeToString(query)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.searchNovels($escaped, $page)",
        )
        return json.decodeFromString(raw)
    }

    suspend fun parseNovel(script: String, novelPath: String): LnNovelDetails {
        val escaped = json.encodeToString(novelPath)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.parseNovel($escaped)",
        )
        return json.decodeFromString(raw)
    }

    suspend fun parseChapter(script: String, chapterPath: String): String {
        val escaped = json.encodeToString(chapterPath)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.parseChapter($escaped)",
        )
        return runCatching { json.decodeFromString<String>(raw) }.getOrDefault(raw)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runPluginCall(script: String, callExpr: String): String {
        val deferred = CompletableDeferred<String>()

        val bridge = object {
            @JavascriptInterface
            fun fetch(url: String, method: String, headersJson: String, body: String?): String {
                return try {
                    val headerMap = if (headersJson.isBlank()) {
                        emptyMap()
                    } else {
                        runCatching { json.decodeFromString<Map<String, String>>(headersJson) }
                            .getOrDefault(emptyMap())
                    }
                    val headersBuilder = Headers.Builder()
                    headerMap.forEach { (k, v) -> headersBuilder.add(k, v) }
                    val headers = headersBuilder.build()

                    val request = if (method.equals("POST", ignoreCase = true)) {
                        val contentType = headerMap.entries
                            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
                            ?.value
                            ?.toMediaTypeOrNull()
                        val reqBody = (body ?: "").toRequestBody(contentType)
                        POST(url, headers = headers, body = reqBody)
                    } else {
                        GET(url, headers = headers)
                    }

                    client.newCall(request).execute().use { resp ->
                        val respHeaders = mutableMapOf<String, String>()
                        for (i in 0 until resp.headers.size) {
                            respHeaders[resp.headers.name(i).lowercase()] = resp.headers.value(i)
                        }
                        json.encodeToString(
                            BridgeResponse(
                                ok = resp.isSuccessful,
                                status = resp.code,
                                url = resp.request.url.toString(),
                                headers = respHeaders,
                                body = resp.body.string(),
                            ),
                        )
                    }
                } catch (e: Exception) {
                    json.encodeToString(
                        BridgeResponse(
                            ok = false,
                            status = 0,
                            url = url,
                            headers = emptyMap(),
                            body = e.message.orEmpty(),
                        ),
                    )
                }
            }

            @JavascriptInterface
            fun onResult(resultJson: String) {
                deferred.complete(resultJson)
            }

            @JavascriptInterface
            fun onError(errorMessage: String) {
                deferred.completeExceptionally(IllegalStateException(errorMessage))
            }
        }

        val webView: WebView = withContext(Dispatchers.Main) {
            WebView(context.applicationContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                addJavascriptInterface(bridge, "__native")
            }
        }

        try {
            val safeScript = script.replace("</script>", "<\\/script>", ignoreCase = true)
            val html = """
                <!DOCTYPE html>
                <html>
                <head><meta charset="utf-8"></head>
                <body>
                <script>
                ${LnReaderQuickJsRunner.SHIM_JS}
                (async function() {
                    try {
                        var exports = {};
                        var module = { exports: exports };
                        (function(exports, module, require) {
                            $safeScript
                        })(exports, module, __require);
                        var plugin = (module.exports && module.exports.default) ? module.exports.default : (exports.default || module.exports);
                        var result = await ($callExpr);
                        __native.onResult(JSON.stringify(result === undefined ? null : result));
                    } catch (err) {
                        __native.onError((err && err.stack) ? err.stack : String(err));
                    }
                })();
                </script>
                </body>
                </html>
            """.trimIndent()

            withContext(Dispatchers.Main) {
                webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "utf-8", null)
            }

            return withTimeout(45_000L) {
                deferred.await()
            }
        } finally {
            withContext(Dispatchers.Main) {
                webView.stopLoading()
                webView.removeJavascriptInterface("__native")
                webView.destroy()
            }
        }
    }
}
