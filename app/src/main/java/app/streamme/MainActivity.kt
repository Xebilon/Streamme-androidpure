package app.streamme

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import app.streamme.player.Cast
import app.streamme.player.Diag
import app.streamme.ui.StreamMe
import app.streamme.ui.themeOf
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** The app's one window. Everything in it is drawn by app.streamme.ui; this is where it meets Android. */
class MainActivity : ComponentActivity() {
    private lateinit var app: AppModel
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var netJob: Job? = null

    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { app.heard(it) }
    }
    private val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, "Search StreamMe")
    private fun listen() { try { voice.launch(speech) } catch (_: Exception) { Toast.makeText(this, "Voice search isn’t available on this device", Toast.LENGTH_SHORT).show() } }

    private var asked = false
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        app = AppModel.get(this)
        pictures()
        super.onCreate(savedInstanceState)
        Bench.start(this)
        val light = themeOf(app).first == "light"
        val bars = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.parseColor(if (light) "#F3F3F6" else "#0A0A0D")))

        @Suppress("DEPRECATION") val canListen = try { packageManager.queryIntentActivities(speech, 0).isNotEmpty() } catch (_: Exception) { false }
        app.voice = if (canListen) ::listen else null
        app.askNotifications = {
            if (Build.VERSION.SDK_INT >= 33 && !asked && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { asked = true; notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        app.shortcuts = ::shortcuts
        setContent { StreamMe(app) }
        app.start()
        if (savedInstanceState == null) opened(intent)
        // casting takes a moment to get ready, so it waits until there is something on the screen
        if (!app.tv) lifecycleScope.launch {
            while (app.stage == Stage.START || app.stage == Stage.LOADING) delay(300)
            delay(1500)
            try { Cast.init(this@MainActivity); Cast.onState = { json -> runOnUiThread { app.castState(json) } }; app.canCast = Cast.available(this@MainActivity) } catch (e: Throwable) { Diag.log(this@MainActivity, "cast: ${e.message}") }
        }
        app.caster = { m -> Cast.start(this, m) }
        app.tvLink.listen(true)
        watchNetwork()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); opened(intent) }
    override fun onStart() { super.onStart(); app.visible = true; Night.open = true; app.learner.back() }
    override fun onStop() {
        app.visible = false; app.learner.save()
        // (the player covers this page too: wait until that's closed as well)
        app.scope.launch { delay(3000); while (app.watching && !app.visible) delay(20_000); if (!app.visible) { Night.open = false; app.learner.away() } }
        super.onStop()
    }
    override fun onUserInteraction() { super.onUserInteraction(); if (!app.dimmed) app.touched() }
    override fun onResume() { super.onResume(); app.resumed(); checkNetwork(600) }

    // the Search / microphone key on TV remotes, and channel numbers in Live TV
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && (event.keyCode == KeyEvent.KEYCODE_SEARCH || event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) && app.voice != null) { app.listen { app.query = it }; return true }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 && app.tv && app.digit(event.keyCode - KeyEvent.KEYCODE_0)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        netCb?.let { try { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } catch (_: Exception) {} }
        app.voice = null; app.askNotifications = null; app.shortcuts = null; app.caster = null; Cast.onState = null; app.tvLink.listen(false)
        super.onDestroy()
    }

    /** a channel or title from a notification, a page from a shortcut, or a streamme:// link from the TV's home screen or setup page */
    private fun opened(i: Intent?) {
        val d = i?.data
        val key = i?.getStringExtra("open") ?: if (d?.scheme != "streamme") null else when (d.host) {
            "play" -> d.getQueryParameter("key")?.let { "play:$it" }
            "setup" -> d.getQueryParameter("h")?.let { "setup:$it|${d.getQueryParameter("c").orEmpty()}" }
            else -> null
        }
        if (key != null) app.openKey(key)
    }

    /** Pictures: kept on the device (up to 200 MB) */
    private fun pictures() {
        val c = applicationContext
        SingletonImageLoader.setSafe {
            ImageLoader.Builder(c).crossfade(180)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { OkHttpClient.Builder().addInterceptor { x -> x.proceed(x.request().newBuilder().header("User-Agent", Device.userAgent).build()) }.build() })) }
                .diskCache { DiskCache.Builder().directory(cacheDir.resolve("pictures")).maxSizeBytes(200L * 1024 * 1024).build() }
                .build()
        }
        app.clearImages = { lifecycleScope.launch { val l = SingletonImageLoader.get(c); l.memoryCache?.clear(); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { l.diskCache?.clear() } } }
    }

    private fun checkNetwork(wait: Long) { netJob?.cancel(); netJob = lifecycleScope.launch { delay(wait); app.online = Device.online(this@MainActivity) } }
    private fun watchNetwork() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        // wait a moment: switching from Wi-Fi to mobile data loses one network just before the other arrives
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { runOnUiThread { checkNetwork(1500) } }
            override fun onLost(network: Network) { runOnUiThread { checkNetwork(1500) } }
        }
        try {
            if (Build.VERSION.SDK_INT >= 24) cm.registerDefaultNetworkCallback(cb) else cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
            netCb = cb
        } catch (_: Exception) {}
    }

    /** hold the StreamMe icon: Search, Live TV, TV Guide, last channel */
    private fun shortcuts(list: List<Pair<String, String>>) {
        try {
            val l = list.mapIndexedNotNull { i, (id, label) ->
                val icon = when (id) { "search" -> R.drawable.sc_search; "live" -> R.drawable.sc_live; "guide" -> R.drawable.sc_guide; "last" -> R.drawable.sc_last; else -> return@mapIndexedNotNull null }
                ShortcutInfoCompat.Builder(this, id).setShortLabel(label).setIcon(IconCompat.createWithResource(this, icon)).setRank(i)
                    .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("open", "view:$id")).build()
            }
            if (l.isEmpty()) ShortcutManagerCompat.removeAllDynamicShortcuts(this) else ShortcutManagerCompat.setDynamicShortcuts(this, l)
        } catch (_: Exception) {}
    }
}
