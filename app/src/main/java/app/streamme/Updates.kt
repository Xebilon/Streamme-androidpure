package app.streamme

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.streamme.core.HttpStatus
import app.streamme.core.Releases
import app.streamme.core.Releases.Release
import app.streamme.ui.Overlay
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** New versions of this app, from its own GitHub repository. You confirm every install. */
object Updates {
    const val REPO = Releases.REPO
    var available by mutableStateOf<Release?>(null); private set
    var newer by mutableStateOf<List<Release>>(emptyList()); private set
    /** 0 to 100 while it downloads */
    var progress by mutableStateOf<Int?>(null); private set
    /** what went wrong, in words */
    var problem by mutableStateOf(""); private set
    var checking by mutableStateOf(false); private set

    fun check(app: AppModel, asked: Boolean) {
        if (checking || progress != null) return
        checking = true; problem = ""
        app.scope.launch {
            try {
                newer = Releases.list(AndroidHttp()).filter { it.build > BuildConfig.VERSION_CODE }; available = newer.firstOrNull()
                if (available != null) show(app) else if (asked) { app.overlays.remove(Overlay.Update); app.toast("You have the newest version") }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (asked) { problem = Releases.why(e); show(app) } } finally { checking = false }
        }
    }

    private fun show(app: AppModel) { if (Overlay.Update !in app.overlays) app.open(Overlay.Update) }

    fun install(app: AppModel) {
        val r = available ?: return; if (progress != null) return
        val c = app.ctx
        if (Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
            app.toast("Allow StreamMe to install apps, then press Install again.")
            try { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            return
        }
        progress = 0; problem = ""
        app.scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { fetch(File(c.cacheDir, "updates"), r) { app.scope.launch { if (progress != null) progress = it } } }
                val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
                c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = "The download didn’t work. " + Releases.why(e) } finally { progress = null }
        }
    }

    /** from each place in turn; a download that is cut off goes on where it was */
    private fun fetch(dir: File, r: Release, onPercent: (Int) -> Unit): File {
        dir.mkdirs(); dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, r.file); var wrong: Exception? = null
        for (a in r.from) {
            f.delete()
            for (again in 0 until 4) try {
                if (again > 0) Thread.sleep(1500L * again)
                part(a, f, r.size, onPercent)
                if (r.size > 0 && f.length() != r.size) throw IOException("Cut short")
                return f
            } catch (e: HttpStatus) { if (wrong == null) wrong = e; break } catch (e: Exception) { if (wrong == null) wrong = e }
        }
        throw wrong ?: IOException("Nothing to fetch")
    }
    private fun part(address: String, f: File, size: Long, onPercent: (Int) -> Unit) {
        var u = URL(address)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection; val had = f.length()
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000; c.setRequestProperty("Accept-Encoding", "identity")
                if (had > 0) c.setRequestProperty("Range", "bytes=$had-")
                val code = c.responseCode
                if (code in 300..399) { u = URL(u, c.getHeaderField("Location") ?: throw IOException("Redirected to nowhere")); if (u.protocol != "https") throw IOException("Not secure"); return@repeat }
                if (code !in 200..299) { f.delete(); throw HttpStatus(code) }
                val on = code == 206; var got = if (on) had else 0L; var last = -1
                val total = if (size > 0) size else (c.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L).let { if (it > 0) it + got else 0L }
                c.inputStream.use { i -> FileOutputStream(f, on).use { o ->
                    val b = ByteArray(64 * 1024)
                    while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); got += n; val p = if (total > 0) (got * 100 / total).toInt().coerceAtMost(100) else 0; if (p != last) { last = p; onPercent(p) } }
                } }
                if (total in 1..Long.MAX_VALUE && got != total) throw IOException("Cut short")
                return
            } finally { c.disconnect() }
        }
        throw IOException("Redirected too many times")
    }
}
