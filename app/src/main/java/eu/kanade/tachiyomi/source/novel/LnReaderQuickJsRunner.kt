package eu.kanade.tachiyomi.source.novel

import app.cash.quickjs.QuickJs
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

class LnReaderQuickJsRunner(
    private val client: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    interface NativeBridge {
        fun fetch(url: String, method: String, headersJson: String, body: String?): String
    }

    @Serializable
    private data class BridgeResponse(
        val ok: Boolean,
        val status: Int,
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    )

    fun popularNovels(script: String, page: Int): List<LnNovelItem> {
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.popularNovels($page, { showLatestNovels: false, filters: plugin.filters || {} })",
        )
        return json.decodeFromString(raw)
    }

    fun latestNovels(script: String, page: Int): List<LnNovelItem> {
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.popularNovels($page, { showLatestNovels: true, filters: plugin.filters || {} })",
        )
        return json.decodeFromString(raw)
    }

    fun searchNovels(script: String, query: String, page: Int): List<LnNovelItem> {
        val escaped = json.encodeToString(query)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.searchNovels($escaped, $page)",
        )
        return json.decodeFromString(raw)
    }

    fun parseNovel(script: String, novelPath: String): LnNovelDetails {
        val escaped = json.encodeToString(novelPath)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.parseNovel($escaped)",
        )
        return json.decodeFromString(raw)
    }

    fun parseChapter(script: String, chapterPath: String): String {
        val escaped = json.encodeToString(chapterPath)
        val raw = runPluginCall(
            script = script,
            callExpr = "plugin.parseChapter($escaped)",
        )
        return runCatching { json.decodeFromString<String>(raw) }.getOrDefault(raw)
    }

    internal fun runPluginCall(script: String, callExpr: String): String {
        QuickJs.create().use { qjs ->
            val bridge = object : NativeBridge {
                override fun fetch(url: String, method: String, headersJson: String, body: String?): String {
                    val headerMap = runCatching {
                        json.decodeFromString<Map<String, String>>(headersJson)
                    }.getOrDefault(emptyMap())
                    val headers = Headers.Builder().apply {
                        headerMap.forEach { (k, v) -> add(k, v) }
                    }.build()

                    val req = if (method.equals("POST", ignoreCase = true)) {
                        val contentType = headerMap.entries
                            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                            ?.value
                            ?.toMediaTypeOrNull()
                        POST(url, headers, (body ?: "").toRequestBody(contentType))
                    } else {
                        GET(url, headers)
                    }

                    return try {
                        client.newCall(req).execute().use { resp ->
                            val respHeaders = mutableMapOf<String, String>()
                            resp.headers.names().forEach { name ->
                                respHeaders[name.lowercase()] = resp.header(name).orEmpty()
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
            }

            qjs.set("__native", NativeBridge::class.java, bridge)
            qjs.evaluate(SHIM_JS)

            val wrapped = """
                var exports = {};
                var module = { exports: exports };
                (function(exports, module, require) {
                    $script
                })(exports, module, __require);
                var plugin = (module.exports && module.exports.default) ? module.exports.default : (exports.default || module.exports);
                var __out = null;
                var __err = null;
                Promise.resolve($callExpr).then(
                    function(res) { __out = JSON.stringify(res); },
                    function(err) { __err = (err && err.stack) ? err.stack : String(err); }
                );
            """.trimIndent()

            qjs.evaluate(wrapped)
            val err = qjs.evaluate("__err") as? String
            if (!err.isNullOrBlank()) {
                throw IllegalStateException(err)
            }
            val out = qjs.evaluate("__out") as? String
                ?: throw IllegalStateException("LNReader plugin returned null/pending promise")
            return out
        }
    }

    companion object {
        internal val SHIM_JS = """
            if (typeof URLSearchParams === 'undefined') {
                globalThis.URLSearchParams = function(init) {
                    this._pairs = [];
                    if (typeof init === 'string') {
                        init.replace(/^\?/, '').split('&').forEach(function(part) {
                            if (!part) return;
                            var idx = part.indexOf('=');
                            if (idx >= 0) this._pairs.push([decodeURIComponent(part.slice(0, idx)), decodeURIComponent(part.slice(idx + 1))]);
                            else this._pairs.push([decodeURIComponent(part), '']);
                        }, this);
                    } else if (init && typeof init === 'object') {
                        Object.keys(init).forEach(function(k) {
                            this._pairs.push([k, String(init[k])]);
                        }, this);
                    }
                };
                URLSearchParams.prototype.append = function(k, v) { this._pairs.push([String(k), String(v)]); };
                URLSearchParams.prototype.set = function(k, v) {
                    this._pairs = this._pairs.filter(function(p) { return p[0] !== String(k); });
                    this._pairs.push([String(k), String(v)]);
                };
                URLSearchParams.prototype.toString = function() {
                    return this._pairs.map(function(p) {
                        return encodeURIComponent(p[0]) + '=' + encodeURIComponent(p[1]);
                    }).join('&');
                };
            }

            if (typeof setTimeout === 'undefined') {
                globalThis.setTimeout = function(fn) {
                    try { fn(); } catch (_) {}
                    return 0;
                };
            }

            var __storageMap = {};
            var __VOID_TAGS = {
                area:1, base:1, br:1, col:1, embed:1, hr:1, img:1, input:1,
                link:1, meta:1, param:1, source:1, track:1, wbr:1
            };

            function __decodeEntities(s) {
                if (!s) return '';
                return s
                    .replace(/&amp;/g, '&')
                    .replace(/&lt;/g, '<')
                    .replace(/&gt;/g, '>')
                    .replace(/&quot;/g, '"')
                    .replace(/&#39;|&apos;/g, "'")
                    .replace(/&nbsp;/g, ' ')
                    .replace(/&#(\d+);/g, function(_, n) { return String.fromCharCode(parseInt(n, 10)); })
                    .replace(/&#x([0-9a-fA-F]+);/g, function(_, h) { return String.fromCharCode(parseInt(h, 16)); });
            }

            function HtmlParser(handlers) {
                this.h = handlers || {};
                this._buf = '';
            }
            HtmlParser.prototype.isVoidElement = function(name) {
                return !!__VOID_TAGS[String(name || '').toLowerCase()];
            };
            HtmlParser.prototype.write = function(chunk) {
                this._buf += (chunk || '');
            };
            HtmlParser.prototype.end = function() {
                var s = this._buf;
                this._buf = '';
                var i = 0, len = s.length;
                while (i < len) {
                    var lt = s.indexOf('<', i);
                    if (lt === -1) {
                        if (this.h.ontext) this.h.ontext(__decodeEntities(s.slice(i)));
                        break;
                    }
                    if (lt > i && this.h.ontext) {
                        this.h.ontext(__decodeEntities(s.slice(i, lt)));
                    }
                    if (s.substr(lt, 4) === '<!--') {
                        var endC = s.indexOf('-->', lt + 4);
                        i = endC === -1 ? len : endC + 3;
                        continue;
                    }
                    var gt = s.indexOf('>', lt + 1);
                    if (gt === -1) break;
                    var tagContent = s.slice(lt + 1, gt).trim();
                    i = gt + 1;
                    if (!tagContent || tagContent[0] === '!') continue;
                    if (tagContent[0] === '/') {
                        var closeName = tagContent.slice(1).trim().split(/\s+/)[0].toLowerCase();
                        if (this.h.onclosetag) this.h.onclosetag(closeName);
                        continue;
                    }
                    var selfClosing = tagContent[tagContent.length - 1] === '/';
                    if (selfClosing) tagContent = tagContent.slice(0, -1).trim();
                    var spIdx = tagContent.search(/[\s/]/);
                    var tagName = (spIdx === -1 ? tagContent : tagContent.slice(0, spIdx)).toLowerCase();
                    var attrStr = spIdx === -1 ? '' : tagContent.slice(spIdx);
                    var attribs = {};
                    var attrRe = /([^\s=/>]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?/g;
                    var m;
                    while ((m = attrRe.exec(attrStr)) !== null) {
                        attribs[m[1].toLowerCase()] = __decodeEntities(m[2] !== undefined ? m[2] : (m[3] !== undefined ? m[3] : (m[4] || '')));
                    }
                    if (this.h.onopentag) this.h.onopentag(tagName, attribs);
                    if (!selfClosing && (tagName === 'script' || tagName === 'style')) {
                        var closeTagRe = new RegExp('</' + tagName + '\\s*>', 'i');
                        var rest = s.slice(i);
                        var cm = closeTagRe.exec(rest);
                        var rawEnd = cm ? i + cm.index : len;
                        if (rawEnd > i && this.h.ontext) {
                            this.h.ontext(s.slice(i, rawEnd));
                        }
                        if (this.h.onclosetag) this.h.onclosetag(tagName);
                        i = cm ? rawEnd + cm[0].length : len;
                        continue;
                    }
                    if (selfClosing || this.isVoidElement(tagName)) {
                        if (this.h.onclosetag) this.h.onclosetag(tagName);
                    }
                }
                if (this.h.onend) this.h.onend();
            };

            function __require(name) {
                if (name === '@libs/fetch') {
                    var fetchApi = function(url, init) {
                        init = init || {};
                        var method = init.method || 'GET';
                        var headers = init.headers || {};
                        var body = init.body !== undefined ? String(init.body) : null;
                        var raw = __native.fetch(String(url), String(method), JSON.stringify(headers), body);
                        var res = JSON.parse(raw);
                        return Promise.resolve({
                            ok: res.ok,
                            status: res.status,
                            url: res.url,
                            headers: {
                                get: function(k) { return res.headers[String(k).toLowerCase()] || null; }
                            },
                            text: function() { return Promise.resolve(res.body); },
                            json: function() { return Promise.resolve(JSON.parse(res.body)); }
                        });
                    };
                    return {
                        fetchApi: fetchApi,
                        fetchText: function(url, init) {
                            return fetchApi(url, init).then(function(r) { return r.text(); });
                        }
                    };
                }
                if (name === '@libs/filterInputs') {
                    return {
                        FilterTypes: {
                            TextInput: 'Text',
                            Picker: 'Picker',
                            CheckboxGroup: 'Checkbox',
                            ExcludableCheckboxGroup: 'XCheckbox',
                            Switch: 'Switch'
                        }
                    };
                }
                if (name === '@libs/novelStatus') {
                    return {
                        NovelStatus: {
                            Unknown: 'Unknown',
                            Ongoing: 'Ongoing',
                            Completed: 'Completed',
                            Licensed: 'Licensed',
                            PublishingFinished: 'Publishing Finished',
                            Cancelled: 'Cancelled',
                            OnHiatus: 'On Hiatus'
                        }
                    };
                }
                if (name === '@libs/isAbsoluteUrl') {
                    return {
                        isUrlAbsolute: function(u) { return /^https?:\/\//i.test(String(u || '')); }
                    };
                }
                if (name === '@libs/storage') {
                    return {
                        storage: {
                            get: function(k) { return __storageMap[k]; },
                            set: function(k, v) { __storageMap[k] = v; },
                            delete: function(k) { delete __storageMap[k]; },
                            clearAll: function() { __storageMap = {}; }
                        }
                    };
                }
                if (name === 'htmlparser2') {
                    return { Parser: HtmlParser };
                }
                return {};
            }
        """.trimIndent()
    }
}
