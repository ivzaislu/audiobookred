package com.example.data.parser

import com.example.data.model.ChapterDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbredAudiobooSluhPlayerTest {
    private val token =
        "127373.0.1797774181.5cd51ad0dd97806448f2.557f3ac3fb4130dab50f23645857a99f5d4457f99af345cddeba4fe6f5185692"

    @Test
    fun `sluh player token is read from the lazy iframe and absent on legacy pages`() {
        val html = """
            <html><body>
              <div id="ab-kino-preview" style="display:none">
                <iframe title="Прослушивание" referrerpolicy="no-referrer" data-src="/sluh/$token" style="display:none;width:100%;height:440px;border:0"></iframe>
                <button type="button">Открыть в PlayerJS</button>
              </div>
            </body></html>
        """.trimIndent()
        assertEquals(token, AbredAudiobooDleParser.sluhPlayerToken(html))

        val legacy = """
            <html><body><audio src="/engine/go.php?url=abc123"></audio></body></html>
        """.trimIndent()
        assertNull(AbredAudiobooDleParser.sluhPlayerToken(legacy))
    }

    @Test
    fun `manifest maps direct mirrors first and peer-relay audio endpoints second`() {
        val manifest = """
            {
              "p2p": true,
              "admin": false,
              "title": "Тестовая книга",
              "version": "cd758ce0233e362bcd7f",
              "tracks": [
                {"name": "01", "duration": null, "direct": ["", "https://archive.org/download/test/01.mp3"]},
                {"name": "02", "duration": 3661, "direct": []},
                {"name": "", "duration": null, "direct": []}
              ]
            }
        """.trimIndent()
        val chapters = AbredAudiobooDleParser.parseSluhChapters(
            rawManifest = manifest,
            playerBaseUrl = "https://audioboo.org/sluh/$token",
            bookId = "audioboo:roman/1-test.html",
        )
        assertEquals(3, chapters.size)
        assertEquals("https://archive.org/download/test/01.mp3", chapters[0].streamUrl)
        assertEquals("https://audioboo.org/sluh/$token/audio/1/cd758ce0233e362bcd7f", chapters[1].streamUrl)
        assertEquals("https://audioboo.org/sluh/$token/audio/2/cd758ce0233e362bcd7f", chapters[2].streamUrl)
        assertEquals("01", chapters[0].title)
        assertEquals("Часть 3", chapters[2].title)
        assertEquals(0L, chapters[0].durationSeconds)
        assertEquals(3661L, chapters[1].durationSeconds)
        assertEquals(listOf(0, 1, 2), chapters.map { it.position })
        assertEquals("audioboo:roman/1-test.html:chapter:1", chapters[0].id)
    }

    @Test
    fun `tracks without mirrors are skipped when peer relay is disabled`() {
        val manifest = """
            {"p2p": false, "version": "v1", "tracks": [{"name": "01", "duration": null, "direct": []}]}
        """.trimIndent()
        val chapters = AbredAudiobooDleParser.parseSluhChapters(
            manifest,
            "https://audioboo.org/sluh/$token",
            "audioboo:roman/1-test.html",
        )
        assertTrue(chapters.isEmpty())
    }

    @Test
    fun `malformed versions never reach the audio stream url`() {
        val manifest = """
            {"p2p": true, "version": "../../engine/go.php", "tracks": [{"name": "01", "duration": null, "direct": []}]}
        """.trimIndent()
        val chapters = AbredAudiobooDleParser.parseSluhChapters(
            manifest,
            "https://audioboo.org/sluh/$token",
            "audioboo:roman/1-test.html",
        )
        assertTrue(chapters.isEmpty())

        val padded = """
            {"p2p": true, "version": " v1 ", "tracks": [{"name": "01", "duration": null, "direct": []}]}
        """.trimIndent()
        val ok = AbredAudiobooDleParser.parseSluhChapters(
            padded,
            "https://audioboo.org/sluh/$token",
            "audioboo:roman/1-test.html",
        )
        assertEquals(1, ok.size)
        assertEquals("https://audioboo.org/sluh/$token/audio/0/v1", ok.single().streamUrl)
    }

    @Test
    fun `broken manifests degrade to empty chapter lists`() {
        assertTrue(
            AbredAudiobooDleParser.parseSluhChapters(
                "not json",
                "https://audioboo.org/sluh/$token",
                "audioboo:roman/1-test.html",
            ).isEmpty()
        )
    }

    @Test
    fun `parseBook prefers sluh chapters over the legacy media scan`() {
        val html = """
            <html><head><meta property="og:title" content="Тестовая книга"></head><body id="pmovie">
              <div id="ab-kino-preview">
                <iframe data-src="/sluh/$token"></iframe>
              </div>
            </body></html>
        """.trimIndent()
        val sluhChapters = listOf(
            ChapterDto(
                id = "audioboo:roman/1-test.html:chapter:1",
                position = 0,
                title = "01",
                durationSeconds = 0L,
                streamUrl = "https://audioboo.org/sluh/$token/audio/0/cd758ce0233e362bcd7f",
            )
        )
        val book = AbredAudiobooDleParser.parseBook(
            rawHtml = html,
            pageUrl = "https://audioboo.org/roman/1-test.html",
            bookId = "audioboo:roman/1-test.html",
            externalPath = "roman/1-test.html",
            sluhChapters = sluhChapters,
        )
        assertEquals(1, book.chapters.size)
        assertEquals("https://audioboo.org/sluh/$token/audio/0/cd758ce0233e362bcd7f", book.chapters.single().streamUrl)
    }
}
