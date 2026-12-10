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
        private val BASE_SHIM_JS = """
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
                this._paused = false;
                this.startIndex = 0;
                this.endIndex = 0;
            }
            HtmlParser.prototype.pause = function() { this._paused = true; };
            HtmlParser.prototype.resume = function() { this._paused = false; };
            HtmlParser.prototype.reset = function() { this._buf = ''; this._paused = false; this.startIndex = 0; this.endIndex = 0; };
            HtmlParser.prototype.parseComplete = function(data) { this.write(data); this.end(); };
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
                    if (this._paused) return;
                    var lt = s.indexOf('<', i);
                    if (lt === -1) {
                        if (this.h.ontext) this.h.ontext(__decodeEntities(s.slice(i)));
                        break;
                    }
                    if (lt > i && this.h.ontext) {
                        this.h.ontext(__decodeEntities(s.slice(i, lt)));
                    }
                    if (this._paused) return;
                    if (s.substr(lt, 4) === '<!--') {
                        var endC = s.indexOf('-->', lt + 4);
                        if (this.h.oncomment) this.h.oncomment(s.slice(lt + 4, endC === -1 ? len : endC));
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
                    this.startIndex = lt;
                    this.endIndex = gt;
                    if (this.h.onopentagname) this.h.onopentagname(tagName);
                    if (this.h.onattribute) {
                        for (var an in attribs) {
                            if (Object.prototype.hasOwnProperty.call(attribs, an)) this.h.onattribute(an, attribs[an], '"');
                        }
                    }
                    if (this.h.onopentag) this.h.onopentag(tagName, attribs);
                    if (this._paused) return;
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
                        if (this.h.onclosetag) this.h.onclosetag(tagName, true);
                    }
                }
                if (this.h.onend) this.h.onend();
            };

            // ---- minimal UTF-8 / base64 globals (QuickJS has none; the WebView already has them) ----
            if (typeof TextEncoder === 'undefined') {
                globalThis.TextEncoder = function() { this.encoding = 'utf-8'; };
                TextEncoder.prototype.encode = function(str) {
                    var s = unescape(encodeURIComponent(String(str === undefined ? '' : str)));
                    var out = new Uint8Array(s.length);
                    for (var i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
                    return out;
                };
            }
            if (typeof TextDecoder === 'undefined') {
                globalThis.TextDecoder = function() { this.encoding = 'utf-8'; };
                TextDecoder.prototype.decode = function(bytes) {
                    if (!bytes) return '';
                    var u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes.buffer || bytes);
                    var s = '';
                    for (var i = 0; i < u8.length; i += 4096) s += String.fromCharCode.apply(null, u8.subarray(i, i + 4096));
                    try { return decodeURIComponent(escape(s)); } catch (e) { return s; }
                };
            }
            if (typeof btoa === 'undefined') {
                var __B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
                globalThis.btoa = function(input) {
                    var str = String(input), out = '';
                    for (var i = 0; i < str.length; i += 3) {
                        var a = str.charCodeAt(i), b = str.charCodeAt(i + 1), c = str.charCodeAt(i + 2);
                        out += __B64.charAt(a >> 2) + __B64.charAt(((a & 3) << 4) | ((b || 0) >> 4)) +
                            (i + 1 < str.length ? __B64.charAt(((b & 15) << 2) | ((c || 0) >> 6)) : '=') +
                            (i + 2 < str.length ? __B64.charAt(c & 63) : '=');
                    }
                    return out;
                };
                globalThis.atob = function(input) {
                    var str = String(input).replace(/[=\s]+/g, ''), out = '', bits = 0, acc = 0;
                    for (var i = 0; i < str.length; i++) {
                        var v = __B64.indexOf(str.charAt(i));
                        if (v < 0) throw new Error('Invalid character');
                        acc = (acc << 6) | v; bits += 6;
                        if (bits >= 8) { bits -= 8; out += String.fromCharCode((acc >> bits) & 255); }
                    }
                    return out;
                };
            }

            // ---- require() registry. Libraries are built lazily and cached; unknown ones fail loudly ----
            var __libCache = {};
            var __libFactories = {
                '@libs/fetch': function() {
                    var fetchApi = function(url, init) {
                        init = init || {};
                        var method = init.method || 'GET';
                        var headers = init.headers || {};
                        var body = init.body !== undefined && init.body !== null ? String(init.body) : null;
                        var raw = __native.fetch(String(url), String(method), JSON.stringify(headers), body);
                        var res = JSON.parse(raw);
                        var response = {
                            ok: res.ok,
                            status: res.status,
                            url: res.url,
                            headers: {
                                get: function(k) { return res.headers[String(k).toLowerCase()] || null; },
                                has: function(k) { return Object.prototype.hasOwnProperty.call(res.headers, String(k).toLowerCase()); }
                            },
                            text: function() { return Promise.resolve(res.body); },
                            json: function() { return Promise.resolve(JSON.parse(res.body)); },
                            // The native bridge only carries text, so binary bodies are NOT preserved here.
                            arrayBuffer: function() { return Promise.resolve(new TextEncoder().encode(res.body).buffer); },
                            clone: function() { return response; }
                        };
                        return Promise.resolve(response);
                    };
                    return {
                        fetchApi: fetchApi,
                        fetchText: function(url, init) {
                            return fetchApi(url, init).then(function(r) { return r.text(); });
                        }
                    };
                },
                '@libs/filterInputs': function() {
                    return {
                        FilterTypes: {
                            TextInput: 'Text',
                            Picker: 'Picker',
                            CheckboxGroup: 'Checkbox',
                            ExcludableCheckboxGroup: 'XCheckbox',
                            Switch: 'Switch'
                        }
                    };
                },
                '@libs/novelStatus': function() {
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
                },
                '@libs/isAbsoluteUrl': function() {
                    return {
                        isUrlAbsolute: function(u) { return /^https?:\/\//i.test(String(u || '')); }
                    };
                },
                '@libs/storage': function() {
                    var webStore = { get: function() { return {}; } };
                    return {
                        storage: {
                            get: function(k) { return __storageMap[k]; },
                            set: function(k, v) { __storageMap[k] = v; },
                            delete: function(k) { delete __storageMap[k]; },
                            clearAll: function() { __storageMap = {}; },
                            getAllKeys: function() { return Object.keys(__storageMap); }
                        },
                        localStorage: webStore,
                        sessionStorage: webStore
                    };
                },
                'htmlparser2': function() { return { Parser: HtmlParser }; },
                'cheerio': __makeCheerio,
                'dayjs': __makeDayjs,
                '@libs/pluginError': __makePluginError,
                '@libs/aes': __makeAes
            };

            function __require(name) {
                name = String(name);
                if (Object.prototype.hasOwnProperty.call(__libCache, name)) return __libCache[name];
                var factory = Object.prototype.hasOwnProperty.call(__libFactories, name) ? __libFactories[name] : null;
                if (!factory && /^dayjs\/(plugin|locale)\//.test(name)) {
                    // dayjs plugins/locales are accepted but ignored: the dayjs shim implements what plugins use directly
                    factory = function() { var noop = function() {}; noop.default = noop; noop.__esModule = true; return noop; };
                }
                if (!factory) throw new Error('Unsupported plugin library: ' + name);
                return (__libCache[name] = factory());
            }
        """.trimIndent()

        /** Everything a plugin needs: globals, the shared JS libraries and the `__require` registry. */
        internal val SHIM_JS: String = listOf(
            LnReaderJsLibs.CHEERIO_JS,
            LnReaderJsLibs.DAYJS_JS,
            LnReaderJsLibs.PLUGIN_ERROR_JS,
            LnReaderJsLibs.AES_JS,
            BASE_SHIM_JS,
        ).joinToString("\n")
    }
}
