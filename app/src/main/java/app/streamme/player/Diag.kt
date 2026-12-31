package app.streamme.player

import app.streamme.BuildConfig
import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray

/** A short log and device facts for "Copy diagnostics". Stream links lose their user name, password and server. */
object Diag {
    private const val MAX = 30
    private val streamPath = Regex("/(live|movie|series|timeshift)/[^/\\s]+/[^/\\s]+/")
    private val creds = Regex("(username|password)=[^&\\s]+", RegexOption.IGNORE_CASE)
    private val host = Regex("(https?://)([^/\\s:?#]+)(:\\d+)?")

    fun scrub(s: String): String = s.replace(streamPath, "/$1/***/***/").replace(creds, "$1=***")
        .replace(host) { m -> if (m.groupValues[2].endsWith("github.com") || m.groupValues[2] == "image.tmdb.org") m.value else m.groupValues[1] + "server" }

    fun log(c: Context, msg: String) {
        try {
            val p = c.getSharedPreferences("diag", Context.MODE_PRIVATE)
            val arr = JSONArray(p.getString("log", "[]"))
            arr.put(JSONArray().put(System.currentTimeMillis()).put(scrub(msg).take(300)))
            val out = JSONArray()
            for (i in maxOf(0, arr.length() - MAX) until arr.length()) out.put(arr.get(i))
            p.edit().putString("log", out.toString()).apply()
        } catch (_: Exception) {}
    }

    fun isMetered(c: Context): Boolean = try {
        (c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    } catch (_: Exception) { false }

    private fun network(c: Context): String = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        }
    } catch (_: Exception) { "?" }

    /** readable text; [more]: what the app itself knows */
    fun report(c: Context, more: List<String>): String {
        val l = ArrayList<String>(); val at = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        l += "StreamMe diagnostics · ${at.format(java.util.Date())} UTC"
        l += "App: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        l += "Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        val free = try { StatFs((c.getExternalFilesDir(null) ?: c.filesDir).path).availableBytes / 1_048_576 } catch (_: Exception) { -1L }
        val memory = try { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).largeMemoryClass } catch (_: Exception) { 0 }
        val notes = try { NotificationManagerCompat.from(c).areNotificationsEnabled() } catch (_: Exception) { false }
        l += "Network: ${network(c)}${if (isMetered(c)) " (metered)" else ""} · free space $free MB · memory $memory MB · notifications ${if (notes) "on" else "off"} · downloads ${Downloads.count(c)}"
        l += more
        val log = try { JSONArray(c.getSharedPreferences("diag", Context.MODE_PRIVATE).getString("log", "[]")) } catch (_: Exception) { JSONArray() }
        l += ""; l += "Recent messages (${log.length()}):"
        for (i in 0 until log.length()) log.optJSONArray(i)?.let { l += "${at.format(java.util.Date(it.optLong(0)))} ${it.optString(1)}" }
        return scrub(l.joinToString("\n"))
    }
}
