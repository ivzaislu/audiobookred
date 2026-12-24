package com.example.data.diagnostics

/**
 * Builds the JSON body POSTed to the diagnostics relay: {"report":"…","crash":"…"}.
 *
 * The payload is assembled from already-sanitized pieces only (DiagnosticPrivacy
 * events, sanitized crash stack frames and app metadata) — this builder never
 * sees raw URLs, response bodies or user content. It guarantees the serialized
 * body stays within the relay's 64 KiB limit by trimming the report section.
 */
internal object DiagnosticsReportPayload {
    const val maxPayloadBytes = 64 * 1024
    private const val maxCrashBytes = 8 * 1024

    fun build(report: String, crash: String? = null): String {
        val crashText = crash?.let { capUtf8Bytes(it, maxCrashBytes) }
        var reportText = report
        var json = encode(reportText, crashText)
        // Escaping can inflate the body; halve the report until it fits.
        while (json.toByteArray(Charsets.UTF_8).size > maxPayloadBytes && reportText.isNotEmpty()) {
            reportText = reportText.substring(0, reportText.length / 2)
            json = encode(reportText, crashText)
        }
        return json
    }

    private fun encode(report: String, crash: String?): String = buildString {
        append("{\"report\":")
        append(quote(report))
        if (crash != null) {
            append(",\"crash\":")
            append(quote(crash))
        }
        append('}')
    }

    /** Minimal strict-JSON string quoting for the fixed two-field schema. */
    private fun quote(value: String): String = buildString(value.length + 16) {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') {
                    append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    /** Truncates to at most [maxBytes] UTF-8 bytes without splitting characters. */
    internal fun capUtf8Bytes(text: String, maxBytes: Int): String {
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val size = when {
                codePoint < 0x80 -> 1
                codePoint < 0x800 -> 2
                codePoint < 0x10000 -> 3
                else -> 4
            }
            if (bytes + size > maxBytes) break
            bytes += size
            index += Character.charCount(codePoint)
        }
        return text.substring(0, index)
    }
}