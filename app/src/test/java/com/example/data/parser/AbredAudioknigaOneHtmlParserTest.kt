package com.example.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbredAudioknigaOneHtmlParserTest {
    @Test
    fun seriesCardKeepsSourceIdentityAndSpokenDuration() {
        val html = """
            <div id="dle-content">
              <div class="short-item">
                <a class="short-img" href="https://audiokniga.one/26169-voron-belyy-istoriya-zhivyh-suschestv.html">
                  <img src="/uploads/posts/voron/cover.jpg" alt="">
                </a>
                <a class="short-title" href="https://audiokniga.one/26169-voron-belyy-istoriya-zhivyh-suschestv.html">Ворон белый</a>
                <div class="kniga_info_line icon_genre"><a href="/fantastika/">Фантастика</a></div>
                <div class="kniga_info_line icon_author"><a href="/xfsearch/avtor/Krusanov/">Крусанов</a></div>
                <div class="kniga_info_line icon_reader"><a href="/xfsearch/ispolnitel/Reader/">Чтец</a></div>
                <div class="kniga_info_line icon_serie"><a href="/xfsearch/serie/Voron/">Ворон</a> (1)</div>
                <div class="kniga_info_line icon_duration">21 час 4 минуты</div>
              </div>
            </div>
        """.trimIndent()

        val item = AbredAudioknigaOneHtmlParser.parseCatalog(html, AUDIOKNIGAONE_BASE_URL).single()

        assertEquals("audioknigaone:26169-voron-belyy-istoriya-zhivyh-suschestv.html", item.key)
        assertEquals("Ворон белый", item.title)
        assertEquals("Ворон", item.seriesName)
        assertEquals("Voron", item.seriesExternalId)
        assertEquals(1, item.seriesPosition)
        assertEquals(21 * 3600L + 4 * 60L, item.durationSeconds)
        assertEquals("Крусанов", item.authors.single())
        assertEquals("Чтец", item.narrators.single())
        assertEquals("Фантастика", item.genres.single())
    }

    @Test
    fun clockDurationParsesFromCards() {
        val html = """
            <div id="dle-content">
              <div class="short-item">
                <a class="short-title" href="https://audiokniga.one/797-book.html">Книга</a>
                <div class="kniga_info_line icon_duration">11:43:03</div>
              </div>
            </div>
        """.trimIndent()

        val item = AbredAudioknigaOneHtmlParser.parseCatalog(html, AUDIOKNIGAONE_BASE_URL).single()

        assertEquals(42_183L, item.durationSeconds)
    }

    @Test
    fun bookMetadataParsesSeriesCoverAndDescription() {
        val html = """
            <html><head>
              <meta property="og:image" content="https://audiokniga.one/uploads/og.webp">
            </head><body>
              <h1 class="b_short-title">Ворон белый. История живых существ</h1>
              <div class="kniga_info_line icon_author"><a href="https://audiokniga.one/xfsearch/avtor/Krusanov/">Крусанов</a></div>
              <div class="kniga_info_line icon_reader"><a href="https://audiokniga.one/xfsearch/ispolnitel/Reader/">Чтец</a></div>
              <div class="kniga_info_line icon_reader"><a class="rc-rub" href="#rc-support">Поддержать проект</a></div>
              <div class="kniga_info_line icon_genre"><a href="https://audiokniga.one/fantastika/">Фантастика</a></div>
              <div class="kniga_info_line icon_serie"><a href="https://audiokniga.one/xfsearch/serie/Voron/">Ворон</a> (1)</div>
              <div class="fullstory" itemprop="description">Описание книги</div>
              <div class="fimg"><img src="/uploads/cover.jpg"></div>
            </body></html>
        """.trimIndent()

        val book = AbredAudioknigaOneHtmlParser.parseMetadata(
            html,
            "https://audiokniga.one/26169-voron-belyy-istoriya-zhivyh-suschestv.html",
            "audioknigaone:26169-voron-belyy-istoriya-zhivyh-suschestv.html",
            "26169-voron-belyy-istoriya-zhivyh-suschestv.html",
        )

        assertEquals("Ворон белый. История живых существ", book.title)
        assertEquals("audioknigaone:author:Krusanov", book.authors.single().id)
        assertEquals("audioknigaone:narrator:Reader", book.narrators.single().id)
        assertEquals(1, book.narrators.size)
        assertEquals("Ворон", book.sourceSeriesName)
        assertEquals(1, book.sourceSeriesPosition)
        assertEquals("audioknigaone", book.audioSeries.single().provider)
        assertEquals("https://audiokniga.one/uploads/cover.jpg", book.coverUrl)
        assertEquals("Описание книги", book.description)
    }

    @Test
    fun personLinksWithRawSpacesKeepEntityIds() {
        // Источник печатает href имён авторов/чтецов и циклов с литеральным
        // пробелом (device-smoke 0.5.3.8.6.3, страницы 21660/20279): java.net.URI
        // на пробеле бросал исключение, id человека оставался пустым, и тап по
        // автору/чтецу падал с ошибкой ещё до запроса к источнику.
        val html = """
            <html><body>
              <h1 class="b_short-title">Девятый</h1>
              <div class="kniga_info_line icon_author"><a href="https://audiokniga.one/xfsearch/avtor/%D1%81%D0%B5%D1%80%D0%B3%D0%B5%D0%B9 %D0%BB%D1%83%D0%BA%D1%8C%D1%8F%D0%BD%D0%B5%D0%BD%D0%BA%D0%BE/" rel="author"><span itemprop="author">Сергей Лукаенко</span></a></div>
              <div class="kniga_info_line icon_reader clearfix"><div><div class="kniga_info_line_link"><a href="https://audiokniga.one/xfsearch/ispolnitel/%D0%BA%D0%B8%D1%80%D0%B8%D0%BB%D0%BB %D1%80%D0%B0%D0%B4%D1%86%D0%B8%D0%B3/" rel="performer">Кирилл Радциг</a></div></div></div>
              <div class="kniga_info_line icon_serie"><a href="https://audiokniga.one/xfsearch/serie/%D0%BD%D0%B5%D0%B1%D0%B5%D1%81%D0%BD%D0%BE%D0%B5 %D0%B2%D0%BE%D0%B8%D0%BD%D1%81%D1%82%D0%B2%D0%BE/">Небесное воинство</a> (1)</div>
            </body></html>
        """.trimIndent()

        val book = AbredAudioknigaOneHtmlParser.parseMetadata(
            html,
            "https://audiokniga.one/21660-devjatyj.html",
            "audioknigaone:21660-devjatyj.html",
            "21660-devjatyj.html",
        )

        assertEquals(
            "audioknigaone:author:%D1%81%D0%B5%D1%80%D0%B3%D0%B5%D0%B9%20%D0%BB%D1%83%D0%BA%D1%8C%D1%8F%D0%BD%D0%B5%D0%BD%D0%BA%D0%BE",
            book.authors.single().id,
        )
        assertEquals(
            "audioknigaone:narrator:%D0%BA%D0%B8%D1%80%D0%B8%D0%BB%D0%BB%20%D1%80%D0%B0%D0%B4%D1%86%D0%B8%D0%B3",
            book.narrators.single().id,
        )
        assertEquals("Небесное воинство", book.sourceSeriesName)
        assertEquals(
            "%D0%BD%D0%B5%D0%B1%D0%B5%D1%81%D0%BD%D0%BE%D0%B5%20%D0%B2%D0%BE%D0%B8%D0%BD%D1%81%D1%82%D0%B2%D0%BE",
            book.audioSeries.single().externalId,
        )
    }

    @Test
    fun playerInitJsonBecomesDirectHlsChapters() {
        val html = """
            <script>
            playerInit(26169, 'Ворон белый. История живых существ', 'json', [
              {"id":0,"title":"01. 00_00_Крусанов_Ворон белый","url":"https:\/\/s3.regru.cloud\/26169\/01\/index.m3u8","error":0,"duration":3720},
              {"id":1,"title":"02. 01_02_Крусанов_Ворон белый 2","url":"https:\/\/s3.regru.cloud\/26169\/02\/index.m3u8","error":0,"duration":3600},
              {"id":2,"title":"битая глава","url":"https:\/\/s3.regru.cloud\/26169\/03\/index.m3u8","error":1,"duration":0},
              {"id":3,"title":"чужой хост","url":"https:\/\/example.com\/26169\/04\/index.m3u8","error":0,"duration":10}
            ]);
            </script>
        """.trimIndent()

        val chapters = AbredAudioknigaOneHtmlParser.parseChapters(
            html,
            "audioknigaone:26169-voron-belyy-istoriya-zhivyh-suschestv.html",
        )

        assertEquals(2, chapters.size)
        assertEquals("Крусанов Ворон белый", chapters[0].title)
        assertEquals("https://s3.regru.cloud/26169/01/index.m3u8", chapters[0].streamUrl)
        assertEquals(3720L, chapters[0].durationSeconds)
        assertEquals("Крусанов Ворон белый 2", chapters[1].title)
        assertEquals(3600L, chapters[1].durationSeconds)
    }

    @Test
    fun blankChapterTitlesFallBackToPartNumbers() {
        val html = """
            <script>
            playerInit(26169, 'Книга', 'json', [
              {"id":0,"title":"","url":"https:\/\/s3.regru.cloud\/26169\/01\/index.m3u8","error":0,"duration":60},
              {"id":1,"title":"  ","url":"https:\/\/s3.regru.cloud\/26169\/02\/index.m3u8","error":0,"duration":60}
            ]);
            </script>
        """.trimIndent()

        val chapters = AbredAudioknigaOneHtmlParser.parseChapters(html, "audioknigaone:26169-book.html")

        assertEquals("Часть 1", chapters[0].title)
        assertEquals("Часть 2", chapters[1].title)
    }

    @Test
    fun bottomNavigationDrivesPagination() {
        val pageOne = """
            <div class="bottom-nav">
              <div class="navigation">
                <span>1</span>
                <a href="https://audiokniga.one/page/2/">2</a>
                <a href="https://audiokniga.one/page/3/">3</a>
                <span class="nav_ext">…</span>
              </div>
            </div>
        """.trimIndent()
        assertTrue(AbredAudioknigaOneHtmlParser.hasNextPage(pageOne, "https://audiokniga.one/"))
        assertFalse(AbredAudioknigaOneHtmlParser.hasNextPage(pageOne, "https://audiokniga.one/page/3/"))

        val lastPage = """
            <div class="bottom-nav">
              <div class="navigation">
                <a href="https://audiokniga.one/page/2/">2</a>
                <a href="https://audiokniga.one/page/3/">3</a>
                <span>4</span>
              </div>
            </div>
        """.trimIndent()
        assertFalse(AbredAudioknigaOneHtmlParser.hasNextPage(lastPage, "https://audiokniga.one/page/4/"))
        assertFalse(
            AbredAudioknigaOneHtmlParser.hasNextPage(
                "<div>без пагинации</div>",
                "https://audiokniga.one/xfsearch/avtor/Krusanov/",
            )
        )
    }

    @Test
    fun genresPageIgnoresSidebarAndReservedRoots() {
        val html = """
            <div class="genre_list_item">
              <h4><a class="genre_list_item_name" href="/fantastika/">Фантастика</a></h4>
            </div>
            <div class="genre_list_item">
              <h4><a class="genre_list_item_name" href="/fantastika/postapokalipsis/">Постапокалипсис</a></h4>
            </div>
            <div class="genre_list_item">
              <h4><a class="genre_list_item_name" href="/feed/">Лента</a></h4>
            </div>
            <div class="index_genres_list">
              <a class="index_genre" href="/detektiv/">Детективы</a>
            </div>
        """.trimIndent()

        val genres = AbredAudioknigaOneHtmlParser.parseGenres(html, AUDIOKNIGAONE_BASE_URL + "/genres.html")

        assertEquals(listOf("Фантастика", "Постапокалипсис"), genres.map { it.name })
        assertEquals("audioknigaone:genre:fantastika", genres[0].id)
        assertEquals("audioknigaone:genre:fantastika/postapokalipsis", genres[1].id)
    }

    @Test
    fun collectionRoutesAndEntityRefsStayProviderQualified() {
        assertEquals(
            "https://audiokniga.one/xfsearch/avtor/Krusanov/page/2/",
            AbredAudioknigaOneHtmlParser.collectionPageUrl("author", "Krusanov", 2),
        )
        assertEquals(
            "https://audiokniga.one/xfsearch/ispolnitel/Reader/",
            AbredAudioknigaOneHtmlParser.collectionPageUrl("narrator", "Reader", 1),
        )
        assertEquals(
            "https://audiokniga.one/xfsearch/serie/Voron/",
            AbredAudioknigaOneHtmlParser.collectionPageUrl("series", "Voron", 1),
        )
        assertEquals(
            "https://audiokniga.one/fantastika/postapokalipsis/",
            AbredAudioknigaOneHtmlParser.collectionPageUrl("genre", "fantastika/postapokalipsis", 1),
        )
        assertEquals(
            "Krusanov",
            AbredAudioknigaOneHtmlParser.parseEntityRef("audioknigaone:author:Krusanov", "author"),
        )
        assertEquals(
            "fantastika/postapokalipsis",
            AbredAudioknigaOneHtmlParser.parseEntityRef(
                "audioknigaone:genre:fantastika/postapokalipsis",
                "genre",
            ),
        )
    }

    @Test
    fun legacyMp3ChaptersOnSiteCdnBecomeChapters() {
        // Старые книги источника отдают прогрессивный .mp3 в двух раскладках
        // (device-smoke 0.5.3.8.6.3): на CDN сайта (s6.audiokniga.one) и на
        // regru.cloud (s3.regru.cloud/.../readsound). Чужой хост отбрасывается.
        val html = """
            <script>
            playerInit( 5278, 'Книга', 'json', [{"id":"0","title":" 01-1","url":"https:\/\/s6.audiokniga.one\/5278\/01-1.mp3","error":0,"duration":3529,"duration_min":"58:49"},{"id":"1","title":" 01-2","url":"https:\/\/example.com\/01-2.mp3","error":0,"duration":100,"duration_min":"1:40"},{"id":"2","title":"02. Часть 1","url":"https:\/\/s3.regru.cloud\/s-1.readsound.ru\/lib5\/public_files\/2025-11\/book.mp3","error":0,"duration":15513,"duration_min":"4:18:33"}] );
            </script>
        """.trimIndent()

        val chapters = AbredAudioknigaOneHtmlParser.parseChapters(
            html,
            "audioknigaone:5278-ubijstvo-stalina-i-berija.html",
        )

        assertEquals(2, chapters.size)
        assertEquals("https://s6.audiokniga.one/5278/01-1.mp3", chapters[0].streamUrl)
        assertEquals(3529L, chapters[0].durationSeconds)
        assertEquals(
            "https://s3.regru.cloud/s-1.readsound.ru/lib5/public_files/2025-11/book.mp3",
            chapters[1].streamUrl,
        )
        assertEquals(15513L, chapters[1].durationSeconds)
    }

    @Test
    fun hasPlayerBlockSeparatesBooksWithoutAudio() {
        val withPlayer = """
            <script>playerInit( 26164, 'Мессия', 'json', [{"id":"0","title":"t","url":"https://s3.regru.cloud/x/seg.m3u8"}] );</script>
        """.trimIndent()
        val withoutPlayer = """
            <div class="sukanah">Книга снята с публикации.</div>
        """.trimIndent()

        assertTrue(AbredAudioknigaOneHtmlParser.hasPlayerBlock(withPlayer))
        assertFalse(AbredAudioknigaOneHtmlParser.hasPlayerBlock(withoutPlayer))
    }
}