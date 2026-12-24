package com.example.ui.viewmodel

import com.example.data.model.BookDetailDto
import com.example.data.model.ChapterDto
import com.example.data.model.SourceVariantDto
import com.example.data.parser.PreviewOnlyAudiobooBook
import com.example.data.parser.PreviewOnlyAudiopolkaBook
import com.example.data.parser.PreviewOnlyAudioknigaLifeBook
import com.example.data.parser.PreviewOnlyBazaKnigBook
import com.example.data.parser.PreviewOnlyKnigavuheBook
import com.example.data.parser.PreviewOnlyUknigBook
import com.example.data.parser.UnavailableAudioknigaOneBook
import com.example.data.parser.UnavailableMyAudiobooksBook
import com.example.data.parser.UnavailableUknigBook
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Политика «книга видна, но аудио недоступно» для BookDetailViewModel.
 *
 * Покрывает извлечённые из VM функции [previewOnlyBook] и
 * [previewUnavailableMessageFor]: все preview-only ветки источников, обе
 * no-audio ветки (myaudiobooks / audioknigaone) и сообщение-баннер, которое
 * отличает «источник отдал книгу без аудио» от «только фрагмент».
 */
class BookDetailPreviewPolicyTest {
    @Test
    fun previewOnlyBranchesKeepTheirMetadataPayload() {
        val book = playableBook()

        assertSame(previewOnlyBook(PreviewOnlyAudiopolkaBook("apl_preview", book)), book)
        assertSame(previewOnlyBook(PreviewOnlyAudioknigaLifeBook(book)), book)
        assertSame(previewOnlyBook(PreviewOnlyUknigBook(book)), book)
        assertSame(previewOnlyBook(PreviewOnlyAudiobooBook(book)), book)
        assertSame(previewOnlyBook(PreviewOnlyKnigavuheBook(book)), book)
        assertSame(previewOnlyBook(PreviewOnlyBazaKnigBook(book)), book)
    }

    @Test
    fun previewOnlyBranchesWithoutPayloadStayNull() {
        assertNull(previewOnlyBook(PreviewOnlyAudiopolkaBook("apl_preview")))
        assertNull(previewOnlyBook(PreviewOnlyAudioknigaLifeBook()))
        assertNull(previewOnlyBook(PreviewOnlyUknigBook()))
        assertNull(previewOnlyBook(PreviewOnlyAudiobooBook()))
        assertNull(previewOnlyBook(PreviewOnlyKnigavuheBook()))
        assertNull(previewOnlyBook(PreviewOnlyBazaKnigBook()))
    }

    @Test
    fun unavailableMyAudiobooksStaysVisibleWithoutPlaybackKeys() {
        val preview = previewOnlyBook(UnavailableMyAudiobooksBook(playableBook()))

        assertTrue("no-audio myaudiobooks book must stay visible", preview != null)
        preview!!
        assertEquals("", preview.selectedBookSourceId)
        assertTrue(preview.sourceVariants.isEmpty())
        assertTrue(preview.chapters.isEmpty())
        assertEquals("myaudiobooks:litrpg/123-audiokniga-test.html", preview.id)
    }

    @Test
    fun unavailableMyAudiobooksWithoutMetadataStaysNull() {
        assertNull(previewOnlyBook(UnavailableMyAudiobooksBook()))
    }

    @Test
    fun unavailableAudioknigaOneStaysVisibleWithoutPlaybackKeys() {
        // Book 421 device-smoke 0.5.3.8.6.3: источник отдал метаданные и
        // страницу без аудиоглав — книга видна с баннером, а не полноэкранным
        // ошибкой.
        val ak1Book = playableBook(
            id = "audioknigaone:fantastika/421-test.html",
            primarySource = "audioknigaone",
            selectedSource = "audioknigaone",
        )
        val preview = previewOnlyBook(UnavailableAudioknigaOneBook(ak1Book))

        assertTrue("no-audio audioknigaone book must stay visible", preview != null)
        preview!!
        assertEquals("", preview.selectedBookSourceId)
        assertTrue(preview.sourceVariants.isEmpty())
        assertTrue(preview.chapters.isEmpty())
        assertEquals("audioknigaone:fantastika/421-test.html", preview.id)
    }

    @Test
    fun unrelatedFailuresNeverRenderAsPreview() {
        assertNull(previewOnlyBook(IOException("network down")))
        assertNull(previewOnlyBook(UnavailableUknigBook()))
    }

    @Test
    fun noAudioSourcesGetDistinctBannerFromPreviewFragment() {
        assertEquals(
            "Аудио недоступно в этом источнике",
            previewUnavailableMessageFor(UnavailableMyAudiobooksBook(playableBook())),
        )
        assertEquals(
            "Аудио недоступно в этом источнике",
            previewUnavailableMessageFor(UnavailableAudioknigaOneBook(playableBook())),
        )
        assertEquals(
            "Доступен только ознакомительный фрагмент",
            previewUnavailableMessageFor(PreviewOnlyAudioknigaLifeBook(playableBook())),
        )
        assertEquals(
            "Доступен только ознакомительный фрагмент",
            previewUnavailableMessageFor(IOException("network down")),
        )
    }

    private fun playableBook(
        id: String = "myaudiobooks:litrpg/123-audiokniga-test.html",
        primarySource: String = "myaudiobooks",
        selectedSource: String = "myaudiobooks",
    ): BookDetailDto = BookDetailDto(
        id = id,
        title = "Test",
        primarySource = primarySource,
        selectedSource = selectedSource,
        selectedBookSourceId = "live:$selectedSource:litrpg/123-audiokniga-test.html",
        chapters = listOf(
            ChapterDto(
                id = "chapter-1",
                position = 0,
                title = "Part 1",
                streamUrl = "https://cdn.example.test/1.mp3",
            ),
        ),
        sourceVariants = listOf(
            SourceVariantDto(
                bookSourceId = "live:myaudiobooks:litrpg/123-audiokniga-test.html",
                sourceCode = "myaudiobooks",
                sourceName = "MY-AUDIOBOOKS",
            ),
        ),
    )
}
