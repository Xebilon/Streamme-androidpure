package app.streamme

import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.streamme.core.*
import app.streamme.player.Diag
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Films' genres, years, lengths and people aren't in the provider's list. Most of them come at once out of the film list
 * that StreamMe downloads ([FilmList]). The rest, and the stories, are only in each film's own details at the provider:
 * StreamMe looks those up one at a time and keeps them. Quicker while you filter or ask, slower while something plays, and
 * at night while the device charges ([Night]). Slower too if the provider is slow, and it stops if the provider stops answering.
 */
class Learner(private val app: AppModel) {
    var book = FactBook(); private set
    /** moves on every now and then as it learns: whatever uses the details is worked out again */
    var learned by mutableIntStateOf(0); private set
    /** how many of the library's films it knows something about */
    var known by mutableIntStateOf(0); private set
    /** the film list is on its way */
    var getting by mutableStateOf(false); private set
    private val queue = ArrayDeque<TitleCard>(); private val again = HashSet<String>()
    private var jobs = SupervisorJob(); private var workers = 0; private var fastUntil = 0L; private var gap = SLOW; private var fails = 0; private var done = 0; private var saved = 0
    private var file: File? = null; private var loading: Job? = null; private var counting: Job? = null; private var lists: Job? = null
    private val fast: Boolean get() = System.currentTimeMillis() < fastUntil
    /** heavy work that nobody waits for */
    private val quiet by lazy { Executors.newSingleThreadExecutor { r -> Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "films") }.asCoroutineDispatcher() }

    /** for another account, or after signing in */
    fun open(f: File) {
        if (f == file) return
        close(); file = f; book = FactBook(); learned++; val b = book
        jobs = SupervisorJob(); loading = app.scope.launch(jobs) {
            for (i in 1..35) if (!hurried) delay(100)   // Home first: on a slow TV box everything that works at the same time makes it wait
            withContext(if (hurried) Dispatchers.IO else quiet) { b.load(f); b.merge(Night.found(f)); b.listFrom(listed(f)) }; ready = true; news()
        }
    }
    /** the details are in memory */
    var ready by mutableStateOf(false); private set
    private var hurried = false
    fun close() { save(); ready = false; hurried = false; jobs.cancel(); workers = 0; queue.clear(); again.clear(); fastUntil = 0; gap = SLOW; fails = 0; file = null; known = 0; getting = false }

    private fun listed(f: File) = File(f.path.removeSuffix(".facts") + ".films")
    private fun wanted() = app.has("genreFilter") || app.has("ask")
    private fun can() = app.library?.raw?.fromPlaylist == false
    private fun news() { learned++; val lib = app.library ?: return; val b = book; if (counting?.isActive == true) return
        counting = app.scope.launch(jobs) { known = withContext(quiet) { lib.movies.count { b.of(it) != null } } } }

    /** a little while after StreamMe opens: the film list, then the newest films first */
    fun start() { if (!wanted()) return
        getList(if (app.tv) 15_000 else 6000); if (can()) app.scope.launch(jobs) { delay(20_000); loading?.join(); lists?.join(); fill(emptyList()) } }
    /** back in StreamMe: what was found while it was closed */
    fun back() { val f = file ?: return; val b = book; val n = Night.found(f); Night.pause(app.ctx); app.scope.launch(jobs) { delay(4000)   // (a round that is going on stops now, and writes down what it has)
        val some = withContext(Dispatchers.IO) { n.exists().also { b.merge(n) } }; if (some) { news(); save() }; if (wanted()) getList(20_000) } }
    /** closed or asleep: the rest can go on while the device charges */
    fun away() {
        val f = file ?: return; val lib = app.library ?: return
        if (!wanted() || !can() || !app.has("nightLookup") || app.store["login"].asMap()["remember"] != true) { Night.pause(app.ctx); return }
        val b = book; val a = app.account; val second = app.second; val saver = app.has("dataSaver")
        app.later { Night.plan(app.ctx, f, lib.newestMovies.filter { !b.asked(it) }.sortedBy { b.of(it) != null }, a, second, app.tv, saver) { b.key(it) } }
    }

    /** the filters or Ask StreamMe are in use: faster, and these films first */
    fun hurry(first: List<TitleCard> = emptyList()) { if (app.library == null) return; hurried = true; getList(0); if (!can()) return; fastUntil = System.currentTimeMillis() + 15 * 60_000; fails = 0; gap = FAST; app.scope.launch(jobs) { loading?.join(); fill(first) } }
    fun wanted(near: List<TitleCard>) { if (can()) { queue.addAll(near.filter { it.item.kind == Kind.MOVIE && book.of(it) == null }); run() } }

    private suspend fun fill(first: List<TitleCard>) {
        val lib = app.library ?: return; val b = book
        // what was asked for, then the films nothing is known about, then the ones without a story
        val l = withContext(Dispatchers.Default) { val (none, some) = lib.newestMovies.filter { !b.asked(it) }.partition { b.of(it) == null }; (first.filter { it.item.kind == Kind.MOVIE && !b.asked(it) } + none + some).distinct() }
        queue.clear(); queue.addAll(l); run()
    }
    private fun run() { while (workers < (if (fast) 2 else 1) && queue.isNotEmpty()) { workers++; val mine = jobs; app.scope.launch(mine) { try { work() } finally { if (mine === jobs) workers-- } } } }
    private fun least() = if (app.watching) WATCHING else if (fast) FAST else SLOW
    private suspend fun work() {
        while (true) {
            while (!app.visible && !app.watching || !app.online || app.saverOn() && !fast) delay(4000)
            val c = queue.removeFirstOrNull() ?: break
            if (book.asked(c)) continue
            val t = System.nanoTime()
            try {
                book.learn(c, app.apiFor(c.item.id).movieInfo(c.item)); fails = 0
                gap = if (System.nanoTime() - t > 4_000_000_000L) minOf(gap * 2, 20_000) else maxOf(least(), gap * 8 / 10)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                fails++; gap = minOf(gap * 2, 20_000); if (again.add(c.key)) queue.addLast(c)
                if (fails >= 8) { queue.clear(); break }   // the provider isn't answering: leave it alone for now
            }
            if (++done % 25 == 0 || done == 6) news()
            if (done % 200 == 0) save()
            delay(gap)
        }
        news(); save()
    }
    fun save() { val f = file ?: return; if (!ready) return; val b = book; if (b.version == saved) return; saved = b.version; app.later { b.save(f) } }

    /* ---------- the film list ---------- */
    private val gz = File(app.ctx.noBackupFilesDir, "films.gz")
    private val marks = app.ctx.getSharedPreferences("films", android.content.Context.MODE_PRIVATE)
    /** when the list on this device was made; 0: there is none */
    val listFrom: Long get() = if (gz.exists()) gz.lastModified() else 0
    private fun getList(wait: Long) {
        if (lists?.isActive == true || app.library == null) return
        lists = app.scope.launch(jobs) {
            delay(wait); loading?.join(); val f = file ?: return@launch; val lib = app.library ?: return@launch; val b = book
            try {
                val old = System.currentTimeMillis() - gz.lastModified() > 35L * 86_400_000
                if ((!gz.exists() || old) && app.online && !app.saverOn() && System.currentTimeMillis() - marks.getLong("tried", 0) > 30 * 60_000) {
                    marks.edit().putLong("tried", System.currentTimeMillis()).apply(); getting = !gz.exists()
                    Bench.mark("films getting"); withContext(quiet) { download() }; Bench.mark("films got"); marks.edit().remove("tried").apply()
                }
                if (!gz.exists()) return@launch
                // matched again when there is a new list, or when the library has other films
                val sign = withContext(quiet) { var h = 7L; for (c in lib.movies) h = h * 31 + c.key.hashCode(); "${gz.lastModified()}:$h" }
                if (marks.getString(f.name, "") == sign && listed(f).exists()) return@launch
                getting = true
                val facts = withContext(quiet) { val mine = coroutineContext[Job]; if (Runtime.getRuntime().maxMemory() < 320_000_000) System.gc(); FilmList.match(GZIPInputStream(gz.inputStream(), 64 * 1024), lib.movies, b) { mine?.isActive != false } }
                if (facts.isEmpty()) return@launch
                b.list(facts); news(); Bench.mark("films matched=${facts.size} of ${lib.movies.size}"); Bench.heap("films")
                withContext(quiet) { FactBook.write(listed(f), facts) }
                marks.edit().putString(f.name, sign).apply()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Diag.log(app.ctx, "film list: ${e.message}") } finally { getting = false }
        }
    }
    private fun download() {
        if (gz.parentFile!!.usableSpace < 120_000_000) throw IOException("There is too little free space for the film list")
        val tmp = File(gz.path + ".tmp"); val c = URL(FilmList.ADDRESS + "films.gz").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000; c.readTimeout = 60_000; c.setRequestProperty("User-Agent", Device.userAgent)
            if (c.responseCode != 200) throw HttpStatus(c.responseCode)
            val want = c.contentLength; c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it, 64 * 1024) } }
            if (want > 0 && tmp.length() != want.toLong() || tmp.length() < 1000) throw IOException("The film list came only in part")
            if (!tmp.renameTo(gz)) { gz.delete(); tmp.renameTo(gz) }
        } finally { c.disconnect(); tmp.delete() }
    }
    private companion object { const val FAST = 300L; const val SLOW = 1500L; const val WATCHING = 4000L }
}

/** "Your own guide (XMLTV)": which addresses, which channels, and keeping it up to date. */
class OwnGuides(private val app: AppModel, private val http: Http) {
    var data by androidx.compose.runtime.mutableStateOf<OwnGuide?>(null); private set
    var updating by androidx.compose.runtime.mutableStateOf(false); private set
    /** goes up when your own guide, or what it's used for, changes: what's on the screen then looks again */
    var version by androidx.compose.runtime.mutableIntStateOf(0); private set
    private var file: File? = null
    private fun key(name: String) = "$name:${app.account.id}"

    val urls: List<String> get() { app.changes; return (app.store[key("xmltvUrls")] as? List<*>)?.map { it.toString() }?.filter { it.isNotEmpty() } ?: listOfNotNull((app.store[key("xmltvUrl")] as? String)?.ifEmpty { null }) }
    val picks: Map<String, String> get() { app.changes; return app.store[key("xmltvPick")].asMap().entries.associate { it.key.toString() to it.value.toString() } }
    val on: Boolean get() = app.has("xmltv") && urls.isNotEmpty()

    fun open(f: File) { file = f; data = null; app.guide.own = null; app.guide.picks = emptyMap(); app.scope.launch { val g = withContext(Dispatchers.IO) { OwnGuide.load(f) }; if (file == f) { data = g; apply() } } }
    /** hands it to the guide */
    fun apply() { app.guide.own = if (on) data else null; app.guide.picks = if (on) picks else emptyMap(); version++; app.changed() }

    suspend fun update(from: List<String> = urls, onBytes: (Int, Long) -> Unit = { _, _ -> }): OwnGuide {
        updating = true
        try {
            val channels = app.library!!.raw.channels.filter { it.source == 1 }; val p = picks.values; val f = file
            val g = withContext(Dispatchers.Default) { OwnGuide.fetch(http, from, channels, p, System.currentTimeMillis(), onBytes) }
            if (f != null) app.later { g.save(f) }
            data = g; app.store.setAll(mapOf(key("xmltvUrls") to from, key("xmltvUrl") to from.firstOrNull().orEmpty())); apply(); return g
        } finally { updating = false }
    }
    /** once a day, quietly */
    fun daily() { if (on && !updating && !app.watching && app.online && !app.saverOn() && System.currentTimeMillis() - (data?.at ?: 0) > 22 * 3_600_000L) app.scope.launch { try { update() } catch (e: CancellationException) { throw e } catch (_: Exception) {} } }

    /** this channel takes its programmes from [guideChannel]; null: from the provider again */
    fun pick(channelId: String, guideChannel: String?) {
        app.store[key("xmltvPick")] = if (guideChannel == null) picks - channelId else picks + (channelId to guideChannel); apply()
        if (guideChannel != null && data?.programmes?.containsKey(guideChannel) != true) { app.toast("Updating your guide…"); app.scope.launch { try { update() } catch (e: CancellationException) { throw e } catch (_: Exception) { app.toast("Couldn’t load the guide") } } } else app.toast("Saved")
    }
    fun stop() { app.store.setAll(mapOf(key("xmltvUrls") to null, key("xmltvUrl") to null, key("xmltvPick") to null)); file?.delete(); data = null; apply() }
}
