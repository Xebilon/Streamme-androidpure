package app.streamme.core

import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.util.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Filters, Ask StreamMe, film series, people and your own guide. */
class FindingTest {
    private val cats = mapOf(Kind.LIVE to listOf(Category("1", "SE | Sport")), Kind.MOVIE to listOf(Category("5", "EN | Drama"), Category("6", "SE | Komedi"), Category("7", "EN | New")), Kind.SERIES to listOf(Category("9", "Series")))
    private fun film(id: Int, name: String, cat: String = "7", rating: Double = 7.0, added: Long = id.toLong()) = Title(Kind.MOVIE, "$id", name, "http://p/$id.jpg", cat, "mkv", rating = rating, added = added)
    private val films = listOf(film(1, "Alien (1979)", rating = 8.5), film(2, "Aliens (1986)", rating = 8.4), film(3, "Alien 3 (1992)", rating = 6.4), film(4, "Alien: Covenant (2017)", rating = 6.4), film(5, "Blade Runner (1982)", rating = 8.1),
        film(6, "SE - Sällskapsresan (1980)", "6", 7.9), film(7, "Jaws (1975)", rating = 8.0), film(8, "Notting Hill (1999)", "5", 7.2), film(9, "NF - The Irishman (2019)", rating = 7.8), film(10, "SE-4K - Dune (2021) (Svenskt Tal)", rating = 8.0))
    private val shows = listOf(Title(Kind.SERIES, "1", "Friends", "http://p/f.jpg", "9", rating = 8.9, year = "1994", genre = "Comedy, Romance", cast = "Jennifer Aniston, Matt LeBlanc", director = "David Crane"),
        Title(Kind.SERIES, "2", "The Wire", "http://p/w.jpg", "9", rating = 9.3, year = "2002", genre = "Crime & Drama", cast = "Dominic West", director = "David Simon"))
    private val lib = Library.build(RawLibrary(false, 0, cats, emptyList(), films, shows))
    private val book = FactBook().apply {
        fun learn(id: Int, genre: String, year: String, min: Int, director: String, cast: String, plot: String = "") = learn(lib.title("movie:$id")!!, mapOf("genre" to genre, "releasedate" to "$year-05-05", "duration_secs" to min * 60, "director" to director, "cast" to cast, "plot" to plot))
        learn(1, "Horror, Science Fiction", "1979", 117, "Ridley Scott", "Sigourney Weaver, Tom Skerritt", "A crew finds a strange ship."); learn(2, "Action, Sci-Fi", "1986", 137, "James Cameron", "Sigourney Weaver, Michael Biehn"); learn(3, "Sci-Fi / Horror", "1992", 114, "David Fincher", "Sigourney Weaver")
        learn(5, "Sci-Fi, Thriller", "1982", 117, "Ridley Scott", "Harrison Ford"); learn(7, "Thriller", "1975", 124, "Steven Spielberg", "Roy Scheider", "A giant shark attacks a beach town."); learn(8, "Komedi, Romantik", "1999", 89, "Roger Michell", "Julia Roberts, Hugh Grant")
    }
    private val cat = Catalog(lib, book); private val seen = setOf("movie:5"); private val ask = Ask(cat, { it.key in seen }, 2026)
    private fun say(vararg t: String): Ask.Answer { var before: Wish? = null; var a: Ask.Answer? = null; for (x in t) { a = ask.answer(ask.hear(x, before)); before = a.wish ?: before }; return a!! }
    private fun Ask.Answer.names() = titles.map { it.name }

    @Test fun genresHaveOneName() { assertEquals(listOf("Comedy", "Romance"), Genres.of("Komedi, Romantik")); assertEquals(listOf("Sci-Fi", "Fantasy"), Genres.of("Sci-Fi & Fantasy")); assertEquals("Adventure", Genres.find("SE | ÄVENTYR")); assertEquals("", Genres.find("Software")) }

    @Test fun filmSeriesAreInOrder() {
        assertEquals(listOf("Alien", "Alien 3", "Alien: Covenant"), cat.collection(lib.title("movie:1")!!).map { it.name })
        assertEquals(listOf(1979, 1992, 2017), cat.collection(lib.title("movie:4")!!).map { cat.year(it) }); assertEquals("Alien", cat.collectionName(lib.title("movie:4")!!)); assertTrue(cat.collection(lib.title("movie:7")!!).isEmpty())
    }

    @Test fun filters() {
        fun f(x: Filter, k: Kind = Kind.MOVIE) = lib.titles(k).filter { x.fits(it, cat) { c -> c.key in seen } }.map { it.name }.toSet()
        assertEquals(setOf("Alien", "Alien 3"), f(Filter(genres = setOf("Sci-Fi", "Horror")))); assertEquals(setOf("Aliens", "Blade Runner"), f(Filter(genres = setOf("Sci-Fi"), notGenres = setOf("Horror"))))
        assertEquals(setOf("Blade Runner", "Aliens", "Sällskapsresan"), f(Filter(from = 1980, to = 1989))); assertEquals(setOf("Notting Hill"), f(Filter(length = "short"))); assertEquals(setOf("Alien", "Blade Runner"), f(Filter(person = "ridley")))
        assertEquals(setOf("Dune"), f(Filter(language = "sv-dub", fourK = true))); assertEquals(setOf("The Irishman"), f(Filter(service = "Netflix"))); assertFalse("Blade Runner" in f(Filter(unseen = true))); assertEquals(setOf("Friends"), f(Filter(genres = setOf("Comedy")), Kind.SERIES))
        assertEquals(2, Filter(rating = 7, unseen = true).count); assertTrue(Filter(length = "mid").needsDetails); assertFalse(Filter(rating = 7).needsDetails)
    }

    @Test fun peopleAreFound() {
        val more = cat.moreWith(lib.title("movie:1")!!, "Ridley Scott", "Sigourney Weaver, Tom Skerritt")
        assertEquals(listOf("Sigourney Weaver"), more.map { it.first }); assertEquals(2, more[0].second.size)   // one other Ridley Scott film isn't a row
        val r = Search.run(lib, "sigourney") { book.of(it) }; assertEquals(3, r.movies.size); assertEquals(1, Search.run(lib, "aniston").series.size)
    }

    /** names of several words, also when one of them is a genre, or somebody's surname */
    @Test fun askKnowsNamesOfSeveralWords() {
        var n = 0; fun f(name: String) = Title(Kind.MOVIE, "${++n}", name, "http://p/$n.jpg", "7", rating = 7.0, added = n.toLong())
        val hp = listOf("Harry Potter and the Philosopher's Stone (2001)", "Harry Potter and the Goblet of Fire (2005)"); val sw = listOf("Star Wars: Episode IV - A New Hope (1977)", "Star Wars: The Last Jedi (2017)")
        val l = Library.build(RawLibrary(false, 0, cats, emptyList(), (hp + sw + listOf("Platoon (1986)", "Orlando (1992)", "Yes (2004)", "Ginger & Rosa (2012)", "Dirty Harry (1971)", "The Lord of the Rings: The Two Towers (2002)", "Spider-Man: No Way Home (2021)", "Toy Story (1995)", "Forrest Gump (1994)", "Tom Hanks: A Life (2020)", "Cast Away (2000)", "Love Story (1970)", "Before Sunrise (1995)", "Captain America: Civil War (2016)", "Good Will Hunting (1997)", "Manhattan (1979)")).map(::f),
            listOf(Title(Kind.SERIES, "90", "Star Wars: Andor", "http://p/a.jpg", "9", rating = 8.4, year = "2022"))))
        val b = FactBook(); fun learn(name: String, genre: String, director: String, cast: String = "", plot: String = "") = b.learn(l.movies.first { it.name.startsWith(name) }, mapOf("genre" to genre, "director" to director, "cast" to cast, "plot" to plot))
        for (x in listOf("Orlando", "Yes", "Ginger")) learn(x, "Drama", "Sally Potter"); learn("Platoon", "War", "Oliver Stone"); learn("Forrest", "Drama", "Robert Zemeckis", "Tom Hanks"); learn("Cast Away", "Drama", "Robert Zemeckis", "Tom Hanks"); learn("Star Wars: The", "Action, Sci-Fi", "Rian Johnson"); learn("Before", "Romance", "Richard Linklater"); learn("Manhattan", "Comedy", "Woody Allen", plot = "A writer in New York.")
        val a = Ask(Catalog(l, b), { false }, 2026)
        fun say(vararg t: String): List<String> { var w: Wish? = null; var r: Ask.Answer? = null; for (x in t) { r = a.answer(a.hear(x, w)); w = r.wish ?: w }; return r!!.titles.map { it.name } }
        for (q in listOf("Harry Potter", "harry potter films", "the Harry Potter movies", "show me Harry Potter", "I want to watch harry potter", "films about Harry Potter")) assertEquals(q, 2, say(q).count { it.startsWith("Harry Potter") }.also { c -> assertEquals(q, c, say(q).size) })
        assertEquals(3, say("Star Wars").size); assertTrue(say("star wars").all { it.startsWith("Star Wars") }); assertEquals(2, say("Star Wars movies").size); assertEquals(listOf("Star Wars: Andor"), say("star wars", "only series")); assertEquals(1, say("star wars from the 70s").size); assertEquals(3, say("something funny", "Star Wars").size)
        for (q in listOf("lord of the rings", "spider man", "spider-man films", "toy story", "good will hunting", "show me lord of the rings")) assertEquals(q, 1, say(q).size)
        // these are still what they were
        assertEquals(setOf("Forrest Gump", "Cast Away"), say("with Tom Hanks").toSet()); assertEquals(3, say("films by Potter").size); assertEquals(3, say("Potter films").size); assertEquals(listOf("Platoon"), say("war films")); assertEquals(listOf("Platoon"), say("star wars", "a good war film instead of that"))
        assertEquals(listOf("Before Sunrise"), say("a love story")); assertEquals(listOf("Manhattan"), say("films set in New York")); assertTrue(a.hear("a good film under two hours", null).wish.let { it.people.isEmpty() && it.name.isEmpty() && it.length == "max2" })
        assertTrue(a.answer(a.hear("star wars", null)).text, a.answer(a.hear("star wars", null)).text == "Here are 3 titles for “Star Wars”.")
    }

    @Test fun askUnderstands() {
        assertEquals(setOf("Notting Hill", "Friends", "Sällskapsresan"), say("something funny").names().toSet())
        assertEquals(listOf("Notting Hill"), say("a funny film from the 90s").names()); assertTrue(say("a funny film from the 90s").text.contains("comedy film from the 1990s"))
        assertEquals(setOf("Alien", "Blade Runner"), say("films by Ridley Scott").names().toSet()); assertTrue(say("films by ridley scott").text.contains("by Ridley Scott"))
        assertEquals(setOf("Aliens", "Alien 3", "Alien"), say("with Sigourney Weaver").names().toSet())
        assertEquals(listOf("Jaws"), say("films about sharks").names()); assertEquals(listOf("Jaws"), say("sharks").names())
        assertEquals(setOf("Blade Runner"), say("thrillers between 1980 and 1995").names().toSet()); assertEquals(listOf("Notting Hill"), say("short comedies").names())
        assertEquals(setOf("Dune", "Sällskapsresan"), say("swedish films").names().toSet()); assertEquals("The Wire", say("top rated series").names().first())
        val like = say("films like Alien").names(); assertEquals("Alien 3", like.first()); assertFalse("Alien" in like); assertTrue("Blade Runner" in like)
        assertTrue(say("blorp zzyx").titles.isEmpty()); assertTrue(say("blorp zzyx").text.startsWith("I didn’t catch"))
    }
    @Test fun askIsNarrowedDown() {
        assertEquals(listOf("Friends"), say("something funny", "only series").names()); assertEquals(setOf("Aliens", "Blade Runner"), say("sci-fi films", "not scary").names().toSet() - "Dune")
        assertFalse("Blade Runner" in say("sci-fi films", "ones I haven't seen").names()); assertEquals(1990 to 1999, ask.hear("newer", Wish(from = 1980, to = 1989)).wish.let { it.from to it.to })
        assertEquals(1, ask.hear("something else", Wish(genres = listOf("Comedy"))).wish.page)
    }

    @Test fun surpriseIsWellRatedAndUnseen() { val r = Random(1); repeat(50) { val c = cat.surprise(lib.movies, listOf(lib.title("movie:1")!!), { it.key in seen }, r)!!; assertTrue(c.rating >= 6 && c.key != "movie:5") }; assertNull(cat.surprise(lib.movies, emptyList(), { true })) }

    @Test fun detailsAreKept() {
        val f = File.createTempFile("facts", ".bin"); book.save(f); val b = FactBook(); b.load(f); assertEquals(book.size, b.size)
        val x = b.of(lib.title("movie:8")!!)!!; assertEquals(listOf("Comedy", "Romance"), x.genres); assertEquals(89, x.minutes); assertEquals(listOf("roger michell", "julia roberts", "hugh grant"), x.people); f.writeText("x"); FactBook().load(f); f.delete()
    }

    /* ---------- your own guide ---------- */
    private val xml = """<?xml version="1.0"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv><channel id="svt1.se"><display-name lang="sv">SVT1</display-name></channel><channel id='X.4'><display-name>TV 4 &amp; Co</display-name></channel><channel id="other.uk"><display-name>BBC</display-name></channel>
        <programme start="20270115080000 +0100" stop="20270115090000 +0100" channel="svt1.se"><title lang="sv">Morgon &#39;TV&#39;</title><sub-title>Del 2</sub-title><desc><![CDATA[Nyheter <b>och</b> väder]]></desc></programme>
        <programme start="20270115090000 +0100" stop="20270115100000 +0100" channel="svt1.se"><title>Nästa</title></programme><programme start="20270115080000 +0100" stop="20270115090000 +0100" channel="other.uk"><title>News</title></programme></tv>"""
    private val now = OwnGuide.time("20270115073000 +0000")
    private val channels = listOf(Channel("1", "SE: SVT1 HD"), Channel("2", "NO| SVT1 FHD"), Channel("3", "Kanal 5", epgId = "k5.se"), Channel("4", "#### X ####"))
    private class Web(val pages: Map<String, String>) : Http { override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T { val s = StringReader(pages[url] ?: throw IOException("gone")); return read(object : Reader() { override fun read(b: CharArray, o: Int, n: Int) = s.read(b, o, minOf(n, 7)); override fun close() = s.close() }) } }

    @Test fun readsAnXmltvGuide() = runBlocking {
        val g = OwnGuide.fetch(Web(mapOf("a" to xml)), listOf("a"), channels, emptyList(), now)
        assertEquals(mapOf("1" to "svt1.se", "2" to "svt1.se"), g.map); assertEquals(3, g.inGuide); assertEquals(2, g.listed); assertEquals(setOf("svt1.se"), g.programmes.keys)
        val p = g.programmes.getValue("svt1.se")[0]; assertEquals("Morgon 'TV': Del 2", p.title); assertEquals("Nyheter och väder", p.description); assertEquals(now - 30 * 60_000, p.start); assertEquals("TV 4 & Co", g.channels[1].second)
        val f = File.createTempFile("own", ".bin"); g.save(f); val b = OwnGuide.load(f)!!; assertEquals(g.map, b.map); assertEquals("Nästa", b.programmes.getValue("svt1.se")[1].title); f.delete()
        Unit
    }
    @Test fun laterGuidesFillTheGaps() = runBlocking {
        val second = xml.replace("svt1.se", "k5.se").replace("SVT1", "Kanal 5")
        val g = OwnGuide.fetch(Web(mapOf("a" to xml, "b" to second)), listOf("a", "gone", "b"), channels, listOf("3|other.uk"), now)
        assertEquals("3|k5.se", g.map["3"]); assertEquals("svt1.se", g.map["1"]); assertTrue("3|other.uk" in g.programmes); assertFalse("other.uk" in g.programmes); assertEquals(listOf("gone"), g.failed)
        try { OwnGuide.fetch(Web(mapOf("a" to "<html><body>Sign in to see this page, please</body></html>")), listOf("a"), channels, emptyList(), now); fail() } catch (_: IOException) {}
    }
    /** the provider still lists yesterday, or has nothing in the short answer: the list said "No guide info" and the grid didn't */
    @Test fun anOldGuideFromTheProviderIsNoGuide() = runBlocking {
        val g = OwnGuide.fetch(Web(mapOf("a" to xml)), listOf("a"), channels, emptyList(), now); val l = Library.build(RawLibrary(false, 0, cats, channels, emptyList(), emptyList()))
        fun one(title: String, from: Long) = """{"epg_listings":[{"title":"$title","start_timestamp":"${(now + from * 60_000) / 1000}","stop_timestamp":"${(now + (from + 30) * 60_000) / 1000}"}]}"""
        val asked = ArrayList<String>()
        val api = Api(object : Http { override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T { asked.add(url); return read(StringReader(if (Regex("stream_id=3\\b") in url) (if ("simple_data" in url) one("The whole day!", 0) else """{"epg_listings":[]}""") else one("Yes, a day ago", -900))) } }, Account("http://a", "b", "c"))
        val s = GuideSource(api, { l }, { now }); s.own = g
        val up = s.upcoming("1"); assertEquals("Morgon 'TV': Del 2", up.first { it.end > now }.title); assertEquals(up.map { it.title }, s.known("1").map { it.title })
        assertEquals("Morgon 'TV': Del 2", s.day("1").first { it.end > now }.title); assertEquals("Morgon 'TV': Del 2", s.known("1").first { it.end > now }.title)
        assertEquals("The whole day!", s.upcoming("3").single().title); assertEquals("The whole day!", s.known("3").single().title)
        asked.clear(); s.own = null; s.clear(); assertEquals("Yes, a day ago", s.upcoming("2").single().title); assertTrue(asked.none { "simple_data" in it })   // (no guide id: the whole day isn't asked for)
    }
    @Test fun ownGuideIsOnlyABackup() = runBlocking {
        val g = OwnGuide.fetch(Web(mapOf("a" to xml)), listOf("a"), channels, emptyList(), now); val l = Library.build(RawLibrary(false, 0, cats, channels, emptyList(), emptyList()))
        val answer = """{"epg_listings":[{"title":"UHJvdmlkZXI=","start_timestamp":"${now / 1000}","stop_timestamp":"${now / 1000 + 600}"}]}"""
        val api = Api(object : Http { override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T = read(StringReader(if ("stream_id=1&" in url) answer else """{"epg_listings":[]}""")) }, Account("http://a", "b", "c"))
        val s = GuideSource(api, { l }, { now }); s.own = g
        assertEquals("Provider", s.upcoming("1")[0].title); assertEquals("Morgon 'TV': Del 2", s.upcoming("2")[0].title); assertEquals(true, s.hasOwn("1")); assertEquals(false, s.hasOwn("2"))
        s.picks = mapOf("1" to "svt1.se"); assertEquals("Morgon 'TV': Del 2", s.upcoming("1")[0].title); assertEquals("Morgon 'TV': Del 2", s.known("1")[0].title)
    }

    @Test fun theFilmListFitsTheLibrary() {
        fun film(id: String, name: String, year: String = "", tmdb: String = "") = Title(Kind.MOVIE, id, name, cat = "1", tmdb = tmdb, year = year)
        val films = listOf(film("1", "SE| Hajen (1975) 4K"), film("2", "EN - Heat - 1995"), film("3", "Something Else Entirely", tmdb = "13"), film("4", "Titanic"), film("5", "Solaris"), film("6", "Jaws (1999)"), film("7", "Blade Runner 2049"))
        val lib = Library.build(RawLibrary(false, 0, mapOf(Kind.MOVIE to listOf(Category("1", "Films"))), emptyList(), films, emptyList()))
        val list = "StreamMe films\t1\t0\t9\tAction,Drama,Thriller\n" + listOf(
            "578\t72\t1975\t124\tAC\tSteven Spielberg\tRichard Dreyfuss\tgreat white shark\tjaws|hajen", "949\t60\t1995\t170\tC\tMichael Mann\tAl Pacino\t\theat", "13\t138\t1994\t142\tB\tRobert Zemeckis\tTom Hanks\tVietnam\tforrest gump",
            "597\t139\t1997\t194\tB\tJames Cameron\tKate Winslet\t\ttitanic", "1\t9\t1953\t98\tB\tJean Negulesco\t\t\ttitanic", "593\t50\t1972\t167\tB\tAndrei Tarkovsky\t\t\tsolaris", "2103\t40\t2002\t99\tB\tSteven Soderbergh\t\t\tsolaris",
            "335984\t90\t2017\t164\tA\tDenis Villeneuve\tPenélope Test\t\tblade runner 2049").joinToString("\n")
        val book = FactBook(); book.list(FilmList.match(list.byteInputStream(), lib.movies, book)); fun of(id: String) = book.of(lib.movies.first { it.item.id == id })
        assertEquals("Steven Spielberg", of("1")?.director); assertEquals(listOf("Action", "Thriller"), of("1")?.genres); assertEquals(170, of("2")?.minutes); assertEquals("1995", lib.movies.first { it.item.id == "2" }.year)
        assertEquals("Tom Hanks", of("3")?.cast); assertEquals(1997, of("4")?.year); assertEquals(null, of("5")); assertEquals(null, of("6")); assertEquals(2017, of("7")?.year)
        assertTrue(Fact.Finder("penelope").inNames(of("7")!!)); assertTrue(Fact.Finder("Tom Hanks").inNames(of("3")!!, true)); assertFalse(Fact.Finder("om hanks").inNames(of("3")!!, true)); assertFalse(Fact.Finder("vietnam").inNames(of("3")!!)); assertTrue(Fact.Finder("vietnam").anywhere(of("3")!!))
        assertFalse(book.asked(lib.movies.first { it.item.id == "3" }))
        val ask = Ask(Catalog(lib, book), { false }); assertEquals(listOf("Hajen"), ask.answer(ask.hear("films about sharks", null)).titles.map { it.name })
        // the provider's own details win, and the list fills in what they leave out
        book.learn(lib.movies.first { it.item.id == "3" }, mapOf("plot" to "Life is like a box", "genre" to "Comedy")); of("3")!!.let { assertEquals(listOf("Comedy"), it.genres); assertEquals("Tom Hanks", it.cast); assertEquals("Vietnam", it.about); assertEquals(142, it.minutes) }
        val f = java.io.File.createTempFile("facts", ""); book.save(f); val again = FactBook(); again.load(f); assertEquals("Life is like a box", again.of(lib.movies.first { it.item.id == "3" })?.plot); f.delete()
        assertEquals(6, ask.worthAsking(ask.hear("a film about boxes", null).wish).size)
    }
}
