package app.streamme.core

import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Small text helpers shared by the library, the guide and the search. */
object Text {
    private val MARKS = Regex("[\\u0300-\\u036f]")
    private val NOT_LN = Regex("[^\\p{L}\\p{N}]")
    private val NOT_LN_RUN = Regex("[^\\p{L}\\p{N}]+")
    private val FRANCHISE = Regex("^(\\S+(?: \\S+){0,3}?) (?:[0-9]{1,2}|[ivx]{1,4})(?= |$)")
    private val SPACES = Regex("\\s+")
    private val EXT = Regex("\\.([a-zA-Z0-9]{2,5})$")
    private val HTTP = Regex("https?://[^\\s'\"\\],]+")

    /** Lower case, without accents: "Älskling" -> "alskling" */
    fun norm(s: String): String {
        val low = s.lowercase(Locale.ROOT)
        if (low.all { it.code < 128 }) return low
        return MARKS.replace(Normalizer.normalize(low, Normalizer.Form.NFD), "")
    }

    fun letters(s: String): Int = if (Trial.on) Trial.letters(s) else NOT_LN.replace(s, "").length
    fun compact(s: String): String = if (Trial.on) Trial.compact(s) else NOT_LN_RUN.replace(s, "")
    fun words(s: String): List<String> = if (Trial.on) Trial.spaced(norm(s)).split(' ').filter { it.isNotEmpty() } else norm(s).split(NOT_LN_RUN).filter { it.isNotEmpty() }
    fun squeeze(s: String): String = if (Trial.on) Trial.squeeze(s) else SPACES.replace(s, " ")

    // the same names come back again and again: remember the work
    private val keys = ConcurrentHashMap<String, String>()
    fun titleKey(t: String): String {
        keys[t]?.let { return it }
        if (keys.size > 100_000) keys.clear()
        return (if (Trial.on) Trial.spaced(norm(t)) else NOT_LN_RUN.replace(norm(t), " ")).trim().also { keys[t] = it }
    }

    /** "alien 6 covenant" -> "alien covenant" */
    fun franchiseFree(t: String): String = squeeze(FRANCHISE.replace(titleKey(t), "$1"))

    /** The hash the older app used for playlist series and the PIN: kept, so its backups still fit. */
    fun hash(s: String): Long { var h = 0; for (c in s) h = h * 31 + c.code; return h.toLong() and 0xffffffffL }
    fun hash36(s: String): String = hash(s).toString(36)

    fun extOf(url: String): String = EXT.find(url.substringBefore('?').substringBefore('#'))?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: ""

    /** For one part of an address: a space becomes %20, not + */
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The first web address in a value that may be text, a list, or a list written as text. */
    fun firstUrl(v: Any?): String {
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
    fun genres(v: Any?): List<String> = listOf(v).flatMap { it.toString().split(GENRE_SPLIT) }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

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
