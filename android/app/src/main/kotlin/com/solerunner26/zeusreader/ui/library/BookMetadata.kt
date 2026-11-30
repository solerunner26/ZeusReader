package com.solerunner26.zeusreader.ui.library

import android.content.Context
import com.solerunner26.zeusreader.data.local.LibraryBookSummary
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/** Title / author a book file carries about itself. */
data class EmbeddedMetadata(val title: String?, val authors: String?, val language: String? = null)

/** Cleans titles that came from file names and reads the real title/author stored inside books. */
object BookMetadata {
    private val siteTags = Regex(
        "(?i)\\s*[\\[(]?\\b(z-?lib(rary)?(\\.org)?|libgen(\\.\\w+)?|oceanofpdf(\\.com)?|pdfdrive(\\.com)?|ebook3000|epub\\.pub|annas?[- ]archive|www\\.[\\w.]+)\\b[\\])]?"
    )

    /** "2_States_(Gujarati Edition) (1).pdf" → "2 States (Gujarati Edition)". */
    fun cleanTitle(raw: String): String {
        var t = raw.trim()
        t = t.replace(Regex("(?i)\\.(pdf|epub|mobi|azw3?|txt|docx?|html?|cbz|xps|oxps)$"), "")
        t = t.replace(siteTags, " ")
        t = t.replace('_', ' ')
        t = t.replace(Regex("\\s*\\((\\d{1,2}|copy|Copy)\\)\\s*$"), "")
        t = t.replace(Regex("\\s*-\\s*Copy\\s*$"), "")
        t = t.replace(Regex("\\s*\\[\\s*]|\\(\\s*\\)"), "")
        t = t.replace(Regex("\\s{2,}"), " ").trim(' ', '-', '_', '.', ',')
        return t.ifBlank { raw.trim() }
    }

    /** True when an embedded title is worth trusting over the file name. */
    fun isPlausibleTitle(t: String?): Boolean {
        val s = t?.trim().orEmpty()
        if (s.length !in 2..160) return false
        val lower = s.lowercase(Locale.ROOT)
        if (lower in setOf("untitled", "unknown", "title", "document", "book", "ebook")) return false
        if (Regex("\\.(pdf|docx?|indd|qxd|rtf|txt|tmp|epub)$").containsMatchIn(lower)) return false
        if (lower.startsWith("microsoft word") || lower.startsWith("untitled-") || lower.startsWith("layout ")) return false
        if (s.all { it.isDigit() || it.isWhitespace() || it in "-_." }) return false
        return true
    }

    fun isPlausibleAuthor(a: String?): Boolean {
        val s = a?.trim().orEmpty()
        if (s.length !in 2..120) return false
        val lower = s.lowercase(Locale.ROOT)
        return lower !in setOf("unknown", "admin", "user", "author", "owner", "administrator") && !lower.contains("microsoft") && !lower.contains("adobe")
    }

    /** Reads dc:title / dc:creator / dc:language from an EPUB's package file. */
    fun readEpub(path: String): EmbeddedMetadata? = runCatching {
        ZipFile(File(path)).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")?.let { e -> zip.getInputStream(e).bufferedReader().readText() } ?: return null
            val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1) ?: return null
            val opf = zip.getEntry(opfPath)?.let { e -> zip.getInputStream(e).bufferedReader().readText() } ?: return null
            fun tag(name: String) = Regex("<dc:$name[^>]*>([\\s\\S]*?)</dc:$name>", RegexOption.IGNORE_CASE).findAll(opf)
                .map { unescape(it.groupValues[1]).trim() }.filter { it.isNotBlank() }.toList()
            EmbeddedMetadata(
                title = tag("title").firstOrNull(),
                authors = tag("creator").distinct().take(3).joinToString(", ").ifBlank { null },
                language = tag("language").firstOrNull()
            )
        }
    }.getOrNull()

    /** Reads the PDF document-info title/author (MuPDF). */
    fun readPdf(path: String): EmbeddedMetadata? = runCatching {
        val doc = com.artifex.mupdf.fitz.Document.openDocument(path)
        try {
            EmbeddedMetadata(doc.getMetaData("info:Title"), doc.getMetaData("info:Author"))
        } finally {
            runCatching { doc.destroy() }
        }
    }.getOrNull()

    private fun unescape(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace(Regex("\\s+"), " ")

    /** Best title for a book: a plausible embedded title, else the cleaned current one. */
    fun bestTitle(current: String, embedded: String?): String =
        if (isPlausibleTitle(embedded)) cleanTitle(embedded!!) else cleanTitle(current)
}

/**
 * Corrected titles/authors per edition, kept by the app's UI layer (the library database is not changed).
 * Filled automatically from each book's own metadata, or by the reader in "Edit details".
 */
class BookDetailsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("zeus_book_details", Context.MODE_PRIVATE)

    data class Details(val title: String, val authors: String, val genre: String?, val manual: Boolean)

    fun get(editionId: String): Details? = runCatching {
        val o = JSONObject(prefs.getString(editionId, null) ?: return null)
        Details(o.optString("title"), o.optString("authors"), o.optString("genre").ifBlank { null }, o.optBoolean("manual"))
    }.getOrNull()

    fun put(editionId: String, d: Details) {
        prefs.edit().putString(
            editionId,
            JSONObject().put("title", d.title).put("authors", d.authors).put("genre", d.genre ?: "").put("manual", d.manual).toString()
        ).apply()
    }

    /** The summary with corrected details applied (title cleaned even when nothing is stored). */
    fun apply(book: LibraryBookSummary): LibraryBookSummary {
        val d = get(book.editionId)
        return book.copy(
            title = d?.title?.takeIf { it.isNotBlank() } ?: BookMetadata.cleanTitle(book.title),
            authors = d?.authors?.takeIf { it.isNotBlank() } ?: book.authors,
            category = d?.genre ?: book.category
        )
    }

    /** Reads the book's own title/author once and stores the cleaned result (never overrides a manual edit). */
    fun learnFromFile(book: LibraryBookSummary) {
        if (get(book.editionId) != null) return
        val path = book.primaryLocalPath ?: return
        val embedded = when (book.primaryFormat.uppercase(Locale.ROOT)) {
            "EPUB" -> BookMetadata.readEpub(path)
            "PDF" -> BookMetadata.readPdf(path)
            else -> null
        }
        val title = BookMetadata.bestTitle(book.title, embedded?.title)
        val authors = embedded?.authors?.takeIf { book.authors.isBlank() && BookMetadata.isPlausibleAuthor(it) } ?: book.authors
        put(book.editionId, Details(title, authors, null, manual = false))
    }

    companion object {
        @Volatile
        private var instance: BookDetailsStore? = null
        fun of(context: Context): BookDetailsStore =
            instance ?: synchronized(this) { instance ?: BookDetailsStore(context).also { instance = it } }
    }
}
