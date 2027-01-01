package app.streamme.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.streamme.player.PlaySession
import app.streamme.AppModel
import app.streamme.ChannelList
import app.streamme.Stage
import app.streamme.core.*
import java.io.File
import java.io.Reader
import java.io.StringReader
import java.time.Duration
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Opens the app with a made-up provider and draws its screens to app/build/screens, for a phone, a tablet and a TV.
 * Every title and channel here is invented.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
abstract class Screens {
    private val words1 = listOf("Broken", "Silent", "Wild", "Hidden", "Last", "Golden", "Lost", "Northern"); private val words2 = listOf("Harbor", "Garden", "Signal", "River", "Shadow", "Winter", "Station", "Mountain", "Letter")
    private fun name(i: Int) = "The ${words1[i % 8]} ${words2[i / 8 % 9]}" + if (i >= 72) " ${i / 72 + 1}" else ""

    private inner class Provider : Http {
        fun list(n: Int, f: (Int) -> String) = (0 until n).joinToString(",", "[", "]") { f(it) }
        override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T {
            val now = System.currentTimeMillis() / 1000; val g = listOf("Drama", "Comedy", "Thriller", "Crime")
            val a = url.substringAfter("action=", "").substringBefore('&')
            if (url.endsWith("guide.xml")) return read(StringReader("<tv><channel id=\"x.wild\"><display-name>Wildlife 2</display-name></channel><programme channel=\"x.wild\" start=\"${stamp(now - 600)}\" stop=\"${stamp(now + 3000)}\"><title>From your own guide</title></programme></tv>"))
            val epg = { n: Int, back: Int -> val id = url.substringAfter("stream_id=").takeWhile { it.isDigit() }.toIntOrNull() ?: 0; val t = listOf("Evening News", "Quiz Night", "Nature Hour", "Late Talk", "Cooking Show", "Football: Live", "Weather", "Documentary: Oceans"); val base = now / 1800 * 1800 - 1800L * (id % 2) - back * 3600L
                if (id % 7 == 6) "[]" else list(n) { """{"title":"${java.util.Base64.getEncoder().encodeToString(t[((base / 3600 + it + id) % 8).toInt()].toByteArray())}","description":"","start_timestamp":${base + it * 3600},"stop_timestamp":${base + (it + 1) * 3600}}""" } }
            val s = when (a) {
                "" -> """{"user_info":{"auth":1,"status":"Active","exp_date":"${now + 200 * 86400}","max_connections":"2"},"server_info":{"timestamp_now":$now}}"""
                "get_live_categories" -> """[{"category_id":1,"category_name":"SE | News"},{"category_id":2,"category_name":"SE | Sport"},{"category_id":3,"category_name":"UK | Kids"}]"""
                "get_vod_categories" -> """[{"category_id":1,"category_name":"Drama"},{"category_id":2,"category_name":"Comedy"},{"category_id":3,"category_name":"Family"}]"""
                "get_series_categories" -> """[{"category_id":1,"category_name":"Series in English"},{"category_id":2,"category_name":"Nordic series"}]"""
                "get_live_streams" -> list(60) { val n = listOf("Northstar One", "City News 24", "Arena Sports", "Wildlife", "Kids Planet", "Cinema Classics", "Music Live", "Travel and Food")[it % 8] + if (it >= 8) " ${it / 8 + 1}" else ""; """{"num":${it + 1},"stream_id":${it + 1},"name":"$n HD","category_id":${it % 3 + 1},"epg_channel_id":"c$it","tv_archive":${if (it % 3 == 0) 1 else 0},"tv_archive_duration":3}""" }
                "get_vod_streams" -> list(180) { """{"stream_id":${it + 1},"name":"EN - ${name(it)} (${1985 + it % 40})","category_id":${it % 3 + 1},"container_extension":"mkv","rating":${5 + it % 45 / 10.0},"added":${now - it * 5000},"stream_icon":"http://p/$it.jpg"},{"stream_id":${it + 1001},"name":"SE-4K - ${name(it)} (${1985 + it % 40}) (Svensk Text)","category_id":${it % 3 + 1},"container_extension":"mp4","added":${now - it * 5000}}""" }
                "get_series" -> list(60) { """{"series_id":${it + 1},"name":"${name(it + 20)}","category_id":${it % 2 + 1},"rating":${6 + it % 30 / 10.0},"last_modified":${now - it * 9000},"cover":"http://s/$it.jpg","genre":"${g[it % 4]}, ${g[(it + 1) % 4]}","plot":"A gripping story about people, places and the secrets between them.","cast":"Ana Ek, Tom Vik","releaseDate":"${2005 + it % 20}-01-01"}""" }
                "get_series_info" -> """{"info":{"plot":"A gripping story about people, places and the secrets between them."},"episodes":{"1":${list(8) { """{"id":"${9000 + it}","episode_num":${it + 1},"title":"Chapter ${it + 1}","container_extension":"mkv","info":{"duration_secs":2700,"plot":"Things get complicated."}}""" }},"2":${list(6) { """{"id":"${9100 + it}","episode_num":${it + 1},"title":"Chapter ${it + 9}","container_extension":"mkv","info":{}}""" }}}}"""
                "get_vod_info" -> """{"info":{"plot":"When a signal from the edge of the map goes silent, an unlikely crew sets out to find what is left.","duration_secs":6720,"genre":"Drama, Thriller","cast":"Ana Ek, Tom Vik","director":"Mia Holm","video":{"codec_name":"hevc","height":2160,"color_transfer":"smpte2084"},"audio":{"codec_name":"eac3","channels":6}}}"""
                "get_short_epg" -> """{"epg_listings":${epg(4, 0)}}"""
                "get_simple_data_table" -> """{"epg_listings":${epg(40, 12)}}"""
                else -> "[]"
            }
            return read(StringReader(s))
        }
    }

    private fun stamp(s: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.ROOT).format(java.util.Date(s * 1000))

    /** the test environment never draws by itself, and lists are only built when they're drawn */
    private var window: View? = null
    private val paper = Canvas(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
    private fun redraw() { window?.draw(paper); ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.draw(paper) }
    private fun settle(ms: Long = 1500, real: Long = 4) { val main = shadowOf(Looper.getMainLooper()); val step = 50L; repeat((ms / step).toInt()) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); redraw(); main.idleFor(Duration.ofMillis(step)); Thread.sleep(real) } }
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 30_000; while (!ok()) { settle(200); if (System.currentTimeMillis() > end) throw AssertionError("Waited too long for: $what") } }

    private fun draw(name: String, v: View, under: View? = null) {
        val b = Bitmap.createBitmap(v.rootView.width.coerceAtLeast(1), v.rootView.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888); val c = Canvas(b)
        under?.rootView?.draw(c); v.rootView.draw(c)
        val half = if (b.width > 1300 || b.height > 1300) 2 else 1; val small = Bitmap.createScaledBitmap(b, b.width * 5 / 6 / half, b.height * 5 / 6 / half, true)
        File("build/screens").apply { mkdirs() }.let { d -> File(d, "$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 50, it) } }
    }

    /** goes through the app with only the remote's buttons */
    private fun remote(app: AppModel, a: ComponentActivity, shot: (String) -> Unit) {
        fun key(vararg codes: Int) { for (k in codes) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); settle(300, 6) } }
        val down = KeyEvent.KEYCODE_DPAD_DOWN; val up = KeyEvent.KEYCODE_DPAD_UP; val left = KeyEvent.KEYCODE_DPAD_LEFT; val right = KeyEvent.KEYCODE_DPAD_RIGHT; val ok = KeyEvent.KEYCODE_DPAD_CENTER
        app.go(Page.LIST); settle(800); app.go(Page.HOME); settle(1500, 10); shot("20-remote-home")
        key(down); shot("21-remote-down"); key(down); key(right, right, right); shot("22-remote-right"); key(left)
        PlaySession.payload = null; key(ok); assertTrue("OK plays the channel", PlaySession.payload.orEmpty().contains("live:2")); key(down); shot("23-remote-poster")
        key(ok); settle(1200, 15); shot("24a-remote-details"); assertEquals("OK opens the title", 1, app.overlays.size); app.overlays.clear(); settle(600, 10); shot("24-remote-back-from-details")
        key(left); shot("25-remote-menu"); key(down, ok); settle(1500, 25); assertEquals("the side menu", Page.LIVE, app.page); shot("26-remote-live")
        key(down, down); shot("27-remote-channel"); key(right); shot("28-remote-side"); key(left)
        key(KeyEvent.KEYCODE_BACK); settle(800, 10); assertEquals("Back goes to the menu first", Page.LIVE, app.page); shot("29a-remote-back-menu"); key(KeyEvent.KEYCODE_BACK); settle(1200, 10); assertEquals("then Home", Page.HOME, app.page); shot("29-remote-back-home")
        app.go(Page.GUIDE); settle(2500, 40); key(right, down, right); shot("30-remote-guide"); key(right, right, right, right, right); shot("31-remote-guide-later")
        app.go(Page.MOVIES); settle(1500, 10); key(right, right, down); shot("32-remote-grid"); key(KeyEvent.KEYCODE_MENU); settle(600); assertTrue("the Menu key opens a poster's menu", app.overlays.singleOrNull() is Overlay.TitleMenu); app.overlays.clear(); settle(300); app.go(Page.HOME); settle(500)
    }

    /** your own guide, a second provider, your own lists, searches and reports */
    private fun more(app: AppModel) {
        app.turn("xmltv", true); app.overlays.clear(); var done = false; app.scope.launch { app.ownGuides.update(listOf("http://guide.example/guide.xml")); done = true }; until("your own guide") { done }
        assertEquals("x.wild", app.ownGuides.data!!.map["12"]); app.ownGuides.pick("1", "x.wild"); assertEquals("From your own guide", app.guide.known("1").single().title); app.ownGuides.pick("1", null)
        var wrong: String? = "?"; app.turn("prov2", true); app.overlays.clear(); app.scope.launch { wrong = app.setSecond("http://second.example", "a", "b", "Spare") }; until("the second provider") { wrong == null && !app.updating && app.library!!.raw.channels.any { it.source == 2 } }
        assertEquals(180, app.library!!.movies.size); assertEquals(2, app.library!!.channel("live:1")!!.versions.size); assertEquals(4, app.streams)
        PlaySession.payload = null; app.play(app.library!!.channel("live:1")!!); assertTrue("the spare version goes to the player", PlaySession.payload.orEmpty().contains("second.example") && PlaySession.payload.orEmpty().contains("· Spare")); app.removeSecond(); until("it's gone again") { !app.updating && app.library!!.channel("live:1")!!.versions.size == 1 }
        app.saveLists(listOf(ChannelList("l1", "Sport", listOf("live:3", "live:6")))); app.choose("live", Kind.LIVE, AppModel.LIST + "l1"); assertEquals(2, app.channels(AppModel.LIST + "l1").size); app.open(Overlay.EditList("l1")); settle(500); app.overlays.clear(); app.choose("live", Kind.LIVE, AppModel.ALL)
        app.remember("shadow"); app.remember("Shadow"); assertEquals(listOf("Shadow"), app.searches()); app.report().let { r -> assertTrue("a report", r.contains("Library:") && !r.contains("tv.example") && !r.contains("demo")) }; assertTrue(app.betaOff() > 5); app.resetFeatures(); settle(500)
    }

    protected fun tour(device: String, tv: Boolean) {
        val dir = File.createTempFile("app", "").apply { delete(); mkdirs() }
        val app = AppModel(RuntimeEnvironment.getApplication(), Provider(), dir, tv)
        app.store["feat"] = mapOf("updates" to false)
        if (tv) androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val control = Robolectric.buildActivity(ComponentActivity::class.java).setup(); val activity = control.get(); control.windowFocusChanged(true); window = activity.window.decorView
        activity.setContent { StreamMe(app) }; app.start(); settle()
        val page = activity.window.decorView
        fun shot(name: String) { settle(); draw("$device-$name", page) }
        fun over(name: String, o: Overlay) { app.open(o); settle(2000, 15); val d = ShadowDialog.getLatestDialog(); draw("$device-$name", d.window!!.decorView, page); app.close(o); settle(400) }

        assertEquals(Stage.SIGN_IN, app.stage); shot("00-first"); app.store["terms"] = 2L; activity.setContent { StreamMe(app) }; shot("01-signin")
        // a backup picked at the sign-in fills in the server and user name, waits for the password, and is then put back
        val file = File(dir, "b.json").apply { writeText("""{"app":"StreamMe","v":1,"date":"2026-12-30T10:00:00Z","server":"http://tv.example:8080","user":"demo","data":{"prefs":{"subSize":"l"},"profiles:{acct}":[]}}""") }; var user = ""
        app.pickBackup(android.net.Uri.fromFile(file)) { user = it.user }; until("the backup") { app.waiting != null }; assertEquals("demo", user); assertEquals("2026-12-30", app.waiting!!.about.date); shot("01-signin-backup"); assertEquals("", app.pref("subSize"))
        app.signIn("http://tv.example:8080", "demo", "demo", true); until("the library") { app.stage == Stage.READY }
        assertTrue(app.waiting == null); assertEquals("l", app.pref("subSize"))
        assertEquals(180, app.library!!.movies.size)
        settle(800, 10); assertTrue("the tour opens for someone new", app.overlays.singleOrNull() is Overlay.Tour); draw("$device-18-tour", ShadowDialog.getLatestDialog().window!!.decorView, page); app.overlays.clear(); settle(400)
        app.saved.toggle("live:2"); app.saved.toggle("movie:5"); app.saved.toggle("series:3")
        app.saved.started(mapOf("key" to "movie:7", "k" to "movie", "id" to "7", "name" to "x"), 2400.0, 6700.0)
        app.saved.started(mapOf("key" to "ep:9001", "k" to "ep", "id" to "9001", "name" to "x", "seriesId" to "4", "label" to "S1:E2"), 900.0, 2700.0); app.touch()
        assertEquals(2, app.mine.goOn.size)
        app.store["tips"] = Page.entries.map { it.name }.filter { it != "LIST" }
        shot("02-home")
        val c = app.catalog!!; assertEquals(3, c.collection(app.library!!.title("movie:7")!!).size); assertTrue(c.genreRows(Kind.SERIES).isEmpty()); assertTrue(app.surprise(app.library!!.movies) == Unit); settle(600, 10); assertTrue(app.overlays.singleOrNull() is Overlay.Details); app.overlays.clear(); settle(300)
        app.go(Page.LIVE); settle(3000, 40); shot("03-live"); app.go(Page.GUIDE); settle(3000, 40); shot("04-guide"); app.go(Page.MOVIES); shot("05-movies"); app.go(Page.LIST); shot("06-mylist")
        app.query = "shadow"; until("search") { true }; shot("07-search"); app.query = ""; app.go(Page.HOME); settle(300)
        if (tv) { remote(app, activity, ::shot) }
        over("08-movie", Overlay.Details(app.library!!.movies[3].key)); over("09-series", Overlay.Details("series:4")); over("10-versions", Overlay.Versions(app.library!!.movies[3].key))
        over("11-settings", Overlay.Settings()); over("12-menu", Overlay.Menu); over("13-categories", Overlay.Categories("movie", Kind.MOVIE)); over("14-pin", Overlay.NewPin()); over("15-channel", Overlay.ChannelMenu("live:1")); over("16-homerows", Overlay.HomeRows)
        over("19-filters", Overlay.SortAndFilter(Kind.MOVIE)); over("42-ask", Overlay.Ask); over("43-features", Overlay.Settings("features")); over("44-guidesearch", Overlay.GuideSearch("night")); over("45-ownguide", Overlay.OwnGuideSetup); over("46-player", Overlay.Settings("player")); over("47-live", Overlay.Settings("live")); over("48-app", Overlay.Settings("app")); over("49-report", Overlay.Report)
        shownOf(Kind.SERIES).filter = Filter(genres = setOf("Drama"), notGenres = setOf("Crime")); app.go(Page.SERIES); shot("33-filtered"); shownOf(Kind.SERIES).filter = Filter(); app.go(Page.HOME)
        if (!tv) more(app)
        // starting again opens the saved library straight away
        val again = AppModel(RuntimeEnvironment.getApplication(), Provider(), dir, tv); settle(300); again.start(); until("the saved library") { again.stage == Stage.READY }; assertTrue(again.mine.keys.contains("movie:5"))
        for (o in listOf(Overlay.WhoIsWatching, Overlay.Profiles, Overlay.EditProfile(null), Overlay.CountryPicker(false), Overlay.SortAndFilter(Kind.MOVIE), Overlay.TitleMenu("movie:5"), Overlay.Lists("live:1"), Overlay.CatchUp("live:1"), Overlay.Downloads, Overlay.Recordings, Overlay.Reading("Terms of use", "terms"), Overlay.SendToTv("", ""), Overlay.ChannelVersions("live:1"), Overlay.SameAs("movie:5"), Overlay.SecondProvider, Overlay.SubtitleSites, Overlay.PairCode, Overlay.Reminder(mapOf("sid" to "1", "ch" to "x", "title" to "y", "start" to System.currentTimeMillis()), false), Overlay.BigFilm("movie:5", "movie:1005", null), Overlay.OwnGuidePicker("live:1"))) { app.open(o); settle(400); app.close(o); settle(150) }
        if (tv) { app.go(Page.MOVIES); settle(1500, 10); shot("40-after-movies"); app.go(Page.HOME); settle(1500, 10); shot("41-after-home") }
        app.saveTheme("light", "blue"); shot("17-light")
    }
}

// one class each: every test class runs in a process of its own (see build.gradle.kts)
class PhoneScreensTest : Screens() { @Test @Config(qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = tour("phone", false) }
class TvScreensTest : Screens() { @Test @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi") fun tv() = tour("tv", true) }
class TabletScreensTest : Screens() { @Test @Config(qualifiers = "w1200dp-h800dp-land-mdpi") fun tablet() = tour("tablet", false) }
