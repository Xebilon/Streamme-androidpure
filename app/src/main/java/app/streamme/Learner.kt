package app.streamme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.streamme.core.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Films' genres, years, lengths and people are only in their own details at the provider. StreamMe looks them up in the
 * background and keeps them: one at a time and slowly on its own (and only so many a day), faster while you filter or ask. Never while something
 * plays or StreamMe is in the background; slower if the provider is slow, and it stops if the provider stops answering.
 */
class Learner(private val app: AppModel) {
    var book = FactBook(); private set
    /** moves on every now and then as it learns: whatever uses the details is worked out again */
    var learned by mutableIntStateOf(0); private set
    private val queue = ArrayDeque<TitleCard>(); private val again = HashSet<String>()
    private var jobs = SupervisorJob(); private var workers = 0; private var fast = false; private var gap = SLOW; private var fails = 0; private var done = 0; private var saved = 0
    private var file: File? = null; private var loading: Job? = null

    /** for another account, or after signing in */
    fun open(f: File) {
        if (f == file) return
        close(); file = f; book = FactBook(); learned++; val b = book
        jobs = SupervisorJob(); loading = app.scope.launch(jobs) { withContext(Dispatchers.IO) { b.load(f) }; learned++ }
    }
    fun close() { save(); jobs.cancel(); workers = 0; queue.clear(); again.clear(); fast = false; gap = SLOW; fails = 0; file = null }

    private fun can() = app.library?.raw?.fromPlaylist == false
    /** a little while after StreamMe opens: the newest films first */
    fun start() { if (can() && (app.has("genreFilter") || app.has("ask"))) app.scope.launch(jobs) { delay(20_000); loading?.join(); fill(emptyList()) } }
    /** the filters or Ask StreamMe are in use: faster, and these films first */
    fun hurry(first: List<TitleCard> = emptyList()) { if (!can()) return; fast = true; fails = 0; gap = 300; app.scope.launch(jobs) { loading?.join(); fill(first) } }
    fun wanted(near: List<TitleCard>) { if (can()) { queue.addAll(near.filter { it.item.kind == Kind.MOVIE && book.of(it) == null }); run() } }

    private suspend fun fill(first: List<TitleCard>) {
        val lib = app.library ?: return; val b = book
        val l = withContext(Dispatchers.Default) { (first + lib.newestMovies).distinct().filter { it.item.kind == Kind.MOVIE && b.of(it) == null } }
        queue.clear(); queue.addAll(l); run()
    }
    private fun run() { while (workers < (if (fast) 2 else 1) && queue.isNotEmpty()) { workers++; val mine = jobs; app.scope.launch(mine) { try { work() } finally { if (mine === jobs) workers-- } } } }
    private val counted = app.ctx.getSharedPreferences("learner", Context.MODE_PRIVATE)
    private fun day() = System.currentTimeMillis() / 86_400_000L
    private fun today() = if (counted.getLong("day", 0) == day()) counted.getInt("n", 0) else 0
    private fun count() { if (!fast) counted.edit().putInt("n", today() + 1).putLong("day", day()).apply() }
    private suspend fun work() {
        while (true) {
            while (app.watching || !app.visible || !app.online) delay(4000)
            if (!fast && today() >= A_DAY) { delay(600_000); continue }   // enough for today, unless someone asks
            val c = queue.removeFirstOrNull() ?: break
            if (book.of(c) != null) continue
            count(); val t = System.nanoTime()
            try {
                book.learn(c, app.apiFor(c.item.id).movieInfo(c.item)); fails = 0
                gap = if (System.nanoTime() - t > 4_000_000_000L) minOf(gap * 2, 20_000) else maxOf(if (fast) 300 else SLOW, gap * 8 / 10)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                fails++; gap = minOf(gap * 2, 20_000); if (again.add(c.key)) queue.addLast(c)
                if (fails >= 8) { queue.clear(); break }   // the provider isn't answering: leave it alone for now
            }
            if (++done % 25 == 0 || done == 6) learned++
            if (done % 200 == 0) save()
            delay(gap)
        }
        learned++; save()
    }
    private companion object { const val SLOW = 5000L; const val A_DAY = 700 }
    fun save() { val f = file ?: return; val b = book; if (b.version == saved) return; saved = b.version; app.later { b.save(f) } }
}

/** "Your own guide (XMLTV)": which addresses, which channels, and keeping it up to date. */
class OwnGuides(private val app: AppModel, private val http: Http) {
    var data by androidx.compose.runtime.mutableStateOf<OwnGuide?>(null); private set
    var updating by androidx.compose.runtime.mutableStateOf(false); private set
    private var file: File? = null
    private fun key(name: String) = "$name:${app.account.id}"

    val urls: List<String> get() { app.changes; return (app.store[key("xmltvUrls")] as? List<*>)?.map { it.toString() }?.filter { it.isNotEmpty() } ?: listOfNotNull((app.store[key("xmltvUrl")] as? String)?.ifEmpty { null }) }
    val picks: Map<String, String> get() { app.changes; return app.store[key("xmltvPick")].asMap().entries.associate { it.key.toString() to it.value.toString() } }
    val on: Boolean get() = app.has("xmltv") && urls.isNotEmpty()

    fun open(f: File) { file = f; data = null; app.guide.own = null; app.guide.picks = emptyMap(); app.scope.launch { val g = withContext(Dispatchers.IO) { OwnGuide.load(f) }; if (file == f) { data = g; apply() } } }
    /** hands it to the guide */
    fun apply() { app.guide.own = if (on) data else null; app.guide.picks = if (on) picks else emptyMap(); app.changed() }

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
