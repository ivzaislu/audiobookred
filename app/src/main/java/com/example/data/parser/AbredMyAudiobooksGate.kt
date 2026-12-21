package com.example.data.parser

/**
 * my-audiobooks.com guards every HTML page with a lightweight "are you human"
 * gate. Unauthenticated page requests answer with a 302 to /__bgate that serves
 * a tiny HTML page embedding two hex secrets. The site's own script XORs them
 * digit by digit into a key, requests /__bgate.gif?k=<key>&r=<random>, and the
 * response sets a host-only `bgate` cookie (max-age 86400, about one day) that
 * unlocks subsequent page requests. Static /uploads/ assets are not gated.
 *
 * The challenge math is pure and lives here so it stays unit-testable; the
 * network dance lives in AbredMyAudiobooksParser.
 */
internal object AbredMyAudiobooksGate {
    private val mSecretRegex = Regex("""\bm="([0-9a-fA-F]{8,})"""")
    private val xSecretRegex = Regex("""\bx="([0-9a-fA-F]{8,})"""")
    private val gateMarkers = listOf("id=\"bgc\"", "__bgate.gif")

    /** True when the body is the anti-bot gate page rather than site content. */
    fun isGatePage(html: String): Boolean =
        gateMarkers.all { html.contains(it) }

    /**
     * Recreates the site's key derivation: each hex digit of the two secrets is
     * XOR-ed into one hex digit. Returns null when the page does not carry a
     * readable, well-formed challenge (never throws).
     */
    fun challengeKey(html: String): String? {
        val m = mSecretRegex.find(html)?.groupValues?.getOrNull(1) ?: return null
        val x = xSecretRegex.find(html)?.groupValues?.getOrNull(1) ?: return null
        if (m.length != x.length) return null
        return buildString(m.length) {
            for (index in m.indices) {
                val left = Character.digit(m[index], 16)
                val right = Character.digit(x[index], 16)
                if (left < 0 || right < 0) return null
                append(Integer.toHexString(left xor right))
            }
        }
    }
}