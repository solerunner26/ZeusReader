package com.solerunner26.zeusreader.ui.online

import android.content.Context
import com.solerunner26.zeusreader.sync.OnlineSearchResultDto
import com.solerunner26.zeusreader.sync.TransferJobDto
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** What the reader asks for when downloading a book. */
enum class FormatChoice(val label: String, val ext: String?) {
    EPUB("EPUB", "epub"),
    PDF("PDF", "pdf"),
    MOBI("MOBI", "mobi"),
    ANY("Best available", null)
}

/** Formats ZeusReader can open, best reading experience first. MOBI/AZW3 are never picked. */
val READABLE_FORMATS = listOf("epub", "pdf", "cbz", "xps", "oxps", "html", "htm")

fun isReadableFormat(format: String) = format.lowercase(Locale.ROOT) in READABLE_FORMATS

/** One book in the results, with every edition (format/source) the catalogues returned for it. */
data class BookGroup(val key: String, val title: String, val authors: List<String>, val editions: List<OnlineSearchResultDto>) {
    val formats: List<String> get() = editions.map { it.format.lowercase(Locale.ROOT) }.distinct()
}

/** Which edition will be downloaded, and whether it is the format that was asked for. */
data class EditionPick(val edition: OnlineSearchResultDto, val exact: Boolean)

/** Groups catalogue results by book (title without its subtitle; author spellings vary by catalogue). */
fun groupBooks(results: List<OnlineSearchResultDto>): List<BookGroup> =
    results.groupBy { bookKey(it) }.map { (key, list) -> BookGroup(key, list.first().title, list.first().authors, list) }

internal fun bookKey(r: OnlineSearchResultDto): String {
    return r.title.lowercase(Locale.ROOT).substringBefore(':').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}

/**
 * The asked-for format when the book has it; otherwise the best format the app can read.
 * Null when only unreadable formats (e.g. MOBI) exist.
 */
fun pickEdition(editions: List<OnlineSearchResultDto>, wanted: FormatChoice): EditionPick? {
    wanted.ext?.let { ext -> editions.firstOrNull { it.format.equals(ext, ignoreCase = true) }?.let { return EditionPick(it, exact = true) } }
    val best = editions
        .filter { isReadableFormat(it.format) }
        .minByOrNull { READABLE_FORMATS.indexOf(it.format.lowercase(Locale.ROOT)) }
        ?: return null
    return EditionPick(best, exact = wanted == FormatChoice.ANY)
}

/** Transfer states that are still moving; everything else belongs in History. */
fun isActiveTransfer(job: TransferJobDto) = job.state in setOf("Queued", "Downloading", "ReadyOnServer", "NeedsBrowser")

/** Online-books history kept on the phone: recent searches, finished downloads and cleared records. */
class OnlineHistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("zeus_online_history", Context.MODE_PRIVATE)

    data class Entry(val title: String, val format: String, val source: String, val state: String, val atMs: Long)

    var preferredFormat: FormatChoice
        get() = runCatching { FormatChoice.valueOf(prefs.getString("format", FormatChoice.EPUB.name)!!) }.getOrDefault(FormatChoice.EPUB)
        set(value) = prefs.edit().putString("format", value.name).apply()

    fun recentQueries(): List<String> = runCatching {
        val arr = JSONArray(prefs.getString("queries", "[]"))
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    fun addQuery(q: String) {
        val clean = q.trim()
        if (clean.isBlank()) return
        val list = (listOf(clean) + recentQueries().filterNot { it.equals(clean, ignoreCase = true) }).take(MAX_QUERIES)
        prefs.edit().putString("queries", JSONArray(list).toString()).apply()
    }

    fun entries(): List<Entry> = runCatching {
        val arr = JSONArray(prefs.getString("entries", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(o.optString("title"), o.optString("format"), o.optString("source"), o.optString("state"), o.optLong("at"))
        }
    }.getOrDefault(emptyList())

    fun addEntry(job: TransferJobDto, state: String) {
        val list = listOf(Entry(job.title, job.format, job.source, state, System.currentTimeMillis())) +
            entries().filterNot { it.title == job.title && it.format == job.format }
        val arr = JSONArray()
        list.take(MAX_ENTRIES).forEach { e ->
            arr.put(JSONObject().put("title", e.title).put("format", e.format).put("source", e.source).put("state", e.state).put("at", e.atMs))
        }
        prefs.edit().putString("entries", arr.toString()).apply()
    }

    fun clearedJobIds(): Set<String> = prefs.getStringSet("cleared", emptySet()).orEmpty()

    fun clearJobs(ids: Collection<String>) {
        prefs.edit().putStringSet("cleared", clearedJobIds() + ids).apply()
    }

    /** Clear button: forgets searches and finished downloads and hides every listed transfer. */
    fun clearAll(jobIds: Collection<String>) {
        prefs.edit().putString("queries", "[]").putString("entries", "[]").putStringSet("cleared", clearedJobIds() + jobIds).apply()
    }

    private companion object {
        const val MAX_QUERIES = 10
        const val MAX_ENTRIES = 60
    }
}
