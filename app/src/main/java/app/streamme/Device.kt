package app.streamme

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import app.streamme.core.Http
import app.streamme.core.HttpStatus
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

/** Facts about this device. */
object Device {
    /** Many providers only answer players and browsers they know. This is what Android's own web view says. */
    val userAgent: String by lazy {
        "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}; ${Build.MODEL} Build/${Build.ID}; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/138.0.0.0 Mobile Safari/537.36"
            .filter { it.code in 32..126 }
    }

    fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) { true }

    /** a hardware HEVC (H.265) decoder: HEVC versions of a channel can go first */
    val hevc: Boolean by lazy {
        try {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
                !ci.isEncoder && ci.supportedTypes.any { it.equals("video/hevc", true) } &&
                    (if (Build.VERSION.SDK_INT >= 29) ci.isHardwareAccelerated else !ci.name.startsWith("OMX.google.") && !ci.name.startsWith("c2.android."))
            }
        } catch (_: Throwable) { false }
    }
}

/** Fetches addresses. An answer is read while it arrives, and leaving the screen stops it at once. */
class AndroidHttp(private val on: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO) : Http {
    override suspend fun <T> get(url: String, onBytes: (Long) -> Unit, read: (Reader) -> T): T = withContext(on) {
        val job = currentCoroutineContext().job
        // leaving stops it at once, also while the server is still thinking
        var c: HttpURLConnection? = null
        @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
        val stop = job.invokeOnCompletion(onCancelling = true) { val u = c; if (job.isCancelled && u != null) Thread { try { u.disconnect() } catch (_: Exception) {} }.start() }
        try {
            open(url) { c = it }; val c = c!!
            val code = c.responseCode
            if (code !in 200..299) throw HttpStatus(code)
            unzipped(Counted(c.inputStream, job, onBytes)).reader(Charsets.UTF_8).buffered(32 * 1024).use(read)
        } catch (e: IOException) {
            if (job.isCancelled) throw kotlinx.coroutines.CancellationException("Stopped") else throw e
        } finally { stop.dispose(); c?.disconnect() }
    }

    /** guides often come as a .gz file */
    private fun unzipped(i: InputStream): InputStream {
        val b = i.buffered(32 * 1024); b.mark(2); val zip = b.read() == 0x1f && b.read() == 0x8b; b.reset()
        return if (zip) java.util.zip.GZIPInputStream(b, 32 * 1024) else b
    }

    private fun open(first: String, now: (HttpURLConnection) -> Unit) {
        var u = try { URL(first) } catch (_: Exception) { throw IOException("Bad address") }
        repeat(6) {
            val c = u.openConnection() as? HttpURLConnection ?: throw IOException("Bad address")
            now(c); c.instanceFollowRedirects = false   // (Android doesn't follow one from http to https by itself)
            c.connectTimeout = 20_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", Device.userAgent); c.setRequestProperty("Accept", "*/*")
            if (c.responseCode !in 300..399) return
            val to = c.getHeaderField("Location"); c.disconnect()
            u = URL(u, to ?: throw IOException("Redirected to nowhere"))
        }
        throw IOException("Redirected too many times")
    }

    private class Counted(i: InputStream, private val job: Job, private val onBytes: (Long) -> Unit) : FilterInputStream(i) {
        private var total = 0L; private var told = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (job.isCancelled) throw IOException("Stopped")
            val n = super.read(b, off, len)
            if (n > 0) { total += n; if (total - told > 200_000) { told = total; onBytes(total) } } else if (n < 0 && total != told) { told = total; onBytes(total) }
            return n
        }
        override fun read(): Int = super.read().also { if (it >= 0) total++ }
    }
}
