package app.streamme.core

import java.util.Calendar
import java.util.Locale

/** What someone would like to watch, taken out of their own words. */
data class Wish(
    val kind: Kind? = null, val genres: List<String> = emptyList(), val not: List<String> = emptyList(), val from: Int = 0, val to: Int = 0,
    val lang: String = "", val langName: String = "", val min: Double = 0.0, /** a title's key: "like Alien" */ val like: String = "",
    val sort: String = "", val unseen: Boolean = false, val page: Int = 0, val people: List<String> = emptyList(), val length: String = "", val about: List<String> = emptyList(),
    /** words that weren't wishes, but are in titles or stories */
    val words: List<String> = emptyList(),
    /** a name of two words or more that titles have: "star wars" */
    val name: String = "",
)

/**
 * Ask StreamMe: "a funny film from the 90s", "like Alien but newer". No AI, and nothing is sent anywhere: the words
 * are matched to genres, moods, years, languages, people and titles in the library.
 */
class Ask(private val cat: Catalog, private val seen: (TitleCard) -> Boolean, private val thisYear: Int = Calendar.getInstance().get(Calendar.YEAR)) {
    class Heard(val wish: Wish, val unknown: List<String>, /** nothing in it was understood */ val lost: Boolean)
    class Answer(val text: String, val titles: List<TitleCard>, val wish: Wish?)

    fun hear(text: String, before: Wish?): Heard {
        var t = " " + Text.squeeze(OTHER.replace(Text.norm(text.replace('’', '\'').replace('`', '\'')), " ")).trim() + " "
        var follow = before != null && (FOLLOW.containsMatchIn(t) || t.trim().split(' ').size <= 3)
        val onward = before != null && FOLLOW.containsMatchIn(t); var was = if (follow) before!!.copy(words = emptyList()) else Wish()
        fun take(r: Regex): Boolean { val hit = r.containsMatchIn(t); if (hit) t = r.replace(t, " "); return hit }
        fun cut(m: MatchResult) { t = t.replaceRange(m.range, " ") }

        var q = was.copy(page = if (follow && take(MORE)) was.page + 1 else 0)
        // "like Interstellar", "like Alien but funnier": the longest title it knows; the rest is read as usual
        LIKE.find(t)?.takeIf { !WOULD.containsMatchIn(t.take(it.range.first)) }?.let { m ->
            val ws = m.groupValues[1].trim().split(' ')
            for (n in minOf(ws.size, 8) downTo 1) { val c = findTitle(ws.take(n).joinToString(" "), q.kind, n < ws.size) ?: continue; q = q.copy(like = c.key); t = t.take(m.range.first) + " " + ws.drop(n).joinToString(" ") + " "; break }
        }
        // "star wars", "the harry potter films": a title, before "wars" is taken for a genre and "potter" for a director
        val said = t; val title = if (q.like.isEmpty() || q.like == was.like) titleIn(t) else null
        if (title != null) {
            if (!onward) { follow = false; was = Wish(); q = Wish() }
            q = q.copy(name = title.key, like = "", page = 0); t = t.replaceFirst(" ${title.said} ", " ")
        }
        cat.personIn(t)?.takeIf { p -> ' ' in p.said || left(p.said).isNotEmpty() && !LAST_NAME.find(t.substringBefore(p.said + " "))?.groupValues?.get(1).orEmpty().let { it.isNotEmpty() && left(it).isNotEmpty() } }?.let { p ->
            if (title == null && !onward) q = q.copy(name = "")
            q = q.copy(people = ((if (follow) q.people else emptyList()) + p.name).distinct())
            Regex("(?:\\b(?:films?|movies?|series)\\s+)?(?:\\b(?:by|with|starring|featuring|directed by)\\s+)?(?<![\\p{L}\\p{N}])" + Regex.escape(p.said) + "(?:'s)?(?![\\p{L}\\p{N}])").find(t)?.let(::cut)
        }
        if (take(SERIES)) q = q.copy(kind = Kind.SERIES) else if (take(FILMS)) q = q.copy(kind = Kind.MOVIE)
        if (follow && EITHER.containsMatchIn(t)) q = q.copy(kind = null)
        // genres and moods, and the ones ruled out ("no horror", "not too scary")
        val on = ArrayList<String>(); val off = ArrayList<String>()
        for ((r, g) in MOODS) for (m in r.findAll(t)) (if (NOT.containsMatchIn(t.substring(maxOf(0, m.range.first - 22), m.range.first))) off else on).add(g)
        for ((r, _) in MOODS) t = r.replace(t, " ")
        if (on.isNotEmpty()) q = q.copy(genres = ((if (follow && AND.containsMatchIn(" " + text.trim().lowercase(Locale.ROOT))) q.genres else emptyList()) + on).distinct())
        if (on.isNotEmpty() && title == null && !onward) q = q.copy(name = "")
        val not = (q.not.filter { it !in on } + off).distinct(); q = q.copy(not = not, genres = q.genres.filter { it !in not })
        // years
        var from = q.from; var to = q.to; var sort = q.sort; var span = false
        fun decade(s: String): Int { val d = s.toInt(); return if (d >= 1900) d else d + if (d >= 30) 1900 else 2000 }
        val y2 = BETWEEN.find(t) ?: YEARS.find(t); val d2 = if (y2 == null) DECADES.find(t) else null; val w2 = if (y2 == null && d2 == null) WORD_DECADES.find(t) else null
        if (y2 != null) { val a = y2.groupValues[1].toInt(); val b = y2.groupValues[2].toInt(); from = minOf(a, b); to = maxOf(a, b); cut(y2); span = true }
        else if (d2 != null) { val a = decade(d2.groupValues[1]); val b = decade(d2.groupValues[2]); from = minOf(a, b); to = maxOf(a, b) + 9; cut(d2); span = true }
        else if (w2 != null) { val a = WORDS.getValue(w2.groupValues[1]); val b = WORDS.getValue(w2.groupValues[2]); from = minOf(a, b); to = maxOf(a, b) + 9; cut(w2); span = true }
        else DECADE.find(t)?.let { m -> from = decade(m.groupValues[1]); to = from + 9; cut(m); span = true } ?: WORD_DECADE.find(t)?.let { m -> from = WORDS.getValue(m.groupValues[1]); to = from + 9; cut(m); span = true }
        SINCE.find(t)?.let { m -> from = m.groupValues[1].toInt(); to = 0; cut(m); span = true }
        BEFORE.find(t)?.let { m -> to = m.groupValues[1].toInt() - 1; if (from > to) from = 0; cut(m); span = true }
        if (!span) YEAR.find(t)?.let { m -> from = m.groupValues[1].toInt(); to = from; cut(m) }
        if (take(NEWER)) { if (from > 0 && to > 0) { from += 10; to = from + 9 } else { from = maxOf(from, thisYear - 5); to = 0 }; if (sort.isEmpty()) sort = "new" }
        else if (take(NEW)) { from = thisYear - 2; to = 0; sort = "new" }
        if (take(OLDER)) { if (from > 0 && to > 0) { from -= 10; to = from + 9 } else { to = (if (from > 0) from else thisYear) - 10; from = 0 } }
        else if (take(OLD)) { to = 1989; from = 0 }
        if (to > thisYear) to = 0
        // rating
        var min = q.min
        RATED.find(t)?.let { m -> min = m.groupValues[1].ifEmpty { m.groupValues[2] }.toDouble(); if (sort.isEmpty()) sort = "rating"; cut(m) }
        if (take(BEST)) { min = maxOf(min, 7.5); sort = "rating" }
        for ((r, code, name) in LANGUAGES) if (r.containsMatchIn(t)) { q = q.copy(lang = code, langName = name); t = r.replaceFirst(t, " ") }
        if (take(SHORT)) q = q.copy(length = "short") else if (take(LONG)) q = q.copy(length = "long") else if (take(TWO_HOURS)) q = q.copy(length = "max2")
        if (take(UNSEEN)) q = q.copy(unseen = true)
        if (take(ANYTHING)) sort = "random"
        // "about sharks", "set in Paris": words to find in the title and the story
        val m = ABOUT.find(t)
        if (m != null) { q = q.copy(about = known(m.groupValues[1]).take(4)); t = t.take(m.range.first) + " " } else if (!follow) q = q.copy(about = emptyList())
        q = q.copy(from = from, to = to, sort = sort, min = min)
        val unknown = known(t)
        return Heard(q, unknown, unknown.isNotEmpty() && q.copy(page = 0) == was.copy(page = 0))
    }
    private class Named(val said: String, val key: String) { var starts = 0; var has = 0 }
    /** what's left of [t] when every wish in it is taken out */
    private fun left(t: String): List<String> { var x = " $t "; for (r in WISHES) x = r.replace(x, " "); return known(x) }
    /** the longest run of two words or more that is a title, or begins one, or stands in one: "star wars", "lord of the rings" */
    private fun titleIn(t: String): Named? {
        val ws = t.trim().split(' '); val all = ArrayList<Named>()
        for (n in minOf(ws.size, 8) downTo 1) for (i in 0..ws.size - n) {   // (one: "spider-man")
            val w = ws.subList(i, i + n); val whole = n == ws.size; val said = w.joinToString(" ")
            if (!whole && (w[0] in STOP || w.last() in STOP) || i > 1 && ws[i - 1] == "in" && ws[i - 2] == "set" || left(said).isEmpty() || listOf(SHORT, LONG, TWO_HOURS, UNSEEN).any { r -> r.find(t)?.value.orEmpty().let { ' ' in it && said in it } }) continue
            val k = Text.plainKey(said); if (' ' in k) all.add(Named(said, k))
        }
        if (all.isEmpty()) return null
        val first = all.groupBy { it.key.substringBefore(' ') }
        for (c in cat.all) for ((w, l) in first) if (c.versions.any { w in it.search }) { val k = " " + Text.plainKey(c.name) + " "; for (x in l) if (" ${x.key} " in k) { x.has++; if (k.startsWith(" ${x.key} ") || k.startsWith(" the ${x.key} ")) x.starts++ } }
        return all.firstOrNull { x ->
            val w = x.said.split(' '); val odd = w[0] in STOP || w.last() in STOP
            // "civil war" in the middle of a title doesn't say it's that title: war can be the wish
            (if (odd) x.starts > 0 else x.starts > 0 || x.has > 0 && left(x.said).size == w.count { it.length > 2 && it !in STOP }) && x.has > cat.titlesWith(x.said)
        }
    }
    private fun rank(c: TitleCard, name: String): Int { val w = name.substringBefore(' '); if (c.versions.none { w in it.search }) return 0; val k = " " + Text.plainKey(c.name) + " "; return if (k.startsWith(" $name ") || k.startsWith(" the $name ")) 2 else if (" $name " in k) 1 else 0 }
    private fun known(t: String) = t.split(' ').filter { w -> w.length > 2 && w !in STOP && !w.all { it.isDigit() } }

    fun findTitle(words: String, kind: Kind?, strict: Boolean): TitleCard? {
        val key = Text.titleKey(words); if (key.length < (if (strict) 3 else 2)) return null
        var best: TitleCard? = null; var top = 0
        for (c in if (kind == null) cat.all else cat.library.titles(kind)) {
            val k = Text.titleKey(c.name); if (k.isEmpty()) continue
            val s = if (k == key) 3 else if (k.startsWith(key)) 2 else if (" $k ".contains(" $key ")) 1 else 0
            if (s > top || s > 0 && s == top && c.rating > best!!.rating) { best = c; top = s }
        }
        return if (strict && top < 2) null else best
    }

    fun run(q: Wish): List<TitleCard> {
        val like = if (q.like.isEmpty()) null else cat.library.title(q.like)
        val kinds = q.kind?.let { listOf(it) } ?: like?.let { listOf(it.item.kind) } ?: listOf(Kind.MOVIE, Kind.SERIES)
        var l = (if (like != null) similar(like) else kinds.flatMap { cat.library.titles(it) }).filter { it.item.kind in kinds && !it.item.tidy.cam && it !== like }
        if (q.genres.isNotEmpty() || q.not.isNotEmpty()) l = l.filter { x -> val g = cat.genres(x, true); g.containsAll(q.genres) && q.not.none { it in g } }
        if (q.from > 0) l = l.filter { cat.year(it) >= q.from }
        if (q.to > 0) l = l.filter { cat.year(it) in 1..q.to }
        if (q.min > 0) l = l.filter { it.rating >= q.min }
        if (q.lang.isNotEmpty()) l = l.filter { speaks(it, q.lang) }
        if (q.unseen) l = l.filter { !seen(it) }
        // in the title, or else in the story
        if (q.name.isNotEmpty()) { val find = Fact.Finder(q.name); l = l.filter { c -> rank(c, q.name) > 0 || cat.fact(c)?.let { find.anywhere(it) } == true || c.versions.any { it.plot.isNotEmpty() && q.name in Text.norm(it.plot) } } }
        for (p in q.people) { val who = Fact.Finder(p); l = l.filter { c -> cat.fact(c)?.let { who.inNames(it, true) } == true } }
        if (q.length.isNotEmpty()) l = l.filter { x -> val m = if (x.item.kind == Kind.MOVIE) cat.fact(x)?.minutes ?: 0 else 0; m > 0 && when (q.length) { "short" -> m < 95; "long" -> m > 130; else -> m <= 120 } }
        val words = q.about + q.words; if (words.isNotEmpty()) { val find = words.map { Fact.Finder(stem(it)) }; l = l.filter { c -> val f = cat.fact(c); words.indices.all { i -> stem(words[i]) in c.item.search || f != null && find[i].anywhere(f) || c.versions.any { it.plot.isNotEmpty() } } && mentions(c, words) } }
        if (like != null && q.sort.isEmpty()) return l
        val seed = "${q.genres}${q.kind}${q.from}${q.to}${q.lang}${if (q.sort == "random") q.page else 0}"
        fun chance(x: TitleCard) = Text.hash(seed + x.key) % 1000 / 1000.0
        return l.map { x ->
            x to when (q.sort) { "rating" -> x.rating; "new" -> cat.year(x) * 10 + x.item.added / 1e9; "random" -> chance(x)
                else -> (if (x.rating > 0) x.rating else 6.0) + (if (cat.year(x) >= thisYear - 5) .8 else 0.0) + (if (seen(x)) -2 else 0) + chance(x) * 1.2 }
        }.sortedByDescending { it.second }.map { it.first }.let { r -> if (q.name.isEmpty()) r else r.sortedByDescending { rank(it, q.name) } }
    }
    private fun speaks(c: TitleCard, code: String) = c.versions.any { v -> if (code in listOf("sv", "en", "nordic")) Library.languageFits(v, code) else v.tidy.langs.any { it in code.split(' ') } }

    /** every word in the title, the story or the names ("sharks" finds "shark") */
    private fun mentions(c: TitleCard, words: List<String>): Boolean {
        val f = cat.fact(c); val t = " " + Text.words("${c.name} ${f?.plot.orEmpty().ifEmpty { c.pick { it.plot } }} ${f?.about.orEmpty()} ${f?.director.orEmpty()} ${f?.cast.orEmpty()}").joinToString(" ") + " "
        return words.all { w -> " ${stem(w)}" in t || " $w" in t }
    }
    private fun stem(w: String) = if (w.endsWith("ies")) w.dropLast(3) + "y" else w.removeSuffix("s").let { if (w.endsWith("es")) w.dropLast(2) else it }

    /** films whose details aren't known yet, and that could be what [q] asks for: worth looking up first */
    fun worthAsking(q: Wish, max: Int = 400): List<TitleCard> {
        if (q.kind == Kind.SERIES || q.name.isNotEmpty()) return emptyList()   // (a title is found without its details)
        val like = if (q.like.isEmpty()) null else cat.library.title(q.like)?.let { cat.genres(it, true) }; val story = q.about.isNotEmpty() || q.words.isNotEmpty()
        return cat.library.movies.filter { c -> (cat.fact(c) == null || story && !cat.book.asked(c)) && !c.item.tidy.cam && (q.min == 0.0 || c.rating >= q.min) && (q.lang.isEmpty() || speaks(c, q.lang)) &&
            cat.year(c).let { y -> y == 0 || (q.from == 0 || y >= q.from) && (q.to == 0 || y <= q.to) } }
            .sortedByDescending { c -> val g = cat.genres(c, true); (if (g.isNotEmpty() && (q.genres.any { it in g } || like != null && g.any { it in like })) 10.0 else 0.0) + c.rating }.take(max)
    }

    /** the same genres first, then the same director and actors, the same film series, about the same years, and well rated */
    fun similar(card: TitleCard): List<TitleCard> {
        val coll = cat.collection(card).toHashSet(); val g = cat.genres(card, true); val f = cat.fact(card); val y = cat.year(card)
        fun names(s: String?) = s.orEmpty().split(',').map { Text.norm(it).trim() }.filter { it.isNotEmpty() }
        val dir = names(f?.director); val cast = names(f?.cast); val out = ArrayList<Pair<Double, TitleCard>>()
        for (x in cat.library.titles(card.item.kind)) {
            if (x === card || x.item.tidy.cam) continue
            val xf = cat.fact(x); val xg = cat.genres(x, true); val n = g.count { it in xg }
            val sameDir = dir.isNotEmpty() && names(xf?.director).any { it in dir }; val sameCast = if (cast.isEmpty()) 0 else names(xf?.cast).count { it in cast }; val inColl = x in coll
            if (n == 0 && !sameDir && !inColl && sameCast < 2) continue
            var s = n * 3 - maxOf(0, xg.size - n) * .4 + if (g.isNotEmpty() && n == g.size) 1.5 else 0.0
            if (xf == null) s *= .6   // only guessed from the category
            s += (if (sameDir) 2.5 else 0.0) + minOf(sameCast, 2) * 1.2 + (if (inColl) 5 else 0)
            val xy = cat.year(x); if (y > 0 && xy > 0) { val d = Math.abs(y - xy); s += if (d <= 5) .8 else if (d <= 12) .4 else 0.0 }
            s += (if (x.rating > 0) x.rating else 6.0) / 10 + Text.hash(x.key) % 1000 / 4000.0
            out.add(s to x)
        }
        return out.sortedByDescending { it.first }.map { it.second }
    }

    fun answer(h: Heard): Answer {
        var q = h.wish; var all: List<TitleCard>? = null
        // words it doesn't know as wishes: maybe they're in the titles, stories or names
        // ("james bond" together first, then the words apart)
        if (h.unknown.isNotEmpty()) for (w in listOf(listOf(h.unknown.take(3).joinToString(" ")), h.unknown.take(3)).distinct()) { val k = q.copy(words = w); val l = run(k); if (l.isNotEmpty()) { q = k; all = l; break } }
        val lost = "I didn’t catch “${h.unknown.take(3).joinToString(" ")}”. Try a genre or a mood (funny, scary, exciting), years, a language, an actor or director, or “like” and a title you know."
        if (all == null && h.lost) return Answer(lost, emptyList(), null)
        val l = all ?: run(q)
        val at = if (l.isEmpty()) 0 else q.page * PAGE % maxOf(PAGE, l.size); val part = l.drop(at).take(PAGE)
        var text = if (l.isNotEmpty()) (if (part.size < l.size) "Here are ${part.size} of ${n(l.size)} " else if (l.size == 1) "Here is 1 " else "Here are ${l.size} ") + describe(q, l.size) + "."
            else if (h.unknown.isNotEmpty() && q.genres.isEmpty() && q.like.isEmpty() && q.lang.isEmpty() && q.from == 0 && q.to == 0 && q.people.isEmpty() && q.name.isEmpty()) lost
            else "I couldn’t find any ${describe(q, 2)}. Try fewer wishes, or other years."
        val needs = q.genres.isNotEmpty() || q.not.isNotEmpty() || q.like.isNotEmpty() || q.people.isNotEmpty() || q.length.isNotEmpty() || q.about.isNotEmpty() || q.words.isNotEmpty()
        if (needs && q.kind != Kind.SERIES && !cat.library.raw.fromPlaylist && l.size < PAGE) {
            val films = cat.library.movies; val known = films.count { cat.fact(it) != null }
            if (known < films.size * .9) text += " StreamMe is still looking up your films’ details (${n(known)} of ${n(films.size)} so far), so ask again later for more."
        }
        return Answer(text, part, if (l.isEmpty()) null else q)
    }
    private fun n(x: Int) = String.format(Locale.ENGLISH, "%,d", x)

    /** "Swedish comedy films from the 1990s" */
    fun describe(q: Wish, n: Int): String {
        val like = if (q.like.isEmpty()) null else cat.library.title(q.like); val one = n == 1
        val what = when { q.kind == Kind.SERIES || q.kind == null && like?.item?.kind == Kind.SERIES -> "series"; q.kind == Kind.MOVIE || like != null -> if (one) "film" else "films"; else -> if (one) "title" else "titles" }
        val d = StringBuilder(listOf(q.langName, q.genres.joinToString(" and ") { it.lowercase(Locale.ROOT) }, what).filter { it.isNotEmpty() }.joinToString(" "))
        if (like != null) { d.append(" like ${like.name}"); cat.genres(like, true).take(3).let { if (it.isNotEmpty()) d.append(" (${it.joinToString(", ") { g -> g.lowercase(Locale.ROOT) }})") } }
        if (q.name.isNotEmpty()) d.append(" for “${pretty(q.name)}”")
        for (p in q.people) d.append(if (cat.isDirector(p)) " by " else " with ").append(pretty(p))
        val (a, b) = q.from to q.to
        when { a > 0 && b - a == 9 && a % 10 == 0 -> d.append(" from the ${a}s"); a > 0 && a == b -> d.append(" from $a"); a > 0 && b > 0 && a % 10 == 0 && (b + 1) % 10 == 0 -> d.append(" from the ${a}s to the ${b - 9}s")
            a > 0 && b > 0 -> d.append(" from $a to $b"); a > 0 -> d.append(" from $a on"); b > 0 -> d.append(" before ${b + 1}") }
        when (q.length) { "short" -> d.append(" under about an hour and a half"); "long" -> d.append(" over two hours"); "max2" -> d.append(" under two hours") }
        if (q.about.isNotEmpty()) d.append(" about “${q.about.joinToString(" ")}”")
        if (q.words.isNotEmpty()) d.append(" that mention${if (one) "s" else ""} “${q.words.joinToString(" ")}”")
        if (q.not.isNotEmpty()) d.append(" without ${q.not.joinToString(" or ") { it.lowercase(Locale.ROOT) }}")
        if (q.min > 0) d.append(" rated ${q.min.toString().removeSuffix(".0")} or more")
        if (q.unseen) d.append(" you haven’t seen")
        return d.toString()
    }

    /** things to say next */
    fun ideas(q: Wish?, last: TitleCard?): List<String> {
        if (q == null) {
            val dir = last?.let { cat.fact(it)?.director }.orEmpty().substringBefore(',').trim()
            return listOf("Something funny", "A thriller from the 80s and 90s", "Top rated series", if (last != null) "Something like ${last.name}" else "A family film", if (dir.isNotEmpty()) (if (last!!.item.kind == Kind.SERIES) "Series by " else "Films by ") + dir else "Films about sharks", "Surprise me")
        }
        return listOf(if (q.kind == Kind.SERIES) "Only films" else "Only series", "Newer", "Older", "Something else") + listOfNotNull(if ("Horror" in q.not || "Horror" in q.genres) null else "Not scary", if (q.sort == "rating") null else "Top rated", if (q.unseen) null else "Ones I haven’t seen")
    }

    companion object {
        const val PAGE = 24
        fun pretty(name: String) = name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

        private val OTHER = Regex("[^\\p{L}\\p{N}'+.\\s-]")
        private val FOLLOW = Regex("^ (only|just|and|but|also|more|less|newer|older|something else|another|other|not|no|without|in|from|with|make it|what about|how about|rather|instead|now)\\b")
        private val MORE = Regex("\\b(something else|anything else|another one|another|others?|different ones?|different|next|more of (these|that|them)|more)\\b")
        private val LIKE = Regex("\\b(?:like|similar to|such as|same as|in the style of|along the lines of)\\s+(.{2,80}?)\\s*$")
        private val WOULD = Regex("\\b(i'?d|would|i)\\s+$")
        private val SERIES = Regex("\\b(series|shows?(?! (?:me|us)\\b)|tv shows?|seasons?|episodes?)\\b"); private val FILMS = Regex("\\b(films?|movies?|cinema)\\b"); private val EITHER = Regex("\\b(anything|either|both)\\b")
        private val NOT = Regex("\\b(no|not|without|nothing|except|never|non|isn't|aren't|don't want|hate)\\s+(too\\s+|very\\s+|any\\s+|a\\s+)?$"); private val AND = Regex("^ (and|also|with|plus)\\b")
        private const val Y = "((?:19|20)\\d\\d)"; private const val D = "((?:19|20)?\\d0)"; private const val W = "(seventies|sixties|eighties|nineties|fifties)"
        private val BETWEEN = Regex("\\b(?:between|from)\\s+$Y\\s+(?:and|to|till|until|-)\\s+$Y\\b"); private val YEARS = Regex("\\b$Y\\s*(?:-|to|until|till)\\s*$Y\\b")
        private val DECADES = Regex("\\b(?:the\\s+)?$D'?s\\s+(?:and|or|to|through|-)\\s+(?:the\\s+)?$D'?s\\b"); private val WORD_DECADES = Regex("\\b$W\\s+(?:and|or|to|through)\\s+$W\\b")
        private val DECADE = Regex("\\b(?:from |in |the )?$D'?s\\b"); private val WORD_DECADE = Regex("\\b$W\\b"); private val WORDS = mapOf("eighties" to 1980, "seventies" to 1970, "sixties" to 1960, "nineties" to 1990, "fifties" to 1950)
        private val SINCE = Regex("\\b(?:from|after|since|newer than)\\s+$Y\\b"); private val BEFORE = Regex("\\b(?:before|older than|until)\\s+$Y\\b"); private val YEAR = Regex("\\b(?:in\\s+)?$Y\\b")
        private val NEWER = Regex("\\b(newer|more recent|later)\\b"); private val NEW = Regex("\\b(new(?! (?:york|zealand|orleans|jersey|england|mexico|delhi|year))|recent|latest|this year|brand new|just out)\\b"); private val OLDER = Regex("\\b(older|earlier)\\b"); private val OLD = Regex("\\b(old|classics?|vintage|golden age)\\b")
        private val RATED = Regex("\\b(?:rated|rating|above|over|at least)\\s+(\\d(?:\\.\\d)?)\\b(?!\\s*hours?)|\\b(\\d(?:\\.\\d)?)\\s*\\+")
        private val BEST = Regex("\\b(top[- ]rated|highly rated|best rated|acclaimed|award[- ]winning|good reviews|the best|masterpieces?|top)\\b")
        private val SHORT = Regex("\\b(not too long|under (an|1|one) hour and a half|under 90 min(ute)?s?|under (an|1|one) hour|short|quick)\\b"); private val LONG = Regex("\\b(over (2|two) hours|more than (2|two) hours|long|epic|longer)\\b"); private val TWO_HOURS = Regex("\\b(under (2|two) hours|less than (2|two) hours)\\b")
        private val UNSEEN = Regex("\\b(haven'?t seen|not seen|never seen|unwatched|new to me|i haven'?t watched)\\b"); private val ANYTHING = Regex("\\b(surprise me|surprise|random|anything|whatever|dealer'?s choice)\\b")
        private val ABOUT = Regex("\\b(?:about|involving|set in|set during|based on|with lots of)\\s+(.+)$")

        private val MOODS: List<Pair<Regex, String>> = listOf(
            "funn(y|ier|iest)|laugh\\w*|hilarious|comed(y|ies)|humou?r|feel[- ]?good|cos(y|ie)|light[- ]?hearted|rom[- ]?coms?" to "Comedy", "scar(y|ier|iest)|horror|creepy|frightening|spooky|terrifying|ghosts?|zombies?|slashers?" to "Horror",
            "action|exciting|explosions?|fights?|fighting|car chases?|shoot[- ]?outs?|martial arts|adrenaline" to "Action", "thrill(er|ers|ing)|suspense\\w*|tense|twists?" to "Thriller", "romantic|romance|love stor(y|ies)|date night|rom[- ]?coms?" to "Romance",
            "dramas?|emotional|moving|sad|tear[- ]?jerkers?" to "Drama", "sci[- ]?fi|science fiction|space|aliens?|robots?|futur(e|istic)|time travel" to "Sci-Fi", "fantasy|magic(al)?|dragons?|wizards?|fairy ?tales?" to "Fantasy",
            "crime|detectives?|murders?|heists?|gangsters?|mafia|cops?|police" to "Crime", "myster(y|ies)|whodunn?its?" to "Mystery", "adventures?|quests?|treasure" to "Adventure", "documentar(y|ies)|true stor(y|ies)|real life|docs?" to "Documentary",
            "animat(ed|ion)|cartoons?|anime" to "Animation", "kids?|children|childrens|child|famil(y|ies)|whole family" to "Family", "wars?|soldiers?|battles?" to "War", "westerns?|cowboys?" to "Western", "musicals?|music|concerts?" to "Music", "christmas|xmas" to "Christmas").map { (r, g) -> Regex("\\b($r)\\b") to g }
        private val LANGUAGES: List<Triple<Regex, String, String>> = listOf(Triple("swedish|sweden", "sv", "Swedish"), Triple("english|british|american", "en", "English"), Triple("nordic|scandinavian", "nordic", "Nordic"), Triple("danish|denmark", "DA DK", "Danish"), Triple("norwegian|norway", "NO", "Norwegian"),
            Triple("finnish|finland", "FI", "Finnish"), Triple("french|france", "FR", "French"), Triple("german|germany", "DE", "German"), Triple("spanish|spain", "ES", "Spanish"), Triple("italian|italy", "IT", "Italian"), Triple("korean|korea", "KO KR", "Korean"),
            Triple("japanese|japan", "JA JP", "Japanese"), Triple("indian|hindi|bollywood", "HI IN", "Indian"), Triple("turkish|turkey", "TR", "Turkish")).map { (r, c, n) -> Triple(Regex("\\b($r)\\b"), c, n) }
        private val LAST_NAME = Regex("([\\p{L}\\p{N}'-]+) $")
        /** everything that is a wish by itself */
        private val WISHES: List<Regex> = MOODS.map { it.first } + LANGUAGES.map { it.first } + listOf(MORE, SERIES, FILMS, EITHER, NEWER, NEW, OLDER, OLD, RATED, BEST, SHORT, LONG, TWO_HOURS, UNSEEN, ANYTHING, WORD_DECADE, DECADE)
        private val STOP = ("too quite a an the i me my we us our you your some any something anything one ones to of in on at for from with and or but about that this these those is are be want wanna would like watch see show find give get got have has had please can could should tonight today now really very bit little kind sort type stuff thing things what which " +
            "good great nice cool best fun mood feel feeling feels let lets let's maybe perhaps also just only more less make it its it's im i'm i'd id there here new old who where when how film films movie movies series shows tv watching recommend recommendation suggest suggestion them they he she yes no not " +
            "by starring featuring directed director actor actress involving based set during minutes minute hours hour around between till until than").split(' ').toSet()
    }
}
