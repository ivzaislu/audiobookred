package com.example.data.diagnostics

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsReportPayloadTest {
    @Test fun reportOnlyPayloadHasFixedSchema() {
        val json = DiagnosticsReportPayload.build("event=timeline position=10")
        assertEquals("""{"report":"event=timeline position=10"}""", json)
    }

    @Test fun crashFieldIsOptionalAndAppended() {
        val json = DiagnosticsReportPayload.build("report-text", "exception=IllegalStateException")
        assertEquals("""{"report":"report-text","crash":"exception=IllegalStateException"}""", json)
    }

    @Test fun stringsAreJsonEscaped() {
        val json = DiagnosticsReportPayload.build("quote:\" backslash:\\ newline:\n tab:\t", null)
        assertTrue(json.contains("quote:\\\""))
        assertTrue(json.contains("backslash:\\\\"))
        assertTrue(json.contains("newline:\\n"))
        assertTrue(json.contains("tab:\\t"))
        assertFalse(json.contains("\n")) // raw newline must not survive
    }

    @Test fun payloadNeverExceedsRelayLimitEvenWithHugeInputs() {
        val report = "строка отчёта с кириллицей \"кавычка\"\\\n".repeat(20_000)
        val crash = "я".repeat(100_000)
        val json = DiagnosticsReportPayload.build(report, crash)
        assertTrue(json.toByteArray(Charsets.UTF_8).size <= DiagnosticsReportPayload.maxPayloadBytes)
        assertTrue(json.startsWith("{\"report\":"))
    }

    @Test fun crashSectionIsCappedBeforeReportTrimming() {
        val json = DiagnosticsReportPayload.build("small", "x".repeat(100_000))
        assertTrue(json.toByteArray(Charsets.UTF_8).size <= DiagnosticsReportPayload.maxPayloadBytes)
        val crashPart = json.substringAfter("\"crash\":").trimEnd('}')
        assertTrue(crashPart.length <= 8 * 1024 + 2)
    }

    @Test fun utf8CapNeverSplitsCharacters() {
        assertEquals("яя", DiagnosticsReportPayload.capUtf8Bytes("яяя", 5))
        assertEquals("", DiagnosticsReportPayload.capUtf8Bytes("привет", 0))
        val ascii = DiagnosticsReportPayload.capUtf8Bytes("abcdef", 3)
        assertEquals("abc", ascii)
        // emoji (surrogate pair, 4 bytes) stays intact at the boundary
        assertEquals("\uD83D\uDE00", DiagnosticsReportPayload.capUtf8Bytes("\uD83D\uDE00a", 4))
    }
}