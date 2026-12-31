package app.streamme.core

/** Only on the test branch: tries out faster ways, to measure what they would give. */
object Trial {
    @Volatile var on = false

    /** a letter or a number, like [\\p{L}\\p{N}] */
    private fun ln(c: Int): Boolean = if (c < 128) c in 48..57 || c in 65..90 || c in 97..122 else when (Character.getType(c).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }
    private inline fun each(s: String, f: (Int, Int, Int) -> Unit) { var i = 0; while (i < s.length) { val c = s.codePointAt(i); val n = Character.charCount(c); f(c, i, n); i += n } }
    fun letters(s: String): Int { var x = 0; each(s) { c, _, n -> if (ln(c)) x += n }; return x }
    fun compact(s: String): String { var all = true; each(s) { c, _, _ -> if (!ln(c)) all = false }; if (all) return s
        val b = StringBuilder(s.length); each(s) { c, _, _ -> if (ln(c)) b.appendCodePoint(c) }; return b.toString() }
    /** runs of anything else become one space */
    fun spaced(s: String): String { val b = StringBuilder(s.length); var gap = false; each(s) { c, _, _ -> if (ln(c)) { if (gap) b.append(' '); gap = false; b.appendCodePoint(c) } else gap = true }; if (gap) b.append(' '); return b.toString() }
    private fun sp(c: Char) = c == ' ' || c in '\t'..'\r'
    fun squeeze(s: String): String {
        var ok = true; for (i in s.indices) if (sp(s[i]) && (s[i] != ' ' || i > 0 && sp(s[i - 1]))) { ok = false; break }
        if (ok) return s
        val b = StringBuilder(s.length); var gap = false; for (c in s) if (sp(c)) { if (!gap) b.append(' '); gap = true } else { gap = false; b.append(c) }; return b.toString()
    }
}
