/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.telegram.tgnet.TLRPC

class ChatExportHtmlRendererTest {

    @Test
    fun escapeHtml_escapesSpecialCharacters() {
        assertEquals("", ChatExportHtmlRenderer.escapeHtml(null))
        assertEquals("", ChatExportHtmlRenderer.escapeHtml(""))
        assertEquals(
            "&lt;script&gt;alert(&quot;x&quot; &amp; &#39;y&#39;)&lt;/script&gt;",
            ChatExportHtmlRenderer.escapeHtml("""<script>alert("x" & 'y')</script>""")
        )
    }

    @Test
    fun escapeHtmlWithBreaks_convertsNewlinesAndDropsCarriageReturns() {
        assertEquals("a&lt;b<br>c", ChatExportHtmlRenderer.escapeHtmlWithBreaks("a<b\r\nc"))
    }

    @Test
    fun isSafeHref_allowsOnlyExpectedSchemes() {
        assertTrue(ChatExportHtmlRenderer.isSafeHref("https://example.com/a"))
        assertTrue(ChatExportHtmlRenderer.isSafeHref("  HTTP://EXAMPLE.COM "))
        assertTrue(ChatExportHtmlRenderer.isSafeHref("mailto:test@example.com"))
        assertTrue(ChatExportHtmlRenderer.isSafeHref("tel:+123456789"))
        assertTrue(ChatExportHtmlRenderer.isSafeHref("tg://resolve?domain=easygram"))

        assertFalse(ChatExportHtmlRenderer.isSafeHref("javascript:alert(1)"))
        assertFalse(ChatExportHtmlRenderer.isSafeHref("JaVaScRiPt:alert(1)"))
        assertFalse(ChatExportHtmlRenderer.isSafeHref("data:text/html,<script>alert(1)</script>"))
        assertFalse(ChatExportHtmlRenderer.isSafeHref("file:///etc/passwd"))
        assertFalse(ChatExportHtmlRenderer.isSafeHref(""))
    }

    @Test
    fun encodeRelativePathForHref_encodesSpecialCharsPerSegment() {
        assertEquals(
            "media/12_my%20file%20%231%25%3F.jpg",
            ChatExportHtmlRenderer.encodeRelativePathForHref("media/12_my file #1%?.jpg")
        )
        assertEquals(
            "media/%D1%84%D0%BE%D1%82%D0%BE.png",
            ChatExportHtmlRenderer.encodeRelativePathForHref("media/фото.png")
        )
    }

    @Test
    fun formatEntitiesToHtml_handlesInlineEntitiesAndUnsafeLinks() {
        val text = "Hello bold link bad"
        val entities = arrayListOf<TLRPC.MessageEntity>(
            TLRPC.TL_messageEntityBold().apply { offset = 6; length = 4 },
            TLRPC.TL_messageEntityTextUrl().apply { offset = 11; length = 4; url = "https://example.com?a=1&b=2" },
            TLRPC.TL_messageEntityTextUrl().apply { offset = 16; length = 3; url = "javascript:alert(1)" }
        )

        val html = ChatExportHtmlRenderer.formatEntitiesToHtml(text, entities)
        assertEquals(
            "Hello <strong>bold</strong> <a href=\"https://example.com?a=1&amp;b=2\" target=\"_blank\" rel=\"noopener\">link</a> bad",
            html
        )
    }

    @Test
    fun formatEntitiesToHtml_keepsBlockquoteContinuousWithNestedInline() {
        val text = "Quoted bold text"
        val entities = arrayListOf<TLRPC.MessageEntity>(
            TLRPC.TL_messageEntityBlockquote().apply { offset = 0; length = text.length },
            TLRPC.TL_messageEntityBold().apply { offset = 7; length = 4 }
        )

        val html = ChatExportHtmlRenderer.formatEntitiesToHtml(text, entities)
        assertEquals("<blockquote>Quoted <strong>bold</strong> text</blockquote>", html)
    }

    @Test
    fun formatEntitiesToHtml_preservesRawNewlinesInsidePreBlock() {
        val text = "line1\n<tag>\nline3"
        val entities = arrayListOf<TLRPC.MessageEntity>(
            TLRPC.TL_messageEntityPre().apply { offset = 0; length = text.length }
        )

        val html = ChatExportHtmlRenderer.formatEntitiesToHtml(text, entities)
        assertEquals("<pre><code>line1\n&lt;tag&gt;\nline3</code></pre>", html)
    }

    @Test
    fun formatEntitiesToHtml_autoPrefixesBareUrlsAndClampsOutOfBounds() {
        val text = "visit example.org"
        val entities = arrayListOf<TLRPC.MessageEntity>(
            TLRPC.TL_messageEntityUrl().apply { offset = 6; length = 999 },
            TLRPC.TL_messageEntityItalic().apply { offset = -5; length = 0 }
        )

        val html = ChatExportHtmlRenderer.formatEntitiesToHtml(text, entities)
        assertEquals(
            "visit <a href=\"https://example.org\" target=\"_blank\" rel=\"noopener\">example.org</a>",
            html
        )
    }

    @Test
    fun extractInitials_handlesLatinCyrillicAndBlank() {
        assertEquals("?", ChatExportHtmlRenderer.extractInitials(null))
        assertEquals("?", ChatExportHtmlRenderer.extractInitials("   "))
        assertEquals("A", ChatExportHtmlRenderer.extractInitials("alice"))
        assertEquals("JD", ChatExportHtmlRenderer.extractInitials("john doe smith"))
        assertEquals("ИП", ChatExportHtmlRenderer.extractInitials("иван петров"))
    }

    @Test
    fun formatDuration_formatsMinutesAndHours() {
        assertEquals("0:00", ChatExportHtmlRenderer.formatDuration(-5))
        assertEquals("0:05", ChatExportHtmlRenderer.formatDuration(5))
        assertEquals("2:05", ChatExportHtmlRenderer.formatDuration(125))
        assertEquals("1:01:01", ChatExportHtmlRenderer.formatDuration(3661))
    }

    @Test
    fun truncate_handlesShortAndLongText() {
        assertEquals("", ChatExportHtmlRenderer.truncate(null, 10))
        assertEquals("hello", ChatExportHtmlRenderer.truncate("hello", 5))
        assertEquals("hell…", ChatExportHtmlRenderer.truncate("hello world", 5))
    }
}
