package eu.kanade.tachiyomi.source.novel

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

class LnReaderQuickJsRunnerTest {

    private fun mockClient(htmlByPath: Map<String, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val html = htmlByPath.entries.firstOrNull { url.contains(it.key) }?.value ?: ""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(html.toResponseBody("text/html; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()
    }

    private val samplePlugin = """
        const { Parser } = require("htmlparser2");
        const { fetchApi } = require("@libs/fetch");

        class MockNovelPlugin {
            constructor() {
                this.id = "mock-novel";
                this.name = "MockNovel";
                this.site = "https://example.com";
                this.version = "1.0.0";
            }

            async popularNovels(page) {
                const res = await fetchApi(this.site + "/popular/" + page);
                const body = await res.text();
                const novels = [];
                let inTitle = false;
                let current = null;
                const parser = new Parser({
                    onopentag(name, attribs) {
                        if (name === "a" && attribs.class === "novel-link") {
                            inTitle = true;
                            current = { name: "", path: attribs.href, cover: attribs["data-cover"] || "" };
                        }
                    },
                    ontext(text) {
                        if (inTitle && current) current.name += text;
                    },
                    onclosetag(name) {
                        if (name === "a" && inTitle && current) {
                            current.name = current.name.trim();
                            novels.push(current);
                            inTitle = false;
                            current = null;
                        }
                    }
                });
                parser.write(body);
                parser.end();
                return novels;
            }

            async parseNovel(novelPath) {
                const res = await fetchApi(this.site + "/" + novelPath);
                const body = await res.text();
                const chapters = [];
                let inChapter = false;
                let currentCh = null;
                const parser = new Parser({
                    onopentag(name, attribs) {
                        if (name === "a" && attribs.class === "ch-link") {
                            inChapter = true;
                            currentCh = { name: "", path: attribs.href };
                        }
                    },
                    ontext(text) {
                        if (inChapter && currentCh) currentCh.name += text;
                    },
                    onclosetag(name) {
                        if (name === "a" && inChapter && currentCh) {
                            currentCh.name = currentCh.name.trim();
                            chapters.push(currentCh);
                            inChapter = false;
                            currentCh = null;
                        }
                    }
                });
                parser.write(body);
                parser.end();
                return {
                    path: novelPath,
                    name: "Test Novel",
                    author: "Author A",
                    summary: "A great story.",
                    chapters: chapters
                };
            }

            async parseChapter(chapterPath) {
                const res = await fetchApi(this.site + "/" + chapterPath);
                return await res.text();
            }
        }

        exports.default = new MockNovelPlugin();
    """.trimIndent()

    @Test
    fun `sourceIdFor and isLnReaderId are deterministic and scoped`() {
        val id1 = LnReaderNovelSource.sourceIdFor("royalroad")
        val id2 = LnReaderNovelSource.sourceIdFor("royalroad")
        val id3 = LnReaderNovelSource.sourceIdFor("freewebnovel")
        assertEquals(id1, id2)
        assertTrue(id1 != id3)
        assertTrue(LnReaderNovelSource.isLnReaderId(id1))
        assertFalse(LnReaderNovelSource.isLnReaderId(0L))
    }

    @Test
    fun `popularNovels parseNovel and parseChapter work with QuickJs and htmlparser2`() {
        val quickJsLoaded = runCatching { app.cash.quickjs.QuickJs.create().close(); true }
            .getOrDefault(false)
        assumeTrue(quickJsLoaded, "Skipping native QuickJs test on host JVM without libquickjs")

        val client = mockClient(
            mapOf(
                "/popular/1" to """
                    <html><body>
                      <a class="novel-link" href="novel/1" data-cover="https://example.com/c1.jpg">First Novel</a>
                      <a class="novel-link" href="novel/2" data-cover="https://example.com/c2.jpg">Second Novel</a>
                    </body></html>
                """.trimIndent(),
                "/novel/1" to """
                    <html><body>
                      <a class="ch-link" href="ch/1">Chapter 1: Beginning</a>
                      <a class="ch-link" href="ch/2">Chapter 2: Journey</a>
                    </body></html>
                """.trimIndent(),
                "/ch/1" to "<p>Hello world paragraph one.</p><p>Second paragraph.</p>",
            ),
        )

        val runner = LnReaderQuickJsRunner(client)

        val popular = runner.popularNovels(samplePlugin, 1)
        assertEquals(2, popular.size)
        assertEquals("First Novel", popular[0].name)
        assertEquals("novel/1", popular[0].path)

        val details = runner.parseNovel(samplePlugin, "novel/1")
        assertEquals("Test Novel", details.name)
        assertEquals("Author A", details.author)
        assertEquals(2, details.chapters.size)
        assertEquals("Chapter 1: Beginning", details.chapters[0].name)

        val chapterHtml = runner.parseChapter(samplePlugin, "ch/1")
        assertTrue(chapterHtml.contains("Hello world paragraph one."))
    }
}
