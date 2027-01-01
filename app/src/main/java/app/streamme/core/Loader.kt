package app.streamme.core

import java.io.IOException
import java.io.File
import java.io.Reader
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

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

class Loaded(val library: RawLibrary, val info: AccountInfo?, /** the second provider, when it answered */ val second: AccountInfo? = null,
    /** lists the provider didn't send this time: ask again soon */ val missing: Set<Kind> = emptySet())

/** An update that is already saved on the device. */
class Updated(val info: AccountInfo, val second: AccountInfo?, val size: Int, val missing: Set<Kind>)

/** Works out names on all the processor's cores, a few hundred at a time, and keeps the order they came in. */
internal fun <T : Any> many(r: Reader, read: (Map<*, *>) -> T?): List<T> {
    val cores = Runtime.getRuntime().availableProcessors()
    val out = ArrayList<T>()
    if (cores < 2) { JsonReader(r).array { m -> read(m)?.let(out::add) }; return out }
    val waiting = ArrayDeque<Future<List<T>>>(); var part = ArrayList<Map<*, *>>(PART)
    fun take() { try { out.addAll(waiting.removeFirst().get()) } catch (e: ExecutionException) { throw e.cause ?: e } }
    fun send() { if (part.isEmpty()) return; val p = part; part = ArrayList(PART); waiting.add(POOL.submit(Callable { p.mapNotNull(read) })); if (waiting.size > cores * 2) take() }
    JsonReader(r).array { m -> part.add(m); if (part.size == PART) send() }
    send(); while (waiting.isNotEmpty()) take()
    return out
}
private const val PART = 300
private val POOL by lazy { Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(1, 6)) { Thread(it, "names").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } } }

class Loader(private val now: () -> Long, private val date: (Long) -> String, private val onSteps: (List<Step>) -> Unit = {}) {
    private val steps = LinkedHashMap<String, Step>()
    private fun step(label: String, state: Step.State, detail: String = "") {
        val copy = synchronized(steps) { steps[label] = Step(label, state, detail); steps.values.toList() }
        onSteps(copy)
    }

    /** Everything from the provider, when you sign in. */
    suspend fun load(api: Api, backup: Api? = null): Loaded = coroutineScope {
        step(CONNECT, Step.State.ACTIVE)
        val info = try { api.account(now()) }
        catch (e: Exception) {
            if (e is CancellationException || e is UserError) throw e
            if (e is HttpStatus && (e.code == 401 || e.code == 403)) throw UserError(WRONG)
            // no Xtream answer: this provider may only have a playlist
            if (e is JsonException || e is HttpStatus) return@coroutineScope Loaded(playlist(api), null)
            throw e
        }
        step(CONNECT, Step.State.DONE)
        step(ACCOUNT, Step.State.DONE, check(info))
        for (l in listOf(LIVE, MOVIES, SERIES)) step(l, Step.State.WAITING)

        // null: that part didn't come (a busy server can answer with an error instead of a list)
        suspend fun <T : Any> items(from: Api, label: String, action: String, read: (Map<*, *>) -> T?): List<T>? {
            step(label, Step.State.ACTIVE)
            return try {
                val l = from.get("action=$action", { b -> step(label, Step.State.ACTIVE, Text.bytes(b)) }) { r -> many(r, read) }
                step(label, Step.State.DONE, "%,d".format(l.size)); l
            } catch (e: CancellationException) { throw e } catch (_: Exception) { step(label, Step.State.FAILED, "unavailable"); null }
        }
        val cl = async { categories(api, "get_live_categories") }; val cm = async { categories(api, "get_vod_categories") }; val cs = async { categories(api, "get_series_categories") }
        val live = async { items(api, LIVE, "get_live_streams") { Xtream.channel(it) } }
        val movies = async { items(api, MOVIES, "get_vod_streams") { Xtream.movie(it) } }
        val series = async { items(api, SERIES, "get_series") { Xtream.series(it) } }
        val second = if (backup == null) null else async {
            try {
                val who = backup.account(now())
                val l = backup.get("action=get_live_streams") { r -> many(r) { Xtream.channel(it, 2) } }
                val f = backup.get("action=get_vod_streams") { r -> many(r) { Xtream.movie(it, 2) } }
                step(SECOND, Step.State.DONE, "%,d".format(l.size + f.size)); Triple(l, f, who)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { step(SECOND, Step.State.FAILED, (e as? UserError)?.message ?: "unavailable"); null }
        }
        val l = live.await(); val m = movies.await(); val s = series.await()
        val missing = listOfNotNull(if (l == null) Kind.LIVE else null, if (m == null) Kind.MOVIE else null, if (s == null) Kind.SERIES else null).toSet()
        var raw = RawLibrary(false, now(), mapOf(Kind.LIVE to cl.await(), Kind.MOVIE to cm.await(), Kind.SERIES to cs.await()), l.orEmpty(), m.orEmpty(), s.orEmpty())
        val more = second?.await(); more?.let { (l, f) -> raw = Backup.join(raw, l, f) }
        if (raw.size == 0) throw UserError("Your account works, but the server returned no channels or titles.")
        Loaded(raw, info, more?.third, missing)
    }

    /**
     * The same on a device with little memory: one list at a time, straight to [file], and only then opened. A cheap TV box
     * with a very big library would otherwise be out of memory half way, and Android would close StreamMe.
     */
    suspend fun loadCarefully(api: Api, backup: Api?, file: File): Loaded {
        step(CONNECT, Step.State.ACTIVE)
        val info = try { api.account(now()) }
        catch (e: Exception) {
            if (e is CancellationException || e is UserError) throw e
            if (e is HttpStatus && (e.code == 401 || e.code == 403)) throw UserError(WRONG)
            if (e is JsonException || e is HttpStatus) return Loaded(playlist(api), null)
            throw e
        }
        step(CONNECT, Step.State.DONE); step(ACCOUNT, Step.State.DONE, check(info))
        for (l in listOf(LIVE, MOVIES, SERIES)) step(l, Step.State.WAITING)
        val u = update(api, backup, RawLibrary(false, 0, emptyMap(), emptyList(), emptyList(), emptyList()), file, info)
        System.gc()
        return Loaded(Cache.load(file) ?: throw IOException("Couldn't read the new library"), info, u.second, u.missing)
    }

    private suspend fun categories(from: Api, action: String): List<Category> = try {
        from.get("action=$action") { r -> ArrayList<Category>().also { l -> JsonReader(r).array { m -> Xtream.category(m)?.let(l::add) } } }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }

    /**
     * An update while StreamMe is in use. It goes straight to [file], one list after the other and one item at a time, so
     * there is never a second library in memory. A part that fails, or comes back empty, keeps what you had. Names that
     * haven't changed aren't worked out again.
     */
    suspend fun update(api: Api, backup: Api?, before: RawLibrary, file: File, /** the first time: already asked */ known: AccountInfo? = null): Updated {
        val info = known ?: api.account(now()).also { check(it) }; val first = known != null
        val w = Cache.Writer(file); val join = if (backup == null) null else Backup.Joiner(); val missing = HashSet<Kind>()
        try {
            val cats = mapOf(Kind.LIVE to categories(api, "get_live_categories"), Kind.MOVIE to categories(api, "get_vod_categories"), Kind.SERIES to categories(api, "get_series_categories"))
            val kept = HashSet<Kind>()
            suspend fun part(kind: Kind, to: Cache.Writer.Part, action: String, old: List<Item>, read: (Map<*, *>) -> Item?) {
                val label = when (kind) { Kind.LIVE -> LIVE; Kind.MOVIE -> MOVIES; else -> SERIES }; if (first) step(label, Step.State.ACTIVE)
                fun add(i: Item) { if (first && to.size % 8000 == 7999) System.gc()   // (what Android keeps outside the app's own memory is only let go of then)
                    when (i) { is Channel -> { to.add(i); join?.has(i) }; is Title -> { to.add(i); if (i.kind == Kind.MOVIE) join?.has(i) } } }
                // [again]: the server broke off half way, so the first half is thrown away
                val came = try { api.get("action=$action", { b -> if (first) step(label, Step.State.ACTIVE, Text.bytes(b)) }) { r -> to.again(); JsonReader(r).array { m -> read(m)?.let(::add) } }; true }
                catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                if (first) step(label, if (came) Step.State.DONE else Step.State.FAILED, if (came) "%,d".format(to.size) else "unavailable")
                if (came && to.size > 0) return
                to.again(); old.forEach(::add); kept.add(kind)
                if (!came && old.isEmpty()) missing.add(kind)
            }
            val names = HashMap<String, ChannelName>(before.channels.size * 2); for (c in before.channels) if (c.source == 1) names[c.name] = c.tidy
            part(Kind.LIVE, w.live, "get_live_streams", before.channels.filter { it.source == 1 }) { m -> Xtream.channel(m) { names[it] } }
            names.clear()
            val titles = HashMap<String, TitleName>(before.movies.size * 2); for (t in before.movies) titles[t.fullName] = t.tidy
            part(Kind.MOVIE, w.movies, "get_vod_streams", before.movies.filter { it.source == 1 }) { m -> Xtream.movie(m) { titles[it] } }
            titles.clear(); for (t in before.series) titles[t.fullName] = t.tidy
            part(Kind.SERIES, w.series, "get_series", before.series) { m -> Xtream.series(m) { titles[it] } }
            titles.clear()
            val size = w.live.size + w.movies.size + w.series.size
            val old = before.channels.count { it.source == 1 } + before.movies.count { it.source == 1 } + before.series.size
            if (size == 0) throw UserError(if (first) "Your account works, but the server returned no channels or titles." else "The server returned no channels or titles, so your current library was kept.")
            if (old > 50 && size < old * 0.25) throw UserError("The server sent a much smaller library than before, so your current one was kept.")
            var second: AccountInfo? = null
            if (backup != null && join != null) try {
                val who = backup.account(now()); val l = ArrayList<Channel>(); val f = ArrayList<Title>()
                backup.get("action=get_live_streams") { r -> l.clear(); JsonReader(r).array { m -> Xtream.channel(m, 2)?.let(join::version)?.let(l::add) } }
                backup.get("action=get_vod_streams") { r -> f.clear(); JsonReader(r).array { m -> Xtream.movie(m, 2)?.let(join::version)?.let(f::add) } }
                l.forEach { w.live.add(it) }; f.forEach { w.movies.add(it) }; second = who
            } catch (e: CancellationException) { throw e } catch (_: Exception) {   // it didn't answer: keep its versions from last time
                before.channels.forEach { if (it.source == 2) w.live.add(it) }; before.movies.forEach { if (it.source == 2) w.movies.add(it) }
            }
            w.finish(now(), Kind.entries.associateWith { k -> if (k in kept) before.categories[k].orEmpty() else cats[k].orEmpty().ifEmpty { before.categories[k].orEmpty() } })
            return Updated(info, second, w.live.size + w.movies.size + w.series.size, missing)
        } finally { w.clean() }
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
