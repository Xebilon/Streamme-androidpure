package app.streamme.core

/** What the library shows and how it joins versions. Made from your settings and profile. */
class Rules(
    /** categories to leave out, as "live:12" (hidden, locked, not for this kids profile, other countries) */
    val hiddenCategories: Set<String> = emptySet(),
    val hiddenTitles: Set<String> = emptySet(),
    val hideAdult: Boolean = false,
    val mergeTitles: Boolean = true,
    /** "auto", "hevc" (HEVC versions first), "off" (every version on its own) */
    val channelVersions: String = "auto",
    val hevcDecoder: Boolean = false,
    /** your own pick of a channel's version: "category|name" -> id */
    val channelPicks: Map<String, String> = emptyMap(),
    val language: String = "any",
    /** "4k", "hd" or "any" */
    val quality: String = "4k",
    /** titles you took apart, and ones you joined: "movie:1" -> "movie:2" */
    val split: Set<String> = emptySet(),
    val join: Map<String, String> = emptyMap(),
)

/** One card on the screen: a title, with every version of it (best first). */
class TitleCard(val item: Title, val name: String, val year: String, val versions: List<Title>) {
    val key: String get() = item.key
    /** the first version that has it: not every version comes with a picture, a plot or a rating */
    fun pick(f: (Title) -> String): String { for (v in versions) f(v).let { if (it.isNotEmpty()) return it }; return "" }
    val rating: Double get() = if (item.rating > 0) item.rating else versions.maxOf { it.rating }
}

/** One row in Live TV: a channel, with every version of it in the same category (the one to play first). */
class ChannelCard(val item: Channel, val versions: List<Channel>, val family: String) {
    val key: String get() = item.key
    val search: String = if (versions.size == 1) item.search else versions.joinToString(" ") { it.search }
    /** the version to watch back from: this one if it's recorded, else the one that keeps the most days */
    val catchUp: Channel? = if (item.catchUp) item else versions.filter { it.catchUp && !it.isHeading }.maxByOrNull { it.catchUpDays }
}

class Library private constructor(
    val raw: RawLibrary,
    val categories: Map<Kind, List<Category>>,
    val channels: List<ChannelCard>,
    val movies: List<TitleCard>,
    val series: List<TitleCard>,
    private val items: Map<String, Item>,
    private val titleCards: Map<String, TitleCard>,
    private val channelCards: Map<String, ChannelCard>,
    private val channelsIn: Map<String, List<ChannelCard>>,
    private val titlesIn: Map<String, List<TitleCard>>,
    private val families: Map<String, List<Channel>>,
) {
    val newestMovies: List<TitleCard> by lazy { movies.sortedByDescending { it.item.added } }
    val newestSeries: List<TitleCard> by lazy { series.sortedByDescending { it.item.added } }
    val hasDates: Boolean by lazy { movies.any { it.item.added > 0 } || series.any { it.item.added > 0 } }

    fun item(key: String): Item? = items[key]
    fun title(key: String): TitleCard? = titleCards[key]
    fun channel(key: String): ChannelCard? = channelCards[key]
    fun titles(kind: Kind): List<TitleCard> = if (kind == Kind.MOVIE) movies else series
    fun channelsIn(category: String): List<ChannelCard> = channelsIn[category].orEmpty()
    fun titlesIn(kind: Kind, category: String): List<TitleCard> = titlesIn[kind.id + ":" + category].orEmpty()
    fun categoryName(kind: Kind, id: String): String = names[kind.id + ":" + id].orEmpty()
    private val names: Map<String, String> = raw.categories.flatMap { (k, l) -> l.map { k.id + ":" + it.id to it.name } }.toMap()

    /** the older channel version that showed a guide last time can be put first with [remembered] */
    fun guideSources(channelId: String, remembered: String? = null): List<String> {
        val c = items["live:$channelId"] as? Channel ?: return listOf(channelId)
        val others = (if (c.tidy.base.isEmpty()) emptyList() else families[c.tidy.base].orEmpty()).filter { it !== c }
        val out = LinkedHashSet<String>()
        if (remembered != null && "live:$remembered" in items) out.add(remembered)
        if (c.epgId.isNotEmpty()) out.add(c.id)
        val withGuide = others.filter { it.epgId.isNotEmpty() }
        withGuide.take(6).forEach { out.add(it.id) }
        out.add(c.id)
        // versions without a guide id are asked only when none has one
        if (withGuide.isEmpty() && c.epgId.isEmpty()) others.take(3).forEach { out.add(it.id) }
        return out.toList()
    }

    companion object {
        fun build(raw: RawLibrary, rules: Rules = Rules()): Library {
            fun shown(i: Item) = (i.kind.id + ":" + i.cat) !in rules.hiddenCategories && i.key !in rules.hiddenTitles
            val items = HashMap<String, Item>(raw.size * 2)
            raw.channels.forEach { items[it.key] = it }; raw.movies.forEach { items[it.key] = it }; raw.series.forEach { items[it.key] = it }

            val live = raw.channels.sortedBy { it.number }
            val families = LinkedHashMap<String, MutableList<Channel>>()
            for (c in live) if (c.tidy.base.isNotEmpty()) families.getOrPut(c.tidy.base) { ArrayList(2) }.add(c)
            // a provider can put the same channel in several categories: each category shows it, "all" shows it once
            val everyChannel = channelCards(live.filter(::shown), rules)
            val channels = everyChannel.distinctBy { it.key }

            class Titles(val shown: List<TitleCard>, val cards: HashMap<String, TitleCard>, val lists: HashMap<String, LinkedHashSet<TitleCard>>)
            fun titles(all: List<Title>): Titles {
                val titleCards = HashMap<String, TitleCard>(all.size * 2); val titlesIn = HashMap<String, LinkedHashSet<TitleCard>>()
                val list = all.filter { shown(it) && !(rules.hideAdult && it.adult) }
                val cards = titleCards(list.distinctBy { it.key }, rules, items)
                for (card in cards) for (v in card.versions) titleCards[v.key] = card
                // a category shows a title once, in the provider's order, whichever of its versions is there
                for (t in list) titleCards[t.key]?.let { titlesIn.getOrPut(t.kind.id + ":" + t.cat) { LinkedHashSet() }.add(it) }
                // music videos stay in their own category; the backup provider only adds versions, never titles
                return Titles(cards.filter { c -> !c.item.tidy.musicVideo && c.versions.any { it.source == 1 } }, titleCards, titlesIn)
            }
            // films and series at the same time: this is what opening a big library waits for
            var s: Titles? = null; var wrong: Throwable? = null
            val side = if (raw.series.size > 2000 && Runtime.getRuntime().maxMemory() > 320_000_000) Thread({ try { s = titles(raw.series) } catch (e: Throwable) { wrong = e } }, "series").apply { start() } else null
            val m = titles(raw.movies); if (side != null) side.join() else s = titles(raw.series); wrong?.let { throw it }
            val movies = m.shown; val series = s!!.shown
            val titleCards = m.cards.also { it.putAll(s!!.cards) }; val titlesIn = m.lists.also { it.putAll(s!!.lists) }

            val channelByKey = HashMap<String, ChannelCard>(); val channelsIn = HashMap<String, MutableList<ChannelCard>>()
            for (card in everyChannel) { for (v in card.versions) channelByKey.getOrPut(v.key) { card }; channelsIn.getOrPut(card.item.cat) { ArrayList() }.add(card) }
            for (e in channelsIn) e.setValue(e.value.distinctBy { it.key }.toMutableList())

            val used = mapOf(Kind.LIVE to channelsIn.keys, Kind.MOVIE to titlesIn.keys.mapNotNull { it.removePrefixOrNull("movie:") }.toSet(), Kind.SERIES to titlesIn.keys.mapNotNull { it.removePrefixOrNull("series:") }.toSet())
            val categories = Kind.entries.associateWith { k ->
                val have = used.getValue(k); val known = raw.categories[k].orEmpty()
                val ids = known.mapTo(HashSet()) { it.id }
                known.filter { it.id in have } + have.filter { it !in ids }.map { Category(it, if (it.isEmpty() || it == "null") "Other" else it) }
            }
            return Library(raw, categories, channels, movies, series, items, titleCards, channelByKey, channelsIn, titlesIn.mapValues { it.value.toList() }, families)
        }

        private fun String.removePrefixOrNull(p: String): String? = if (startsWith(p)) substring(p.length) else null

        /* ---------- films and series: the same title from several categories, languages or qualities ---------- */
        fun languageFits(v: Title, lang: String): Boolean = v.tidy.let { t ->
            when (lang) {
                "sv-dub" -> t.dub == "SV"
                "sv-sub" -> t.sub == "SV" || ("SE" in t.langs && t.dub != "SV")
                "sv" -> t.dub == "SV" || t.sub == "SV" || "SE" in t.langs
                "nordic" -> "NORDIC" in t.langs || "SE" in t.langs
                "en" -> "EN" in t.langs || (t.langs.isEmpty() && t.dub.isEmpty())
                else -> false
            }
        }

        fun score(v: Title, rules: Rules): Double {
            val q = v.tidy.quality
            return (if (v.tidy.cam) -50.0 else 0.0) + (if (v.source == 2) -30 else 0) + (if (v.logo.isNotEmpty()) 1 else 0) +
                (if (languageFits(v, rules.language)) 12 else 0) +
                when (rules.quality) { "4k" -> if ("4K" in q) 3 else if ("FHD" in q) 1 else 0; "hd" -> if ("4K" in q) -1 else 1; else -> 0 } +
                (if (v.rating > 0) 0.3 else 0.0) + v.added / 1e11
        }

        private class Seen(val group: String, val year: String)
        private val NUMBERED = Regex("\\s[0-9]{1,2}\\s*:")
        private fun near(a: String, b: String): Boolean { val x = a.toIntOrNull(); val y = b.toIntOrNull(); return x == null || y == null || Math.abs(x - y) <= 1 }

        /**
         * Versions are joined by the TMDB number when the provider has one, otherwise by title and year. A missing year
         * joins, and a year apart is fine; the numbering ("Alien 6: Covenant") is ignored when the years match.
         */
        private fun titleCards(list: List<Title>, rules: Rules, items: Map<String, Item>): List<TitleCard> {
            if (!rules.mergeTitles) return list.filter { it.source == 1 }.map { TitleCard(it, it.name, it.year, listOf(it)) }
            val groups = LinkedHashMap<String, MutableList<Title>>()
            fun add(key: String, t: Title) { groups.getOrPut(key) { ArrayList(2) }.add(t) }
            val loose = ArrayList<Title>(); val alone = ArrayList<Title>(); val byNumber = LinkedHashMap<String, MutableList<Title>>()
            for (t in list) when {
                t.key in rules.split -> alone.add(t)
                t.tmdb.isNotEmpty() -> byNumber.getOrPut(t.tmdb) { ArrayList(2) }.add(t)
                else -> loose.add(t)
            }
            for ((n, l) in byNumber) {   // a year far off means a mistake in the provider's data: leave that one out
                val years = l.mapNotNull { it.year.toIntOrNull()?.takeIf { y -> y != 0 } }.sorted()
                val mid = years.getOrNull(years.size / 2)
                for (t in l) { val y = t.year.toIntOrNull(); if (mid != null && y != null && Math.abs(y - mid) > 1) loose.add(t) else add("t$n", t) }
            }
            val index = HashMap<String, MutableList<Seen>>()
            for ((key, l) in groups) for (t in l) index.getOrPut(Text.titleKey(t.name)) { ArrayList(2) }.add(Seen(key, t.year))
            for (t in loose) {
                val tk = Text.titleKey(t.name); if (tk.isEmpty()) { alone.add(t); continue }
                val numberless = if (t.year.isEmpty()) "" else "~" + Text.franchiseFree(t.name) + "|" + t.year
                val fit = index[tk]?.firstOrNull { it.year.isEmpty() || t.year.isEmpty() || near(it.year, t.year) }
                    ?: if (numberless.isEmpty()) null else index[numberless]?.firstOrNull()
                val key = fit?.group ?: ("n$tk|" + t.year.ifEmpty { "?" })
                add(key, t)
                if (fit == null) index.getOrPut(tk) { ArrayList(2) }.add(Seen(key, t.year))
                if (numberless.isNotEmpty() && numberless !in index) index[numberless] = arrayListOf(Seen(key, t.year))
            }
            // your own corrections: "Same movie as…"
            if (rules.join.isNotEmpty()) for ((from, to) in rules.join) {
                val a = items[from] as? Title ?: continue; val b = items[to] as? Title ?: continue
                val home = groups.values.firstOrNull { b in it } ?: continue
                if (groups.values.none { a in it } && a !in alone) continue
                groups.values.forEach { it.remove(a) }; alone.remove(a)
                home.add(a)
            }
            val cardOf = HashMap<Title, TitleCard>(list.size * 2)
            for (g in groups.values) if (g.isNotEmpty()) { val c = card(g, rules); cardOf[c.item] = c }
            for (t in alone) cardOf[t] = TitleCard(t, t.name, t.year, listOf(t))
            return list.mapNotNull { cardOf[it] }
        }

        private fun card(g: List<Title>, rules: Rules): TitleCard {
            if (g.size == 1) return g[0].let { TitleCard(it, it.name, it.year, g) }
            val sorted = g.map { it to score(it, rules) }.sortedByDescending { it.second }.map { it.first }
            // the name most versions agree on (one with a year wins a tie, then the shortest), and the year
            val count = sorted.groupingBy { Text.titleKey(it.name) }.eachCount()
            val best = sorted.sortedWith(compareByDescending<Title> { count.getValue(Text.titleKey(it.name)) }
                .thenByDescending { it.tidy.year.isNotEmpty() || it.year.isNotEmpty() }.thenBy { NUMBERED.containsMatchIn(it.name) }.thenBy { it.name.length }).first()
            val bk = Text.titleKey(best.name)
            val pretty = sorted.filter { Text.titleKey(it.name) == bk }.maxByOrNull { it.name.length }!!   // "Alien: Romulus" over "Alien Romulus"
            val years = LinkedHashMap<String, Int>(); for (v in sorted) if (v.year.isNotEmpty()) years[v.year] = (years[v.year] ?: 0) + 1
            return TitleCard(sorted[0], pretty.name, sorted[0].year.ifEmpty { years.maxByOrNull { it.value }?.key.orEmpty() }, sorted)
        }

        /* ---------- channels: "SWE| TV 6", "SWE| TV 6 HD" and "SWE| TV 6 HEVC" are one channel ---------- */
        private val SPARE = Regex("\\b(RAW|BACKUP|BKP|ALT)\\b", RegexOption.IGNORE_CASE)
        private fun score(c: Channel, rules: Rules): Double {
            val hevcFirst = rules.channelVersions == "hevc" || (rules.channelVersions == "auto" && rules.hevcDecoder)
            return c.tidy.picture * 10 + (if (c.tidy.hevc) (if (hevcFirst) 15 else -3) else 0) - (if (SPARE.containsMatchIn(c.name)) 1 else 0) - (if (c.source == 2) 100 else 0)
        }

        private fun channelCards(list: List<Channel>, rules: Rules): List<ChannelCard> {
            if (rules.channelVersions == "off") return list.filter { it.source == 1 }.map { ChannelCard(it, listOf(it), "") }
            val fam = LinkedHashMap<String, MutableList<Channel>>()
            for (c in list) if (c.tidy.base.isNotEmpty() && !c.isHeading) fam.getOrPut(c.cat + "|" + c.tidy.base) { ArrayList(2) }.let { l -> if (l.none { it.id == c.id }) l.add(c) }
            val first = HashMap<Channel, ChannelCard>()
            for ((key, l) in fam) {
                var v: List<Channel> = l
                if (l.size > 1) {
                    v = l.map { it to score(it, rules) }.sortedWith(compareByDescending<Pair<Channel, Double>> { it.second }.thenBy { it.first.number }).map { it.first }
                    val want = rules.channelPicks[key]?.let { id -> v.firstOrNull { it.id == id } }
                    if (want != null) v = listOf(want) + v.filter { it !== want }
                }
                first[v[0]] = ChannelCard(v[0], v, key)
            }
            return list.mapNotNull { first[it] ?: if (it.tidy.base.isEmpty() || it.isHeading) ChannelCard(it, listOf(it), "") else null }
        }
    }
}

/**
 * A second provider: its channels and films become extra versions of the same channels and films in your library,
 * to fall back on. What only it has isn't added. Its ids get "b:" in front, so they're played from it.
 */
object Backup {
    const val PREFIX = "b:"
    fun isBackup(id: String) = id.startsWith(PREFIX)
    fun rawId(id: String) = id.removePrefix(PREFIX)

    private val FRONT = Regex("^\\s*[\\[(]?([A-Za-z]{2,4})[\\])]?\\s*[|:\\-–]\\s*")
    private val COUNTRY = mapOf("SWE" to "se", "SV" to "se", "SE" to "se", "SVE" to "se", "DEN" to "dk", "DK" to "dk", "DA" to "dk", "NOR" to "no", "NO" to "no", "FIN" to "fi", "FI" to "fi", "UK" to "uk", "GB" to "uk", "ENG" to "uk", "USA" to "us", "US" to "us", "GER" to "de", "DE" to "de", "DEU" to "de", "FR" to "fr", "FRA" to "fr", "ES" to "es", "ESP" to "es", "IT" to "it", "ITA" to "it", "NL" to "nl", "PL" to "pl", "PT" to "pt", "TR" to "tr", "AR" to "ar")

    /** "SE: SVT1 HD" and "SWE| SVT 1 FHD" are both "se:svt1" */
    fun channelKey(c: Channel): String {
        val code = FRONT.find(c.name)?.groupValues?.get(1)
        val rest = if (code == null) c.tidy.base else c.tidy.base.removePrefix(code.lowercase() + " ")
        return (code?.let { COUNTRY[it.uppercase()] ?: it.lowercase() } ?: "") + ":" + rest.replace(" ", "")
    }

    /** Remembers what the first provider has, one item at a time, and then finds the second provider's versions of it. */
    class Joiner {
        private class Place(val cat: String, val number: Int, val base: String)
        private val live = HashMap<String, Place>(); private val films = HashMap<String, String>()
        fun has(c: Channel) { if (!c.isHeading) live.getOrPut(channelKey(c)) { Place(c.cat, c.number, c.tidy.base) } }
        fun has(f: Title) {
            if (f.tmdb.isNotEmpty()) films.getOrPut("t" + f.tmdb) { f.cat }
            val n = "n" + Text.titleKey(f.name) + "|"
            films.getOrPut(n + f.year) { f.cat }; films.getOrPut(n) { f.cat }
        }
        fun version(b: Channel): Channel? = live[channelKey(b)]?.let { a ->
            Channel(b.id, b.name, b.logo, a.cat, a.number, b.url, b.catchUp, b.catchUpDays, b.epgId, 2, ChannelName(a.base, b.tidy.picture, b.tidy.hevc)) }
        fun version(b: Title): Title? = ((if (b.tmdb.isEmpty()) null else films["t" + b.tmdb]) ?: films["n" + Text.titleKey(b.name) + "|" + b.year])?.let { cat ->
            Title(Kind.MOVIE, b.id, b.fullName, b.logo, cat, b.ext, b.url, rating = b.rating, tmdb = b.tmdb, adult = b.adult, source = 2, parsed = b.tidy) }
    }

    fun join(main: RawLibrary, channels: List<Channel>, movies: List<Title>): RawLibrary {
        val j = Joiner(); main.channels.forEach(j::has); main.movies.forEach(j::has)
        val moreLive = channels.mapNotNull(j::version); val moreFilms = movies.mapNotNull(j::version)
        return RawLibrary(main.fromPlaylist, main.savedAt, main.categories, main.channels + moreLive, main.movies + moreFilms, main.series)
    }
}
