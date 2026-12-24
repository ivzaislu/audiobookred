package com.example.data.player

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Страж HLS-воспроизведения (AudioKniga.one и другие .m3u8-потоки).
 *
 * Media3 `DefaultMediaSourceFactory` загружает HLS-фабрику через рефлексию по типу.
 * Если модуль `media3-exoplayer-hls` выпадет из зависимостей, ни компиляция, ни
 * `assembleDebug` не упадут: воспроизведение сломается только на устройстве с
 * `ClassNotFoundException: androidx.media3.exoplayer.hls.HlsMediaSource$Factory`
 * (именно так было обнаружено на device-smoke патча 0.5.3.8.6.3).
 */
class Media3HlsRuntimeClasspathTest {
    @Test fun hlsMediaSourceFactoryIsOnClasspath() {
        assertTrue(
            "media3-exoplayer-hls должен быть в зависимостях: без него .m3u8-воспроизведение падает в рантайме",
            runCatching { Class.forName("androidx.media3.exoplayer.hls.HlsMediaSource") }.isSuccess
        )
    }
}