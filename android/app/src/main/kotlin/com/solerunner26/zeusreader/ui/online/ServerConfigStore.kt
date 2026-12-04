package com.solerunner26.zeusreader.ui.online

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * The one place that remembers the relay/server connection (URL + pairing token).
 *
 * Owner requirement: once entered, the connection must never disappear on restart, update or cache
 * clear. Values are kept in three copies (main prefs, mirror prefs and a small file in the app's
 * no-backup storage); whichever survives restores the others. Whatever token the owner enters is kept
 * exactly as typed — the app never silently drops it. Only uninstalling or "Clear storage" removes it.
 */
class ServerConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mirror get() = appContext.getSharedPreferences(MIRROR, Context.MODE_PRIVATE)
    private val file get() = File(appContext.noBackupFilesDir, FILE)

    data class Config(val url: String, val token: String) {
        val isComplete: Boolean get() = url.isNotBlank() && token.isNotBlank()
        /** True when the token is the old built-in one anybody can find (warn, never block). */
        val usesPublicToken: Boolean get() = token.trim() == PUBLIC_TOKEN
    }

    fun load(): Config {
        val main = Config(prefs.getString(KEY_URL, "").orEmpty(), prefs.getString(KEY_TOKEN, "").orEmpty())
        if (main.isComplete) return main
        val copies = listOf(
            Config(mirror.getString(KEY_URL, "").orEmpty(), mirror.getString(KEY_TOKEN, "").orEmpty()),
            readFile()
        )
        val restored = copies.firstOrNull { it.isComplete }
        if (restored != null) {
            writeAll(restored)
            return restored
        }
        // Nothing complete anywhere: keep what we have and prefill the owner's relay address.
        val partial = (listOf(main) + copies).firstOrNull { it.url.isNotBlank() || it.token.isNotBlank() } ?: main
        return partial.copy(url = partial.url.ifBlank { DEFAULT_URL })
    }

    /**
     * Saves what the user typed. The main copy always follows the fields; the safety copies are only
     * updated with a complete pair, so a half-typed edit can never wipe a working connection.
     */
    fun save(url: String, token: String) {
        val cfg = Config(url.trim().trimEnd('/'), token.trim())
        prefs.edit().putString(KEY_URL, cfg.url).putString(KEY_TOKEN, cfg.token).commit()
        if (cfg.isComplete) writeAll(cfg)
    }

    /** Accepts `{"url": "...", "token": "..."}` (or `host` instead of `url`). */
    fun applyPairingJson(raw: String): Config {
        val obj = JSONObject(raw.trim())
        val url = obj.optString("url").ifBlank { obj.optString("host") }.trim().trimEnd('/')
        val token = obj.optString("token").trim()
        require(url.startsWith("https://") || url.startsWith("http://")) { "URL must start with https://" }
        require(token.isNotBlank()) { "Missing token" }
        val cfg = Config(url, token)
        writeAll(cfg)
        return cfg
    }

    private fun writeAll(cfg: Config) {
        prefs.edit().putString(KEY_URL, cfg.url).putString(KEY_TOKEN, cfg.token).commit()
        mirror.edit().putString(KEY_URL, cfg.url).putString(KEY_TOKEN, cfg.token).commit()
        runCatching {
            val tmp = File(file.parentFile, "$FILE.tmp")
            tmp.writeText(JSONObject().put("url", cfg.url).put("token", cfg.token).toString())
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }

    private fun readFile(): Config = runCatching {
        val obj = JSONObject(file.readText())
        Config(obj.optString("url"), obj.optString("token"))
    }.getOrDefault(Config("", ""))

    companion object {
        const val PREFS = "zeus_server_config"
        private const val MIRROR = "zeus_server_config_backup"
        private const val FILE = "server_config.json"
        private const val KEY_URL = "server_url"
        private const val KEY_TOKEN = "pairing_token"
        const val PUBLIC_TOKEN = "zeus-dev-pairing-token"
        /** The owner's relay; prefilled on a fresh install so only the token has to be entered. */
        const val DEFAULT_URL = "https://zeusreader-relay.jaldip-sac.workers.dev"
    }
}
