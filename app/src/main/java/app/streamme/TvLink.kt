package app.streamme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.streamme.player.Remote
import app.streamme.core.*
import app.streamme.ui.Overlay
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** Play on your TV: the phone sends what you're watching to StreamMe on a TV box on the same home network. */
class TvLink(private val app: AppModel) {
    class Tv(val name: String, val host: String, val port: Int, val token: String = "") { val raw: Map<String, Any?> get() = mapOf("name" to name, "host" to host, "port" to port, "token" to token) }

    /* ---------- the TV ---------- */
    /** this TV's name on the network, once it's listening */
    var listeningAs by mutableStateOf(""); private set
    /** the code to show for a phone that wants to pair */
    var code by mutableStateOf(""); private set
    fun listen(on: Boolean) {
        if (!app.tv) return
        if (!on || !app.has("playOnTv")) { Remote.stopTv(); listeningAs = ""; return }
        Remote.onCode = { c -> app.scope.launch { code = c; app.overlays.removeAll { it is Overlay.PairCode }; if (c.isNotEmpty()) app.open(Overlay.PairCode) } }
        Remote.onPlay = { json -> app.scope.launch { received(json) } }
        listeningAs = if (Remote.startTv(app.ctx)) Remote.deviceName(app.ctx) else ""
    }
    fun received(json: String) {
        val o = Json.parseOrNull(json).asMap(); val key = o.str("key"); val from = o.str("from").ifEmpty { "your phone" }; val lib = app.library ?: return
        app.overlays.removeAll { it is Overlay.PairCode }
        when {
            key.startsWith("live:") -> { val c = lib.channel(key); if (c == null) app.toast("That channel isn’t in this TV’s list") else { app.play(c, listOf(c)); app.toast("From $from: ${c.item.name}") } }
            key.startsWith("movie:") -> { val c = lib.title(key); if (c == null) app.toast("That film isn’t in this TV’s library") else { app.play(c, lib.item(key) as? Title ?: c.item, o.num("pos"), true); app.toast("From $from: ${c.name}") } }
            key.startsWith("ep:") -> { val h = o["hist"] as? Map<*, *> ?: return; app.saved.started(h, o.num("pos"), o.num("dur")); app.touch(); app.mine.history[key]?.let { app.goOn(it) }; app.toast("From $from: ${o.str("title")}") }
        }
    }

    companion object {
        /** "192.168.1.20:8790" and the like: an address inside a home network, never one on the internet */
        fun atHome(address: String): Boolean {
            val host = address.trim().substringAfter("://").substringBefore('/').substringBefore(':')
            val n = host.split('.').map { it.toIntOrNull() ?: -1 }
            if (n.size != 4 || n.any { it !in 0..255 } || host.any { it !in '0'..'9' && it != '.' }) return false
            return n[0] == 10 || n[0] == 192 && n[1] == 168 || n[0] == 172 && n[1] in 16..31 || n[0] == 169 && n[1] == 254
        }
    }

    /* ---------- the phone ---------- */
    val target: Tv? get() { app.changes; return if (app.tv || !app.has("playOnTv")) null else read() }
    private fun read(): Tv? = (app.store["tvTarget"] as? Map<*, *>)?.takeIf { it.str("host").isNotEmpty() }?.let { Tv(it.str("name"), it.str("host"), it.int("port"), it.str("token")) }
    fun forget() { app.store["tvTarget"] = null; app.changed() }

    suspend fun find(): List<Tv> = suspendCancellableCoroutine { c ->
        Remote.discover(app.ctx, 5000) { l -> if (c.isActive) c.resume(Json.parseOrNull(l.toString()).asList().map { it.asMap() }.map { Tv(it.str("name"), it.str("host"), it.int("port")) }) }
    }
    private suspend fun ask(tv: Tv, path: String, body: Map<String, Any?>): Pair<Int, Map<*, *>> = suspendCancellableCoroutine { c ->
        Remote.post("http://${tv.host}:${tv.port}/$path", Json.write(body), tv.token) { status, text -> if (c.isActive) c.resume(status to Json.parseOrNull(text).asMap()) }
    }
    /** asks the TV to show a code; false when it doesn't answer */
    suspend fun askForCode(tv: Tv): Boolean = ask(tv, "pair", emptyMap()).first != 0
    /** null when it worked, else what to say */
    suspend fun pair(tv: Tv, code: String): String? {
        val (status, answer) = ask(tv, "pair", mapOf("code" to code)); val token = answer.str("token")
        if (status != 200 || token.isEmpty()) return if (status == 403) "That’s not the code on the TV. Try again." else if (status == 401) "The TV is showing a new code. Type that one." else "The TV didn’t answer."
        app.store["tvTarget"] = Tv(answer.str("name").ifEmpty { tv.name }, tv.host, tv.port, token).raw; app.changed(); return null
    }
    fun send(key: String, title: String, position: Double = 0.0) {
        val tv = target ?: return; val h = app.mine.history[key]; app.toast("Sending to ${tv.name}…")
        app.scope.launch {
            val (status, _) = ask(tv, "play", mapOf("key" to key, "title" to title, "sub" to "", "pos" to position, "dur" to (h?.duration ?: 0.0), "hist" to h?.raw, "from" to Remote.deviceName(app.ctx)))
            app.toast(when (status) { 200 -> "Playing on ${tv.name}"; 403 -> "The TV doesn’t know this phone any more. Pair it again in Settings → Player."; else -> "The TV didn’t answer. Is StreamMe open on it, on the same network?" })
        }
    }
}
