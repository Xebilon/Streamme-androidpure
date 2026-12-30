package app.streamme.core

import java.io.Reader
import java.io.StringReader

/**
 * A small JSON reader that never holds the whole answer in memory: a provider's film list can be tens of megabytes,
 * and [array] hands over one entry at a time.
 *
 * Values become String, Double or Long, Boolean, null, List and Map.
 */
class JsonException(message: String) : Exception(message)

class JsonReader(private val src: Reader) {
    private val buf = CharArray(16 * 1024)
    private var len = 0
    private var pos = 0
    private val sb = StringBuilder()

    private fun peekRaw(): Int {
        if (pos >= len) {
            len = src.read(buf, 0, buf.size); pos = 0
            if (len <= 0) { len = 0; return -1 }
        }
        return buf[pos].code
    }
    private fun next(): Int { val c = peekRaw(); if (c >= 0) pos++; return c }

    private fun peek(): Int {
        while (true) {
            val c = peekRaw()
            if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code || c == 0xFEFF) pos++ else return c
        }
    }
    private fun expect(ch: Char) { val c = peek(); if (c != ch.code) throw JsonException("Expected '$ch'"); pos++ }

    fun value(depth: Int = 0): Any? {
        if (depth > 200) throw JsonException("Too deep")
        return when (val c = peek()) {
            '{'.code -> {
                val m = LinkedHashMap<String, Any?>()
                pos++
                if (peek() == '}'.code) { pos++; return m }
                while (true) {
                    val k = string(); expect(':'); m[k] = value(depth + 1)
                    val d = peek(); if (d < 0) throw JsonException("Ended too soon"); pos++
                    if (d == '}'.code) return m
                    if (d != ','.code) throw JsonException("Expected ',' or '}'")
                }
                @Suppress("UNREACHABLE_CODE") m
            }
            '['.code -> { val l = ArrayList<Any?>(); elements { l.add(value(depth + 1)) }; l }
            '"'.code -> string()
            -1 -> throw JsonException("Empty")
            else -> literal(c)
        }
    }

    private inline fun elements(each: () -> Unit) {
        expect('[')
        if (peek() == ']'.code) { pos++; return }
        while (true) {
            each()
            val d = peek(); if (d < 0) throw JsonException("Ended too soon"); pos++
            if (d == ']'.code) return
            if (d != ','.code) throw JsonException("Expected ',' or ']'")
        }
    }

    /**
     * Every object in a list, one at a time. Some providers send an object with numbered fields instead of a list:
     * its values count as the list. Anything else (an error text, "null") counts as empty.
     */
    fun array(each: (Map<*, *>) -> Unit) {
        when (peek()) {
            '['.code -> elements { (value(1) as? Map<*, *>)?.let(each) }
            '{'.code -> (value() as Map<*, *>).values.forEach { (it as? Map<*, *>)?.let(each) }
            else -> value()
        }
    }

    private fun literal(first: Int): Any? {
        sb.setLength(0)
        while (true) {
            val c = peekRaw()
            if (c < 0 || c == ','.code || c == '}'.code || c == ']'.code || c <= ' '.code) break
            sb.append(c.toChar()); pos++
            if (sb.length > 400) break
        }
        val t = sb.toString()
        return when (t) {
            "true" -> true
            "false" -> false
            "null" -> null
            else -> {
                if (first != '-'.code && first !in '0'.code..'9'.code) throw JsonException("Not JSON")
                t.toLongOrNull() ?: t.toDoubleOrNull() ?: throw JsonException("Not JSON")
            }
        }
    }

    private fun string(): String {
        expect('"')
        sb.setLength(0)
        while (true) {
            val c = next()
            if (c < 0) throw JsonException("Ended too soon")
            if (c == '"'.code) return sb.toString()
            if (c != '\\'.code) { sb.append(c.toChar()); continue }
            when (val e = next()) {
                'n'.code -> sb.append('\n')
                't'.code -> sb.append('\t')
                'r'.code -> sb.append('\r')
                'b'.code -> sb.append('\b')
                'f'.code -> sb.append('\u000C')
                'u'.code -> {
                    var v = 0
                    repeat(4) { val d = Character.digit(next(), 16); if (d < 0) throw JsonException("Bad \\u"); v = v * 16 + d }
                    sb.append(v.toChar())
                }
                -1 -> throw JsonException("Ended too soon")
                else -> sb.append(e.toChar())
            }
        }
    }
}

object Json {
    fun parse(text: String): Any? = JsonReader(StringReader(text)).value()
    fun parseOrNull(text: String?): Any? = try { text?.let { parse(it) } } catch (_: Exception) { null }

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(v)
            is Double -> if (v.isNaN() || v.isInfinite()) sb.append("null")
                else if (v == Math.rint(v) && Math.abs(v) < 1e15) sb.append(v.toLong()) else sb.append(v)
            is Number -> sb.append(v)
            is Map<*, *> -> {
                sb.append('{'); var first = true
                for ((k, x) in v) { if (!first) sb.append(','); first = false; quote(sb, k.toString()); sb.append(':'); put(sb, x) }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('['); var first = true
                for (x in v) { if (!first) sb.append(','); first = false; put(sb, x) }
                sb.append(']')
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' || c == '\u2028' || c == '\u2029' -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
        sb.append('"')
    }
}

/* ---------- tolerant reading: providers send numbers as text, text as numbers, and lists in many shapes ---------- */

fun Any?.asMap(): Map<*, *> = this as? Map<*, *> ?: emptyMap<Any?, Any?>()

/** A list; an object with numbered fields counts as one. */
fun Any?.asList(): List<Any?> = when (this) { is List<*> -> this; is Map<*, *> -> values.toList(); else -> emptyList() }

fun Map<*, *>.str(key: String): String = when (val v = this[key]) {
    null -> ""
    is Double -> if (v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
    is Map<*, *>, is List<*> -> ""
    else -> v.toString()
}
fun Map<*, *>.num(key: String): Double = when (val v = this[key]) {
    is Number -> v.toDouble()
    is Boolean -> if (v) 1.0 else 0.0
    is String -> v.trim().toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.0
    else -> 0.0
}
fun Map<*, *>.int(key: String): Int = num(key).toInt()
fun Map<*, *>.long(key: String): Long = num(key).toLong()
fun Map<*, *>.has(key: String): Boolean = this[key] != null
