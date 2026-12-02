package com.solerunner26.zeusreader.ui.reader

import android.content.Context
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.translation.ServerTranslationDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Context-aware AI translation through the reader's own Cloudflare relay (`POST /v1/ai/translate`).
 * Sends a run of consecutive sentences together (plus the previous run as context) so the AI keeps meaning,
 * tone and idioms instead of translating word by word. Any failure returns Result.failure and the engine
 * falls back to the on-device model.
 */
class RelayTranslationDelegate(
    private val context: Context,
    private val bookTitle: () -> String = { "" }
) : ServerTranslationDelegate {

    @Volatile
    private var previousRun: String = ""

    @Volatile
    private var previousBookTitle: String = ""

    @Volatile
    private var disabledUntil = 0L

    override suspend fun translateBatch(sentences: List<String>, target: StudyTargetLanguage): Result<List<String>> =
        withContext(Dispatchers.IO) {
            if (System.currentTimeMillis() < disabledUntil) return@withContext Result.failure(IllegalStateException("AI translation paused"))
            val prefs = context.getSharedPreferences("zeus_server_config", Context.MODE_PRIVATE)
            val base = prefs.getString("server_url", "")?.trimEnd('/').orEmpty()
            val token = prefs.getString("pairing_token", "").orEmpty()
            if (base.isBlank() || token.isBlank() || token == LEGACY_PUBLIC_TOKEN) {
                return@withContext Result.failure(IllegalStateException("No relay configured"))
            }
            // Context from a different book must never bleed into this one.
            val title = bookTitle()
            if (title != previousBookTitle) {
                previousBookTitle = title
                previousRun = ""
            }
            runCatching {
                val body = JSONObject()
                    .put("sentences", JSONArray(sentences))
                    .put("target", target.code)
                    .put("book_title", bookTitle())
                    .put("context_before", previousRun.takeLast(600))
                val conn = (URL("$base/v1/ai/translate").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 45_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                    val code = conn.responseCode
                    if (code == 404) {
                        // Relay not updated yet: back off briefly (not half an
                        // hour) and let the engine use on-device translation.
                        disabledUntil = System.currentTimeMillis() + 5 * 60_000L
                        error("AI translation not available on this relay")
                    }
                    if (code !in 200..299) error("AI translation failed ($code)")
                    val json = JSONObject(conn.inputStream.bufferedReader().readText())
                    val arr = json.getJSONArray("translations")
                    val out = (0 until arr.length()).map { arr.getString(it) }
                    require(out.size == sentences.size && out.none { it.isBlank() }) { "AI returned a mismatched translation" }
                    previousRun = sentences.joinToString(" ")
                    out
                } finally {
                    conn.disconnect()
                }
            }
        }

    companion object {
        /** Public default that shipped in older builds; never a valid credential. */
        const val LEGACY_PUBLIC_TOKEN = "zeus-dev-pairing-token"
    }
}
