package app.streamme

import app.streamme.ui.Overlay
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.streamme.BuildConfig
import app.streamme.core.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** New versions of this app, from its own GitHub repository. You confirm every install. */
object Updates {
    const val REPO = "Xebilon/Streamme-androidpure"
    class Release(val build: Int, val version: String, val notes: String, val url: String, val file: String)
    var available by mutableStateOf<Release?>(null); private set
    var newer by mutableStateOf<List<Release>>(emptyList()); private set
    /** 0 to 100 while it downloads */
    var progress by mutableStateOf<Int?>(null); private set
    private val NUMBER = Regex("[0-9]+"); private val NAME = Regex("StreamMe\\s+(?!build\\b)(\\S+)", RegexOption.IGNORE_CASE)

    fun read(answer: Any?): List<Release> = answer.asList().map { it.asMap() }.filter { it["draft"] != true && it["prerelease"] != true }.mapNotNull { r ->
        val n = NUMBER.find(r.str("tag_name"))?.value?.toIntOrNull() ?: return@mapNotNull null
        val a = r["assets"].asList().map { it.asMap() }.firstOrNull { it.str("name").endsWith(".apk", true) }
        Release(n, NAME.find(r.str("name"))?.groupValues?.get(1) ?: "build $n", r.str("body"), a?.str("browser_download_url").orEmpty(), a?.str("name").orEmpty())
    }.sortedByDescending { it.build }

    fun check(app: AppModel, asked: Boolean) {
        app.scope.launch {
            try {
                val l = read(AndroidHttp().get("https://api.github.com/repos/$REPO/releases?per_page=12") { JsonReader(it).value() })
                newer = l.filter { it.build > BuildConfig.VERSION_CODE }
                available = newer.firstOrNull { it.url.startsWith("https://github.com/$REPO/") }
                if (available != null) app.open(Overlay.Update) else if (asked) app.toast("You have the newest version")
            } catch (e: CancellationException) { throw e } catch (_: Exception) { if (asked) app.toast("Couldn’t check for updates. Try again later.") }
        }
    }

    fun install(app: AppModel) {
        val r = available ?: return; if (progress != null) return
        val c = app.ctx
        if (Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
            app.toast("Allow StreamMe to install apps, then press Install again.")
            try { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            return
        }
        progress = 0
        app.scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { fetch(File(c.cacheDir, "updates"), r) { app.scope.launch { if (progress != null) progress = it } } }
                val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
                c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { app.toast("The update download failed. Try again later.") } finally { progress = null }
        }
    }

    private fun fetch(dir: File, r: Release, onPercent: (Int) -> Unit): File {
        dir.mkdirs(); dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, r.file.replace(Regex("[^\\w.-]"), "_")); var u = URL(r.url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 30_000
            val code = c.responseCode
            if (code in 300..399) { u = URL(u, c.getHeaderField("Location")); if (u.protocol != "https") throw IOException("Not secure"); c.disconnect(); return@repeat }
            if (code !in 200..299) throw IOException("HTTP $code")
            val total = c.contentLengthLong; var got = 0L; var last = 0
            c.inputStream.use { i -> f.outputStream().use { o ->
                val b = ByteArray(64 * 1024)
                while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); got += n; val p = if (total > 0) (got * 100 / total).toInt() else 0; if (p != last) { last = p; onPercent(p) } }
            } }
            if (total > 0 && got != total) throw IOException("Cut short")
            return f
        }
        throw IOException("Redirected too many times")
    }
}
