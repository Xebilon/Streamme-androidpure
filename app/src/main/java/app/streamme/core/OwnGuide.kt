package app.streamme.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.Reader
import java.util.Calendar
import java.util.TimeZone

/**
 * Your own guide (XMLTV): only a backup, for channels your provider has nothing for and ones you pick yourself.
 * With several addresses, a channel takes its guide from the first one that has it; ids from the second one on get
 * "2|", "3|"… in front, so the same id in two guides stays apart.
 */
class OwnGuide(
    val urls: List<String>, val at: Long,
    /** id and name of every channel in the guides */
    val channels: List<Pair<String, String>>,
    /** your channel's id -> the guide's */
    val map: Map<String, String>,
    val programmes: Map<String, List<Programme>>,
    val inGuide: Int, val listed: Int, val failed: List<String> = emptyList(),
) {
    fun save(file: File) {
        val tmp = File(file.path + ".tmp"); file.parentFile?.mkdirs()
        try {
            DataOutputStream(tmp.outputStream().buffered(64 * 1024)).use { o ->
                o.writeInt(MAGIC); o.writeInt(urls.size); urls.forEach { o.writeUTF(it) }; o.writeLong(at); o.writeInt(inGuide); o.writeInt(listed)
                o.writeInt(channels.size); for ((a, b) in channels) { o.writeUTF(a); o.writeUTF(b) }
                o.writeInt(map.size); for ((a, b) in map) { o.writeUTF(a); o.writeUTF(b) }
                o.writeInt(programmes.size); for ((x, l) in programmes) { o.writeUTF(x); o.writeInt(l.size); for (p in l) { o.writeLong(p.start); o.writeLong(p.end); o.writeUTF(p.title); o.writeUTF(p.description) } }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (_: IOException) {} finally { tmp.delete() }
    }

    companion object {
        private const val MAGIC = 0x534D5831
        const val MAX = 5
        fun load(file: File): OwnGuide? = if (!file.exists()) null else try {
            DataInputStream(file.inputStream().buffered(64 * 1024)).use { i ->
                if (i.readInt() != MAGIC) return null
                val urls = List(i.readInt()) { i.readUTF() }; val at = i.readLong(); val a = i.readInt(); val b = i.readInt()
                val ch = List(i.readInt()) { i.readUTF() to i.readUTF() }; val map = HashMap<String, String>(); repeat(i.readInt()) { map[i.readUTF()] = i.readUTF() }
                val pr = HashMap<String, List<Programme>>(); repeat(i.readInt()) { pr[i.readUTF()] = List(i.readInt()) { Programme(i.readLong(), i.readLong(), i.readUTF(), i.readUTF()) } }
                OwnGuide(urls, at, ch, map, pr, a, b)
            }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }

        /** your channels by guide id and by name */
        fun wanted(channels: List<Channel>): Map<String, List<String>> {
            val m = HashMap<String, MutableList<String>>()
            fun add(k: String, id: String) { if (k.isNotEmpty()) m.getOrPut(k) { ArrayList(1) }.let { if (id !in it) it.add(id) } }
            for (c in channels) { if (c.isHeading) continue; val e = c.epgId.lowercase().trim(); if (e.isNotEmpty()) { add(e, c.id); add(e.replace(COUNTRY_END, ""), c.id) }; add(tidy(c.name), c.id) }
            return m
        }
        private val COUNTRY_END = Regex("\\.[a-z]{2,3}$")
        private val FRONT = Regex("^\\s*[|\\u2502\\u2503\\u2551\\u258e\\uff5c]?\\s*[a-z]{2,4}\\s*[|:\\u2022\\-\\u2013\\u2502\\u2503\\u2551\\u258e\\uff5c]+\\s*")
        private val BRACKETS = Regex("\\[[^\\]]*]|\\([^)]*\\)"); private val QUALITY = Regex("\\b(hd|fhd|uhd|sd|hq|lq|4k|8k|hevc|h\\.?26[45]|50fps|60fps|backup|raw)\\b"); private val REST = Regex("[^a-z0-9+]+")
        /** "SE: TV 4 HD" and "tv4" are the same */
        fun tidy(name: String): String = Text.norm(QUALITY.replace(BRACKETS.replace(FRONT.replace(name.lowercase(), ""), " "), " ")).replace("&", "and").replace(REST, "")
        private fun keys(id: String): List<String> { val l = id.lowercase().trim(); val b = l.replace(COUNTRY_END, ""); return listOf(l, b, tidy(b)) }

        class One(val channels: List<Pair<String, String>>, val map: Map<String, String>, val programmes: Map<String, List<Programme>>, val inGuide: Int, val listed: Int)

        /** Reads one guide while it arrives, and keeps only the programmes of your own channels. */
        fun read(source: Reader, wanted: Map<String, List<String>>, picked: Set<String>, from: Long, to: Long): One {
            val channels = ArrayList<Pair<String, String>>(); val map = HashMap<String, String>(); val keep = HashSet(picked); val out = HashMap<String, MutableList<Programme>>(); var seen = 0; var listed = 0
            fun channel(el: String) {
                val id = attribute(el.substring(0, el.indexOf('>') + 1), "id"); if (id.isEmpty()) return
                seen++
                val names = NAME.findAll(el).map { plain(it.groupValues[1]).trim() }.toList(); if (channels.size < 12_000) channels.add(id to (names.firstOrNull() ?: id))
                for (k in keys(id) + names.map(::tidy)) if (k.isNotEmpty()) wanted[k]?.forEach { if (it !in map) { map[it] = id; keep.add(id) } }
            }
            fun programme(b: StringBuilder, start: Int, end: Int) {
                val head = b.substring(start, b.indexOf(">", start) + 1); val id = attribute(head, "channel"); if (id !in keep) return
                val s = time(attribute(head, "start")); val e = time(attribute(head, "stop")); if (s == 0L || e == 0L || e <= from || s >= to) return
                val el = b.substring(start, end); val t = inside(el, "title"); val sub = inside(el, "sub-title")
                out.getOrPut(id) { ArrayList() }.add(Programme(s, e, if (sub.isNotEmpty() && sub != t) "$t: $sub" else t, inside(el, "desc").take(220))); listed++
            }
            val b = StringBuilder(); val part = CharArray(32 * 1024); var first = true
            while (true) {
                val n = source.read(part); if (n < 0) break
                b.append(part, 0, n)
                if (first && b.length > 40) { first = false; if (b.indexOf("<") < 0 || b.substring(0, minOf(b.length, 400)).contains("<html", true)) throw IOException("not a guide") }
                var at = 0
                while (true) {
                    val lt = b.indexOf("<", at); if (lt < 0) { at = b.length; break }
                    if (b.length - lt < 11) { at = lt; break }
                    val isChannel = b.startsWith("<channel", lt); val isProgramme = !isChannel && b.startsWith("<programme", lt)
                    if (!isChannel && !isProgramme) { at = lt + 1; continue }
                    val close = if (isChannel) "</channel>" else "</programme>"; val end = b.indexOf(close, lt); if (end < 0) { at = lt; break }
                    if (isChannel) channel(b.substring(lt, end + close.length)) else programme(b, lt, end + close.length)
                    at = end + close.length
                }
                b.delete(0, at)
                if (b.length > 4_000_000) throw IOException("not a guide")
            }
            if (seen == 0 && listed == 0) throw IOException("no channels in it")
            for (e in out) e.setValue(e.value.distinctBy { it.start }.sortedBy { it.start }.toMutableList())
            return One(channels, map, out, seen, listed)
        }

        private val NAME = Regex("<display-name[^>]*>([\\s\\S]*?)</display-name>"); private val CDATA = Regex("<!\\[CDATA\\[([\\s\\S]*?)]]>"); private val ENTITY = Regex("&(amp|lt|gt|quot|apos|#(\\d+)|#x([0-9a-fA-F]+));"); private val TAGS = Regex("<[^>]+>")
        private fun plain(s: String): String = if ('&' !in s && '<' !in s) s else ENTITY.replace(CDATA.replace(s) { it.groupValues[1] }) { m ->
            when (m.groupValues[1]) { "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> try { String(Character.toChars(if (m.groupValues[2].isNotEmpty()) m.groupValues[2].toInt() else m.groupValues[3].toInt(16))) } catch (_: Exception) { "" } } }
        private fun attribute(tag: String, name: String): String {
            var i = tag.indexOf(name)
            while (i >= 0) {
                var j = i + name.length; while (j < tag.length && tag[j].isWhitespace()) j++
                if (i > 0 && tag[i - 1].isWhitespace() && j < tag.length && tag[j] == '=') {
                    j++; while (j < tag.length && tag[j].isWhitespace()) j++
                    val q = tag.getOrNull(j); if (q == '"' || q == '\'') { val e = tag.indexOf(q, j + 1); return if (e < 0) "" else plain(tag.substring(j + 1, e)) }
                }
                i = tag.indexOf(name, i + 1)
            }
            return ""
        }
        private fun inside(el: String, tag: String): String {
            var a = el.indexOf("<$tag"); while (a >= 0 && el.getOrNull(a + tag.length + 1).let { it != '>' && it?.isWhitespace() != true }) a = el.indexOf("<$tag", a + 1)
            if (a < 0) return ""
            val o = el.indexOf('>', a); val e = el.indexOf("</$tag>", o); if (o < 0 || e < 0) return ""
            return TAGS.replace(plain(el.substring(o + 1, e)), "").trim()
        }
        private val TIME = Regex("^(\\d{4})(\\d\\d)(\\d\\d)(\\d\\d)(\\d\\d)(\\d\\d)?\\s*([+-]\\d{4})?")
        fun time(s: String): Long {
            val m = TIME.find(s.trim())?.groupValues ?: return 0
            val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.clear(); c.set(m[1].toInt(), m[2].toInt() - 1, m[3].toInt(), m[4].toInt(), m[5].toInt(), m[6].toIntOrNull() ?: 0)
            val z = m[7]; val off = if (z.isEmpty()) 0 else (z.substring(1, 3).toInt() * 60 + z.substring(3, 5).toInt()) * 60_000L * if (z[0] == '-') -1 else 1
            return c.timeInMillis - off
        }

        /** the guides one after the other; the later ones are only asked for channels still without one */
        suspend fun fetch(http: Http, urls: List<String>, channels: List<Channel>, picks: Collection<String>, now: Long, onBytes: (Int, Long) -> Unit = { _, _ -> }): OwnGuide {
            val all = wanted(channels); val ch = ArrayList<Pair<String, String>>(); val map = HashMap<String, String>(); val pr = HashMap<String, List<Programme>>(); var a = 0; var b = 0; val failed = ArrayList<String>(); var error: Exception? = null
            urls.forEachIndexed { i, url ->
                val pre = if (i == 0) "" else "${i + 1}|"; val want = all.mapValues { (_, l) -> l.filter { it !in map } }.filterValues { it.isNotEmpty() }
                val mine = picks.filter { if (i == 0) !NUMBERED.containsMatchIn(it) else it.startsWith(pre) }.map { it.removePrefix(pre) }.toSet()
                val one = try { http.get(url, { onBytes(i, it) }) { read(it, want, mine, now - 3 * 3_600_000L, now + 50 * 3_600_000L) } }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed.add(url); error = e; return@forEachIndexed }
                one.channels.mapTo(ch) { (x, n) -> pre + x to n }; for ((sid, x) in one.map) map.putIfAbsent(sid, pre + x); for ((x, l) in one.programmes) pr[pre + x] = l; a += one.inGuide; b += one.listed
            }
            if (ch.isEmpty() && pr.isEmpty()) error?.let { throw it }
            return OwnGuide(urls, now, ch, map, pr, a, b, failed)
        }
        private val NUMBERED = Regex("^\\d\\|")
    }
}
