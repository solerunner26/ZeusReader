package com.solerunner26.zeusreader.reader.epub

/**
 * Strips publication-supplied active content (scripts, inline event handlers, dangerous URI
 * schemes, iframe/object/embed/form/base content, refresh directives and CSS imports) while
 * preserving Readium's own internal navigation scripts injected later by EpubNavigatorFragment.
 *
 * This is defence-in-depth for EPUB/HTML content. The HTML reader additionally disables
 * JavaScript and blocks network loads in its WebView.
 */
object EpubActiveContentSanitizer {

    private val SCRIPT_TAG_REGEX = Regex(
        pattern = "<script\\b[^>]*>[\\s\\S]*?</script>|<script\\b[^>]*/?>",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val ACTIVE_EMBED_TAG_REGEX = Regex(
        pattern = "<(iframe|object|embed|applet|frame|frameset|form|base|link|title)\\b[^>]*>([\\s\\S]*?</\\1>)?|<meta\\b[^>]*(http-equiv\\s*=\\s*['\"]?refresh|charset)[^>]*>",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val INLINE_EVENT_HANDLER_REGEX = Regex(
        pattern = "\\s+on[a-z]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val URI_ATTRIBUTE_REGEX = Regex(
        pattern = "\\b(href|src|action|xlink:href|formaction|poster)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val SRCDOC_REGEX = Regex(
        pattern = "\\s+srcdoc\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val CSS_IMPORT_REGEX = Regex(
        pattern = "@import\\b[^;]+;",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val CSS_DANGEROUS_URL_REGEX = Regex(
        pattern = "url\\(\\s*['\"]?\\s*(?:https?:|data:|javascript:|vbscript:)[^)]*\\)",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val CSS_EXPRESSION_REGEX = Regex(
        pattern = "expression\\([^)]*\\)",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun shouldBlockPublicationResource(href: String, mediaType: String? = null): Boolean {
        val path = href.substringBefore('#').substringBefore('?').lowercase()
        val lowerType = mediaType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return path.endsWith(".js") ||
            path.endsWith(".mjs") ||
            lowerType.endsWith("javascript") ||
            lowerType.endsWith("ecmascript") ||
            lowerType == "text/html"
    }

    fun sanitizeXhtml(xhtml: String): String {
        var cleaned = SCRIPT_TAG_REGEX.replace(xhtml, "")
        cleaned = ACTIVE_EMBED_TAG_REGEX.replace(cleaned, "")
        cleaned = INLINE_EVENT_HANDLER_REGEX.replace(cleaned, "")
        cleaned = SRCDOC_REGEX.replace(cleaned, "")
        cleaned = CSS_IMPORT_REGEX.replace(cleaned, "")
        cleaned = CSS_DANGEROUS_URL_REGEX.replace(cleaned, "url(about:blank)")
        cleaned = CSS_EXPRESSION_REGEX.replace(cleaned, "none")
        cleaned = URI_ATTRIBUTE_REGEX.replace(cleaned) { match ->
            val attribute = match.groupValues[1]
            val value = match.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
            if (isDangerousUri(value)) "$attribute=\"#\"" else match.value
        }
        return cleaned
    }

    private fun isDangerousUri(rawValue: String): Boolean {
        val decoded = decodeHtmlEntities(rawValue)
            .filterNot { it.code <= 0x20 || it.code == 0x7f }
            .trim()
            .lowercase()
        return decoded.startsWith("javascript:") ||
            decoded.startsWith("vbscript:") ||
            decoded.startsWith("data:text/html") ||
            decoded.startsWith("data:application/xhtml+xml")
    }

    private fun decodeHtmlEntities(value: String): String {
        var result = value
            .replace("&colon;", ":", ignoreCase = true)
            .replace("&tab;", "\t", ignoreCase = true)
            .replace("&newline;", "\n", ignoreCase = true)
        result = Regex("&#x([0-9a-fA-F]+);").replace(result) { match ->
            match.groupValues[1].toIntOrNull(16)?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrDefault("")
            }.orEmpty()
        }
        result = Regex("&#([0-9]+);").replace(result) { match ->
            match.groupValues[1].toIntOrNull()?.let { code ->
                runCatching { String(Character.toChars(code)) }.getOrDefault("")
            }.orEmpty()
        }
        return result
    }
}
