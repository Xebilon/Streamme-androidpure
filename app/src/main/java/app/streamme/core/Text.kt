package app.streamme.core

import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Small text helpers shared by the library, the guide and the search. */
object Text {
    private val FRANCHISE = Regex("^(\\S+(?: \\S+){0,3}?) (?:[0-9]{1,2}|[ivx]{1,4})(?= |$)")
    private val EXT = Regex("\\.([a-zA-Z0-9]{2,5})$")
    private val HTTP = Regex("https?://[^\\s'\"\\],]+")

    /** Lower case, without accents: "Älskling" -> "alskling" */
    fun norm(s: String): String {
        val low = s.lowercase(Locale.ROOT)
        if (low.all { it.code < 128 }) return low
        val n = Normalizer.normalize(low, Normalizer.Form.NFD)
        if (n.none { it in MARKS }) return n
        val b = StringBuilder(n.length); for (c in n) if (c !in MARKS) b.append(c); return b.toString()
    }
    private val MARKS = '\u0300'..'\u036f'

    // Written out by hand instead of with patterns: these run for every name in the library, and patterns are slow and
    // heavy on Android (a big library made a 1 GB box run out of memory).
    /** a letter or a number, in any language */
    fun isWord(c: Int): Boolean = if (c < 128) c in 48..57 || c in 65..90 || c in 97..122 else when (Character.getType(c).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }
    private inline fun each(s: String, f: (Int) -> Unit) { var i = 0; while (i < s.length) { val c = s.codePointAt(i); f(c); i += Character.charCount(c) } }
    fun isSpace(c: Char): Boolean = c == ' ' || c in '\t'..'\r' || c.code >= 128 && (c == '\u0085' || Character.isSpaceChar(c))

    fun letters(s: String): Int { var n = 0; each(s) { if (isWord(it)) n += Character.charCount(it) }; return n }
    fun hasLetters(s: String): Boolean { each(s) { if (isWord(it)) return true }; return false }
    fun compact(s: String): String {
        var all = true; each(s) { if (!isWord(it)) all = false }
        if (all) return s
        val b = StringBuilder(s.length); each(s) { if (isWord(it)) b.appendCodePoint(it) }; return b.toString()
    }
    /** everything that isn't a letter or number (or [keep]) becomes one space */
    fun spaced(s: String, keep: Int = -1): String {
        val b = StringBuilder(s.length); var gap = false
        each(s) { if (isWord(it) || it == keep) { if (gap) b.append(' '); gap = false; b.appendCodePoint(it) } else gap = true }
        if (gap) b.append(' ')
        return b.toString()
    }
    fun words(s: String): List<String> = spaced(norm(s)).split(' ').filter { it.isNotEmpty() }
    fun squeeze(s: String): String {
        var ok = true
        for (i in s.indices) if (isSpace(s[i]) && (s[i] != ' ' || i > 0 && isSpace(s[i - 1]))) { ok = false; break }
        if (ok) return s
        val b = StringBuilder(s.length); var gap = false
        for (c in s) if (isSpace(c)) { if (!gap) b.append(' '); gap = true } else { gap = false; b.append(c) }
        return b.toString()
    }
    /** is [part] (letters and numbers only) in [s] when you leave out everything else? */
    fun inCompact(part: String, s: String): Boolean {
        val first = part[0]
        for (from in s.indices) {
            if (s[from] != first) continue
            var i = from; var k = 0
            while (i < s.length && k < part.length) {
                val c = s.codePointAt(i); val n = Character.charCount(c)
                if (isWord(c)) { if (k + n > part.length || c != part.codePointAt(k)) break; k += n }
                i += n
            }
            if (k == part.length) return true
        }
        return false
    }

    // the same names come back again and again: remember the work
    private val keys = ConcurrentHashMap<String, String>()
    fun titleKey(t: String): String {
        keys[t]?.let { return it }
        if (keys.size > 100_000) keys.clear()
        return plainKey(t).also { keys[t] = it }
    }
    /** the same, without remembering it */
    fun plainKey(t: String): String = spaced(norm(t)).trim()
    /** once the library is put together they have done their work, and they take a good deal of memory */
    fun forgetKeys() = keys.clear()

    /** "alien 6 covenant" -> "alien covenant" */
    fun franchiseFree(t: String): String = franchiseFreeKey(titleKey(t))
    fun franchiseFreeKey(k: String): String {
        // only when a later word is a number: "6", "vi"
        if (k.indexOf(' ').let { it < 0 || k.split(' ').drop(1).none { w -> w.length <= 4 && (w.all { c -> c in '0'..'9' } || w.all { c -> c == 'i' || c == 'v' || c == 'x' }) } }) return k
        return squeeze(FRANCHISE.replace(k, "$1"))
    }

    /** The hash the older app used for playlist series and the PIN: kept, so its backups still fit. */
    fun hash(s: String): Long { var h = 0; for (c in s) h = h * 31 + c.code; return h.toLong() and 0xffffffffL }
    fun hash36(s: String): String = hash(s).toString(36)
    /** a name as one number, so a big library can be put together without keeping the names a second time */
    fun number(s: String, from: Long = -0x340d631b7bdddcdbL): Long { var h = from; for (c in s) h = (h xor c.code.toLong()) * 0x100000001b3L; return h }
    /** a longer one, for telling many addresses apart */
    fun hash64(s: String): String { var h = -0x340d631b7bdddcdbL; for (c in s) h = (h xor c.code.toLong()) * 0x100000001b3L; return h.toULong().toString(36) }

    fun extOf(url: String): String = EXT.find(url.substringBefore('?').substringBefore('#'))?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: ""

    /** For one part of an address: a space becomes %20, not + */
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The first web address in a value that may be text, a list, or a list written as text. */
    fun firstUrl(v: Any?): String {
        if (v is String) {
            if (v.isEmpty()) return ""
            // the usual case: just an address
            if ((v.startsWith("http://") || v.startsWith("https://")) && v.none { isSpace(it) || it == '\'' || it == '"' || it == ']' || it == ',' }) return v
        }
        for (x in listOf(v)) HTTP.find(x.toString())?.let { return it.value }
        return ""
    }

    /** A list as providers send it: a real one, "['a','b']", "[1,2]" or a single value. */
    fun listOf(v: Any?): List<Any> {
        when (v) {
            null, "" -> return emptyList()
            is List<*> -> return v.filterNotNull()
            is Map<*, *> -> return v.values.filterNotNull()
            !is String -> return kotlin.collections.listOf(v)
        }
        val s = (v as String).trim()
        if (s.isEmpty()) return emptyList()
        if (s.startsWith("[") && s.endsWith("]")) {
            (Json.parseOrNull(s) as? List<*>)?.let { return it.filterNotNull() }
            (Json.parseOrNull(s.replace('\'', '"')) as? List<*>)?.let { return it.filterNotNull() }
            return s.substring(1, s.length - 1).split(',').map { it.trim().trim('\'', '"') }.filter { it.isNotEmpty() }
        }
        return kotlin.collections.listOf(s)
    }

    private val GENRE_SPLIT = Regex("\\s*[,/|&]\\s*|\\s+and\\s+", RegexOption.IGNORE_CASE)
    fun genres(v: Any?): List<String> = if (v is String && v.isNotEmpty() && v.all { it in 'a'..'z' || it in 'A'..'Z' }) kotlin.collections.listOf(v) else listOf(v).flatMap { it.toString().split(GENRE_SPLIT) }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** 3725 -> "1:02:05" */
    fun clock(seconds: Long): String {
        val s = maxOf(0, seconds); val h = s / 3600; val m = s % 3600 / 60; val x = (s % 60).toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$x" else "$m:$x"
    }

    /** A running time from "01:42:00", "42:10" or seconds: "1h 42m", "42 min", or nothing */
    fun duration(text: String, seconds: Long): String {
        var s = seconds
        if (s <= 0 && text.isNotEmpty()) {
            val p = text.split(':').map { it.trim().toLongOrNull() ?: 0 }
            s = when (p.size) { 3 -> p[0] * 3600 + p[1] * 60 + p[2]; 2 -> p[0] * 60 + p[1]; else -> 0 }
        }
        if (s <= 0) return ""
        val h = s / 3600; val m = Math.round(s % 3600 / 60.0)
        return if (h > 0) "${h}h ${m}m" else "$m min"
    }

    fun bytes(b: Long): String = when {
        b < 1048576 -> "${maxOf(1, Math.round(b / 1024.0))} KB"
        b < 1073741824 -> String.format(Locale.ENGLISH, "%.1f MB", b / 1048576.0)
        else -> String.format(Locale.ENGLISH, "%.1f GB", b / 1073741824.0)
    }

    /** Typing mistakes between two words (two swapped letters count as one); stops early past [max]. */
    fun typos(a: String, b: String, max: Int): Int {
        if (Math.abs(a.length - b.length) > max) return max + 1
        var before: IntArray? = null
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i; var best = i
            for (j in 1..b.length) {
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                val pp = before
                if (pp != null && i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, pp[j - 2] + 1)
                cur[j] = v; if (v < best) best = v
            }
            if (best > max) return max + 1
            before = prev; prev = cur
        }
        return prev[b.length]
    }
}
