package app.streamme.core

import java.io.InputStream

/**
 * The film list StreamMe downloads once (made from Wikidata on GitHub, see tools/FilmList.kt): what it says about the
 * films in the library. Nothing about you or your library is sent anywhere for it: the whole list is fetched, and the
 * matching is done here.
 */
object FilmList {
    const val ADDRESS = "https://raw.githubusercontent.com/Xebilon/Streamme-androidpure/film-list/"

    private class Hit(var score: Int, var fame: Int, var fact: Fact, var unsure: Boolean = false)

    /**
     * The facts for [films], by [FactBook.key]. First by the film's TMDB number, when the provider gives one; else by title
     * and year (a year more or less is fine). A title without a year counts when one film of that name is much better known.
     */
    fun match(open: () -> InputStream, films: List<TitleCard>, book: FactBook, go: () -> Boolean = { true }): Map<String, Fact> {
        // a few thousand at a time where memory is short: the list is read again for each part
        val part = if (Runtime.getRuntime().maxMemory() < 320_000_000) 12_000 else 100_000
        val out = HashMap<String, Fact>(films.size); for (l in films.chunked(part)) { if (!go()) return emptyMap(); match(open(), l, book, go, out) }
        return out
    }
    private fun match(input: InputStream, films: List<TitleCard>, book: FactBook, go: () -> Boolean, out: HashMap<String, Fact>) {
        class Want(val card: TitleCard, val year: Int)
        val byNumber = HashMap<String, ArrayList<TitleCard>>(); val byTitle = HashMap<String, ArrayList<Want>>()
        for (c in films) {
            for (v in c.versions) if (v.tmdb.isNotEmpty() && v.tmdb != "0") byNumber.getOrPut(v.tmdb) { ArrayList(1) }.let { if (it.lastOrNull() !== c) it.add(c) }
            for (v in c.versions) { 
                val k = Text.plainKey(v.name); val y = v.year.toIntOrNull() ?: c.year.toIntOrNull() ?: 0
                fun want(k: String, y: Int) { if (k.isNotEmpty()) byTitle.getOrPut(k) { ArrayList(1) }.let { l -> if (l.none { it.card === c && it.year == y }) l.add(Want(c, y)) } }
                want(k, y)
                // "Pool Sharks 1915": maybe a year, maybe part of the title
                if (y == 0 && k.length > 6 && k[k.length - 5] == ' ') k.takeLast(4).toIntOrNull()?.let { if (it in 1900..2100) want(k.dropLast(5), it) }
            }
        }
        val hits = HashMap<TitleCard, Hit>()
        input.bufferedReader().use { r ->
            val head = r.readLine().orEmpty().split('\t'); if (head.size < 5 || head[0] != "StreamMe films" || head[1] != "1") return
            val names = head[4].split(','); val genres = HashMap<String, List<String>>(); val at = IntArray(9); var n = 0
            while (true) {
                val l = r.readLine() ?: break; if (++n % 5000 == 0 && !go()) return
                var k = 0; var i = l.indexOf('\t'); while (i >= 0 && k < 8) { at[k++] = i; i = l.indexOf('\t', i + 1) }
                if (k < 8) continue
                var fact: Fact? = null
                fun fact() = fact ?: Fact(l.substring(at[3] + 1, at[4]).let { s -> genres.getOrPut(s) { s.mapNotNull { names.getOrNull(it - 'A') } } }, number(l, at[1] + 1, at[2]), number(l, at[2] + 1, at[3]),
                    l.substring(at[4] + 1, at[5]), l.substring(at[5] + 1, at[6]), about = l.substring(at[6] + 1, at[7])).also { fact = it }
                fun hit(c: TitleCard, score: Int, fame: Int) {
                    val h = hits[c]
                    if (h == null) hits[c] = Hit(score, fame, fact())
                    else if (score > h.score) { h.score = score; h.fame = fame; h.fact = fact(); h.unsure = false }
                    else if (score == 1 && h.score == 1 && fame * 5 > h.fame * 2) h.unsure = true
                }
                byNumber[l.substring(0, at[0])]?.forEach { hit(it, 9, 0) }
                var from = at[7] + 1
                while (from < l.length) {
                    var to = l.indexOf('|', from); if (to < 0) to = l.length
                    byTitle[l.substring(from, to)]?.let { cards ->
                        val fame = number(l, at[0] + 1, at[1]); val year = number(l, at[1] + 1, at[2])
                        for (w in cards) {
                            val c = w.card; val mine = w.year
                            if (mine == 0 || year == 0) hit(c, 1, fame) else when (Math.abs(mine - year)) { 0 -> hit(c, 4, fame); 1 -> hit(c, 3, fame) }
                        }
                    }
                    from = to + 1
                }
            }
        }
        for ((c, h) in hits) if (!(h.score == 1 && (h.unsure || h.fame < 3))) for (v in c.versions) out[book.key(v)] = h.fact
    }
    private fun number(s: String, from: Int, to: Int): Int { var n = 0; for (i in from until to) { val d = s[i] - '0'; if (d !in 0..9) return n; n = n * 10 + d }; return n }
}
