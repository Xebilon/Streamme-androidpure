package app.streamme

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import app.streamme.core.Ask
import app.streamme.core.Names
import app.streamme.core.Profile
import app.streamme.player.Reminders
import app.streamme.ui.Overlay
import app.streamme.ui.Page
import androidx.core.content.ContextCompat
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Only on the test branch: times in the log, and a few commands so a script can drive the app. */
object Bench {
    private val frames = ArrayList<LongArray>()
    private var on = false
    fun mark(s: String) { Log.i("BENCH", "${SystemClock.elapsedRealtime()} $s") }
    fun start(a: Activity) {
        val since = if (Build.VERSION.SDK_INT >= 24) SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() else -1
        mark("activity since-process-start=$since")
        if (Build.VERSION.SDK_INT >= 24) a.window.addOnFrameMetricsAvailableListener({ _, m, dropped ->
            val ui = m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + m.getMetric(FrameMetrics.ANIMATION_DURATION) + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + m.getMetric(FrameMetrics.DRAW_DURATION)
            synchronized(frames) { frames.add(longArrayOf(ui, m.getMetric(FrameMetrics.TOTAL_DURATION), m.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION), dropped.toLong())) }
        }, Handler(HandlerThread("bench").apply { start() }.looper))
        if (on) return; on = true
        val app = AppModel.get(a)
        ContextCompat.registerReceiver(a.applicationContext, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val x = i.getStringExtra("x").orEmpty().split('|')
                when (x[0]) {
                    "signin" -> { mark("signin"); app.signIn(x[1], x[2], x[3], true) }
                    "update" -> Updates.check(app, true)
                    "signout" -> app.signOut()
                    "frames0" -> synchronized(frames) { frames.clear() }
                    "frames" -> synchronized(frames) { report(x.getOrElse(1) { "" }) }
                    "query" -> { asked = SystemClock.elapsedRealtime(); app.query = x[1] }
                    "page" -> { asked = SystemClock.elapsedRealtime(); app.go(Page.valueOf(x[1])) }
                    "open" -> app.openKey(x[1])
                    "play" -> { val l = app.library!!; if (x[1].startsWith("live:")) l.channel(x[1])?.let { app.play(it, l.channels.filter { c -> !c.item.isHeading }.take(200)) } else l.title(x[1])?.let { app.play(it) } }
                    "refresh" -> app.refresh(true)
                    "closeall" -> { app.overlays.clear(); app.query = "" }
                    "feat" -> app.turn(x[1], x[2] == "1")
                    "notour" -> { app.store["tourDone"] = 1L; app.chooseCountries(null, true); app.overlays.clear() }
                    "multi" -> app.library!!.channel(x[1])?.let { app.multiView(it) }
                    "remind" -> Reminders.set(app.ctx, "{\"id\":\"test1\",\"at\":${System.currentTimeMillis() + 7_200_000},\"title\":\"T\",\"text\":\"t\",\"key\":\"live:1\"}")
                    "pin" -> { if (!app.saved.hasPin) app.setPin("1234"); app.open(Overlay.AskPin("Type the PIN") { mark("pin ok") }) }
                    "fonts" -> { fonts = x[1]; vlc = x[2] == "1" }
                    "known" -> mark("known ${app.learner.known} of ${app.library?.movies?.size} getting=${app.learner.getting} asked=${app.library?.movies?.count { app.learner.book.asked(it) }}")
                    "dark" -> dark = x[1] == "1"
                    "age" -> aged = x[1].toLong()
                    "ownguide" -> app.scope.launch { try { val d = app.ownGuides.update(listOf(x[1])); mark("ownguide matched=${d.map.size} in=${d.inGuide} programmes=${d.listed} failed=${d.failed.size}") } catch (e: Exception) { mark("ownguide error $e") } }
                    "second" -> app.scope.launch { mark("second " + (app.setSecond(x[1], x[2], x[3], "Other") ?: "ok")) }
                    "backup" -> { val b = app.backup(); mark("backup size=${b.length} hasPassword=${"\"pass" in b} restored=${app.saved.restore(b)}") }
                    "ask" -> { val t = SystemClock.elapsedRealtime(); val a = Ask(app.catalog!!, { false }); val h = a.hear(x[1], null); val r = a.answer(h); mark("ask ms=${SystemClock.elapsedRealtime() - t} ${r.text}") }
                    "kids" -> { app.setPin("1234"); val k = Profile("kid1", "Kid", 3, true); app.save(app.profiles() + k); app.use(k); Handler(Looper.getMainLooper()).postDelayed({ val l = app.library!!; mark("kids channels=${l.channels.size} movies=${l.movies.size} adult=${(l.movies + l.series).count { Names.isAdultCategory(l.raw.categories[it.item.kind].orEmpty().firstOrNull { c -> c.id == it.item.cat }?.name ?: "") }}") }, 6000) }
                    "playfew" -> { val l = app.library!!; l.channel(x[1])?.let { app.play(it, l.channels.filter { c -> !c.item.isHeading }.take(3)) } }
                    "gc" -> { Runtime.getRuntime().gc(); Handler(Looper.getMainLooper()).postDelayed({ heap("aftergc") }, 1500) }
                    "state" -> mark("state stage=${app.stage} page=${app.page} overlays=${app.overlays.map { it.javaClass.simpleName }} lib=${app.library?.let { "${it.channels.size}/${it.movies.size}/${it.series.size}" }} err=${app.signInError} updating=${app.updating}")
                }
            }
        }, IntentFilter("app.streamme.BENCH"), ContextCompat.RECEIVER_EXPORTED)
    }
    @Volatile var asked = 0L
    @Volatile var fonts = ""; @Volatile var vlc = false
    @Volatile var dark = false; @Volatile var first = ""
    @Volatile var aged = 0L
    fun answer(what: String) { if (asked > 0) { mark("$what ms=${SystemClock.elapsedRealtime() - asked}"); asked = 0 } }
    fun heap(s: String) { val r = Runtime.getRuntime(); mark("heap $s java=${(r.totalMemory() - r.freeMemory()) / 1048576}MB max=${r.maxMemory() / 1048576}MB native=${Debug.getNativeHeapAllocatedSize() / 1048576}MB") }
    private fun report(name: String) {
        val l = frames.map { it[0] / 1e6 }.sorted(); if (l.isEmpty()) { mark("frames $name none"); return }
        fun q(p: Double) = "%.1f".format(java.util.Locale.ROOT, l[((l.size - 1) * p).toInt()])
        mark("frames $name n=${l.size} p50=${q(.5)} p90=${q(.9)} p95=${q(.95)} p99=${q(.99)} max=${q(1.0)} over16=${l.count { it > 16.6 }} over32=${l.count { it > 33 }} over100=${l.count { it > 100 }} over700=${l.count { it > 700 }}")
        frames.clear()
    }
}
