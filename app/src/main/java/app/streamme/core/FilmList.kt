package app.streamme.core

import java.io.InputStream

/**
 * The film list StreamMe downloads once (made from Wikidata on GitHub, see tools/FilmList.kt): what it says about the
 * films in the library. Nothing about you or your library is sent anywhere for it: the whole list is fetched, and the
 * matching is done here.
 */
object FilmList {
    const val ADDRESS = "https://raw.githubusercontent.com/Xebilon/Streamme-androidpure/film-list/"

    /** a film of yours, and the best the list has for it so far */
    private class Mine(val card: TitleCard) { var score = 0; var fame = 0; var fact: Fact? = null; var unsure = false }
    private class Want(val film: Mine, val year: Int) { var next: Want? = null }

    /**
     * The facts for [films], by [FactBook.key]. First by the film's TMDB number, when the provider gives one; else by title
     * and year (a year more or less is fine). A title without a year counts when one film of that name is much better known.
     * The list has 280,000 lines, so they are looked at as they come, without making text of them: only what fits is kept.
     */
    fun match(list: InputStream, films: List<TitleCard>, book: FactBook, go: () -> Boolean = { true }): Map<String, Fact> = list.use {
        val lines = Lines(list); if (!lines.next()) return emptyMap()
        val head = lines.text(0, lines.size).split('\t'); if (head.size < 5 || head[0] != "StreamMe films" || head[1] != "1") return emptyMap()
        val names = head[4].split(','); val genres = HashMap<String, List<String>>()

        val byNumber = Numbered<Want>(films.size); val byTitle = Numbered<Want>(films.size)
        fun Numbered<Want>.want(name: String, film: Mine, year: Int) {
            val k = name.toByteArray().let { number(it, 0, it.size) }; var at = this[k]; if (at == null) { this[k] = Want(film, year); return }
            while (true) { if (at!!.film === film && at.year == year) return; at = at.next ?: break }
            at!!.next = Want(film, year)
        }
        val mine = films.map { c ->
            Mine(c).also { m -> for (v in c.versions) {
                if (v.tmdb.isNotEmpty() && v.tmdb != "0") byNumber.want(v.tmdb, m, 0)
                val k = Text.plainKey(v.name); val y = v.year.toIntOrNull() ?: c.year.toIntOrNull() ?: 0
                if (k.isNotEmpty()) byTitle.want(k, m, y)
                // "Pool Sharks 1915": maybe a year, maybe part of the title
                if (y == 0 && k.length > 6 && k[k.length - 5] == ' ') k.takeLast(4).toIntOrNull()?.let { if (it in 1900..2100) byTitle.want(k.dropLast(5), m, it) }
            } }
        }
        val at = IntArray(8); var n = 0
        while (lines.next()) {
            if (++n % 5000 == 0 && !go()) return emptyMap()
            var k = 0; for (i in 0 until lines.size) if (lines[i] == TAB) { at[k++] = i; if (k == 8) break }
            if (k < 8) continue
            var fact: Fact? = null
            fun part(i: Int) = lines.text(at[i] + 1, at[i + 1])
            fun fact() = fact ?: Fact(part(3).let { s -> genres.getOrPut(s) { s.mapNotNull { names.getOrNull(it - 'A') } } }, lines.int(at[1] + 1, at[2]), lines.int(at[2] + 1, at[3]), part(4), part(5), about = part(6)).also { fact = it }
            fun hit(m: Mine, score: Int, fame: Int) {
                if (score > m.score) { m.score = score; m.fame = fame; m.fact = fact(); m.unsure = false }
                else if (score == 1 && m.score == 1 && fame * 5 > m.fame * 2) m.unsure = true
            }
            var w = byNumber[lines.number(0, at[0])]; while (w != null) { hit(w.film, 9, 0); w = w.next }
            var from = at[7] + 1
            while (from < lines.size) {
                var to = from; while (to < lines.size && lines[to] != BAR) to++
                w = byTitle[lines.number(from, to)]
                if (w != null) {
                    val fame = lines.int(at[0] + 1, at[1]); val year = lines.int(at[1] + 1, at[2])
                    while (w != null) { val y = w.year; if (y == 0 || year == 0) hit(w.film, 1, fame) else when (Math.abs(y - year)) { 0 -> hit(w.film, 4, fame); 1 -> hit(w.film, 3, fame) }; w = w.next }
                }
                from = to + 1
            }
        }
        val out = HashMap<String, Fact>(films.size)
        for (m in mine) m.fact?.let { f -> if (!(m.score == 1 && (m.unsure || m.fame < 3))) for (v in m.card.versions) out[book.key(v)] = f }
        return out
    }

    private const val TAB = 9.toByte(); private const val BAR = '|'.code.toByte()
    private fun number(b: ByteArray, from: Int, to: Int): Long { var h = -0x340d631b7bdddcdbL; for (i in from until to) h = (h xor (b[i].toLong() and 0xff)) * 0x100000001b3L; return h }

    /** the list line by line, in one piece of memory */
    private class Lines(private val input: InputStream) {
        private var buf = ByteArray(64 * 1024); private var end = 0; private var at = 0; private var next = 0; private var done = false
        var size = 0; private set
        fun next(): Boolean {
            at = next; var i = at
            while (true) {
                while (i < end) { if (buf[i] == 10.toByte()) { size = i - at; next = i + 1; return true }; i++ }
                if (done) { size = end - at; next = end; return size > 0 }
                if (at > 0) { System.arraycopy(buf, at, buf, 0, end - at); end -= at; i -= at; at = 0 }
                if (end == buf.size) buf = buf.copyOf(end * 2)
                val n = input.read(buf, end, buf.size - end); if (n < 0) done = true else end += n
            }
        }
        operator fun get(i: Int): Byte = buf[at + i]
        fun text(from: Int, to: Int) = String(buf, at + from, to - from, Charsets.UTF_8)
        fun number(from: Int, to: Int) = number(buf, at + from, at + to)
        fun int(from: Int, to: Int): Int { var n = 0; for (i in from until to) { val d = this[i] - 48; if (d !in 0..9) return n; n = n * 10 + d }; return n }
    }
}
