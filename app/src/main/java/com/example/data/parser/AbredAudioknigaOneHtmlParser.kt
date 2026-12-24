package com.example.data.parser

import com.example.data.api.ApiClient
import com.example.data.model.AudioSeriesBriefDto
import com.example.data.model.BookDetailDto
import com.example.data.model.ChapterDto
import com.example.data.model.GenreDto
import com.example.data.model.LiveCatalogItemDto
import com.example.data.model.PersonDto
import com.example.data.model.SourceVariantDto
import java.net.URI
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal const val AUDIOKNIGAONE_SOURCE = "audioknigaone"
internal const val AUDIOKNIGAONE_SOURCE_NAME = "AudioKniga.one"
internal const val AUDIOKNIGAONE_BASE_URL = "https://audiokniga.one"

internal object AbredAudioknigaOneHtmlParser {
    private val bookPathRegex = Regex("^/((?:[^/?#]+/)*\\d+[^/?#]*\\.html)$", RegexOption.IGNORE_CASE)
    private val playerJsonMarkerRegex = Regex(
        """playerInit\s*\(\s*\d+\s*,.*?['"]json['"]\s*,""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val clockRegex = Regex("""\b(\d{1,3}):([0-5]?\d):([0-5]?\d)\b""")
    // NOTE: `\b` never matches after Cyrillic letters in java.util.regex
    // (default \w is ASCII-only), so word-end is a negative lookahead instead.
    private val spokenHoursRegex = Regex("""(\d+)\s*час(?:а|ов)?(?![а-яё])""")
    private val spokenMinutesRegex = Regex("""(\d+)\s*мин(?:ут[аыу]?)?(?![а-яё])""")
    private val spokenSecondsRegex = Regex("""(\d+)\s*сек(?:унд[аыу]?)?(?![а-яё])""")
    private val seriesPositionRegex = Regex("""\((\d+)\)""")
    private val chapterPrefixRegex = Regex("""^\d{1,3}\.\s*\d{1,2}_\d{1,2}_""")
    private val pageLinkRegex = Regex("""/page/(\d+)/""")

    fun catalogPageUrl(page: Int): String {
        val safePage = page.coerceAtLeast(1)
        return if (safePage == 1) AUDIOKNIGAONE_BASE_URL + "/" else AUDIOKNIGAONE_BASE_URL + "/page/" + safePage + "/"
    }

    fun genresPageUrl(): String = AUDIOKNIGAONE_BASE_URL + "/genres.html"

    fun bookUrl(externalPath: String): String {
        val clean = externalPath.trim().trimStart('/')
        require(clean.isNotBlank() && !clean.contains("..")) { "Invalid AudioKniga.one book path" }
        return AUDIOKNIGAONE_BASE_URL + "/" + clean
    }

    fun collectionPageUrl(kind: String, externalId: String, page: Int): String {
        val clean = externalId.trim().trim('/')
        require(clean.isNotBlank() && !clean.contains("..")) { "Invalid AudioKniga.one collection id" }
        val root = when (kind) {
            "author" -> AUDIOKNIGAONE_BASE_URL + "/xfsearch/avtor/" + clean + "/"
            "narrator" -> AUDIOKNIGAONE_BASE_URL + "/xfsearch/ispolnitel/" + clean + "/"
            "series" -> AUDIOKNIGAONE_BASE_URL + "/xfsearch/serie/" + clean + "/"
            "genre" -> AUDIOKNIGAONE_BASE_URL + "/" + clean + "/"
            else -> error("Unknown AudioKniga.one collection kind: " + kind)
        }
        val safePage = page.coerceAtLeast(1)
        return if (safePage == 1) root else root + "page/" + safePage + "/"
    }

    fun parseEntityRef(value: String, kind: String): String? {
        val prefix = AUDIOKNIGAONE_SOURCE + ":" + kind + ":"
        if (!value.startsWith(prefix, ignoreCase = true)) return null
        return value.substring(prefix.length).trim().trim('/').takeIf { it.isNotBlank() && !it.contains("..") }
    }

    fun parseCatalog(rawHtml: String, pageUrl: String): List<LiveCatalogItemDto> {
        val document = Jsoup.parse(rawHtml, pageUrl)
        val result = mutableListOf<LiveCatalogItemDto>()
        val seen = linkedSetOf<String>()
        for (root in document.select("#dle-content .short-item")) {
            val item = parseCard(root, pageUrl) ?: continue
            if (seen.add(item.externalId)) result += item
        }
        return result
    }

    fun parseGenres(rawHtml: String, pageUrl: String): List<GenreDto> {
        val document = Jsoup.parse(rawHtml, pageUrl)
        val result = mutableListOf<GenreDto>()
        val seen = linkedSetOf<String>()
        for (anchor in document.select("a.genre_list_item_name[href]")) {
            val name = clean(anchor.text())
            val externalId = genreExternalId(absoluteUrl(pageUrl, anchor.attr("href"))) ?: continue
            if (name.isBlank() || !seen.add(externalId.lowercase())) continue
            result += GenreDto(entityId("genre", externalId), name)
        }
        return result
    }

    fun parseMetadata(rawHtml: String, pageUrl: String, bookId: String, externalPath: String): BookDetailDto {
        val document = Jsoup.parse(rawHtml, pageUrl)
        val title = clean(document.selectFirst("h1.b_short-title")?.text().orEmpty())
            .ifBlank { clean(document.selectFirst("#dle-content h1, h1")?.text().orEmpty()) }
        val authors = people(
            document.select(".kniga_info_line.icon_author a[href]"),
            "author",
            "avtor",
            pageUrl,
        )
        val narrators = people(
            document.select(".kniga_info_line.icon_reader a[href]:not(.rc-rub)"),
            "narrator",
            "ispolnitel",
            pageUrl,
        )
        val genres = document.select(".kniga_info_line.icon_genre a[href]").mapNotNull { anchor ->
            val name = clean(anchor.text())
            val externalId = genreExternalId(absoluteUrl(pageUrl, anchor.attr("href")))
            if (name.isBlank()) null else GenreDto(externalId?.let { entityId("genre", it) }.orEmpty(), name)
        }?.distinctBy { it.name.lowercase() }.orEmpty()
        val seriesBlock = document.selectFirst(".kniga_info_line.icon_serie")
        val seriesAnchor = seriesBlock?.selectFirst("a[href]")
        val seriesName = clean(seriesAnchor?.text().orEmpty())
        val seriesExternalId = seriesAnchor?.let {
            externalIdFromXfsearch(absoluteUrl(pageUrl, it.attr("href")), "serie")
        }.orEmpty()
        val seriesPosition = seriesPositionRegex.find(seriesBlock?.text().orEmpty())
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        val coverUrl = ApiClient.externalHttpUrl(
            document.selectFirst(".fimg img[data-src], .fimg img[src]")
                ?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                ?.let { absoluteUrl(pageUrl, it) }
        ).orEmpty().ifBlank {
            ApiClient.externalHttpUrl(
                document.selectFirst("meta[property=og:image]")?.attr("content")
            ).orEmpty()
        }
        val description = clean(
            document.selectFirst(".fullstory[itemprop=description]")?.text().orEmpty()
        ).ifBlank {
            clean(document.selectFirst("meta[property=og:description]")?.attr("content").orEmpty())
        }
        val audioSeries = if (seriesName.isBlank() || seriesExternalId.isBlank()) emptyList() else listOf(
            AudioSeriesBriefDto(
                id = "source:" + AUDIOKNIGAONE_SOURCE + ":" + seriesExternalId,
                name = seriesName,
                position = seriesPosition?.toDouble(),
                provider = AUDIOKNIGAONE_SOURCE,
                externalId = seriesExternalId,
                sourceName = AUDIOKNIGAONE_SOURCE_NAME,
            )
        )
        return BookDetailDto(
            id = bookId,
            title = title,
            authors = authors,
            narrators = narrators,
            genres = genres,
            coverUrl = coverUrl,
            sourceCodes = listOf(AUDIOKNIGAONE_SOURCE),
            primarySource = AUDIOKNIGAONE_SOURCE,
            selectedSource = AUDIOKNIGAONE_SOURCE,
            selectedBookSourceId = "live:" + AUDIOKNIGAONE_SOURCE + ":" + externalPath,
            sourceVariants = listOf(
                SourceVariantDto(
                    bookSourceId = "live:" + AUDIOKNIGAONE_SOURCE + ":" + externalPath,
                    sourceCode = AUDIOKNIGAONE_SOURCE,
                    sourceName = AUDIOKNIGAONE_SOURCE_NAME,
                    seriesName = seriesName,
                )
            ),
            description = description,
            seriesName = seriesName,
            seriesPosition = seriesPosition,
            sourceSeriesName = seriesName,
            sourceSeriesPosition = seriesPosition,
            audioSeries = audioSeries,
        )
    }

    fun parseChapters(rawHtml: String, bookId: String): List<ChapterDto> {
        val json = extractPlayerJsonArray(rawHtml) ?: return emptyList()
        val rows = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<ChapterDto>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (row.optInt("error", 0) != 0) continue
            val url = normalizeAudioUrl(row.optString("url")) ?: continue
            result += ChapterDto(
                id = bookId + ":chapter:" + (index + 1),
                position = index,
                title = chapterTitle(row.optString("title"), index),
                durationSeconds = row.optLong("duration", 0L).coerceAtLeast(0L),
                streamUrl = url,
            )
        }
        return result
    }

    fun attachChapters(metadata: BookDetailDto, chapters: List<ChapterDto>): BookDetailDto =
        metadata.copy(
            durationSeconds = chapters.sumOf { it.durationSeconds.coerceAtLeast(0L) },
            chapters = chapters,
        )

    fun hasNextPage(rawHtml: String, pageUrl: String): Boolean {
        val document = Jsoup.parse(rawHtml, pageUrl)
        val navigation = document.selectFirst(".bottom-nav .navigation") ?: return false
        val current = pageLinkNumber(pageUrl) ?: 1
        val maxLink = navigation.select("a[href]")
            .mapNotNull { pageLinkNumber(it.attr("href")) }
            .maxOrNull() ?: return false
        return maxLink > current
    }

    private fun parseCard(root: Element, pageUrl: String): LiveCatalogItemDto? {
        val titleAnchor = root.selectFirst("a.short-title[href]") ?: return null
        val href = absoluteUrl(pageUrl, titleAnchor.attr("href"))
        val externalPath = bookPath(href) ?: return null
        val title = clean(titleAnchor.text())
        if (title.isBlank()) return null
        val author = root.selectFirst(".kniga_info_line.icon_author a[href]")
        val narrator = root.selectFirst(".kniga_info_line.icon_reader a[href]:not(.rc-rub)")
        val seriesBlock = root.selectFirst(".kniga_info_line.icon_serie")
        val seriesAnchor = seriesBlock?.selectFirst("a[href]")
        val seriesName = clean(seriesAnchor?.text().orEmpty())
        val seriesExternalId = seriesAnchor?.let {
            externalIdFromXfsearch(absoluteUrl(pageUrl, it.attr("href")), "serie")
        }.orEmpty()
        val seriesPosition = seriesPositionRegex.find(seriesBlock?.text().orEmpty())
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        val genres = root.select(".kniga_info_line.icon_genre a[href]")
            .map { clean(it.text()) }
            .filter(String::isNotBlank)
            .distinct()
        val coverUrl = root.selectFirst("img[data-src], img[src]")
            ?.let { it.attr("data-src").ifBlank { it.attr("src") } }
            ?.let { absoluteUrl(pageUrl, it) }
            ?.let(ApiClient::externalHttpUrl)
            .orEmpty()
        return LiveCatalogItemDto(
            key = AUDIOKNIGAONE_SOURCE + ":" + externalPath,
            source = AUDIOKNIGAONE_SOURCE,
            externalId = externalPath,
            externalUrl = href,
            title = title,
            coverUrl = coverUrl,
            durationSeconds = durationSeconds(root.selectFirst(".kniga_info_line.icon_duration")?.text().orEmpty()),
            authors = listOfNotNull(author?.text()?.let(::clean)?.takeIf(String::isNotBlank)),
            narrators = listOfNotNull(narrator?.text()?.let(::clean)?.takeIf(String::isNotBlank)),
            genres = genres,
            seriesName = seriesName,
            seriesExternalId = seriesExternalId,
            seriesPosition = seriesPosition,
        )
    }

    private fun people(anchors: List<Element>, kind: String, routeKind: String, pageUrl: String): List<PersonDto> =
        anchors.mapNotNull { anchor ->
            val name = clean(anchor.text())
            val token = externalIdFromXfsearch(absoluteUrl(pageUrl, anchor.attr("href")), routeKind)
            if (name.isBlank()) null else PersonDto(token?.let { entityId(kind, it) }.orEmpty(), name)
        }?.distinctBy { it.name.lowercase() }.orEmpty()

    private fun extractPlayerJsonArray(rawHtml: String): String? {
        val marker = playerJsonMarkerRegex.find(rawHtml) ?: return null
        var index = marker.range.last + 1
        while (index < rawHtml.length && rawHtml[index].isWhitespace()) index += 1
        if (index >= rawHtml.length || rawHtml[index] != '[') return null

        val start = index
        var depth = 0
        var quote: Char? = null
        var escaped = false

        while (index < rawHtml.length) {
            val char = rawHtml[index]
            if (quote != null) {
                if (escaped) {
                    escaped = false
                } else if (char == '\\') {
                    escaped = true
                } else if (char == quote) {
                    quote = null
                }
            } else {
                when (char) {
                    '"', '\'' -> quote = char
                    '[' -> depth += 1
                    ']' -> {
                        depth -= 1
                        if (depth == 0) return rawHtml.substring(start, index + 1)
                        if (depth < 0) return null
                    }
                }
            }
            index += 1
        }
        return null
    }

    private fun normalizeAudioUrl(raw: String): String? {
        val parsed = raw.trim().replace("\\/", "/").toHttpUrlOrNull() ?: return null
        if (!parsed.scheme.equals("https", true)) return null
        val host = parsed.host.lowercase()
        val path = parsed.encodedPath.lowercase()
        // У источника три подтверждённых раскладки глав (device-smoke 0.5.3.8.6.3):
        // HLS .m3u8 на regru.cloud, .mp3 на CDN сайта (s6.audiokniga.one) и
        // .mp3 на regru.cloud (s3.regru.cloud/.../readsound). Чужие хосты
        // и прочие расширения отбрасываем — изоляция провайдера сохраняется.
        val regruCdn = host.equals("regru.cloud", true) || host.endsWith(".regru.cloud", true)
        val siteCdn = host.equals("audiokniga.one", true) || host.endsWith(".audiokniga.one", true)
        if (!regruCdn && !siteCdn) return null
        val isMedia = path.endsWith(".m3u8", true) || path.endsWith(".mp3", true)
        if (!isMedia) return null
        return ApiClient.externalHttpUrl(parsed.toString())
    }

    /**
     * Есть ли на странице блок инициализации плеера с JSON-плейлистом.
     * Отличает «источник не даёт аудио для этой книги» (страница-заглушка
     * без плеера, например снятая с публикации) от «плеер есть, но главы
     * не разобрались».
     */
    fun hasPlayerBlock(rawHtml: String): Boolean = playerJsonMarkerRegex.containsMatchIn(rawHtml)

    private fun bookPath(url: String): String? = runCatching {
        val uri = URI(url)
        if (!uri.host.equals("audiokniga.one", true)) null
        else bookPathRegex.matchEntire(uri.rawPath.orEmpty())?.groupValues?.getOrNull(1)
    }.getOrNull()

    private fun genreExternalId(url: String): String? = runCatching {
        val uri = URI(url)
        if (!uri.host.equals("audiokniga.one", true)) return@runCatching null
        val parts = uri.rawPath.orEmpty().trim('/').split('/').filter(String::isNotBlank)
        if (parts.isEmpty() || parts.first() in RESERVED_ROOTS) return@runCatching null
        parts.joinToString("/").takeIf { !it.endsWith(".html", true) }
    }.getOrNull()

    private fun externalIdFromXfsearch(url: String, kind: String): String? = runCatching {
        val uri = URI(url)
        if (!uri.host.equals("audiokniga.one", true)) return@runCatching null
        val parts = uri.rawPath.orEmpty().trim('/').split('/').filter(String::isNotBlank)
        if (parts.size == 3 && parts[0].equals("xfsearch", true) && parts[1].equals(kind, true)) parts[2] else null
    }.getOrNull()

    private fun pageLinkNumber(raw: String): Int? =
        pageLinkRegex.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun chapterTitle(raw: String, index: Int): String {
        val cleaned = clean(raw)
            .replaceFirst(chapterPrefixRegex, "")
            .replace('_', ' ')
        return clean(cleaned).ifBlank { "Часть " + (index + 1) }
    }

    private fun entityId(kind: String, externalId: String): String =
        AUDIOKNIGAONE_SOURCE + ":" + kind + ":" + externalId

    private fun durationSeconds(value: String): Long {
        clockRegex.find(value)?.let { match ->
            val hours = match.groupValues[1].toLongOrNull() ?: return 0L
            val minutes = match.groupValues[2].toLongOrNull() ?: return 0L
            val seconds = match.groupValues[3].toLongOrNull() ?: return 0L
            return hours * 3600L + minutes * 60L + seconds
        }
        val hours = spokenHoursRegex.find(value)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val minutes = spokenMinutesRegex.find(value)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val seconds = spokenSecondsRegex.find(value)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        return hours * 3600L + minutes * 60L + seconds
    }

    // Источник печатает href имён людей и циклов с литеральным пробелом
    // («xfsearch/avtor/%D0%98%D0%BC%D1%8F %D0%A4%D0%B0%D0%BC%D0%B8%D0%BB%D0%B8%D1%8F/»):
    // браузеры при клике кодируют пробел как %20, а java.net.URI на нём бросает
    // исключение и ссылка молча терялась (id человека оставался пустым).
    // Кодируем пробелы заранее — поведение как у браузера.
    private fun absoluteUrl(base: String, raw: String): String = runCatching {
        URI(base).resolve(raw.trim().replace(" ", "%20")).toString()
    }.getOrDefault("")

    private fun clean(value: String): String = value.replace(Regex("\\s+"), " ").trim()

    private val RESERVED_ROOTS = setOf(
        "engine", "templates", "uploads", "xfsearch", "favorites", "page", "tags",
        "feed", "books-history",
    )
}