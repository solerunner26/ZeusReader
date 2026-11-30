package com.solerunner26.zeusreader.text

/**
 * Cleans Hindi (Devanagari) and Gujarati text pulled out of PDFs.
 *
 * Many Indic PDFs carry broken text layers: glyphs the font can't map come out as "�" (shown as ◆), and the
 * short-i vowel sign (ि / િ), which is drawn before its consonant, is stored before it too ("િપતા" instead of
 * "પિતા"). This removes the junk characters, puts pre-base vowel signs back after their consonant cluster
 * and drops marks left without a letter. Text that is already well-formed is returned unchanged.
 */
object IndicText {
    private const val DEV_I = 'ि'
    private const val GUJ_I = 'િ'

    private fun isDevConsonant(c: Char) = c in 'क'..'ह' || c in 'क़'..'य़'
    private fun isGujConsonant(c: Char) = c in 'ક'..'હ'
    private fun isConsonant(c: Char) = isDevConsonant(c) || isGujConsonant(c)
    private fun isNukta(c: Char) = c == '़' || c == '઼'
    private fun isVirama(c: Char) = c == '्' || c == '્'
    private fun isPreBaseI(c: Char) = c == DEV_I || c == GUJ_I

    /** Dependent signs that can't start a word (vowel signs, anusvara, visarga, virama, nukta). */
    private fun isDependentMark(c: Char) =
        c in 'ऀ'..'ः' || c in 'ऺ'..'ॏ' || c in 'ॢ'..'ॣ' ||
            c in 'ઁ'..'ઃ' || c in '઼'..'્' || c in 'ૢ'..'ૣ'

    private fun isJunk(c: Char) = c == '�' || c in ''..'' || c == '◆' || c == '◇'

    fun hasIndic(text: String) = text.any { it in 'ऀ'..'ॿ' || it in '઀'..'૿' }

    fun clean(text: String): String {
        if (text.isEmpty()) return text
        val hadJunk = text.any(::isJunk)
        if (!hasIndic(text)) return if (hadJunk) collapse(text.filterNot(::isJunk)) else text
        var s = text.filterNot(::isJunk)
        s = reorderPreBaseI(s)
        s = dropOrphanMarks(s)
        return if (hadJunk || s != text) collapse(s) else text
    }

    /** True when this text stores short-i signs before their consonant (visual order). */
    private fun isVisualOrder(s: String): Boolean = s.indices.any { i ->
        isPreBaseI(s[i]) && (i == 0 || !(isConsonant(s[i - 1]) || isNukta(s[i - 1]))) && i + 1 < s.length && isConsonant(s[i + 1])
    }

    private fun reorderPreBaseI(s: String): String {
        if (!isVisualOrder(s)) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (isPreBaseI(c) && i + 1 < s.length && isConsonant(s[i + 1])) {
                // Consonant cluster: C (nukta)? (virama C (nukta)?)*
                var j = i + 1
                j++
                if (j < s.length && isNukta(s[j])) j++
                while (j + 1 < s.length && isVirama(s[j]) && isConsonant(s[j + 1])) {
                    j += 2
                    if (j < s.length && isNukta(s[j])) j++
                }
                sb.append(s, i + 1, j).append(c)
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun dropOrphanMarks(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val prev = sb.lastOrNull()
            if (isDependentMark(c) && (prev == null || prev.isWhitespace() || (!isConsonant(prev) && !isDependentMark(prev) && !isIndependentVowel(prev)))) continue
            sb.append(c)
        }
        return sb.toString()
    }

    private fun isIndependentVowel(c: Char) = c in 'ऄ'..'औ' || c in 'અ'..'ઔ'

    private fun collapse(s: String) = s.replace(Regex("[ \\t]{2,}"), " ").replace(Regex(" +([,.।!?])"), "$1").trim()
}
