package app.streamme.core

/** Search in films, series and channels: every word has to be there, in any order; small typos are allowed when little matches. */
object Search {
    class Results(val movies: List<TitleCard>, val series: List<TitleCard>, val channels: List<ChannelCard>, val closeSpellings: Boolean) {
        val size: Int get() = movies.size + series.size + channels.size
    }

    /** [details]: a film's own, with its director and actors, once they're known */
    fun run(lib: Library, query: String, details: (TitleCard) -> Fact? = { null }): Results {
        val terms = Text.norm(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return Results(emptyList(), emptyList(), emptyList(), false)
        val whole = terms.joinToString(" ")
        val m = exact(lib.movies, terms, { it.item.search }, { it.name }).let { l -> if (whole.length < 4) l else { val got = l.toHashSet(); val who = Fact.Finder(whole); l + lib.movies.filter { c -> details(c)?.let { who.inNames(it) } == true && c !in got } } }; val s = exact(lib.series, terms, { it.item.search }, { it.name })
        val c = exact(lib.channels.filter { !it.item.isHeading }, terms, { it.search }, { it.item.name })
        if (m.size + s.size + c.size >= 6 || terms.none { it.length >= 4 }) return Results(m, s, c, false)
        val m2 = close(lib.movies, m, terms, { it.item.search }, { it.name }); val s2 = close(lib.series, s, terms, { it.item.search }, { it.name })
        val c2 = close(lib.channels.filter { !it.item.isHeading }, c, terms, { it.search }, { it.item.name })
        return Results(m2, s2, c2, m.isEmpty() && s.isEmpty() && c.isEmpty() && m2.size + s2.size + c2.size > 0)
    }

    private fun <T> exact(list: List<T>, terms: List<String>, text: (T) -> String, name: (T) -> String): List<T> {
        val whole = Text.compact(terms.joinToString("")); val q = terms.joinToString(" ")
        return list.filter { x -> val t = text(x); terms.all { it in t } || (whole.length >= 2 && Text.inCompact(whole, t)) }
            .map { x ->
                val n = Text.norm(name(x)); val nc = Text.compact(n); val t = text(x)
                x to (if (n == q || nc == whole) 8 else 0) + (if (n.startsWith(q) || nc.startsWith(whole)) 4 else 0) + (if (t.startsWith(q)) 2 else 0) + (if (t.startsWith(terms[0])) 1 else 0)
            }.sortedByDescending { it.second }.map { it.first }
    }

    /** a quick look before counting typos: with [max] mistakes, at most that many letters of [t] can be missing from the word */
    private fun mayBeTypo(t: String, w: String, max: Int): Boolean {
        var gone = 0
        for (c in t) if (w.indexOf(c) < 0 && ++gone > max) return false
        return true
    }

    private fun <T> close(list: List<T>, have: List<T>, terms: List<String>, text: (T) -> String, name: (T) -> String): List<T> {
        val got = have.toHashSet(); val out = ArrayList(have)
        val short = terms.filter { it.length < 4 }
        for (x in list) {
            if (x in got || short.isNotEmpty() && text(x).let { s -> short.any { it !in s } }) continue
            val words = Text.words(name(x))
            val ok = terms.all { t ->
                if (t.length < 4) t in text(x)
                else { val max = if (t.length >= 7) 2 else 1; words.any { w -> w.startsWith(t) || w.length >= t.length - max && mayBeTypo(t, w, max) && Text.typos(t, w.take(t.length + max), max) <= max } }
            }
            if (ok) out.add(x)
            if (out.size - have.size >= 200) break
        }
        return out
    }
}

enum class Sort { NEWEST, NAME, RATING }

fun List<TitleCard>.sortedFor(sort: Sort, hasDates: Boolean): List<TitleCard> = when (sort) {
    Sort.NAME -> sortedBy { it.item.search }
    Sort.RATING -> sortedByDescending { it.rating }
    Sort.NEWEST -> if (hasDates) sortedByDescending { it.item.added } else this
}
