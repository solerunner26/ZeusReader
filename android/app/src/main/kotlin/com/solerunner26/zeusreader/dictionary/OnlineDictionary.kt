package com.solerunner26.zeusreader.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.solerunner26.zeusreader.ui.online.ServerConfigStore
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What an online source returned for one word. */
data class OnlineMeaning(
    val word: String,
    val senses: List<DictionarySense>,
    val synonyms: List<String> = emptyList(),
    val hindi: String? = null,
    val gujarati: String? = null,
    val source: String
)

/**
 * Online fallback for words the offline dictionary doesn't know (names, new or rare words, slang).
 * Order: the owner's relay (`/v1/dict`, cached at the edge, can add Hindi/Gujarati with AI) → the free
 * Free Dictionary API (dictionaryapi.dev, no key). Answers are cached on the phone for good, so a word
 * looked up once keeps working offline. Never throws; returns null when nothing is reachable.
 */
class OnlineDictionary(context: Context) {
    private val appContext = context.applicationContext

    fun lookup(word: String): OnlineMeaning? {
        val key = word.trim().lowercase()
        if (key.isBlank() || key.length > 64) return null
        cacheGet(key)?.let { return it }
        val result = runCatching { fromRelay(key) }.getOrNull()
            ?: runCatching { fromFreeDictionary(key) }.getOrNull()
        if (result != null && result.senses.isNotEmpty()) cachePut(key, result)
        return result?.takeIf { it.senses.isNotEmpty() }
    }

    private fun fromRelay(word: String): OnlineMeaning? {
        val cfg = ServerConfigStore(appContext).load()
        if (!cfg.isComplete) return null
        val conn = (URL("${cfg.url.trimEnd('/')}/v1/dict?word=${enc(word)}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 8_000
            setRequestProperty("Authorization", "Bearer ${cfg.token}")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            val o = JSONObject(conn.inputStream.bufferedReader().readText())
            val senses = o.optJSONArray("senses").toSenses()
            return OnlineMeaning(
                word = o.optString("word", word),
                senses = senses,
                synonyms = o.optJSONArray("synonyms").toStrings(),
                hindi = o.optString("hi").takeIf { it.isNotBlank() },
                gujarati = o.optString("gu").takeIf { it.isNotBlank() },
                source = o.optString("source", "ZeusReader relay")
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun fromFreeDictionary(word: String): OnlineMeaning? {
        val conn = (URL("https://api.dictionaryapi.dev/api/v2/entries/en/${enc(word)}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            return parseFreeDictionary(arr, word)
        } finally {
            conn.disconnect()
        }
    }

    // ---- tiny permanent cache (own file, independent of the bundled dictionary) ----

    private fun db(): SQLiteDatabase {
        val db = SQLiteDatabase.openOrCreateDatabase(appContext.getDatabasePath("zeus_online_dictionary.db").apply { parentFile?.mkdirs() }, null)
        db.execSQL("CREATE TABLE IF NOT EXISTS cache (word TEXT PRIMARY KEY, json TEXT NOT NULL, saved_at INTEGER NOT NULL)")
        return db
    }

    private fun cacheGet(word: String): OnlineMeaning? = runCatching {
        db().use { d ->
            d.rawQuery("SELECT json FROM cache WHERE word = ?", arrayOf(word)).use { c ->
                if (c.moveToFirst()) fromJson(JSONObject(c.getString(0))) else null
            }
        }
    }.getOrNull()

    private fun cachePut(word: String, m: OnlineMeaning) {
        runCatching {
            db().use { d ->
                d.execSQL("INSERT OR REPLACE INTO cache(word, json, saved_at) VALUES (?, ?, ?)", arrayOf<Any>(word, toJson(m).toString(), System.currentTimeMillis()))
            }
        }
    }

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Parses the Free Dictionary API response (unit-tested). */
        internal fun parseFreeDictionary(arr: JSONArray, word: String): OnlineMeaning? {
            val senses = mutableListOf<DictionarySense>()
            val synonyms = linkedSetOf<String>()
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                val meanings = entry.optJSONArray("meanings") ?: continue
                for (j in 0 until meanings.length()) {
                    val m = meanings.optJSONObject(j) ?: continue
                    val pos = m.optString("partOfSpeech")
                    m.optJSONArray("synonyms").toStrings().forEach { synonyms.add(it) }
                    val defs = m.optJSONArray("definitions") ?: continue
                    for (k in 0 until minOf(defs.length(), 3)) {
                        val d = defs.optJSONObject(k) ?: continue
                        val text = d.optString("definition").trim()
                        if (text.isNotBlank()) senses.add(DictionarySense(pos, text, d.optString("example")))
                        d.optJSONArray("synonyms").toStrings().forEach { synonyms.add(it) }
                    }
                }
            }
            if (senses.isEmpty()) return null
            return OnlineMeaning(word, senses.take(6), synonyms.take(6), source = "Free Dictionary API (Wiktionary)")
        }

        private fun JSONArray?.toStrings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

        private fun JSONArray?.toSenses(): List<DictionarySense> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
                optJSONObject(i)?.let { DictionarySense(it.optString("pos"), it.optString("definition"), it.optString("example")) }
                    ?.takeIf { it.definition.isNotBlank() }
            }

        private fun toJson(m: OnlineMeaning) = JSONObject()
            .put("word", m.word)
            .put("source", m.source)
            .put("hi", m.hindi ?: "")
            .put("gu", m.gujarati ?: "")
            .put("synonyms", JSONArray(m.synonyms))
            .put("senses", JSONArray(m.senses.map { JSONObject().put("pos", it.pos).put("definition", it.definition).put("example", it.example) }))

        private fun fromJson(o: JSONObject) = OnlineMeaning(
            word = o.optString("word"),
            senses = o.optJSONArray("senses").toSenses(),
            synonyms = o.optJSONArray("synonyms").toStrings(),
            hindi = o.optString("hi").takeIf { it.isNotBlank() },
            gujarati = o.optString("gu").takeIf { it.isNotBlank() },
            source = o.optString("source")
        )
    }
}
