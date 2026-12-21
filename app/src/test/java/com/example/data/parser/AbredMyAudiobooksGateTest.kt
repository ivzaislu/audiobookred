package com.example.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate fixture below is a trimmed capture of the live /__bgate page from
 * my-audiobooks.com (2026-12-20). Its secrets are the real ones served at
 * capture time and the expected key was verified end-to-end against the live
 * server: solving the challenge and replaying the request clears the gate.
 */
class AbredMyAudiobooksGateTest {
    private val liveGateHtml = """
        <!doctype html><html lang="ru"><head><meta charset="utf-8"><title>Проверка</title></head>
        <body><div class="b"><h1>Проверка, что вы человек</h1>
        <button id="bgc" type="button" disabled>Я не робот — продолжить</button>
        <div class="m" id="bge1">Включите cookie в браузере и обновите страницу.</div>
        <div class="m" id="bge2">Не удалось завершить проверку. Обновите страницу.</div>
        <script>(function(){var b=document.getElementById("bgc"),t0=Date.now();function sh(i){document.getElementById(i).style.display="block";}setTimeout(function(){b.disabled=false;},700);var m="934096d5e96cf73fe40591f3c74fcd5d",x="9ae069c3e31fdd29c4c7d2013bd14a9a",k="";for(var j=0;j&lt;m.length;j++){k+=(parseInt(m.charAt(j),16)^parseInt(x.charAt(j),16)).toString(16);}var g=new Image();g.onload=function(){if(document.cookie.indexOf("bgate=")>=0){location.replace("/");}};g.onerror=function(){sh("bge2");};g.src="/__bgate.gif?k="+k+"&amp;r="+Math.random();})();</script>
        </body></html>
    """.trimIndent()

    @Test
    fun `live gate page is detected and yields the server-verified key`() {
        assertTrue(AbredMyAudiobooksGate.isGatePage(liveGateHtml))
        assertEquals("09a0ff160a732a1620c243f2fc9e87c7", AbredMyAudiobooksGate.challengeKey(liveGateHtml))
    }

    @Test
    fun `regular site pages are neither gated nor solved`() {
        val html = """
            <html><body><div id="dle-content"><div class="main-news">
              <div class="main-news-title"><a href="/litrpg/75037-book.html">Книга</a></div>
            </div></div></body></html>
        """.trimIndent()
        assertFalse(AbredMyAudiobooksGate.isGatePage(html))
        assertNull(AbredMyAudiobooksGate.challengeKey(html))
    }

    @Test
    fun `gate without readable secrets is detected but stays unsolved`() {
        val html = """
            <html><body><button id="bgc"></button>
            <script>g.src="/__bgate.gif?k="+k;</script></body></html>
        """.trimIndent()
        assertTrue(AbredMyAudiobooksGate.isGatePage(html))
        assertNull(AbredMyAudiobooksGate.challengeKey(html))
    }

    @Test
    fun `malformed challenge pairs never throw`() {
        val mismatched = """m="abcdef1234567890", x="abc""""
        assertNull(AbredMyAudiobooksGate.challengeKey(mismatched))

        val nonHex = """m="zzzz12345678", x="aaaa12345678""""
        assertNull(AbredMyAudiobooksGate.challengeKey(nonHex))

        val missing = """x="ae069c3e31fdd29c4c7d2013bd14a9a""""
        assertNull(AbredMyAudiobooksGate.challengeKey(missing))

        val empty = ""
        assertFalse(AbredMyAudiobooksGate.isGatePage(empty))
        assertNull(AbredMyAudiobooksGate.challengeKey(empty))
    }
}