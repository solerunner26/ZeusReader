package com.solerunner26.zeusreader.reader.epub

import com.solerunner26.zeusreader.reader.html.HtmlSandboxPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubActiveContentSanitizerTest {

    @Test
    fun `strips scripts handlers forms and dangerous URI schemes`() {
        val dirty = """
            <html><head><meta http-equiv="refresh" content="0;url=https://evil.example"></head>
            <body onload="steal()">
              <script>alert(1)</script>
              <a href="java&#115;cript:alert(1)">bad</a>
              <a href='JaVaScRiPt:alert(2)'>bad2</a>
              <form action="https://evil.example"><button formaction="javascript:alert(3)">go</button></form>
              <iframe srcdoc="<script>alert(4)</script>"></iframe>
              <img src="cover.jpg" onerror="alert(5)">
              <a href="chapter2.xhtml">safe</a>
            </body></html>
        """.trimIndent()
        val clean = EpubActiveContentSanitizer.sanitizeXhtml(dirty)
        assertFalse(clean.contains("<script", ignoreCase = true))
        assertFalse(clean.contains("onload", ignoreCase = true))
        assertFalse(clean.contains("onerror", ignoreCase = true))
        assertFalse(clean.contains("javascript:", ignoreCase = true))
        assertFalse(clean.contains("srcdoc", ignoreCase = true))
        assertFalse(clean.contains("<form", ignoreCase = true))
        assertTrue(clean.contains("chapter2.xhtml"))
        assertTrue(clean.contains("cover.jpg"))
    }

    @Test
    fun `blocks script resources with query strings`() {
        assertTrue(EpubActiveContentSanitizer.shouldBlockPublicationResource("js/app.js?version=1"))
        assertTrue(EpubActiveContentSanitizer.shouldBlockPublicationResource("app.mjs#hash"))
        assertFalse(EpubActiveContentSanitizer.shouldBlockPublicationResource("images/cover.jpg"))
    }

    @Test
    fun `extracts body from a complete html document`() {
        val body = HtmlSandboxPolicy.extractBodyContent(
            "<!doctype html><html><head><title>T</title></head><body><p>Hello</p></body></html>"
        )
        assertEquals("<p>Hello</p>", body)
    }
}
