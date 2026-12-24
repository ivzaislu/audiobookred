package com.example.data.diagnostics

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashReportMarkerTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun directory(): File = temporary.newFolder("diagnostics")

    @Test fun writeMakesPromptPendingAndStoresOnlySafeFields() {
        val dir = directory()
        assertTrue(CrashReportMarker.write(dir, "java.lang.IllegalStateException", "0.5.3.8.6.3", 101L, 1_700_000_000_000))
        assertTrue(CrashReportMarker.pending(dir))
        val text = CrashReportMarker.file(dir).readText()
        assertTrue(text.contains("timeMs=1700000000000"))
        assertTrue(text.contains("exception=java.lang.IllegalStateException"))
        assertTrue(text.contains("version=0.5.3.8.6.3"))
        assertTrue(text.contains("code=101"))
    }

    @Test fun consumeIsOneShot() {
        val dir = directory()
        assertFalse(CrashReportMarker.consume(dir))
        CrashReportMarker.write(dir, "RuntimeException", "1.0", 1L, 2L)
        assertTrue(CrashReportMarker.consume(dir))
        assertFalse(CrashReportMarker.pending(dir))
        assertFalse(CrashReportMarker.consume(dir))
    }

    @Test fun clearRemovesPendingMarker() {
        val dir = directory()
        CrashReportMarker.write(dir, "RuntimeException", "1.0", 1L, 2L)
        CrashReportMarker.clear(dir)
        assertFalse(CrashReportMarker.pending(dir))
        CrashReportMarker.clear(dir) // idempotent
    }

    @Test fun writeCreatesMissingDirectory() {
        val dir = File(directory(), "nested")
        assertFalse(dir.exists())
        assertTrue(CrashReportMarker.write(dir, "RuntimeException", "1.0", 1L, 2L))
        assertTrue(CrashReportMarker.pending(dir))
    }

    @Test fun unsafeSymbolsAreOmittedFromMarker() {
        val dir = directory()
        CrashReportMarker.write(dir, "com.example.App<init> secret", "1.0\nbad", 1L, 2L)
        val text = CrashReportMarker.file(dir).readText()
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("bad"))
        assertTrue(text.contains("exception=omitted"))
        assertTrue(text.contains("version=omitted"))
    }
}