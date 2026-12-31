package app.streamme.core

import java.io.IOException
import java.io.Reader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** the names are read on all the processor's cores, a few hundred at a time, in the order they came */
internal fun <T : Any> many(r: Reader, read: (Map<*, *>) -> T?): List<T> {
    val pool = MANY; val parts = ArrayList<java.util.concurrent.Future<List<T>>>(); var part = ArrayList<Map<*, *>>(400); var done = 0
    fun send() { if (part.isEmpty()) return; val p = part; part = ArrayList(400); parts.add(pool.submit(java.util.concurrent.Callable { p.mapNotNull(read) })); if (parts.size - done > 24) { parts[done].get(); done++ } }
    JsonReader(r).array { m -> part.add(m); if (part.size == 400) send() }; send()
    return ArrayList<T>().also { l -> for (p in parts) l.addAll(p.get()) }
}
private val MANY by lazy { java.util.concurrent.Executors.newFixedThreadPool(maxOf(2, Runtime.getRuntime().availableProcessors())) { Thread(it).apply { isDaemon = true; priority = 4 } } }

class HttpStatus(val code: Int) : IOException("HTTP $code")

/** Fetches an address and hands the answer to [read] while it arrives. Throws [HttpStatus] or IOException. */
interface Http {
    suspend fun <T> get(url: String, onBytes: (Long) -> Unit = {}, read: (Reader) -> T): T
}

/** The provider, with other addresses to go to when its server doesn't answer. */
class Api(private val http: Http, val account: Account, private val backups: List<String> = emptyList(), private val onSwitch: (String) -> Unit = {}) {
    @Volatile var current: Account = account; private set

    suspend fun <T> get(query: String, onBytes: (Long) -> Unit = {}, read: (Reader) -> T): T {
        val used = current
        try { return http.get(used.api(query), onBytes, read) }
        catch (e: CancellationException) { throw e }
        catch (e: IOException) {
            if (e is HttpStatus && e.code < 500) throw e
            if (current === used && !switchFrom(used)) throw e
            return http.get(current.api(query), onBytes, read)
        }
    }
    suspend fun json(query: String): Any? = get(query) { JsonReader(it).value() }
    suspend fun playlist(output: String, onBytes: (Long) -> Unit, read: (Reader) -> RawLibrary): RawLibrary = http.get(current.playlist(output), onBytes, read)

    private suspend fun switchFrom(down: Account): Boolean {
        for (s in (listOf(account.server) + backups).map { it.trimEnd('/') }.distinct()) {
            if (s.isEmpty() || s == down.server) continue
            val a = down.copy(server = s)
            try {
                val ui = http.get(a.api()) { JsonReader(it).value() }.asMap()["user_info"] as? Map<*, *> ?: continue
                if (ui.str("auth") == "0") continue
                current = a; onSwitch(s); return true
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        return false
    }

    suspend fun account(now: Long): AccountInfo = Xtream.accountInfo(json(""), now)
    suspend fun show(t: Title): Xtream.Show = if (t.episodes.isNotEmpty()) Xtream.show(t) else Xtream.show(t, json("action=get_series_info&series_id=${Text.enc(t.id)}"))
    suspend fun movieInfo(t: Title): Map<*, *> = json("action=get_vod_info&vod_id=${Text.enc(Backup.rawId(t.id))}").asMap()["info"].asMap()
    suspend fun shortGuide(channelId: String, limit: Int): List<Programme> = Guide.read(json("action=get_short_epg&stream_id=${Text.enc(channelId)}&limit=$limit"))
    suspend fun fullGuide(channelId: String): List<Programme> = Guide.read(json("action=get_simple_data_table&stream_id=${Text.enc(channelId)}"))
}

/** What the loading screen shows. */
class Step(val label: String, val state: State, val detail: String = "") { enum class State { WAITING, ACTIVE, DONE, FAILED } }

class Loaded(val library: RawLibrary, val info: AccountInfo?, /** the second provider, when it answered */ val second: AccountInfo? = null)

class Loader(private val now: () -> Long, private val date: (Long) -> String, private val onSteps: (List<Step>) -> Unit = {}) {
    private val steps = LinkedHashMap<String, Step>()
    private fun step(label: String, state: Step.State, detail: String = "") {
        val copy = synchronized(steps) { steps[label] = Step(label, state, detail); steps.values.toList() }
        onSteps(copy)
    }

    /** Everything new from the provider. With [before], an update never wipes out what you have. */
    suspend fun load(api: Api, backup: Api? = null, before: RawLibrary? = null): Loaded = coroutineScope {
        step(CONNECT, Step.State.ACTIVE)
        val info = try { api.account(now()) }
        catch (e: Exception) {
            if (e is CancellationException || e is UserError) throw e
            if (e is HttpStatus && (e.code == 401 || e.code == 403)) throw UserError(WRONG)
            // no Xtream answer: this provider may only have a playlist
            if (before == null && (e is JsonException || e is HttpStatus)) return@coroutineScope Loaded(playlist(api), null)
            throw e
        }
        step(CONNECT, Step.State.DONE)
        step(ACCOUNT, Step.State.DONE, check(info))
        for (l in listOf(LIVE, MOVIES, SERIES)) step(l, Step.State.WAITING)

        suspend fun categories(action: String): List<Category> = try {
            api.get("action=$action") { r -> ArrayList<Category>().also { l -> JsonReader(r).array { m -> Xtream.category(m)?.let(l::add) } } }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }

        // null: that part didn't come (a busy server can answer with an error instead of a list)
        suspend fun <T : Any> items(from: Api, label: String, action: String, read: (Map<*, *>) -> T?): List<T>? {
            step(label, Step.State.ACTIVE)
            return try {
                val l = from.get("action=$action", { b -> step(label, Step.State.ACTIVE, Text.bytes(b)) }) { r -> if (Trial.on) many(r, read) else ArrayList<T>().also { l -> JsonReader(r).array { m -> read(m)?.let(l::add) } } }
                step(label, Step.State.DONE, "%,d".format(l.size)); l
            } catch (e: CancellationException) { throw e } catch (_: Exception) { step(label, Step.State.FAILED, "unavailable"); null }
        }
        val cl = async { categories("get_live_categories") }; val cm = async { categories("get_vod_categories") }; val cs = async { categories("get_series_categories") }
        val live = async { items(api, LIVE, "get_live_streams") { Xtream.channel(it) } }
        val movies = async { items(api, MOVIES, "get_vod_streams") { Xtream.movie(it) } }
        val series = async { items(api, SERIES, "get_series") { Xtream.series(it) } }
        val second = if (backup == null) null else async {
            try {
                val who = backup.account(now())
                val l = ArrayList<Channel>(); val f = ArrayList<Title>()
                backup.get("action=get_live_streams") { r -> JsonReader(r).array { m -> Xtream.channel(m, 2)?.let(l::add) } }
                backup.get("action=get_vod_streams") { r -> JsonReader(r).array { m -> Xtream.movie(m, 2)?.let(f::add) } }
                step(SECOND, Step.State.DONE, "%,d".format(l.size + f.size)); Triple(l, f, who)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { step(SECOND, Step.State.FAILED, (e as? UserError)?.message ?: "unavailable"); null }
        }
        var raw = keep(before, live.await(), movies.await(), series.await(), mapOf(Kind.LIVE to cl.await(), Kind.MOVIE to cm.await(), Kind.SERIES to cs.await()))
        val more = second?.await(); more?.let { (l, f) -> raw = Backup.join(raw, l, f) }
        if (raw.size == 0) throw UserError("Your account works, but the server returned no channels or titles.")
        Loaded(raw, info, more?.third)
    }

    private fun keep(before: RawLibrary?, live: List<Channel>?, movies: List<Title>?, series: List<Title>?, cats: Map<Kind, List<Category>>): RawLibrary {
        if (before == null) return RawLibrary(false, now(), cats, live.orEmpty(), movies.orEmpty(), series.orEmpty())
        // a part that fails or comes back empty keeps the old one
        val oldLive = before.channels.filter { it.source == 1 }; val oldMovies = before.movies.filter { it.source == 1 }
        val l = live.orEmpty().ifEmpty { oldLive }; val m = movies.orEmpty().ifEmpty { oldMovies }; val s = series.orEmpty().ifEmpty { before.series }
        fun c(k: Kind, kept: Boolean) = if (kept) before.categories[k].orEmpty() else cats[k].orEmpty().ifEmpty { before.categories[k].orEmpty() }
        val old = oldLive.size + oldMovies.size + before.series.size
        if (old > 50 && l.size + m.size + s.size < old * 0.25) throw UserError("The server sent a much smaller library than before, so your current one was kept.")
        return RawLibrary(false, now(), mapOf(Kind.LIVE to c(Kind.LIVE, l === oldLive), Kind.MOVIE to c(Kind.MOVIE, m === oldMovies), Kind.SERIES to c(Kind.SERIES, s === before.series)), l, m, s)
    }

    private suspend fun playlist(api: Api): RawLibrary {
        step(CONNECT, Step.State.DONE, "playlist mode"); step(PLAYLIST, Step.State.ACTIVE)
        return api.playlist("ts", { step(PLAYLIST, Step.State.ACTIVE, Text.bytes(it)) }) { read(it) }.also { step(PLAYLIST, Step.State.DONE, "%,d".format(it.size)) }
    }

    /** A playlist, from the provider or from a file on the device. */
    fun read(source: Reader): RawLibrary {
        val lib = try { Playlist.read(source, now()) } catch (e: Playlist.NotAPlaylist) {
            throw UserError(if (e.empty) "The playlist came back empty. That usually means a wrong username or password, or an expired account." else "That doesn’t look like a playlist. Check your username and password.")
        }
        if (lib.size == 0) throw UserError("The playlist has no entries.")
        return lib
    }

    private fun check(i: AccountInfo): String {
        if (i.status.isNotEmpty() && !i.status.equals("Active", true))
            throw UserError("Your account status is “${i.status}”." + (if (i.expiresAt > 0) " It expired on ${date(i.expiresAt)}." else "") + " Contact your provider.")
        return if (i.expiresAt > 0) "active until ${date(i.expiresAt)}" else "active"
    }

    companion object {
        const val CONNECT = "Connecting to server"; const val ACCOUNT = "Checking your account"; const val LIVE = "Live channels"
        const val MOVIES = "Movies"; const val SERIES = "Series"; const val SECOND = "Second provider"; const val PLAYLIST = "Downloading playlist"
        private const val WRONG = "Wrong username or password. Check them and try again."

        fun explain(e: Throwable): String = when (e) {
            is UserError -> e.message!!
            is HttpStatus -> "The server answered with an error (HTTP ${e.code}). Check the server address."
            is JsonException -> "The server’s answer couldn’t be read. Check the server address."
            is IOException -> "Couldn’t reach the server. Check the server address and your internet connection."
            else -> "Something went wrong."
        }
    }
}
