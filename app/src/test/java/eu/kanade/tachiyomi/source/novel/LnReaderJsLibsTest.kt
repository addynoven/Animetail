package eu.kanade.tachiyomi.source.novel

import app.cash.quickjs.QuickJs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Exercises the JS libraries LNReader plugins `require()` (cheerio, dayjs, @libs/pluginError, @libs/aes).
 *
 * The same [LnReaderQuickJsRunner.SHIM_JS] that ships in the app is evaluated by a plain JS engine: `node`
 * when present on the host, plus the real QuickJS runner when libquickjs can load on the host JVM.
 * Each test is skipped (not failed) when its engine is unavailable.
 */
class LnReaderJsLibsTest {

    private val nodeAvailable: Boolean by lazy {
        runCatching {
            val p = ProcessBuilder("node", "--version").redirectErrorStream(true).start()
            p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
    }

    /** Runs [body] after the shim in node and returns what it `console.log`s. */
    private fun runNode(body: String): String {
        assumeTrue(nodeAvailable, "node not available on this host")
        val file = File.createTempFile("lnreader-shim", ".js")
        try {
            file.writeText(
                "var __native = { fetch: function() { throw new Error('no network in tests'); } };\n" +
                    LnReaderQuickJsRunner.SHIM_JS + "\n" + body,
            )
            val p = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            assertTrue(p.waitFor(60, TimeUnit.SECONDS), "node timed out")
            assertEquals(0, p.exitValue(), "node failed:\n$out")
            return out.trim()
        } finally {
            file.delete()
        }
    }

    @Test
    fun `cheerio load resolves selectors and traversal like a plugin uses them`() {
        val out = runNode(
            """
            var c = __require('cheerio');
            var ${'$'} = (0, c.load)('<div id="m" class="a b"><ul><li class="x">One<li class="y"><a href="/u?a=1&amp;b=2" data-id="5">Two</a><li>Three <span>3</span></ul><p>p1<p>p2</div><img src="i.png">');
            var r = [];
            r.push(${'$'}('li').length);
            r.push(${'$'}('li.y a').attr('href'));
            r.push(${'$'}('a').data('id'));
            r.push(${'$'}('ul').children().map(function (i, e) { return ${'$'}(e).text(); }).get().join('|'));
            r.push(${'$'}('li.x').next().attr('class'));
            r.push(${'$'}('a').closest('div').hasClass('b'));
            r.push(${'$'}('li').filter(function (i) { return i > 0; }).length);
            r.push(${'$'}('li').not('.x').length);
            r.push(${'$'}('li:has(a)').length);
            r.push(${'$'}('p').first().text() + ${'$'}('p').last().text());
            r.push(${'$'}('li').eq(2).find('span').text());
            r.push(${'$'}('img').attr('src'));
            ${'$'}('li.x').remove();
            r.push(${'$'}('ul').html().indexOf('One') === -1);
            r.push(${'$'}('li:contains("Three")').length);
            r.push(${'$'}('li').get().length + ${'$'}('li').toArray().length);
            console.log(JSON.stringify(r));
            """.trimIndent(),
        )
        assertEquals(
            """[3,"/u?a=1&b=2",5,"One|Two|Three 3","y",true,2,2,1,"p1p2","3","i.png",true,1,4]""",
            out,
        )
    }

    @Test
    fun `cheerio exposes node properties plugins read directly`() {
        val out = runNode(
            """
            var ${'$'} = __require('cheerio').load('<p>a<b class="k">b</b></p>');
            var el = ${'$'}('p')[0];
            console.log(JSON.stringify([el.name, el.tagName, el.children.length, el.children[0].type, el.children[0].data, el.children[1].attribs['class'], ${'$'}.html(${'$'}('b'))]));
            """.trimIndent(),
        )
        assertEquals("""["p","p",2,"text","a","k","<b class=\"k\">b</b>"]""", out)
    }

    @Test
    fun `dayjs shim covers parsing formatting and arithmetic plugins use`() {
        val out = runNode(
            """
            var dayjs = __require('dayjs');
            dayjs.extend(__require('dayjs/plugin/customParseFormat'));
            var d = dayjs('2024-03-15T10:20:30Z');
            console.log(JSON.stringify([
                d.unix(), d.valueOf(), d.toDate().getTime(), d.isValid(), dayjs('nope').isValid(),
                dayjs('15/03/2024', 'DD/MM/YYYY').format('YYYY-MM-DD'),
                dayjs('2024-03-15T00:00:00Z').subtract(1, 'day').unix() - dayjs('2024-03-15T00:00:00Z').unix(),
                dayjs().subtract(2, 'hours').valueOf() < Date.now(),
            ]));
            """.trimIndent(),
        )
        assertEquals("""[1710498030,1710498030000,1710498030000,true,false,"2024-03-15",-86400,true]""", out)
    }

    @Test
    fun `pluginError checkResponse matches the LNReader semantics`() {
        val out = runNode(
            """
            var pe = __require('@libs/pluginError');
            var r = [typeof pe.PluginError, typeof pe.createPluginError, typeof pe.httpError];
            r.push(pe.checkResponse({ ok: true, status: 200 }).status);
            r.push(pe.checkResponse({ ok: false, status: 404 }, { search: true }).status);
            try { pe.checkResponse({ ok: false, status: 404, url: 'https://x.test/a' }, { notFoundCode: pe.PluginError.NovelNotFound }); }
            catch (e) { r.push(e.name, e.message === pe.PluginError.NovelNotFound, e.status, pe.isPluginError(e)); }
            try { pe.checkResponse({ ok: false, status: 503 }); } catch (e) { r.push(e.message === pe.PluginError.Cloudflare); }
            console.log(JSON.stringify(r));
            """.trimIndent(),
        )
        assertEquals("""["object","function","function",200,404,"PluginError",true,404,true,true]""", out)
    }

    @Test
    fun `aes gcm matches the NIST test vector and round trips`() {
        val out = runNode(
            """
            var aes = __require('@libs/aes');
            function hex(u) { return Array.prototype.map.call(u, function (b) { return ('0' + b.toString(16)).slice(-2); }).join(''); }
            var g = aes.gcm(new Uint8Array(16), new Uint8Array(12));
            var enc = g.encrypt(new Uint8Array(16));
            var msg = new TextEncoder().encode('chapter text');
            var g2 = aes.gcm(new Uint8Array(32).fill(7), new Uint8Array(12).fill(9));
            var bad = null;
            try { g.decrypt(new Uint8Array(32)); } catch (e) { bad = e.message; }
            console.log(JSON.stringify([hex(enc), new TextDecoder().decode(g2.decrypt(g2.encrypt(msg))), bad]));
            """.trimIndent(),
        )
        assertEquals(
            """["0388dace60b6a392f328c2b971b2fe78ab6e47d42cec13bdf53a67b21257bddf","chapter text","aes/gcm: invalid ghash tag"]""",
            out,
        )
    }

    @Test
    fun `unknown libraries throw a readable error instead of returning an empty object`() {
        val out = runNode(
            """
            var msg = null;
            try { __require('some-lib-we-do-not-have'); } catch (e) { msg = e.message; }
            console.log(msg);
            """.trimIndent(),
        )
        assertEquals("Unsupported plugin library: some-lib-we-do-not-have", out)
    }

    @Test
    fun `every library plugins require resolves to a non empty export`() {
        val out = runNode(
            """
            var names = ['@libs/fetch', '@libs/filterInputs', '@libs/novelStatus', '@libs/isAbsoluteUrl', '@libs/storage',
                'htmlparser2', 'cheerio', 'dayjs', '@libs/pluginError', '@libs/aes'];
            console.log(names.filter(function (n) { return Object.keys(__require(n)).length === 0 && typeof __require(n) !== 'function'; }).join(',') || 'ok');
            """.trimIndent(),
        )
        assertEquals("ok", out)
    }

    @Test
    fun `cheerio matches real cheerio 1_0 on every public instance method`() {
        val ops = javaClass.getResource("/lnreader/cheerio-ops.js")!!.readText()
        val expected = javaClass.getResource("/lnreader/cheerio-expected.json")!!.readText().trim()
        val out = runNode(
            "var __LOAD = __require('cheerio').load;\n" + ops + "\nconsole.log(JSON.stringify(__out));",
        )
        // compare op by op so a failure names the method
        val exp = Json.parseToJsonElement(expected).jsonObject
        val got = Json.parseToJsonElement(out).jsonObject
        val bad = exp.keys.filter { exp[it].toString() != got[it].toString() }
        assertTrue(bad.isEmpty(), "cheerio ops differ from real cheerio: ${bad.joinToString { "$it expected=${exp[it]} got=${got[it]}" }}")
    }

    @Test
    fun `FreeWebNovel chapter chain addBack contents filter works`() {
        val out = runNode(
            """
            var ${'$'} = __require('cheerio').load('<div class="txt"><p>One <b>two</b></p><p>three</p></div>');
            ${'$'}('.txt, #chr-content').find('*').addBack().contents().filter(function (i, el) { return el.type === 'text'; })
                .each(function (i, el) { el.data = el.data.toUpperCase(); });
            console.log(${'$'}('.txt').html());
            """.trimIndent(),
        )
        assertEquals("<p>ONE <b>TWO</b></p><p>THREE</p>", out)
    }

    @Test
    fun `calling a cheerio method that does not exist names it`() {
        val out = runNode(
            """
            var ${'$'} = __require('cheerio').load('<p>x</p>');
            var msg = null;
            try { ${'$'}('p').noSuchMethod(); } catch (e) { msg = e.message; }
            console.log(msg + '|' + (${'$'}('p').then === undefined) + '|' + JSON.stringify(${'$'}('p').length));
            """.trimIndent(),
        )
        assertEquals("cheerio method '.noSuchMethod()' is not supported by the Animetail LNReader runtime|true|1", out)
    }

    @Test
    fun `cheerio xmlMode keeps case, cdata and self closing tags`() {
        val out = runNode(
            """
            var ${'$'} = __require('cheerio').load('<?xml version="1.0"?><pkg><Item id="a" href="x"/><t><![CDATA[a<b]]></t></pkg>', { xmlMode: true });
            console.log(JSON.stringify([${'$'}('Item').attr('href'), ${'$'}('t').text(), ${'$'}.xml()]));
            """.trimIndent(),
        )
        assertEquals("""["x","a<b","<?xml version=\"1.0\"?><pkg><Item id=\"a\" href=\"x\"/><t><![CDATA[a<b]]></t></pkg>"]""", out)
    }

    @Test
    fun `htmlparser2 parser supports pause and the open tag name and attribute hooks`() {
        val out = runNode(
            """
            var Parser = __require('htmlparser2').Parser;
            var log = [];
            var p = new Parser({
                onopentagname: function (n) { log.push('name:' + n); },
                onattribute: function (k, v) { log.push(k + '=' + v); },
                onopentag: function (n) { log.push('open:' + n); },
                ontext: function (t) { log.push('text:' + t); },
                onclosetag: function (n) { log.push('close:' + n); if (n === 'p') p.pause(); }
            });
            p.write('<div a="1"><p>hi</p><p>never</p></div>');
            p.end();
            console.log(log.join(','));
            """.trimIndent(),
        )
        assertEquals("name:div,a=1,open:div,name:p,open:p,text:hi,close:p", out)
    }

    private fun mockClient(html: String): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(html.toResponseBody("text/html; charset=utf-8".toMediaType()))
                .build()
        }
        .build()

    @Test
    fun `plugin using cheerio and checkResponse runs end to end on QuickJs`() {
        val loaded = runCatching { QuickJs.create().close(); true }.getOrDefault(false)
        assumeTrue(loaded, "Skipping native QuickJs test on host JVM without libquickjs")

        val plugin = """
            var cheerio = require("cheerio");
            var fetchLib = require("@libs/fetch");
            var pe = require("@libs/pluginError");
            exports.default = {
                popularNovels: function (page) {
                    return fetchLib.fetchApi("https://example.com/popular/" + page).then(function (res) {
                        pe.checkResponse(res);
                        return res.text();
                    }).then(function (html) {
                        var ${'$'} = (0, cheerio.load)(html);
                        return ${'$'}("a.novel").map(function (i, el) {
                            return { name: ${'$'}(el).text().trim(), path: ${'$'}(el).attr("href"), cover: ${'$'}(el).attr("data-cover") };
                        }).get();
                    });
                }
            };
        """.trimIndent()
        val client = mockClient(
            """<html><body><a class="novel" href="n/1" data-cover="c.jpg"> First </a><a class="novel" href="n/2">Second</a></body></html>""",
        )
        val items = LnReaderQuickJsRunner(client).popularNovels(plugin, 1)
        assertEquals(listOf("First", "Second"), items.map { it.name })
        assertEquals(listOf("n/1", "n/2"), items.map { it.path })
    }
}
