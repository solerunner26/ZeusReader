package com.solerunner26.zeusreader.ui.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** What ZeusReader knows about one book's details (cover, author, genre, description) and where from. */
data class BookInfoRecord(
    val editionId: String,
    val coverSource: String = "",
    val detailsSource: String = "",
    val hasAuthor: Boolean = false,
    val genre: String = "General",
    val description: String = "",
    val year: String = "",
    val status: String = "",
    val checkedAtMs: Long = 0L
)

/** Live progress of a "fetch book details" pass, for the Book info screen and the Library banner. */
data class BookInfoProgress(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val current: String = "")

/**
 * Remembers, per book, which details were found and from where, so the reader can see that covers and
 * information were really downloaded. Kept in a small preferences file (main process only).
 */
class BookInfoLog private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("zeus_book_info_log", Context.MODE_PRIVATE)
    private val _records = MutableStateFlow(load())
    val records: StateFlow<Map<String, BookInfoRecord>> = _records.asStateFlow()

    fun put(r: BookInfoRecord) {
        prefs.edit().putString(r.editionId, toJson(r).toString()).apply()
        _records.value = _records.value + (r.editionId to r)
    }

    private fun load(): Map<String, BookInfoRecord> = prefs.all.mapNotNull { (k, v) ->
        runCatching { fromJson(k, JSONObject(v as String)) }.getOrNull()?.let { k to it }
    }.toMap()

    private fun toJson(r: BookInfoRecord) = JSONObject()
        .put("cover", r.coverSource).put("details", r.detailsSource).put("author", r.hasAuthor)
        .put("genre", r.genre).put("desc", r.description).put("year", r.year).put("status", r.status).put("at", r.checkedAtMs)

    private fun fromJson(id: String, o: JSONObject) = BookInfoRecord(
        editionId = id,
        coverSource = o.optString("cover"),
        detailsSource = o.optString("details"),
        hasAuthor = o.optBoolean("author"),
        genre = o.optString("genre", "General"),
        description = o.optString("desc"),
        year = o.optString("year"),
        status = o.optString("status"),
        checkedAtMs = o.optLong("at")
    )

    companion object {
        @Volatile private var instance: BookInfoLog? = null
        fun of(context: Context): BookInfoLog = instance ?: synchronized(this) { instance ?: BookInfoLog(context).also { instance = it } }

        val progress = MutableStateFlow(BookInfoProgress())
    }
}
