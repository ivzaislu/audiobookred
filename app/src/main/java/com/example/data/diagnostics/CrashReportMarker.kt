package com.example.data.diagnostics

import java.io.File

/**
 * One-shot marker that a crash report is waiting for the user's explicit decision.
 *
 * The uncaught-exception handler writes this marker after the sanitized crash
 * report is persisted. On the next launch the app asks once whether to send it;
 * any decision (send, decline or dismiss) consumes the marker so the prompt is
 * never repeated for the same crash. The marker itself carries no user data:
 * only the exception class, build identity and crash time.
 */
internal object CrashReportMarker {
    private const val MARKER_FILE = "crash-pending.marker"

    fun file(directory: File): File = File(directory, MARKER_FILE)

    fun pending(directory: File): Boolean = file(directory).isFile

    /** Writes or refreshes the marker. Best-effort: a failed marker never breaks crash handling. */
    fun write(directory: File, exceptionClass: String, versionName: String, versionCode: Long, timeMs: Long): Boolean {
        return runCatching {
            val text = buildString {
                append("timeMs=").append(timeMs).append('\n')
                append("exception=").append(safeSymbol(exceptionClass)).append('\n')
                append("version=").append(safeSymbol(versionName)).append('\n')
                append("code=").append(versionCode).append('\n')
            }
            if (directory.isDirectory || directory.mkdirs()) {
                file(directory).writeText(text, Charsets.UTF_8)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /** Deletes the marker if present. Returns whether a pending marker existed. */
    fun consume(directory: File): Boolean {
        val marker = file(directory)
        if (!marker.isFile) return false
        return marker.delete()
    }

    fun clear(directory: File) {
        runCatching { file(directory).delete() }
    }

    /** Class names and versions stay ASCII identifiers; anything else is replaced. */
    private fun safeSymbol(value: String): String {
        val symbol = Regex("[A-Za-z0-9_$.+-]{1,120}")
        return if (symbol.matches(value)) value else "omitted"
    }
}