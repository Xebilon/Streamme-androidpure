package app.streamme.core

import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoreTest {
    private val account = Account("http://tv.example:8080", "anna", "p&ss word")
    private var clock = 1_800_000_000_000L

    /** A provider that answers from a table: action -> answer. An Exception is thrown. */
    private inner class Fake(val answers: MutableMap<String, Any>) : Http {
        val asked = ArrayList<String>()
        override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T {
            asked.add(url)
            val host = url.substringAfter("://").substringBefore('/')
            val action = if ("/get.php" in url) "playlist" else url.substringAfter("action=", "").substringBefore('&')
            val a = answers["$host/$action"] ?: answers[action] ?: throw HttpStatus(404)
            if (a is Exception) throw a
            return read(StringReader(a.toString()))
        }
    }

    private fun provider() = Fake(mutableMapOf(
        "" to """{"user_info":{"auth":1,"status":"Active","exp_date":"1900000000","max_connections":"2","active_cons":0,"allowed_output_formats":["m3u8","ts"]},"server_info":{"timestamp_now":1800003600}}""",
        "get_live_categories" to """[{"category_id":"1","category_name":"SE | Sport"},{"category_id":2,"category_name":"SE | Kids"}]""",
        "get_vod_categories" to """[{"category_id":"5","category_name":"EN | Drama"},{"category_id":"6","category_name":"SE | Barn"},{"category_id":"7","category_name":"Empty"}]""",
        "get_series_categories" to """[]""",
        "get_live_streams" to """[{"num":1,"name":"SWE| TV 6 HD","stream_id":10,"stream_icon":"http://l/a.png","epg_channel_id":null,"category_id":"1","tv_archive":0},
            {"num":2,"name":"SWE| TV 6 FHD","stream_id":"11","epg_channel_id":"tv6.se","category_id":"1","tv_archive":"1","tv_archive_duration":"7"},
            {"num":3,"name":"##### KIDS #####","stream_id":12,"category_id":"2"},{"num":"4","name":"Barnkanalen","stream_id":13,"category_id":"2"},{"error":"x"}]""",
        "get_vod_streams" to """[{"name":"EN - Dune (2021)","stream_id":100,"category_id":"5","container_extension":"mkv","rating":"8.1","added":"1700000000","tmdb":"438631","stream_icon":"['http://i/1.jpg']"},
            {"name":"SE-4K - Dune (2021) (Svensk Text)","stream_id":101,"category_id":"6","container_extension":"mp4","rating":null,"added":1600000000,"tmdb_id":438631},
            {"name":"Intersteller (2014)","stream_id":102,"category_id":"5","container_extension":"avi","is_adult":"0"}]""",
        "get_series" to """{"0":{"name":"The Show","series_id":7,"category_id":"9","releaseDate":"2019-02-03","genre":"Crime, Drama & Mystery","backdrop_path":["http://b/1.jpg"]}}"""))

    private fun load(f: Fake, before: RawLibrary? = null, backups: List<String> = emptyList()) = runBlocking {
        val l = Loader({ clock }, { "date" }); val api = Api(f, account, backups)
        if (before == null) l.load(api) else { val file = File.createTempFile("lib", ".bin"); try { val u = l.update(api, null, before, file); Loaded(Cache.load(file)!!, u.info, null, u.missing) } finally { file.delete() } }
    }

    @Test fun loadsAProvider() {
        val r = load(provider()); val lib = Library.build(r.library)
        assertEquals(3_600_000L, r.info!!.clockSkew); assertEquals(2, r.info!!.maxConnections)
        assertEquals(listOf("SE | Sport", "SE | Kids"), lib.categories[Kind.LIVE]!!.map { it.name })
        assertEquals(listOf("5", "6"), lib.categories[Kind.MOVIE]!!.map { it.id })          // empty ones are left out
        assertEquals("9", lib.categories[Kind.SERIES]!!.single().name)                      // one without a name is still there
        assertEquals(listOf("11", "12", "13"), lib.channels.map { it.item.id })              // two versions, one row, Full HD first
        assertEquals("11", lib.channel("live:10")!!.catchUp!!.id)
        assertEquals(listOf("11", "10"), lib.guideSources("10"))
        val dune = lib.title("movie:100")!!
        assertEquals("Dune", dune.name); assertEquals("2021", dune.year); assertEquals(listOf("101", "100"), dune.versions.map { it.id })
        assertEquals(1, lib.titlesIn(Kind.MOVIE, "5").count { it === dune }); assertEquals(1, lib.titlesIn(Kind.MOVIE, "6").size)
        assertEquals(8.1, dune.rating, 0.0); assertEquals("http://i/1.jpg", dune.pick { it.logo })
        assertEquals("Crime, Drama, Mystery", lib.series.single().item.genre)
    }

    @Test fun wrongPasswordAndExpiredAccounts() {
        for ((answer, words) in listOf("""{"user_info":{"auth":0}}""" to "Wrong username", """{"user_info":{"auth":1,"status":"Expired","exp_date":"1"}}""" to "“Expired”"))
            try { load(provider().apply { answers[""] = answer }); fail() } catch (e: UserError) { assertTrue(e.message!!, words in e.message!!) }
        try { load(provider().apply { answers[""] = HttpStatus(403) }); fail() } catch (e: UserError) { assertTrue("Wrong username" in e.message!!) }
    }

    @Test fun anUpdateNeverWipesTheLibrary() {
        val first = load(provider()).library
        val f = provider(); f.answers["get_vod_streams"] = "{\"error\":\"busy\"}"; f.answers["get_live_streams"] = IOException("reset"); f.answers["get_live_categories"] = "oops"
        val second = load(f, first).library
        assertEquals(4, second.channels.size); assertEquals(3, second.movies.size); assertEquals(2, second.categories[Kind.LIVE]!!.size)
        val big = RawLibrary(false, 0, emptyMap(), (1..100).map { Channel("$it", "C$it") }, emptyList(), emptyList())
        try { load(provider(), big); fail() } catch (e: UserError) { assertTrue("kept" in e.message!!) }
    }

    @Test fun goesToABackupServer() {
        val f = provider(); f.answers["tv.example:8080/"] = IOException("down"); f.answers["two.example/"] = HttpStatus(500)
        val switched = ArrayList<String>()
        val api = Api(f, account, listOf("http://two.example/", "http://three.example")) { switched.add(it) }
        runBlocking { api.account(clock) }
        assertEquals(listOf("http://three.example"), switched); assertEquals("http://three.example", api.current.server)
        assertEquals("http://tv.example:8080|anna", api.account.id)   // your lists stay where they are
    }

    @Test fun fallsBackToThePlaylist() {
        val f = Fake(mutableMapOf("" to "<html>", "playlist" to "\uFEFF#EXTM3U\n#EXTINF:-1 tvg-logo=\"l\" group-title=\"News\",BBC, One\nhttp://h/live/1.ts\n" +
            "#EXTINF:-1 group-title=\"Show\",My Show S01 E02 - Two\nhttp://h/series/u/p/22.mkv\n#EXTINF:-1 group-title=\"Show\",My Show S01E01\nhttp://h/series/u/p/21.mkv?x=1\n#EXTINF:-1,Dune (2021)\n#EXTGRP:Films\nhttp://h/movie/u/p/9.mp4\n"))
        val lib = Library.build(load(f).library)
        assertEquals("BBC, One", lib.channels.single().item.name); assertEquals("News", lib.channels.single().item.cat)
        assertEquals("Films", lib.movies.single().item.cat)
        val show = Xtream.show(lib.series.single().item)
        assertEquals(listOf("Episode 1", "Two"), show.all.map { it.title }); assertEquals("mkv", show.all[0].ext)
        for ((text, words) in listOf("" to "empty", "<html>" to "doesn’t look like"))
            try { load(Fake(mutableMapOf("" to "x", "playlist" to text))); fail() } catch (e: UserError) { assertTrue(words in e.message!!) }
    }

    @Test fun savesAndOpensTheLibrary() {
        val file = File.createTempFile("lib", ".bin"); val raw = load(provider()).library
        Cache.save(file, raw); val back = Cache.load(file)!!
        fun look(r: RawLibrary) = Library.build(r).let { l -> l.movies.map { c -> listOf(c.name, c.year, c.versions.map { it.id }, c.item.tidy.quality, c.item.tidy.sub, c.item.search) } to l.channels.map { it.search to it.versions.size } }
        assertEquals(look(raw), look(back)); assertEquals(raw.savedAt, back.savedAt)
        file.writeBytes(file.readBytes().let { it.copyOf(it.size / 2) }); assertNull(Cache.load(file))
        file.writeText("not a library"); assertNull(Cache.load(file)); file.delete(); assertNull(Cache.load(file))
    }

    @Test fun readsSignIns() {
        assertEquals("http://tv.example:8080", Account.parse(" TV.example:8080/ ", "a", "b")!!.server)
        val a = Account.parse("https://h.example:443/get.php?username=an%20na&password=p%26q&type=m3u_plus")!!
        assertEquals(Account("https://h.example", "an na", "p&q"), a)
        assertNull(Account.parse("")); assertNull(Account.parse("http://"))
        assertEquals("http://tv.example:8080/live/anna/p%26ss%20word/5.ts", account.live("5", "ts"))
    }

    @Test fun readsTheGuide() {
        fun b(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())
        val l = Guide.read(Json.parse("""{"epg_listings":[{"title":"${b("Nyheter på kvällen")}","description":"","start":"2026-01-02 20:00:00","start_timestamp":"2000","stop_timestamp":"3000","has_archive":1},
            {"title":"Plain title!","start_timestamp":1000,"stop_timestamp":2000},{"title":"bad","start_timestamp":5000,"stop_timestamp":4000}]}"""))
        assertEquals(listOf("Plain title!", "Nyheter på kvällen"), l.map { it.title })
        assertEquals("Nyheter på kvällen", Guide.nowNext(l, 2_500_000).current!!.title); assertEquals("Nyheter på kvällen", Guide.nowNext(l, 1_500_000).next!!.title)
        assertEquals("http://tv.example:8080/timeshift/anna/p%26ss%20word/17/2026-01-02:20-00/11.ts", Guide.replayUrl(Channel("11", "x"), l[1], account))
        assertEquals(emptyList<Programme>(), Guide.read(Json.parse("[]")))
    }

    @Test fun asksOtherVersionsForTheGuide() = runBlocking {
        val f = provider(); val lib = Library.build(load(f).library)
        f.answers["get_short_epg"] = """{"epg_listings":[{"title":"News","start_timestamp":1,"stop_timestamp":${clock / 1000 + 36_000}}]}"""
        f.asked.clear()
        val g = GuideSource(Api(f, account), { lib }, { clock })
        assertEquals("News", g.upcoming("10").single().title); assertTrue("stream_id=11" in f.asked.single())
        g.upcoming("11"); assertEquals(1, f.asked.size); assertEquals(1, g.known("10").size)
        clock += 21 * 60_000L; g.upcoming("10"); assertEquals(2, f.asked.size)
    }

    @Test fun searches() {
        val lib = Library.build(load(provider()).library)
        assertEquals("Dune", Search.run(lib, "dUNE").movies.single().name)
        assertEquals("11", Search.run(lib, "tv6").channels.single().item.id)
        val r = Search.run(lib, "interstellar"); assertEquals("Intersteller", r.movies.single().name); assertTrue(r.closeSpellings)
        assertEquals(0, Search.run(lib, "  ").size); assertEquals(0, Search.run(lib, "zzzzzz").size)
    }

    private fun saved(): Saved = Saved(Store(File.createTempFile("store", ".json").apply { delete() }), account.id) { clock }

    @Test fun keepsListsHistoryAndProfiles() {
        val s = saved()
        assertTrue(s.toggle("movie:1")); assertTrue(s.toggle("live:2")); assertEquals(listOf("live:2", "movie:1"), s.list()); assertFalse(s.toggle("movie:1"))
        s.report("""[{"hist":{"key":"ep:1","k":"ep","id":1,"name":"Show","seriesId":7,"next":{"id":2,"ext":"mkv","season":1,"num":2}},"pos":2900000,"dur":3000000},{"hist":{"key":"movie:5","k":"movie","id":5,"name":"M"},"pos":600000,"dur":6000000}]""")
        assertEquals(listOf("movie:5", "ep:2"), s.continueWatching().map { it.key }); assertEquals(600.0, s.watched("movie:5")!!.resume, 0.0)
        s.saveProfiles(listOf(Profile("main", "Anna"), Profile("p2", "Kim", 1, true))); s.useProfile("p2")
        assertEquals(emptyList<String>(), s.list()); assertEquals(0, s.history().size)
        val again = Saved(s.store, account.id) { clock }; assertEquals("p2", again.profile); assertTrue(again.profiles("x")[1].kids)
    }

    @Test fun pinAndKidsProfilesHideThings() {
        val s = saved(); val raw = load(provider()).library
        s.setPin("1234"); s.setCategory("locked", Kind.MOVIE, "5", true)
        val me = Profile("main", "Me")
        assertTrue(s.checkPin("1234")); assertFalse(s.checkPin("4321"))
        assertEquals(1, Library.build(raw, s.rules(raw, me, false, false)).movies.size); assertEquals(2, Library.build(raw, s.rules(raw, me, true, false)).movies.size)
        val kids = Library.build(raw, s.rules(raw, Profile("k", "K", kids = true), true, false))
        assertEquals(listOf("12", "13"), kids.channels.map { it.item.id }); assertEquals(listOf("6"), kids.categories[Kind.MOVIE]!!.map { it.id }); assertEquals(0, kids.series.size)
        val chosen = Library.build(raw, s.rules(raw, Profile("k", "K", kids = true, allow = mapOf(Kind.LIVE to setOf("1"))), true, false))
        assertEquals(1, chosen.channels.size); assertEquals(0, chosen.movies.size)
    }

    @Test fun newVersionsAreFoundAlsoWhenOnePlaceSaysNo() = runBlocking {
        fun one(n: Int, v: String, url: String = "https://github.com/${Releases.REPO}/releases/download/build-$n/StreamMe-$v.apk") = """{"tag_name":"build-$n","name":"StreamMe $v","draft":false,"prerelease":false,"body":"x","assets":[{"name":"StreamMe-$v.apk","browser_download_url":"$url","size":50}]}"""
        class Web(val answers: List<Any>) : Http { var n = 0; override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (java.io.Reader) -> T): T { assertEquals(Releases.LISTS[n], url); val a = answers[n++]; if (a is Exception) throw a; return read(java.io.StringReader(a as String)) } }
        val list = "[${one(5, "1.2a")},${one(6, "1.3")},${one(7, "9", "https://evil.example/x.apk")}]"
        assertEquals(listOf("1.3", "1.2a"), Releases.list(Web(listOf(list))).map { it.version }); assertEquals(6, Releases.list(Web(listOf(HttpStatus(404), list)))[0].build); assertEquals(6, Releases.list(Web(listOf("<html>", list)))[0].build)
        assertEquals(50L, Releases.list(Web(listOf(list)))[0].size); assertTrue(Releases.list(Web(listOf(list)))[0].from.all { it.startsWith("https://") && it.endsWith("StreamMe-1.3.apk") })
        try { Releases.list(Web(listOf(java.net.UnknownHostException("x"), HttpStatus(403)))); fail() } catch (e: java.net.UnknownHostException) { assertTrue("DNS" in Releases.why(e)) }
        assertTrue("403" in Releases.why(HttpStatus(403)))
    }

    @Test fun backupsMoveBetweenApps() {
        val s = saved(); s.toggle("movie:1"); s.store["prefs"] = mapOf("subSize" to "l"); s.store["login"] = mapOf("pass" to "secret")
        val text = s.backup(account, "2026"); assertFalse("secret" in text); assertFalse(account.pass in text)
        val other = saved(); assertEquals(2, other.restore(text)); assertEquals(listOf("movie:1"), other.list()); assertEquals("l", other.store["prefs"].asMap().str("subSize"))
        Saved.about(text)!!.let { assertEquals(account.server, it.server); assertEquals(account.user, it.user); assertEquals("2026", it.date) }; assertNull(Saved.about("{}")); assertNull(Saved.about("nonsense"))
        s.store["feat"] = mapOf("xmltv" to true); val third = saved(); third.restore(s.backup(account, "2026")); assertEquals(true, third.store["feat"].asMap()["xmltv"])
        third.store["feat"] = mapOf("ask" to false); third.restore("""{"app":"StreamMe","v":1,"data":{"xmltvUrls:{acct}":["http://g/x.xml"]}}"""); assertEquals(mapOf("ask" to false, "xmltv" to true), third.store["feat"].asMap())   // an older backup
        assertNull(other.restore("{}")); assertNull(other.restore("nonsense"))
        // one made by the older app: ids are numbers, and it may hold things this app doesn't have
        assertEquals(1, other.restore("""{"app":"StreamMe","v":1,"data":{"hist:{acct}":[{"key":"movie:9","k":"movie","id":9,"pos":100,"dur":1000,"t":5}],"sync":{"url":"x"}}}"""))
        assertEquals("9", other.continueWatching().single().id); assertNull(other.store["sync"])
    }

    @Test fun aDamagedSettingsFileFallsBackToTheLastGoodOne() {
        val f = File.createTempFile("store", ".json").apply { delete() }
        Store(f).apply { this["a"] = 1L; this["b"] = 2L }
        f.writeText("{\"a\":"); assertEquals(1L, Store(f)["a"])
    }

    @Test fun tellsThePlayerWhatToPlay() {
        val s = saved(); val r = load(provider()); val lib = Library.build(r.library)
        val req = PlayRequest(lib, s, account, r.info, localFile = { if (it == "movie:100") "file:///x.mkv" else null })
        val live = Json.parse(req.live(lib.channel("live:10")!!, lib.channels)).asMap()
        assertEquals("live", live.str("kind")); val items = live["items"].asList().map { it.asMap() }
        assertEquals(listOf("live:11", "live:13"), items.map { it.str("key") })          // headings aren't channels
        assertEquals("http://tv.example:8080/live/anna/p%26ss%20word/11.m3u8", items[0]["urls"].asList()[0].asMap().str("url"))
        assertEquals(2, items[0]["vers"].asList().size); assertEquals(1, items[0].int("arc")); assertEquals(3_600_000L, live["skew"])
        assertTrue(live.str("epgApi").startsWith("http://tv.example:8080/player_api.php?")); assertTrue(live.str("tsBase").endsWith("/"))
        val dune = lib.title("movie:100")!!
        s.started(mapOf("key" to "movie:100", "k" to "movie"), 900.0, 9000.0)
        val film = Json.parse(req.movie(dune, dune.versions.first { it.id == "100" })).asMap()["items"].asList().single().asMap()
        assertEquals(900_000L, film["resume"]); assertEquals(listOf("file:///x.mkv", "http://tv.example:8080/movie/anna/p%26ss%20word/100.mkv"), film["urls"].asList().map { it.asMap().str("url") })
        assertEquals(900.0, s.watched("movie:100")!!.position, 0.0)                       // opening it doesn't lose your place
        val series = lib.series.single()
        val show = Xtream.show(series.item, Json.parse("""{"info":{"plot":"P"},"episodes":{"2":[{"id":"31","episode_num":1,"title":"The Show - S02E01 - Back","container_extension":"mkv","info":{"duration_secs":2520}}],"1":[{"id":30,"episode_num":"1","title":"","info":[]}]}}"""))
        assertEquals(listOf("S1:E1", "S2:E1"), show.all.map { it.label }); assertEquals("Back", show.all[1].title); assertEquals("42 min", show.all[1].duration)
        val ep = Json.parse(req.episode(series, series.item, show, show.all[0])).asMap()
        assertEquals(0L, ep["index"]); assertEquals("31", ep["items"].asList()[0].asMap()["hist"].asMap()["next"].asMap().str("id"))
        assertNotNull(req.replay(lib.channel("live:10")!!, Programme(1000, 61000, "t", ""), "x")); assertNull(req.replay(lib.channel("live:13")!!, Programme(1000, 61000, "t", ""), "x"))
    }

    @Test fun aBackupProviderOnlyAddsVersions() {
        val raw = load(provider()).library
        val both = Backup.join(raw, listOf(Channel("b:1", "SE: TV6", source = 2), Channel("b:2", "SE: Only there", source = 2)), listOf(Title(Kind.MOVIE, "b:9", "Dune (2021)", ext = "mp4", source = 2), Title(Kind.MOVIE, "b:8", "Other", source = 2)))
        val lib = Library.build(both)
        assertEquals(3, lib.channels.size); assertEquals("b:1", lib.channel("live:10")!!.versions.last().id)
        assertEquals(2, lib.movies.size); assertEquals("b:9", lib.title("movie:100")!!.versions.last().id)
        assertEquals(2, Library.build(both, Rules(mergeTitles = false)).movies.count { it.name == "Dune" })
        val film = Json.parse(PlayRequest(lib, saved(), account, null, Account("http://two", "u", "p")).movie(lib.title("movie:100")!!)).asMap()["items"].asList()[0].asMap()
        assertEquals("http://two/movie/u/p/9.mp4", film["vers"].asList().last().asMap()["urls"].asList()[0].asMap().str("url"))
    }

    @Test fun jsonSurvivesStrangeText() {
        val v = mapOf("a" to "q\"\\\n\u2028å😀", "b" to listOf(1L, 2.5, true, null), "c" to emptyMap<String, Any>())
        assertEquals(v, Json.parse(Json.write(v)))
        for (bad in listOf("", "{", "[1,", "{\"a\"}", "<html>", "\"x", "[1 2]")) assertNull(bad, Json.parseOrNull(bad))
        assertNull(Json.parseOrNull("[".repeat(5000)))
    }

    @Test fun `the same channel in two categories is one line in all, and in both categories`() {
        val a = Channel("5", "SE: SVT1 HD", cat = "1"); val b = Channel("5", "SE: SVT1 HD", cat = "2"); val c = Channel("5", "SE: SVT1 HD", cat = "1")
        val m = Title(Kind.MOVIE, "7", "Dune (2021)", cat = "3"); val n = Title(Kind.MOVIE, "7", "Dune (2021)", cat = "4")
        val raw = RawLibrary(false, 1, emptyMap(), listOf(a, b, c), listOf(m, n), emptyList())
        for (rules in listOf(Rules(), Rules(channelVersions = "off", mergeTitles = false))) {
            val l = Library.build(raw, rules)
            assertEquals(1, l.channels.size); assertEquals(1, l.channelsIn("1").size); assertEquals(1, l.channelsIn("2").size)
            assertEquals(1, l.movies.size); assertEquals(1, l.titlesIn(Kind.MOVIE, "3").size); assertEquals(1, l.titlesIn(Kind.MOVIE, "4").size)
        }
    }

    @Test fun `a playlist where every address ends the same`() {
        val text = "#EXTM3U\n" + (1..9).joinToString("\n") { "#EXTINF:-1 group-title=\"SE\",Kanal $it\nhttp://x.com/play/$it/index.m3u8" } + "\n#EXTINF:-1,Ett\nhttp://x.com/live/u/p/44.ts\n#EXTINF:-1,Annan\nhttp://y.com/live/u/p/44.ts"
        val raw = Playlist.read(text.reader(), 1)
        assertEquals(11, raw.channels.map { it.id }.toSet().size); assertEquals("44", raw.channels[9].id)
        assertEquals(raw.channels.map { it.id }, Playlist.read(text.reader(), 2).channels.map { it.id })   // the same next time
    }

    @Test fun `two programmes at the same time`() {
        fun p(t: String) = mapOf("title" to t, "start_timestamp" to "1000000000", "stop_timestamp" to "1000003600")
        assertEquals(1, Guide.read(mapOf("epg_listings" to listOf(p("a"), p("b")))).size)
    }

    @Test fun `an update keeps the order, the second provider and what didn't come`() {
        fun films(n: Int, plus: Int = 0) = (1..n).joinToString(",", "[", "]") { """{"stream_id":${it + plus},"name":"Film $it (2020)","category_id":"1"}""" }
        val f = object : Http {
            var movies = films(1000); var fail = false
            override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (java.io.Reader) -> T): T {
                val second = "other" in url
                return read((when (url.substringAfter("action=", "").substringBefore('&')) {
                    "" -> """{"user_info":{"auth":1,"status":"Active","max_connections":"2"}}"""
                    "get_live_streams" -> if (second) """[{"stream_id":9,"name":"SE: SVT 1 FHD"},{"stream_id":10,"name":"SE: Unknown"}]""" else """[{"stream_id":1,"name":"SE: SVT1 HD","category_id":"5","num":3}]"""
                    "get_vod_streams" -> if (second) films(3, 5000) else if (fail) throw HttpStatus(500) else movies
                    "get_series" -> "[]"
                    else -> "[]"
                }).reader())
            }
        }
        val api = Api(f, account); val other = Api(f, Account("http://other.com", "u", "p")); val l = Loader({ clock }, { "date" })
        val first = runBlocking { l.load(api, other) }
        assertEquals((1..1000).map { "$it" } + listOf("b:5001", "b:5002", "b:5003"), first.library.movies.map { it.id }); assertEquals(listOf("1", "b:9"), first.library.channels.map { it.id })
        val file = File.createTempFile("lib", ".bin")
        runBlocking { l.update(api, other, first.library, file) }
        val a = Cache.load(file)!!
        assertEquals(first.library.movies.map { it.id to it.name }, a.movies.map { it.id to it.name }); assertEquals(first.library.channels.map { it.id }, a.channels.map { it.id }); assertEquals("5", a.channels[1].cat); assertEquals(3, a.channels[1].number); assertEquals(a.savedAt, Cache.savedAt(file))
        // the first sign-in on a small device gives the same library
        val said = ArrayList<Step>(); val small = runBlocking { Loader({ clock }, { "date" }) { said.clear(); said.addAll(it) }.loadCarefully(api, other, file) }
        assertEquals(first.library.movies.map { it.key to it.name }, small.library.movies.map { it.key to it.name }); assertEquals(first.library.channels.map { it.key }, small.library.channels.map { it.key }); assertEquals(first.library.categories, small.library.categories)
        assertTrue(small.missing.isEmpty()); assertTrue(said.all { it.state == Step.State.DONE }); assertEquals("1,000", said.first { it.label == Loader.MOVIES }.detail)
        f.fail = true
        val u = runBlocking { l.update(api, null, a, file) }; assertTrue(u.missing.isEmpty()); assertEquals(1000, Cache.load(file)!!.movies.size)
        // no films at the first sign-in: told, and asked for again
        val none = runBlocking { l.load(api) }; assertEquals(setOf(Kind.MOVIE), none.missing); assertEquals(setOf(Kind.MOVIE), runBlocking { l.update(api, null, none.library, file) }.missing)
        assertEquals(setOf(Kind.MOVIE), runBlocking { l.loadCarefully(api, null, file) }.missing)
        f.fail = false; assertTrue(runBlocking { l.update(api, null, none.library, file) }.missing.isEmpty()); assertEquals(1000, Cache.load(file)!!.movies.size)
        assertEquals(0, file.parentFile!!.listFiles { x -> x.name.startsWith(file.name + ".") }!!.size); file.delete()
    }
}
