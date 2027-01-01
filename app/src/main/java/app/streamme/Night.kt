package app.streamme

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Process
import app.streamme.core.*
import app.streamme.player.Recorder
import java.io.File
import kotlinx.coroutines.runBlocking

/**
 * Looking up the films' details goes on while StreamMe is closed and the device charges (a TV box always does): about one a
 * second, for some minutes at a time, whenever Android lets it. What it finds waits in a file until StreamMe opens again.
 */
object Night {
    private const val JOB = 4712
    private fun prefs(c: Context) = c.getSharedPreferences("night", Context.MODE_PRIVATE)
    private fun jobs(c: Context) = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
    private fun todo(c: Context) = File(c.noBackupFilesDir, "night.todo")
    /** what was found for the library whose details are in [facts] */
    fun found(facts: File) = File(facts.path + ".new")
    /** StreamMe is open: it does this itself */
    @Volatile var open = false

    fun plan(c: Context, facts: File, films: List<TitleCard>, a: Account, second: Account?, tv: Boolean, saver: Boolean, key: (Title) -> String) {
        if (open) return
        if (films.isEmpty()) { forget(c); return }
        val sign = "${films.size}:${films[0].key}:${a.id.hashCode()}"; if (prefs(c).getString("sign", "") == sign && todo(c).exists()) { schedule(c, 10 * 60_000L); return }
        todo(c).bufferedWriter().use { w -> for (f in films.take(40_000)) { w.write(f.item.id + "\t" + f.versions.map(key).distinct().joinToString("|") + "\t" + f.name.replace('\t', ' ').replace('\n', ' ')); w.write("\n") } }
        val e = prefs(c).edit().putString("facts", facts.path).putString("sign", sign).putInt("at", 0).putInt("fails", 0).putBoolean("tv", tv).putBoolean("saver", saver)
        for ((n, x) in listOf("" to a, "2" to second)) { e.putString("server$n", x?.server).putString("user$n", x?.user).putString("pass$n", x?.pass) }
        e.apply(); schedule(c, 10 * 60_000L)
    }
    fun schedule(c: Context, wait: Long) {
        val p = prefs(c); if (p.getString("server", null) == null) return
        val j = JobInfo.Builder(JOB, ComponentName(c, NightJob::class.java)).setMinimumLatency(wait).setPersisted(true)
            .setRequiredNetworkType(if (p.getBoolean("saver", false)) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
        // (a TV box without a battery doesn't always tell Android that it has power)
        if (!p.getBoolean("tv", false)) j.setRequiresCharging(true)
        try { jobs(c)?.schedule(j.build()) } catch (_: Exception) {}
    }
    fun pause(c: Context) { jobs(c)?.cancel(JOB) }
    /** after signing out: no address, no password */
    fun forget(c: Context) { pause(c); todo(c).delete(); prefs(c).edit().clear().apply() }

    /** one round; true: there is more to do */
    fun read(c: Context, until: Long, go: () -> Boolean): Long {
        val p = prefs(c); val facts = File(p.getString("facts", null) ?: return -1)
        fun account(n: String) = p.getString("server$n", null)?.let { Account(it, p.getString("user$n", "").orEmpty(), p.getString("pass$n", "").orEmpty()) }
        val http = AndroidHttp(); val one = Api(http, account("") ?: return -1); val two = account("2")?.let { Api(http, it) }
        val from = p.getInt("at", 0); val lines = try { todo(c).useLines { l -> l.drop(from).take(700).toList() } } catch (_: java.io.IOException) { return -1 }
        if (lines.isEmpty()) { forget(c); return -1 }
        val book = FactBook(); val old = found(facts); book.load(old); var n = 0; var fails = 0
        for (l in lines) {
            if (!go() || System.currentTimeMillis() > until || fails >= 6) break
            val x = l.split('\t'); n++; if (x.size < 3) continue
            val api = if (Backup.isBackup(x[0])) two ?: continue else one
            try { book.learn(x[1].split('|'), x[2], runBlocking { api.movieInfo(Title(Kind.MOVIE, x[0], x[2], parsed = TitleName(x[2]))) }); fails = 0; Thread.sleep(1000) }
            catch (_: InterruptedException) { break } catch (_: Exception) { fails++; try { Thread.sleep(3000) } catch (_: InterruptedException) { break } }
        }
        if (prefs(c).getString("server", null) == null) return -1   // signed out meanwhile
        if (fails >= 6) n = maxOf(0, n - fails)
        book.save(old); p.edit().putInt("at", from + n).apply()
        return if (fails >= 6) 3 * 3_600_000L else 20_000L
    }
}

class NightJob : JobService() {
    private var thread: Thread? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if (Night.open) return false
        val c = applicationContext; if (Recorder.watching) { jobFinished(params, false); Night.schedule(c, 15 * 60_000L); return false }
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val next = try { Night.read(c, System.currentTimeMillis() + 8 * 60_000L) { !Night.open && !Recorder.watching && !Thread.currentThread().isInterrupted } } catch (_: Exception) { 3 * 3_600_000L }
            jobFinished(params, false); if (next > 0 && !Night.open) Night.schedule(c, next)
        }, "night").apply { start() }
        return true
    }
    /** Android wants the time back (the charger came out, for instance): on again when it may */
    override fun onStopJob(params: JobParameters): Boolean { thread?.interrupt(); return true }
}
