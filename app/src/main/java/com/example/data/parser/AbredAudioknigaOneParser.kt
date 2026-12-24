package com.example.data.parser

import com.example.data.api.ApiClient
import com.example.data.model.AudioSeriesBriefDto
import com.example.data.model.BookCardDto
import com.example.data.model.BookDetailDto
import com.example.data.model.GenreDto
import com.example.data.model.LiveCatalogItemDto
import com.example.data.model.PersonDto
import com.example.data.model.SeriesDetailDto
import com.example.data.model.SeriesEntryDto
import java.io.IOException
import java.util.LinkedHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

internal class AbredAudioknigaOneParser {
    private val http = ApiClient.createHttpClient()

    private data class CacheEntry(val storedAtMs: Long, val detail: BookDetailDto)
    private data class HtmlCacheEntry(val storedAtMs: Long, val html: String)

    private val detailCache = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean = size > 64
    }
    private val htmlCache = object : LinkedHashMap<String, HtmlCacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HtmlCacheEntry>?): Boolean = size > 64
    }

    suspend fun catalog(page: Int): List<LiveCatalogItemDto> {
        val url = AbredAudioknigaOneHtmlParser.catalogPageUrl(page)
        return AbredAudioknigaOneHtmlParser.parseCatalog(fetchCachedText(url), url)
    }

    suspend fun search(query: String): List<LiveCatalogItemDto> {
        val clean = query.trim()
        if (clean.length < 3) return emptyList()
        val body = FormBody.Builder()
            .add("do", "search")
            .add("subaction", "search")
            .add("story", clean.take(64))
            .build()
        return AbredAudioknigaOneHtmlParser.parseCatalog(
            fetchText(AUDIOKNIGAONE_BASE_URL, body),
            AUDIOKNIGAONE_BASE_URL,
        )
    }

    suspend fun genres(): List<GenreDto> {
        val url = AbredAudioknigaOneHtmlParser.genresPageUrl()
        return AbredAudioknigaOneHtmlParser.parseGenres(fetchCachedText(url), url)
    }

    fun canBrowseAuthor(id: String): Boolean =
        AbredAudioknigaOneHtmlParser.parseEntityRef(id, "author") != null

    fun canBrowseNarrator(id: String): Boolean =
        AbredAudioknigaOneHtmlParser.parseEntityRef(id, "narrator") != null

    fun canBrowseGenre(id: String): Boolean =
        AbredAudioknigaOneHtmlParser.parseEntityRef(id, "genre") != null

    suspend fun authorBooks(id: String, page: Int, limit: Int): List<LiveCatalogItemDto> =
        collection("author", requireEntity(id, "author"), page, limit)

    suspend fun narratorBooks(id: String, page: Int, limit: Int): List<LiveCatalogItemDto> =
        collection("narrator", requireEntity(id, "narrator"), page, limit)

    suspend fun genreBooks(id: String, page: Int, limit: Int): List<LiveCatalogItemDto> =
        collection("genre", requireEntity(id, "genre"), page, limit)

    suspend fun book(bookId: String): BookDetailDto {
        cached(bookId)?.let { return it }
        val parsed = parseLiveBookKey(bookId) ?: error("Invalid AudioKniga.one book key: " + bookId)
        require(parsed.first == AUDIOKNIGAONE_SOURCE) { "Not an AudioKniga.one key: " + bookId }
        val externalPath = parsed.second
        val pageUrl = AbredAudioknigaOneHtmlParser.bookUrl(externalPath)
        val html = fetchText(pageUrl)
        val metadata = AbredAudioknigaOneHtmlParser.parseMetadata(html, pageUrl, bookId, externalPath)
        val chapters = AbredAudioknigaOneHtmlParser.parseChapters(html, bookId)
        if (chapters.isEmpty()) {
            if (!AbredAudioknigaOneHtmlParser.hasPlayerBlock(html)) {
                throw UnavailableAudioknigaOneBook(metadata)
            }
            throw IOException("AudioKniga.one не вернул аудиоглавы")
        }
        val detail = AbredAudioknigaOneHtmlParser.attachChapters(metadata, chapters)
        synchronized(detailCache) { detailCache[bookId] = CacheEntry(nowMs(), detail) }
        return detail
    }

    fun canLoadSourceSeries(bookId: String, provider: String? = null): Boolean {
        val parsed = parseLiveBookKey(bookId) ?: return false
        val requested = provider?.trim()?.lowercase().orEmpty()
        return parsed.first == AUDIOKNIGAONE_SOURCE &&
            (requested.isBlank() || requested == AUDIOKNIGAONE_SOURCE)
    }

    suspend fun sourceSeries(
        bookId: String,
        provider: String? = null,
        page: Int = 1,
        limit: Int = 30,
    ): SeriesDetailDto {
        require(canLoadSourceSeries(bookId, provider)) {
            "AudioKniga.one source series is unavailable for " + bookId
        }
        val parsed = parseLiveBookKey(bookId) ?: error("Invalid AudioKniga.one book key: " + bookId)
        val pageUrl = AbredAudioknigaOneHtmlParser.bookUrl(parsed.second)
        val detail = cached(bookId) ?: AbredAudioknigaOneHtmlParser.parseMetadata(
            fetchText(pageUrl),
            pageUrl,
            bookId,
            parsed.second,
        )
        val membership = detail.audioSeries.firstOrNull { it.provider == AUDIOKNIGAONE_SOURCE }
            ?: error("AudioKniga.one book has no source series: " + bookId)
        val externalId = membership.externalId.takeIf(String::isNotBlank)
            ?: error("AudioKniga.one book has no source series id: " + bookId)
        val seriesName = membership.name.ifBlank { detail.sourceSeriesName.ifBlank { detail.seriesName } }
        val rows = collection("series", externalId, page, limit)
        val cards = rows.map { it.toBookCard(externalId, seriesName) }
        val entries = rows.mapIndexed { index, item ->
            SeriesEntryDto(
                externalWorkId = item.externalId,
                title = item.title,
                authors = item.authors,
                position = item.seriesPosition?.toDouble(),
                available = true,
                book = cards[index],
            )
        }
        return SeriesDetailDto(
            id = "source:" + AUDIOKNIGAONE_SOURCE + ":" + externalId,
            name = seriesName,
            kind = "source_series",
            provider = AUDIOKNIGAONE_SOURCE,
            booksCount = 0,
            totalCount = 0,
            books = cards,
            entries = entries,
        )
    }

    private suspend fun collection(
        kind: String,
        externalId: String,
        page: Int,
        limit: Int,
    ): List<LiveCatalogItemDto> {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceAtLeast(1)
        val logicalOffset = (safePage.toLong() - 1L) * safeLimit.toLong()
        val result = ArrayList<LiveCatalogItemDto>(safeLimit)
        var sitePage = 1
        var seen = 0L
        while (result.size < safeLimit) {
            val url = AbredAudioknigaOneHtmlParser.collectionPageUrl(kind, externalId, sitePage)
            val html = fetchCachedText(url)
            val rows = AbredAudioknigaOneHtmlParser.parseCatalog(html, url)
            rows.forEach { row ->
                if (seen >= logicalOffset && result.size < safeLimit) result += row
                seen += 1L
            }
            if (rows.isEmpty() || !AbredAudioknigaOneHtmlParser.hasNextPage(html, url)) break
            if (sitePage == Int.MAX_VALUE) break
            sitePage += 1
        }
        return result
    }

    private fun LiveCatalogItemDto.toBookCard(seriesExternalId: String, fallbackSeriesName: String): BookCardDto {
        val effectiveSeriesName = seriesName.ifBlank { fallbackSeriesName }
        return BookCardDto(
            id = key,
            title = title,
            authors = authors.map { PersonDto("", it) },
            narrators = narrators.map { PersonDto("", it) },
            genres = genres.map { GenreDto("", it) },
            coverUrl = coverUrl,
            durationSeconds = durationSeconds,
            sourceCodes = listOf(AUDIOKNIGAONE_SOURCE),
            primarySource = AUDIOKNIGAONE_SOURCE,
            sourceSeriesName = effectiveSeriesName,
            sourceSeriesPosition = seriesPosition,
            audioSeries = if (effectiveSeriesName.isBlank()) emptyList() else listOf(
                AudioSeriesBriefDto(
                    id = "source:" + AUDIOKNIGAONE_SOURCE + ":" + seriesExternalId,
                    name = effectiveSeriesName,
                    position = seriesPosition?.toDouble(),
                    provider = AUDIOKNIGAONE_SOURCE,
                    externalId = seriesExternalId,
                    sourceName = AUDIOKNIGAONE_SOURCE_NAME,
                )
            ),
        )
    }

    private fun requireEntity(id: String, kind: String): String =
        AbredAudioknigaOneHtmlParser.parseEntityRef(id, kind)
            ?: error("Invalid AudioKniga.one " + kind + " id: " + id)

    private suspend fun fetchCachedText(url: String): String {
        synchronized(htmlCache) {
            val row = htmlCache[url]
            if (row != null && nowMs() - row.storedAtMs <= CACHE_TTL_MS) return row.html
            if (row != null) htmlCache.remove(url)
        }
        val html = fetchText(url)
        synchronized(htmlCache) { htmlCache[url] = HtmlCacheEntry(nowMs(), html) }
        return html
    }

    private suspend fun fetchText(url: String, body: FormBody? = null): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
            .header("Referer", AUDIOKNIGAONE_BASE_URL + "/")
        if (body != null) builder.post(body)
        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("AudioKniga.one HTTP " + response.code + " for " + url)
            }
            response.body?.string() ?: throw IOException("AudioKniga.one returned an empty response")
        }
    }

    private fun cached(bookId: String): BookDetailDto? = synchronized(detailCache) {
        val row = detailCache[bookId] ?: return@synchronized null
        if (nowMs() - row.storedAtMs > CACHE_TTL_MS) {
            detailCache.remove(bookId)
            null
        } else row.detail
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L

    private companion object {
        const val CACHE_TTL_MS = 2 * 60 * 1000L
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/153 Safari/537.36 AbredAndroid"
    }
}

class UnavailableAudioknigaOneBook(
    val previewBook: BookDetailDto,
) : IOException("AudioKniga.one book has no playable audio: " + previewBook.id)
