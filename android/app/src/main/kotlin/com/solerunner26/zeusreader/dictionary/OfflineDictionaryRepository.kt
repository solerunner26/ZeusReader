package com.solerunner26.zeusreader.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.solerunner26.zeusreader.ml.StudyTargetLanguage
import com.solerunner26.zeusreader.ml.TranslationService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class DictionarySense(
    val pos: String,
    val definition: String,
    val example: String
)

data class BilingualGloss(
    val targetLang: StudyTargetLanguage,
    val pos: String,
    val gloss: String,
    val transliteration: String,
    val source: String,
    val isMlKitFallback: Boolean = false
)

data class DictionaryLookupResult(
    val queryWord: String,
    val matchedLemma: String,
    val englishSenses: List<DictionarySense>,
    val hindiGlosses: List<BilingualGloss>,
    val gujaratiGlosses: List<BilingualGloss>,
    val attribution: String,
    val buildDate: String,
    val usedMlKitFallback: Boolean,
    val synonyms: List<String> = emptyList(),
    /** Where the English meaning came from: "offline", "online: <source>" or "" when none. */
    val englishSource: String = "offline"
)

/**
 * Meanings for any tapped word, always trying to give English + हिन्दी + ગુજરાતી:
 * 1. Bundled offline dictionary (~150k English words from WordNet 3.1 with irregular forms and
 *    suffix rules, so "disdained" finds "disdain"; Hindi/Gujarati from Wiktionary; Hindi/Gujarati
 *    words tapped in Indian-language books get their English meaning).
 * 2. A close synonym's Hindi/Gujarati word when the word itself has none.
 * 3. Online ([OnlineDictionary]: the owner's relay, then dictionaryapi.dev), cached forever.
 * 4. The on-device translation model (callers fill it in when the pack is ready).
 */
@Singleton
class OfflineDictionaryRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val translationService: TranslationService
) {

    @Volatile
    private var localDbFile: File? = null
    private val online by lazy { OnlineDictionary(context) }

    /** Copies the bundled dictionary once per version, streaming (no 30 MB byte array in memory). */
    @Synchronized
    private fun ensureLocalDbFile(): File {
        localDbFile?.let { existing ->
            if (existing.exists() && existing.length() > 0L) return existing
        }
        val dbFile = File(context.filesDir, "zeus_dictionary_v2.db")
        val prefs = context.getSharedPreferences("zeus_dictionary_asset", Context.MODE_PRIVATE)
        val assetSize = runCatching { context.assets.openFd(ASSET).use { it.length } }.getOrDefault(-1L)
        val version = "$DB_VERSION:$assetSize"
        if (!dbFile.exists() || dbFile.length() == 0L || prefs.getString("version", null) != version) {
            val tempFile = File(context.filesDir, "zeus_dictionary_v2.db.tmp")
            context.assets.open(ASSET).use { input -> FileOutputStream(tempFile).use { input.copyTo(it, 256 * 1024) } }
            if (dbFile.exists()) dbFile.delete()
            if (!tempFile.renameTo(dbFile)) {
                tempFile.copyTo(dbFile, overwrite = true)
                tempFile.delete()
            }
            File(context.filesDir, "zeus_dictionary_v1.db").delete()
            prefs.edit().putString("version", version).apply()
        }
        return dbFile.also { localDbFile = it }
    }

    suspend fun lookup(rawWord: String, allowMlKitFallback: Boolean = true, allowOnline: Boolean = true): DictionaryLookupResult =
        withContext(Dispatchers.IO) {
            val cleaned = cleanWord(rawWord)
            var matchedLemma = cleaned.lowercase(Locale.ROOT)
            val enSenses = mutableListOf<DictionarySense>()
            val hiGlosses = mutableListOf<BilingualGloss>()
            val guGlosses = mutableListOf<BilingualGloss>()
            val synonyms = mutableListOf<String>()
            var attribution = "WordNet & Wiktionary (kaikki.org)"
            var buildDate = ""
            var englishSource = "offline"

            runCatching {
                SQLiteDatabase.openDatabase(ensureLocalDbFile().absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    db.rawQuery("SELECT key, value FROM dict_meta", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            when (cursor.getString(0)) {
                                "attribution" -> attribution = cursor.getString(1)
                                "build_date" -> buildDate = cursor.getString(1)
                            }
                        }
                    }
                    val indic = indicLanguage(cleaned)
                    if (indic != null) {
                        lookupIndic(db, cleaned, indic, enSenses, hiGlosses, guGlosses)
                    } else {
                        val candidates = irregularBases(db, cleaned) + candidateLemmas(cleaned)
                        for (lemma in candidates.distinct()) {
                            db.rawQuery(
                                "SELECT pos, definition, example FROM en_entries WHERE lemma = ? ORDER BY CASE pos WHEN 'noun' THEN 0 WHEN 'verb' THEN 1 WHEN 'adjective' THEN 2 ELSE 3 END, sense_index ASC",
                                arrayOf(lemma)
                            ).use { cursor ->
                                while (cursor.moveToNext()) enSenses.add(DictionarySense(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
                            }
                            if (enSenses.isNotEmpty()) {
                                matchedLemma = lemma
                                break
                            }
                        }
                        // Keep the word's own part of speech first: "disdained" is a verb, not the noun.
                        if (enSenses.isNotEmpty() && cleaned.lowercase(Locale.ROOT).let { it.endsWith("ed") || it.endsWith("ing") }) {
                            enSenses.sortBy { if (it.pos == "verb" || it.pos == "adjective") 0 else 1 }
                        }
                        db.rawQuery("SELECT synonym FROM en_syn WHERE lemma = ? LIMIT 6", arrayOf(matchedLemma)).use { c ->
                            while (c.moveToNext()) synonyms.add(c.getString(0))
                        }
                        fillBilingual(db, listOf(matchedLemma) + candidates, synonyms, hiGlosses, guGlosses)
                    }
                }
            }

            // Online when the offline dictionary has no English meaning (or for any Indian-language word it lacks).
            if (enSenses.isEmpty() && allowOnline && cleaned.isNotBlank()) {
                online.lookup(cleaned)?.let { m ->
                    enSenses.addAll(m.senses)
                    englishSource = "online: ${m.source}"
                    synonyms.addAll(m.synonyms.filterNot { it in synonyms })
                    m.hindi?.let { if (hiGlosses.isEmpty()) hiGlosses.add(BilingualGloss(StudyTargetLanguage.HINDI, "", it, "", m.source)) }
                    m.gujarati?.let { if (guGlosses.isEmpty()) guGlosses.add(BilingualGloss(StudyTargetLanguage.GUJARATI, "", it, "", m.source)) }
                    if (hiGlosses.isEmpty() || guGlosses.isEmpty()) {
                        runCatching {
                            SQLiteDatabase.openDatabase(ensureLocalDbFile().absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                                fillBilingual(db, candidateLemmas(m.word), synonyms, hiGlosses, guGlosses)
                            }
                        }
                    }
                }
            }
            if (enSenses.isEmpty()) englishSource = ""

            var usedMlKit = false
            if (allowMlKitFallback && cleaned.isNotBlank() && indicLanguage(cleaned) == null) {
                val source = if (enSenses.isNotEmpty()) matchedLemma else cleaned
                for (target in StudyTargetLanguage.entries) {
                    val list = if (target == StudyTargetLanguage.HINDI) hiGlosses else guGlosses
                    if (list.isNotEmpty()) continue
                    translationService.translateFromEnglish(source, target).getOrNull()
                        ?.takeIf { it.isNotBlank() && !it.equals(source, ignoreCase = true) }
                        ?.let {
                            usedMlKit = true
                            list.add(BilingualGloss(target, "", it, "", "On-device translation", isMlKitFallback = true))
                        }
                }
            }

            DictionaryLookupResult(
                queryWord = cleaned,
                matchedLemma = matchedLemma,
                englishSenses = enSenses,
                hindiGlosses = hiGlosses,
                gujaratiGlosses = guGlosses,
                attribution = attribution,
                buildDate = buildDate,
                usedMlKitFallback = usedMlKit,
                synonyms = synonyms.distinct().take(6),
                englishSource = englishSource
            )
        }

    private fun irregularBases(db: SQLiteDatabase, word: String): List<String> {
        val out = mutableListOf<String>()
        db.rawQuery("SELECT lemma FROM en_forms WHERE form = ?", arrayOf(word.lowercase(Locale.ROOT))).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    private fun fillBilingual(
        db: SQLiteDatabase,
        lemmas: List<String>,
        synonyms: List<String>,
        hi: MutableList<BilingualGloss>,
        gu: MutableList<BilingualGloss>
    ) {
        for (lemma in lemmas.distinct()) {
            if (hi.isEmpty()) hi.addAll(queryBilingual(db, lemma, StudyTargetLanguage.HINDI))
            if (gu.isEmpty()) gu.addAll(queryBilingual(db, lemma, StudyTargetLanguage.GUJARATI))
        }
        // No direct entry: borrow from the closest synonym that has one.
        for (syn in synonyms) {
            if (hi.isNotEmpty() && gu.isNotEmpty()) break
            if (hi.isEmpty()) hi.addAll(queryBilingual(db, syn, StudyTargetLanguage.HINDI).take(2))
            if (gu.isEmpty()) gu.addAll(queryBilingual(db, syn, StudyTargetLanguage.GUJARATI).take(2))
        }
    }

    private fun lookupIndic(
        db: SQLiteDatabase,
        word: String,
        lang: StudyTargetLanguage,
        en: MutableList<DictionarySense>,
        hi: MutableList<BilingualGloss>,
        gu: MutableList<BilingualGloss>
    ) {
        db.rawQuery("SELECT pos, gloss, transliteration FROM in_entries WHERE word = ? AND lang = ? LIMIT 4", arrayOf(word, lang.code)).use { c ->
            while (c.moveToNext()) {
                en.add(DictionarySense(c.getString(0), c.getString(1), ""))
                val g = BilingualGloss(lang, c.getString(0), word, c.getString(2), "Wiktionary")
                if (lang == StudyTargetLanguage.HINDI) { if (hi.isEmpty()) hi.add(g) } else if (gu.isEmpty()) gu.add(g)
            }
        }
    }

    private fun queryBilingual(
        db: SQLiteDatabase,
        lemma: String,
        target: StudyTargetLanguage
    ): List<BilingualGloss> {
        val out = mutableListOf<BilingualGloss>()
        db.rawQuery(
            "SELECT pos, gloss, transliteration, source FROM bi_entries WHERE en_lemma = ? AND target_lang = ? ORDER BY id",
            arrayOf(lemma, target.code)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                out.add(
                    BilingualGloss(
                        targetLang = target,
                        pos = cursor.getString(0),
                        gloss = cursor.getString(1),
                        transliteration = cursor.getString(2),
                        source = cursor.getString(3),
                        isMlKitFallback = false
                    )
                )
            }
        }
        return out
    }

    companion object {
        private const val ASSET = "dictionaries/zeus_dictionary.db"
        private const val DB_VERSION = 2

        /** Trim punctuation, curly quotes and possessives ("Gatsby's" → "Gatsby"). */
        fun cleanWord(raw: String): String =
            raw.trim()
                .trim { !it.isLetterOrDigit() && it != '-' && it != '\'' && it != '’' }
                .replace(Regex("['’]s$"), "")
                .trim { !it.isLetterOrDigit() && it != '-' }

        fun indicLanguage(word: String): StudyTargetLanguage? = when {
            word.any { it in '\u0A80'..'\u0AFF' } -> StudyTargetLanguage.GUJARATI
            word.any { it in '\u0900'..'\u097F' } -> StudyTargetLanguage.HINDI
            else -> null
        }

        private val RULES = listOf(
            "ies" to "y", "es" to "e", "es" to "", "s" to "", "ses" to "s", "xes" to "x", "zes" to "z", "ches" to "ch", "shes" to "sh", "men" to "man",
            "ied" to "y", "ed" to "e", "ed" to "", "ing" to "e", "ing" to "", "ier" to "y", "iest" to "y", "er" to "", "est" to "", "er" to "e", "est" to "e",
            "ily" to "y", "ly" to "", "ly" to "le", "ness" to "", "iness" to "y", "ment" to "", "ful" to "", "fully" to "ful"
        )

        /** WordNet-style "morphy": the word itself, then base forms from suffix rules (incl. doubled consonants). */
        fun candidateLemmas(word: String): List<String> {
            val lower = word.lowercase(Locale.ROOT).trim()
            if (lower.isBlank()) return emptyList()
            val out = linkedSetOf(lower)
            if (lower.contains('-')) {
                out.add(lower.replace('-', ' '))
                out.add(lower.substringAfterLast('-'))
            }
            for ((suffix, repl) in RULES) {
                if (lower.length > suffix.length + 1 && lower.endsWith(suffix)) {
                    val base = lower.dropLast(suffix.length) + repl
                    out.add(base)
                    // stopped → stopp → stop, bigger → bigg → big
                    if (repl.isEmpty() && base.length > 2 && base[base.length - 1] == base[base.length - 2] && base.last() !in "lsfz") {
                        out.add(base.dropLast(1))
                    }
                }
            }
            return out.toList()
        }
    }
}
