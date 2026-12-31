package app.streamme.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** What a title's own details say. */
class Fact(val genres: List<String>, val year: Int = 0, val minutes: Int = 0, val director: String = "", val cast: String = "", val plot: String = "", val original: String = "") {
    /** directors and actors, ready to compare: "tom cruise" */
    val people: List<String> by lazy { "$director,$cast".split(',').map { Text.squeeze(Text.norm(it)).trim() }.filter { ' ' in it }.distinct() }
    /** what a search also looks through: the people, and the title in its own language */
    val names: List<String> by lazy { if (original.isEmpty()) people else people + Text.norm(original) }
}

/** The same genre in different languages has one name. */
object Genres {
    // (not \b: that one doesn't see the same letters on every Android version)
    private fun word(s: String) = Regex("(?<![\\p{L}\\p{N}])(?:$s)(?![\\p{L}\\p{N}])")
    private val LIST: List<Pair<String, Regex>> = listOf(
        "Action" to "action|akcija|akcio", "Adventure" to "adventure|aventyr|eventyr|abenteuer|aventure|aventura", "Comedy" to "comed(?:y|ie)|komedi|komodie|komedie|commedia|comedia|humor", "Drama" to "drama|dram",
        "Horror" to "horror|skrack|skrekk|gyser|terror|epouvante", "Thriller" to "thriller|spanning|spænding|suspense", "Crime" to "crime|krim|kriminal|deckare|krimi|policier", "Sci-Fi" to "sci-?fi|science[- ]fiction", "Fantasy" to "fantasy|fantasi|fantastique",
        "Mystery" to "myster(?:y|ies)|mysteri\\w*", "History" to "history|historical|histori\\w*", "Romance" to "romance|romantik|romantisk|romantic|romantique", "Family" to "family|familj|familie|famille|familia",
        "Kids" to "kids|children|barn|børn|kinder|enfants|ninos|cartoons?|tecknat", "Animation" to "animat\\w*|animerad|anime", "Documentary" to "documentar\\w*|dokument\\w*|docs?", "War" to "war|krig|krieg|guerre", "Western" to "western",
        "Music" to "music|musik|musical", "Christmas" to "christmas|jul|xmas|weihnacht\\w*|noel").map { (n, r) -> n to word(r) }
    val NAMES: List<String> = LIST.map { it.first }

    fun find(text: String): String { val s = Text.norm(text); return LIST.firstOrNull { it.second.containsMatchIn(s) }?.first.orEmpty() }
    fun of(value: Any?): List<String> = Text.genres(value).map { g -> find(g).ifEmpty { g.replaceFirstChar { it.uppercase() } } }.distinct()
}

/** Sound and picture, from a film's details when the provider fills them in: "4K", "HDR", "HEVC", "5.1", "Dolby Digital". */
object Tech {
    fun tags(info: Map<*, *>): List<String> {
        fun part(k: String): Map<*, *>? = when (val v = info[k]) { is Map<*, *> -> v; is List<*> -> v.firstOrNull() as? Map<*, *>; is String -> Json.parseOrNull(v) as? Map<*, *>; else -> null }?.takeIf { it.isNotEmpty() }
        val v = part("video"); val a = part("audio"); val out = ArrayList<String>()
        if (v != null) {
            val h = v.int("height"); if (h >= 1600) out.add("4K") else if (h >= 1000) out.add("1080p") else if (h >= 700) out.add("720p")
            if (v.str("codec_name").lowercase().let { "hevc" in it || "h265" in it }) out.add("HEVC")
            if (v.str("color_transfer").lowercase().let { "smpte2084" in it || "arib-std-b67" in it }) out.add("HDR")
        }
        if (a != null) {
            val n = a.int("channels"); if (n >= 8) out.add("7.1") else if (n >= 6) out.add("5.1")
            val c = a.str("codec_name").lowercase(); when { c == "eac3" -> out.add("Dolby Digital Plus"); c == "ac3" -> out.add("Dolby Digital"); "truehd" in c -> out.add("Dolby TrueHD"); "dts" in c -> out.add("DTS") }
        }
        return out
    }
}

/** Films' details, kept on the device. Series have theirs in the provider's list. */
class FactBook {
    private val map = ConcurrentHashMap<String, Fact>()
    /** goes up with everything it learns */
    @Volatile var version = 0; private set
    val size: Int get() = map.size

    private fun key(t: Title) = if (t.tmdb.isNotEmpty()) "t" + t.tmdb else t.key
    private val series = ConcurrentHashMap<String, Fact>()

    /** null: not known (yet) */
    fun of(card: TitleCard): Fact? {
        if (card.item.kind == Kind.SERIES) {
            val genre = card.pick { it.genre }
            if (genre.isNotEmpty()) return series.getOrPut(card.key) { Fact(Genres.of(genre), card.year.toIntOrNull() ?: 0, 0, card.pick { it.director }, card.pick { it.cast }, card.pick { it.plot }) }
        }
        for (v in card.versions) map[key(v)]?.let { return it }
        return null
    }

    fun learn(card: TitleCard, info: Map<*, *>) {
        fun names(v: String, n: Int) = v.split(',').map { it.trim() }.filter { it.isNotEmpty() && it.length < 40 }.take(n).joinToString(", ")
        fun text(v: Any?) = Text.listOf(v).joinToString(", ")
        val f = Fact(Genres.of(info["genre"]), listOf("releasedate", "release_date", "releaseDate").firstNotNullOfOrNull { info.str(it).take(4).toIntOrNull() } ?: 0,
            minutes(info.long("duration_secs"), info.str("duration")).takeIf { it > 0 } ?: info.int("episode_run_time"), names(text(info["director"]), 2), names(text(info["cast"]).ifEmpty { text(info["actors"]) }, 6),
            Text.squeeze(info.str("plot").ifEmpty { info.str("description") }).trim().take(260),
            listOf("o_name", "original_name", "original_title").firstNotNullOfOrNull { info.str(it).trim().ifEmpty { null } }.orEmpty().let { if (Text.titleKey(it) == Text.titleKey(card.name)) "" else it.take(120) })
        for (v in card.versions) map[key(v)] = f
        version++
    }
    private fun minutes(seconds: Long, text: String): Int {
        if (seconds > 0) return Math.round(seconds / 60.0).toInt()
        val p = text.split(':').map { it.trim().toIntOrNull() ?: return 0 }
        return when (p.size) { 3 -> p[0] * 60 + p[1]; 2 -> p[0] * 60 + p[1]; else -> 0 }.let { if (p.size == 2 && p[0] > 12) p[0] else it }
    }

    fun load(file: File) {
        if (!file.exists()) return
        try {
            DataInputStream(file.inputStream().buffered(64 * 1024)).use { i ->
                if (i.readInt() != MAGIC) return
                repeat(i.readInt()) { map.putIfAbsent(i.readUTF(), Fact(i.readUTF().let { if (it.isEmpty()) emptyList() else it.split('|') }, i.readInt(), i.readInt(), i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF())) }
            }
        } catch (_: IOException) {}
        version++
    }
    fun save(file: File) {
        val all = HashMap(map); val tmp = File(file.path + ".tmp"); file.parentFile?.mkdirs()
        try {
            DataOutputStream(tmp.outputStream().buffered(64 * 1024)).use { o ->
                o.writeInt(MAGIC); o.writeInt(all.size)
                for ((k, f) in all) { o.writeUTF(k); o.writeUTF(f.genres.joinToString("|")); o.writeInt(f.year); o.writeInt(f.minutes); o.writeUTF(f.director); o.writeUTF(f.cast); o.writeUTF(f.plot); o.writeUTF(f.original) }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (_: IOException) {} finally { tmp.delete() }
    }
    private companion object { const val MAGIC = 0x534D4631 }
}

/** The library seen by genre, people and film series: what Home, the filters, a title's page and Ask StreamMe look things up in. */
class Catalog(val library: Library, val book: FactBook) {
    fun fact(c: TitleCard): Fact? = book.of(c)
    fun year(c: TitleCard): Int = c.year.toIntOrNull() ?: fact(c)?.year ?: 0
    val all: List<TitleCard> by lazy { library.movies + library.series }

    /* ---------- genres ---------- */
    private val categoryGenre = ConcurrentHashMap<String, String>()
    fun genreOfCategory(kind: Kind, id: String): String = categoryGenre.getOrPut(kind.id + ":" + id) { Genres.find(library.categoryName(kind, id)) }
    /** a title's own genres; with [guess], while they aren't known yet, its category's */
    fun genres(c: TitleCard, guess: Boolean = false): Set<String> {
        fact(c)?.let { return it.genres.toSet() }
        return if (!guess) emptySet() else c.versions.mapNotNull { v -> genreOfCategory(v.kind, v.cat).ifEmpty { null } }.toSet()
    }
    /** the genres to pick from, the most common first; the usual ones too while little is known */
    fun genreChoices(kind: Kind): List<String> {
        val n = HashMap<String, Int>(); for (c in library.titles(kind)) for (g in genres(c)) n[g] = (n[g] ?: 0) + 1
        val l = n.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.take(18).map { it.key }.toMutableList()
        for (g in Genres.NAMES) if (l.size < 18 && g !in l && g != "Christmas" && g != "Kids") l.add(g)
        return l
    }
    /** "Comedy", from all the categories that are comedy */
    fun genreRows(kind: Kind): List<Pair<String, List<TitleCard>>> = library.categories[kind].orEmpty().groupBy { genreOfCategory(kind, it.id) }.filterKeys { it.isNotEmpty() }
        .map { (g, cats) -> g to cats.flatMap { library.titlesIn(kind, it.id) }.distinct().let { l -> if (library.hasDates) l.sortedByDescending { it.item.added } else l } }.filter { it.second.size >= 4 }.sortedByDescending { it.second.size }

    /* ---------- people ---------- */
    private class People(val titles: Map<String, Int>, val surnames: Map<String, Triple<String, Int, Int>>, val at: Int)
    private var people: People? = null
    private fun people(): People {
        people?.takeIf { it.at == book.version }?.let { return it }
        val at = book.version; val n = HashMap<String, Int>(); for (c in all) fact(c)?.people?.forEach { n[it] = (n[it] ?: 0) + 1 }
        val last = HashMap<String, Triple<String, Int, Int>>()
        for ((name, k) in n) { val s = name.substringAfterLast(' '); if (s.length < 4) continue; val o = last[s]; last[s] = if (o == null || k > o.second) Triple(name, k, (o?.third ?: 0) + k) else o.copy(third = o.third + k) }
        return People(n, last, at).also { people = it }
    }
    class Person(val name: String, val said: String)
    private val AFTER = Regex("\\b(?:by|with|starring|featuring|directed by)\\s+([\\p{L}\\p{N}'-]{4,})(?![\\p{L}\\p{N}])|\\b([\\p{L}\\p{N}'-]{4,}?)(?:'s)?\\s+(?:films?|movies?|series)\\b")
    /** "tom cruise" in a piece of text; a surname alone only after "by"/"with" or before "films", when one person has most of that name's titles */
    fun personIn(text: String): Person? {
        val p = people(); val words = text.trim().split(' ')
        for (n in 3 downTo 2) for (i in 0..words.size - n) { val name = words.subList(i, i + n).joinToString(" "); if (name in p.titles) return Person(name, name) }
        val w = AFTER.find(text)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } } ?: return null
        val s = p.surnames[w] ?: return null
        return if (s.second >= 3 && s.second >= s.third * .7) Person(s.first, w) else null
    }
    fun isDirector(name: String): Boolean { var d = 0; var c = 0; for (x in all) { val f = fact(x) ?: continue; if (name in Text.norm(f.director)) d++ else if (name in Text.norm(f.cast)) c++ }; return d > c }

    /** "More with Tom Cruise": the director and cast, each with the other titles they're in */
    fun moreWith(card: TitleCard, director: String, cast: String): List<Pair<String, List<TitleCard>>> {
        val names = (director.split(',').take(1) + cast.split(',')).map { it.trim() }.filter { n -> n.length in 4..40 && n.split(' ').size in 2..4 && n.all { it.isLetter() || it in " .'-" } }.distinct().take(5)
        val used = hashSetOf(card); val out = ArrayList<Pair<String, List<TitleCard>>>()
        for (n in names) {
            val q = Text.norm(n)
            val l = library.titles(card.item.kind).filter { it !in used && (q in it.item.search || fact(it)?.people?.contains(q) == true) }.take(18)
            if (l.size >= 2) { out.add(n to l); used.addAll(l) }
            if (out.size == 2) break
        }
        return out
    }

    /* ---------- film series: "Alien", "Alien 2: Aliens", "Alien: Covenant" ---------- */
    private val series: Map<String, Set<TitleCard>> by lazy {
        val m = HashMap<String, LinkedHashSet<TitleCard>>()
        for (c in all) for (v in c.versions) { val k = v.kind.id; franchise(v.name).let { if (it.isNotEmpty()) m.getOrPut("$k:$it") { LinkedHashSet() }.add(c) }; m.getOrPut("$k=" + Text.titleKey(v.name)) { LinkedHashSet() }.add(c) }
        m
    }
    fun collection(card: TitleCard): List<TitleCard> {
        val k = card.item.kind.id
        val keys = card.versions.map { franchise(it.name) }.filter { it.isNotEmpty() }.toMutableSet()
        if (keys.isEmpty()) Text.titleKey(card.name).let { if ("$k:$it" in series) keys.add(it) }
        val l = keys.flatMap { series["$k:$it"].orEmpty() + series["$k=$it"].orEmpty() }.distinct().filter { !it.item.tidy.musicVideo }
        return if (l.size < 3) emptyList() else l.sortedWith(compareBy({ year(it).let { y -> if (y == 0) 9999 else y } }, { it.name }))
    }
    fun collectionName(card: TitleCard): String { for (v in card.versions) if (franchise(v.name).isNotEmpty()) return FRANCHISE.find(squared(v.name))!!.groupValues[1].trim(); return card.name }

    /* ---------- titles like this one ---------- */
    fun alike(card: TitleCard): List<TitleCard> {
        val kind = card.item.kind; val coll = collection(card).toHashSet(); val mine = genres(card); val y = year(card); val seed = card.item.id
        val out = ArrayList<Pair<Double, TitleCard>>()
        for (x in library.titles(kind)) {
            if (x === card || x in coll || x.item.tidy.cam) continue
            val own = fact(x)?.genres.orEmpty(); val cat = genreOfCategory(kind, x.item.cat); var s = 0.0
            if (own.isNotEmpty() && mine.isNotEmpty()) { val n = own.count { it in mine }; if (n == 0) continue; s += n * 3 - (own.size - n) * .3 + if (n == mine.size) 1 else 0 }
            else if (cat.isNotEmpty() && cat in mine) s += 2.5
            else if (x.item.cat == card.item.cat) s += if (mine.isEmpty()) 1.0 else .4
            else continue
            val xy = year(x); if (y > 0 && xy > 0) { val d = Math.abs(y - xy); s += if (d <= 3) 1.0 else if (d <= 10) .4 else 0.0 }
            s += x.rating / 8 + Text.hash(seed + ":" + x.item.id) % 100 / 70.0   // a little variety, the same each time for this title
            out.add(s to x)
        }
        return out.sortedByDescending { it.first }.take(18).map { it.second }
    }

    /* ---------- streaming services ---------- */
    fun service(c: TitleCard): String = c.versions.firstNotNullOfOrNull { it.tidy.service.ifEmpty { null } }.orEmpty()
    fun services(kind: Kind): List<String> = library.titles(kind).map { service(it) }.filter { it.isNotEmpty() }.distinct().sorted()
    fun serviceRows(): List<Pair<String, List<TitleCard>>> = all.filter { it.pick { v -> v.logo }.isNotEmpty() }.groupBy { service(it) }.filter { it.key.isNotEmpty() && it.value.size >= 8 }.entries.sortedByDescending { it.value.size }.take(4)
        .map { (s, l) -> s to l.sortedByDescending { it.item.added }.take(30) }

    /** something well rated that you haven't seen, leaning towards the genres you watch most */
    fun surprise(from: List<TitleCard>, watched: List<TitleCard>, seen: (TitleCard) -> Boolean, random: java.util.Random = java.util.Random()): TitleCard? {
        val liked = watched.take(40).flatMap { genres(it) }.toSet()
        var pool = from.filter { it.pick { v -> v.logo }.isNotEmpty() && !it.item.tidy.cam && !seen(it) && (if (it.rating > 0) it.rating else 7.0) >= 6 }
        pool.filter { c -> genres(c).any { it in liked } }.let { if (it.size > 20) pool = it }
        return if (pool.isEmpty()) null else pool[random.nextInt(pool.size)]
    }

    companion object {
        private val FRANCHISE = Regex("^(.{3,40}?)(?:\\s*:\\s|\\s+[-–]\\s+|\\s+(?:\\d{1,2}|II|III|IV|V|VI|VII)(?=$|[\\s:]))")
        private val ARTICLES = setOf("the", "a", "an", "my", "la", "le", "el", "der", "die", "das", "den", "det")
        private fun squared(n: String) = n.replace("²", " 2").replace("³", " 3")
        fun franchise(name: String): String {
            val k = Text.titleKey(FRANCHISE.find(squared(name))?.groupValues?.get(1) ?: return "")
            return if (k.replace(" ", "").length >= 4 && k !in ARTICLES) k else ""
        }
    }
}

/** What the filters above films and series are set to. */
data class Filter(
    val genres: Set<String> = emptySet(), val notGenres: Set<String> = emptySet(), val from: Int = 0, val to: Int = 0,
    /** "short" (under 90 min), "mid" or "long" (over 2 h) */
    val length: String = "", val person: String = "",
    /** "sv", "sv-dub", "sv-sub", "nordic" or "en" */
    val language: String = "", val fourK: Boolean = false, val rating: Int = 0, val service: String = "", val unseen: Boolean = false,
) {
    val count: Int get() = listOf(genres.isNotEmpty(), notGenres.isNotEmpty(), from > 0 || to > 0, length.isNotEmpty(), person.isNotEmpty(), language.isNotEmpty(), fourK, rating > 0, service.isNotEmpty(), unseen).count { it }
    /** these need a film's own details, which are looked up little by little */
    val needsDetails: Boolean get() = genres.isNotEmpty() || notGenres.isNotEmpty() || from > 0 || to > 0 || length.isNotEmpty() || person.isNotEmpty()

    fun fits(c: TitleCard, cat: Catalog, seen: (TitleCard) -> Boolean): Boolean {
        if (genres.isNotEmpty() || notGenres.isNotEmpty()) { val g = cat.genres(c); if (!g.containsAll(genres) || notGenres.any { it in g }) return false }
        if (language.isNotEmpty() && c.versions.none { Library.languageFits(it, language) }) return false
        if (fourK && c.versions.none { "4K" in it.tidy.quality }) return false
        if (from > 0 || to > 0) { val y = cat.year(c); if (y == 0 || y < from || (to > 0 && y > to)) return false }
        if (length.isNotEmpty()) { val m = cat.fact(c)?.minutes ?: 0; if (m == 0 || (when (length) { "short" -> m >= 90; "long" -> m <= 120; else -> m < 90 || m > 120 })) return false }
        if (person.trim().length >= 3) { val q = Text.squeeze(Text.norm(person)).trim(); if (cat.fact(c)?.people.orEmpty().none { q in it }) return false }
        if (rating > 0 && c.rating < rating) return false
        if (service.isNotEmpty() && c.versions.none { it.tidy.service == service }) return false
        return !(unseen && seen(c))
    }
}
