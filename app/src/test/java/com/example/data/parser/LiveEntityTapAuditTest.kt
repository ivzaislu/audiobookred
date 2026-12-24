package com.example.data.parser

import com.example.data.model.BookDetailDto
import com.example.data.model.GenreDto
import com.example.data.model.LiveCatalogItemDto
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Сквозной аудит тапов по сущностям (автор / чтец / жанр / цикл) во всех источниках.
 *
 * Контракт цепочки: id, который парсер выдаёт в PersonDto/GenreDto/audioSeries,
 * обязан (1) проходить hub-гейт [isSafeLiveEntityRef], (2) приниматься собственным
 * parseEntityRef/canBrowse* источника, (3) маршрутизироваться реестром в тот же
 * источник. Для DLE-семейства дополнительно проверяется round-trip с литеральными
 * пробелами в href (device-smoke 0.5.3.8.6.3): браузер кодирует пробел как %20,
 * java.net.URI на пробеле бросает исключение, и id терялся молча.
 */
class LiveEntityTapAuditTest {
    private data class EntityCase(
        val source: String,
        val id: String,
        val accept: (String) -> Boolean,
    )

    private val acceptedCases = listOf(
        // Audiopolka: токены числовые; чтец — kind "voice".
        EntityCase(AUDIOPOLKA_SOURCE, "audiopolka:author:1") { AplParserSupport.parseEntityRef(it, "author") != null },
        EntityCase(AUDIOPOLKA_SOURCE, "audiopolka:voice:2") { AplParserSupport.parseEntityRef(it, "voice") != null },
        EntityCase(AUDIOPOLKA_SOURCE, "audiopolka:genre:15") { AplParserSupport.parseEntityRef(it, "genre") != null },
        // UkNig: slug-токены без слэшей; чтец — kind "reader".
        EntityCase(UKNIG_SOURCE, "uknig:author:ekaterina-yudina") { AbredUknigHtmlParser.parseEntityRef(it, "author") != null },
        EntityCase(UKNIG_SOURCE, "uknig:reader:marina-vysotskaya") { AbredUknigHtmlParser.parseEntityRef(it, "reader") != null },
        EntityCase(UKNIG_SOURCE, "uknig:genre:detectiv") { AbredUknigHtmlParser.parseEntityRef(it, "genre") != null },
        // Audioboo: %-кодированные токены (пробел уже %20).
        EntityCase(AUDIOBOO_SOURCE, "audioboo:author:%D0%9A%D0%BE%D0%BD%D0%BD%D0%BE%D0%BB%D0%BB%D0%B8%20%D0%94%D0%B6%D0%BE%D0%BD") {
            AbredAudiobooDleParser.parseEntityRef(it, "author") != null
        },
        EntityCase(AUDIOBOO_SOURCE, "audioboo:narrator:%D0%A1%D1%82%D0%B8%D0%BB%20%D0%93%D0%B0%D1%80%D1%80%D0%B8") {
            AbredAudiobooDleParser.parseEntityRef(it, "narrator") != null
        },
        EntityCase(AUDIOBOO_SOURCE, "audioboo:genre:mistic") { AbredAudiobooDleParser.parseEntityRef(it, "genre") != null },
        // Knigavuhe: одиночный сегмент пути.
        EntityCase(KNIGAVUHE_SOURCE, "knigavuhe:author:ivan-ivanov") { AbredKnigavuheHtmlParser.parseEntityRef(it, "author") != null },
        EntityCase(KNIGAVUHE_SOURCE, "knigavuhe:reader:petr-petrov") { AbredKnigavuheHtmlParser.parseEntityRef(it, "reader") != null },
        EntityCase(KNIGAVUHE_SOURCE, "knigavuhe:genre:triller") { AbredKnigavuheHtmlParser.parseEntityRef(it, "genre") != null },
        // BazaKnig: безопасные токены.
        EntityCase(BAZAKNIG_SOURCE, "bazaknig:author:8802-tainikovskii") { AbredBazaKnigHtmlParser.parseEntityRef(it, "author") != null },
        EntityCase(BAZAKNIG_SOURCE, "bazaknig:narrator:124-keinz-oleg") { AbredBazaKnigHtmlParser.parseEntityRef(it, "narrator") != null },
        EntityCase(BAZAKNIG_SOURCE, "bazaknig:genre:true-crime") { AbredBazaKnigHtmlParser.parseEntityRef(it, "genre") != null },
        // MyAudiobooks: %-токены с %20.
        EntityCase(MYAUDIOBOOKS_SOURCE, "myaudiobooks:author:%D1%81%D1%82%D0%B0%D1%83%D1%82%20%D1%80%D0%B5%D0%BA%D1%81") {
            AbredMyAudiobooksHtmlParser.parseEntityRef(it, "author") != null
        },
        EntityCase(MYAUDIOBOOKS_SOURCE, "myaudiobooks:narrator:%D1%8F%D0%BA%D0%BE%D0%B2%D0%BB%D0%B5%D0%B2-%D1%81%D1%83%D1%85%D0%B0%D0%BD%D0%BE%D0%B2%20%D1%8E%D1%80%D0%B8%D0%B9") {
            AbredMyAudiobooksHtmlParser.parseEntityRef(it, "narrator") != null
        },
        EntityCase(MYAUDIOBOOKS_SOURCE, "myaudiobooks:genre:fantastika-fentezi") {
            AbredMyAudiobooksHtmlParser.parseEntityRef(it, "genre") != null
        },
        // Audiokniga.Life.
        EntityCase(AUDIOKNIGA_LIFE_SOURCE, "audioknigalife:author:%D0%A1%D0%B5%D1%80%D0%B3%D0%B5%D0%B9%20%D0%9B%D1%83%D0%BA%D1%8C%D1%8F%D0%BD%D0%B5%D0%BD%D0%BA%D0%BE") {
            AbredAudioknigaLifeHtmlParser.parseEntityRef(it, "author") != null
        },
        EntityCase(AUDIOKNIGA_LIFE_SOURCE, "audioknigalife:narrator:Test") { AbredAudioknigaLifeHtmlParser.parseEntityRef(it, "narrator") != null },
        EntityCase(AUDIOKNIGA_LIFE_SOURCE, "audioknigalife:genre:fantastika") { AbredAudioknigaLifeHtmlParser.parseEntityRef(it, "genre") != null },
        // AudioKniga.one.
        EntityCase(AUDIOKNIGAONE_SOURCE, "audioknigaone:author:Krusanov") { AbredAudioknigaOneHtmlParser.parseEntityRef(it, "author") != null },
        EntityCase(AUDIOKNIGAONE_SOURCE, "audioknigaone:narrator:Reader") { AbredAudioknigaOneHtmlParser.parseEntityRef(it, "narrator") != null },
        EntityCase(AUDIOKNIGAONE_SOURCE, "audioknigaone:genre:fantastika") { AbredAudioknigaOneHtmlParser.parseEntityRef(it, "genre") != null },
        // RuTracker: только жанры, числовой forum id.
        EntityCase(RUTRACKER_SOURCE, "rutracker:genre:2388") { AbredRuTrackerHtmlParser.parseGenreForumId(it) != null },
    )

    private val stubRegistry = LiveProviderRegistry(
        listOf(
            StubProvider(AUDIOPOLKA_SOURCE),
            StubProvider(UKNIG_SOURCE),
            StubProvider(AUDIOBOO_SOURCE),
            StubProvider(KNIGAVUHE_SOURCE),
            StubProvider(BAZAKNIG_SOURCE),
            StubProvider(MYAUDIOBOOKS_SOURCE),
            StubProvider(AUDIOKNIGA_LIFE_SOURCE),
            StubProvider(AUDIOKNIGAONE_SOURCE),
            StubProvider(RUTRACKER_SOURCE),
        )
    )

    @Test
    fun everySourceEntityIdPassesHubGateAndOwnParser() {
        for (case in acceptedCases) {
            assertTrue(
                "hub gate rejected " + case.id,
                isSafeLiveEntityRef(case.id),
            )
            assertTrue(
                case.source + " parser rejected " + case.id,
                case.accept(case.id),
            )
        }
    }

    @Test
    fun registryRoutesEachEntityIdBackToItsSource() {
        for (case in acceptedCases) {
            assertEquals(case.source, stubRegistry.providerForEntityRef(case.id)?.sourceCode)
        }
    }

    @Test
    fun foreignKindAndMalformedTokensStayRejected() {
        // Чужой kind не принимается даже внутри правильного источника.
        assertNull(AplParserSupport.parseEntityRef("audiopolka:narrator:2", "voice"))
        assertNull(AbredUknigHtmlParser.parseEntityRef("uknig:author:a/b", "author"))
        assertNull(AbredKnigavuheHtmlParser.parseEntityRef("knigavuhe:author:", "author"))
        assertNull(AbredRuTrackerHtmlParser.parseGenreForumId("rutracker:genre:999999"))
        assertNull(stubRegistry.providerForEntityRef("unknown:author:1"))
    }

    @Test
    fun dleFamilyRawSpaceHrefsKeepPersonAndSeriesIds() {
        // Audiokniga.Life: литеральный пробел в href автора/чтеца/цикла.
        val lifeHtml = """
            <html><head>
              <meta property="og:title" content="Тестовая книга">
            </head><body>
              <div class="full-news-stats">
                <div class="fstat-item"><div class="fstat-item-title">Автор:</div><a href="/xfsearch/avtor/%D1%81%D0%B5%D1%80%D0%B3%D0%B5%D0%B9 %D0%BB%D1%83%D0%BA%D1%8C%D1%8F%D0%BD%D0%B5%D0%BD%D0%BA%D0%BE/">Сергей Лукаенко</a></div>
                <div class="fstat-item"><div class="fstat-item-title">Читает:</div><a href="/xfsearch/ispolnitel/%D0%BA%D0%B8%D1%80%D0%B8%D0%BB%D0%BB %D1%80%D0%B0%D0%B4%D1%86%D0%B8%D0%B3/">Кирилл Радциг</a></div>
                <div class="fstat-item"><div class="fstat-item-title">Серия:</div><a href="/xfsearch/serie/%D0%BD%D0%B5%D0%B1%D0%B5%D1%81%D0%BD%D0%BE%D0%B5 %D0%B2%D0%BE%D0%B8%D0%BD%D1%81%D1%82%D0%B2%D0%BE/">Небесное воинство</a> (1)</div>
                <div class="fstat-item"><div class="fstat-item-title">Жанр:</div><a href="/fantastika/">Фантастика</a></div>
              </div>
            </body></html>
        """.trimIndent()
        val life = AbredAudioknigaLifeHtmlParser.parseMetadata(
            lifeHtml,
            "https://audiokniga.life/fantastika/912-test.html",
            "audioknigalife:fantastika/912-test.html",
            "fantastika/912-test.html",
        )
        assertEntityTapChain(
            source = AUDIOKNIGA_LIFE_SOURCE,
            authorId = life.authors.single().id,
            narratorId = life.narrators.single().id,
            seriesExternalId = life.audioSeries.single().externalId,
            seriesUrl = AbredAudioknigaLifeHtmlParser.collectionPageUrl("series", life.audioSeries.single().externalId, 1),
            seriesHost = "audiokniga.life",
            seriesPathMarker = "/xfsearch/serie/",
        )

        // MyAudiobooks: тот же класс бага в label-разметке.
        val myBooksHtml = """
            <html><body>
              <div class="full-news">
                <div class="full-news-title"><h1>Мастер Трав IV - Мордорский Ваня</h1></div>
                <div class="full-news-stats-col"><div class="fnsc-left">
                  <div><i>Автор:</i><a href="https://my-audiobooks.com/tags/%D1%81%D1%82%D0%B0%D1%83%D1%82 %D1%80%D0%B5%D0%BA%D1%81/">Стаут Рекс</a></div>
                  <div><i>Исполнитель:</i><a href="https://my-audiobooks.com/xfsearch/chtec/%D1%8F%D0%BA%D0%BE%D0%B2%D0%BB%D0%B5%D0%B2 %D1%81%D1%83%D1%85%D0%B0%D0%BD%D0%BE%D0%B2 %D1%8E%D1%80%D0%B8%D0%B9/">Яковлев-Суханов Юрий</a></div>
                  <div><i>Серия:</i><a href="https://my-audiobooks.com/xfsearch/series/%D0%BC%D0%B0%D1%81%D1%82%D0%B5%D1%80 %D1%82%D1%80%D0%B0%D0%B2/">Мастер Трав</a></div>
                </div></div>
              </div>
            </body></html>
        """.trimIndent()
        val myBooks = AbredMyAudiobooksHtmlParser.parseMetadata(
            myBooksHtml,
            "https://my-audiobooks.com/litrpg/75037-test.html",
            "myaudiobooks:litrpg/75037-test.html",
            "litrpg/75037-test.html",
        )
        assertEntityTapChain(
            source = MYAUDIOBOOKS_SOURCE,
            authorId = myBooks.authors.single().id,
            narratorId = myBooks.narrators.single().id,
            seriesExternalId = myBooks.audioSeries.single().externalId,
            seriesUrl = AbredMyAudiobooksHtmlParser.collectionPageUrl("series", myBooks.audioSeries.single().externalId, 1),
            seriesHost = "my-audiobooks.com",
            seriesPathMarker = "/xfsearch/series/",
        )

        // Audioboo: label-разметка pmovie__list.
        val audiobooHtml = """
            <html><head>
              <meta property="og:title" content="Ночные легенды 16">
            </head><body id="pmovie">
              <h1>Ночные легенды 16</h1>
              <ul class="pmovie__list">
                <li>Автор: <a href="/xfsearch/avtora/%D0%9A%D0%BE%D0%BD%D0%BD%D0%BE%D0%BB%D0%BB%D0%B8 %D0%94%D0%B6%D0%BE%D0%BD/">Коннолли Джон</a></li>
                <li>Исполнитель: <a href="/tags/%D0%A1%D1%82%D0%B8%D0%BB %D0%93%D0%B0%D1%80%D1%80%D0%B8/">Стил Гарри</a></li>
                <li>Цикл: <a href="/xfsearch/cikl/%D0%9D%D0%BE%D1%87%D0%BD%D1%8B%D0%B5 %D0%BB%D0%B5%D0%B3%D0%B5%D0%BD%D0%B4%D1%8B/">Ночные легенды</a> [4]</li>
              </ul>
              <script>
                var player = new Playerjs({id:"player",file:[{"title":"001","file":"https://archive.org/download/test/book01.mp3"}]});
              </script>
            </body></html>
        """.trimIndent()
        val audioboo = AbredAudiobooDleParser.parseBook(
            rawHtml = audiobooHtml,
            pageUrl = "https://audioboo.org/mistic/119295-test.html",
            bookId = "audioboo:mistic/119295-test.html",
            externalPath = "mistic/119295-test.html",
        )
        assertEntityTapChain(
            source = AUDIOBOO_SOURCE,
            authorId = audioboo.authors.single().id,
            narratorId = audioboo.narrators.single().id,
            seriesExternalId = audioboo.audioSeries.single().externalId,
            seriesUrl = AbredAudiobooDleParser.collectionPageUrl("series", audioboo.audioSeries.single().externalId, 1),
            seriesHost = "audioboo.org",
            seriesPathMarker = "/xfsearch/cikl/",
        )
    }

    private fun assertEntityTapChain(
        source: String,
        authorId: String,
        narratorId: String,
        seriesExternalId: String,
        seriesUrl: String,
        seriesHost: String,
        seriesPathMarker: String,
    ) {
        assertTrue(source + ": author id blank", authorId.isNotBlank())
        assertTrue(source + ": narrator id blank", narratorId.isNotBlank())
        assertTrue(source + ": series id blank", seriesExternalId.isNotBlank())
        assertTrue(source + ": hub rejected author " + authorId, isSafeLiveEntityRef(authorId))
        assertTrue(source + ": hub rejected narrator " + narratorId, isSafeLiveEntityRef(narratorId))
        assertEquals(source, stubRegistry.providerForEntityRef(authorId)?.sourceCode)
        assertEquals(source, stubRegistry.providerForEntityRef(narratorId)?.sourceCode)

        val seriesRef = "$source:series:$seriesExternalId"
        assertTrue(source + ": hub rejected series ref " + seriesRef, isSafeLiveEntityRef(seriesRef))

        val uri = URI(seriesUrl)
        assertTrue(source + ": series url host " + seriesUrl, uri.host == seriesHost)
        assertTrue(source + ": series url path " + seriesUrl, uri.rawPath.orEmpty().contains(seriesPathMarker))
        assertTrue(source + ": series url page " + seriesUrl, !uri.rawPath.orEmpty().contains("page/"))
    }

    private class StubProvider(
        override val sourceCode: String,
    ) : LiveProvider {
        override suspend fun genres(): List<GenreDto> = emptyList()

        override suspend fun catalog(page: Int): List<LiveCatalogItemDto> = emptyList()

        override suspend fun search(
            query: String,
            page: Int,
            limit: Int,
        ): List<LiveCatalogItemDto> = emptyList()

        override suspend fun book(bookId: String): BookDetailDto =
            error("Not needed by entity tap audit")
    }
}