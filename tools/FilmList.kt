import app.streamme.core.Genres
import app.streamme.core.Text
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPOutputStream

/**
 * Makes the film list that StreamMe downloads: genres, year, length, director, actors and subjects of the films that
 * Wikidata knows. Wikidata's data is free for everyone (CC0). Runs on GitHub, see .github/workflows/film-list.yml.
 *
 * One film a line, the best known first, with tabs between:
 * TMDB id, how known it is, year, minutes, genres (a letter each: A is the first name on the first line), director, actors, subjects, titles (as [Text.titleKey] makes them, with | between)
 */
private const val SERVER = "https://qlever.dev/api/wikidata"
private const val PREFIX = "PREFIX wdt: <http://www.wikidata.org/prop/direct/> PREFIX wd: <http://www.wikidata.org/entity/> PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#> PREFIX skos: <http://www.w3.org/2004/02/skos/core#> PREFIX wikibase: <http://wikiba.se/ontology#> "

private fun unescape(s: String): String {
    if ('\\' !in s) return s
    val b = StringBuilder(); var i = 0
    while (i < s.length) { val c = s[i++]; if (c != '\\' || i >= s.length) { b.append(c); continue }
        when (val e = s[i++]) { 't', 'n', 'r' -> b.append(' '); 'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }; else -> b.append(e) } }
    return b.toString()
}
/** "Q123" for an entity, the text for a text, the number for a number */
private fun value(s: String): String = when { s.startsWith("<") -> s.substringAfterLast('/').dropLast(1); s.startsWith("\"") -> unescape(s.substring(1, s.lastIndexOf('"'))); else -> s }

private fun ask(what: String, query: String, atLeast: Int): List<List<String>> {
    var last: Exception? = null
    repeat(4) { n ->
        try {
            val c = URL(SERVER).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 30_000; c.readTimeout = 300_000
            c.setRequestProperty("User-Agent", "StreamMe film list (https://github.com/Xebilon/Streamme-androidpure)"); c.setRequestProperty("Accept", "text/tab-separated-values"); c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(("query=" + URLEncoder.encode(PREFIX + query, "UTF-8")).toByteArray()) }
            if (c.responseCode != 200) throw java.io.IOException("$what: ${c.responseCode} ${c.errorStream?.readBytes()?.decodeToString()?.take(300)}")
            val l = c.inputStream.bufferedReader().useLines { all -> all.drop(1).filter { it.isNotEmpty() }.map { line -> line.split('\t').map(::value) }.toList() }
            println("$what: ${l.size}"); if (l.size < atLeast) throw java.io.IOException("$what: only ${l.size}, expected $atLeast"); return l
        } catch (e: Exception) { last = e; println(e); Thread.sleep(20_000L * (n + 1)) }
    }
    throw last!!
}

/** what the names of Wikidata's kinds of film say, besides the words the app knows itself */
private val MORE = listOf(
    "Horror" to "slasher|zombie|vampire|ghost|splatter|monster|haunted", "Crime" to "noir|neo-noir|detective|gangster|mafia|heist|police|whodunit|prison|trial", "Mystery" to "whodunit|detective", "Thriller" to "spy|giallo",
    "Comedy" to "parody|satire|satirical|slapstick|farce|mockumentary|stand-up|comic", "Drama" to "melodrama|docudrama|tragedy|tearjerker|coming-of-age", "Action" to "martial arts|superhero|disaster|swashbuckler|kung fu|wuxia|samurai",
    "Adventure" to "pirate|swashbuckler|treasure", "Fantasy" to "fairy tale|sword and sorcery|magic", "Sci-Fi" to "dystopian|post-apocalyptic|cyberpunk|kaiju|space opera|time[- ]travel", "Family" to "children's|fairy tale", "History" to "period|epic|peplum|sword-and-sandal",
    "Documentary" to "nature", "Music" to "concert|dance|opera", "Animation" to "cartoon|anime", "Romance" to "love story").map { (g, r) -> g to Regex("(?<![a-z])(?:$r)(?![a-z])") }
private fun genresOf(label: String): List<String> { val s = Text.norm(label); return (Genres.all(s) + MORE.filter { it.second.containsMatchIn(s) }.map { it.first }).distinct() - "Kids" }

fun main(args: Array<String>) {
    val out = File(args[0]); out.mkdirs()
    class Film(val tmdb: String) { var fame = 0; var year = 0; var minutes = 0; val genres = LinkedHashSet<String>(); val directors = ArrayList<String>(); val cast = ArrayList<Pair<Int, String>>(); val about = ArrayList<Pair<Int, String>>(); val titles = LinkedHashSet<String>(); var adult = false }
    val f = HashMap<String, Film>()
    for ((q, t) in ask("films", "SELECT ?f ?t WHERE { ?f wdt:P4947 ?t }", 250_000)) if (t.all { it in '0'..'9' }) f[q] = Film(t)
    for ((q, n) in ask("known", "SELECT ?f ?n WHERE { ?f wdt:P4947 ?t . ?f wikibase:sitelinks ?n }", 250_000)) f[q]?.fame = n.toInt()
    // both its genres and what kind of thing it is ("animated feature film")
    val kinds = ask("kinds", "SELECT DISTINCT ?g ?l WHERE { ?f wdt:P4947 ?t . ?f (wdt:P136|wdt:P31) ?g . ?g rdfs:label ?l . FILTER(LANG(?l)=\"en\") }", 800).associate { it[0] to it[1] }
    val genre = kinds.mapValues { genresOf(it.value) }; val adult = kinds.filterValues { l -> Text.norm(l).let { "porn" in it || "hentai" in it || "sex film" in it || "pink film" in it } }.keys
    for ((q, g) in ask("genres", "SELECT ?f ?g WHERE { ?f wdt:P4947 ?t . ?f wdt:P136 ?g }", 250_000)) f[q]?.let { it.genres += genre[g].orEmpty(); if (g in adult) it.adult = true }
    for ((q, g) in ask("sorts", "SELECT ?f ?g WHERE { ?f wdt:P4947 ?t . ?f wdt:P31 ?g }", 250_000)) f[q]?.let { it.genres += genre[g].orEmpty(); if (g in adult) it.adult = true }
    for ((q, y) in ask("years", "SELECT ?f (MIN(YEAR(?d)) AS ?y) WHERE { ?f wdt:P4947 ?t . ?f wdt:P577 ?d } GROUP BY ?f", 200_000)) f[q]?.year = y.toIntOrNull()?.takeIf { it in 1880..2100 } ?: 0
    for ((q, m) in ask("lengths", "SELECT ?f ?m WHERE { ?f wdt:P4947 ?t . ?f wdt:P2047 ?m }", 120_000)) f[q]?.let { x -> val n = m.toDoubleOrNull()?.toInt() ?: 0; if (n in 1..900 && (x.minutes == 0 || n < x.minutes)) x.minutes = n }
    val names = HashMap<String, String>(); for ((p, l) in ask("people", "SELECT DISTINCT ?p ?l WHERE { ?f wdt:P4947 ?t . ?f (wdt:P161|wdt:P57) ?p . ?p rdfs:label ?l . FILTER(LANG(?l)=\"en\" || LANG(?l)=\"mul\") }", 200_000)) if (l.length < 40 && ',' !in l) names[p] = l.trim()
    for ((q, p) in ask("directors", "SELECT ?f ?p WHERE { ?f wdt:P4947 ?t . ?f wdt:P57 ?p }", 200_000)) names[p]?.let { f[q]?.directors?.add(it) }
    // the best known first; who acts a lot counts more than who is famous for something else ("Forrest Gump" has John Lennon in old pictures)
    val acts = ask("actors", "SELECT ?f ?p ?n WHERE { ?f wdt:P4947 ?t . ?f wdt:P161 ?p . ?p wikibase:sitelinks ?n }", 900_000); val often = HashMap<String, Int>(); for (x in acts) often[x[1]] = (often[x[1]] ?: 0) + 1
    for ((q, p, n) in acts) names[p]?.let { f[q]?.cast?.add((minOf(often.getValue(p), 40) * Math.log(2.0 + n.toInt()) * 100).toInt() to it) }
    for ((q, p, l, n) in ask("subjects", "SELECT ?f ?s ?l ?n WHERE { ?f wdt:P4947 ?t . ?f (wdt:P921|wdt:P840) ?s . ?s rdfs:label ?l . ?s wikibase:sitelinks ?n . FILTER(LANG(?l)=\"en\") }", 20_000)) if (p.isNotEmpty() && l.length < 40) f[q]?.about?.add(n.toInt() to l.replace(",", ""))
    for ((q, l) in ask("original titles", "SELECT ?f ?l WHERE { ?f wdt:P4947 ?t . ?f wdt:P1476 ?l }", 150_000)) f[q]?.titles?.add(Text.titleKey(l))
    for ((q, l) in ask("titles", "SELECT ?f ?l WHERE { ?f wdt:P4947 ?t . ?f rdfs:label ?l . FILTER(LANG(?l) IN (\"en\",\"mul\",\"sv\",\"da\",\"nb\",\"de\",\"fr\",\"es\",\"it\")) }", 600_000)) f[q]?.titles?.add(Text.titleKey(l.replace(Regex("\\s*\\((?:\\d{4} )?[a-zA-ZåäöÅÄÖ]*\\s?(?:film|movie|\\d{4})[^)]*\\)$"), "")))
    for ((q, l) in ask("other titles", "SELECT ?f ?l WHERE { ?f wdt:P4947 ?t . ?f skos:altLabel ?l . FILTER(LANG(?l) IN (\"en\",\"sv\")) }", 50_000)) f[q]?.let { if (it.fame >= 12 && it.titles.size < 14) it.titles.add(Text.titleKey(l)) }

    val all = f.values.filter { !it.adult && (it.genres.isNotEmpty() || it.directors.isNotEmpty() || it.cast.isNotEmpty() || it.minutes > 0) }.sortedByDescending { it.fame }
    val g = Genres.NAMES; val stamp = System.currentTimeMillis(); val gz = File(out, "films.gz")
    GZIPOutputStream(gz.outputStream().buffered(), 1 shl 16).bufferedWriter().use { w ->
        w.write("StreamMe films\t1\t$stamp\t${all.size}\t${g.joinToString(",")}\n")
        for (x in all) w.write(listOf(x.tmdb, x.fame.toString(), x.year.toString(), x.minutes.toString(), x.genres.take(6).map { 'A' + g.indexOf(it) }.joinToString(""),
            x.directors.distinct().take(2).joinToString(", "), x.cast.sortedByDescending { it.first }.map { it.second }.distinct().take(8).joinToString(", "), x.about.sortedByDescending { it.first }.map { it.second }.distinct().take(6).joinToString(", "),
            x.titles.filter { it.isNotEmpty() && it.length < 80 }.joinToString("|")).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') } + "\n")
    }
    File(out, "films.json").writeText("{\"version\":1,\"at\":$stamp,\"films\":${all.size},\"bytes\":${gz.length()}}\n")
    println("films ${all.size}, ${gz.length() / 1000} kB; genre ${all.count { it.genres.isNotEmpty() }}, year ${all.count { it.year > 0 }}, length ${all.count { it.minutes > 0 }}, actors ${all.count { it.cast.isNotEmpty() }}, subjects ${all.count { it.about.isNotEmpty() }}")
    for (x in all.take(3) + all[20_000] + all[150_000]) println(listOf(x.tmdb, x.fame, x.year, x.minutes, x.genres, x.directors, x.cast.size, x.about, x.titles))
    println("kinds without a genre: " + kinds.filterKeys { genre[it].isNullOrEmpty() }.values.take(150))
    if (all.size < 200_000 || gz.length() !in 4_000_000..40_000_000) throw IllegalStateException("The list doesn't look right, so the old one stays")
}
