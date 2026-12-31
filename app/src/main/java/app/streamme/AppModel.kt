package app.streamme

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.reelbox.BuildConfig
import app.reelbox.Diag
import app.reelbox.Downloads
import app.reelbox.Episodes
import app.reelbox.MultiSession
import app.reelbox.MultiViewActivity
import app.reelbox.PlaySession
import app.reelbox.PlayerActivity
import app.reelbox.Recorder
import app.reelbox.Reminders
import app.reelbox.WidgetData
import app.reelbox.isTvDevice
import app.streamme.core.*
import app.streamme.ui.Overlay
import app.streamme.ui.Page
import java.io.File
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Stage { START, SIGN_IN, LOADING, READY }

/** Your own things, ready for the screens: worked out once after every change instead of for every card. */
class Mine(val list: List<String>, val history: Map<String, Watched>, val goOn: List<Watched>) { val keys: Set<String> = list.toHashSet() }

/** The whole app's state. The screens read it; everything that happens goes through here. */
class AppModel(val ctx: Context, private val http: Http = AndroidHttp(), dir: File = ctx.filesDir, val tv: Boolean = ctx.isTvDevice()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val writer = Executors.newSingleThreadExecutor()
    private val libraryDir = File(dir, "library")
    val store = Store(File(dir, "streamme.json")) { writer.execute(it) }

    var stage by mutableStateOf(Stage.START); private set
    var steps by mutableStateOf<List<Step>>(emptyList()); private set
    var signInError by mutableStateOf(""); private set
    var library by mutableStateOf<Library?>(null); private set
    var mine by mutableStateOf(Mine(emptyList(), emptyMap(), emptyList())); private set
    var profile by mutableStateOf(Profile("main", "Me")); private set
    var info by mutableStateOf<AccountInfo?>(null); private set
    var updating by mutableStateOf(false); private set
    var unlocked by mutableStateOf(false); private set
    var online by mutableStateOf(true)
    /** goes up when a setting changes, so what reads settings is drawn again */
    var changes by mutableIntStateOf(0); private set
    /** moves every half minute: what's on now */
    var minute by mutableLongStateOf(System.currentTimeMillis())

    private var pageNow by mutableStateOf(Page.HOME); private var queryNow by mutableStateOf("")
    var page: Page get() = pageNow; set(v) { if (v != pageNow) park?.invoke(); pageNow = v }
    var query: String get() = queryNow; set(v) { if (v.isEmpty() != queryNow.isEmpty()) park?.invoke(); queryNow = v }
    /** on a TV: puts the remote somewhere safe before the page it's on goes away */
    var park: (() -> Unit)? = null
    val overlays = mutableStateListOf<Overlay>()
    /** the category you're in, for Live TV, the guide, films and series */
    val category = mutableStateMapOf<String, String>()
    var lastChannel by mutableStateOf(""); private set
    private var channelBefore = ""

    /** how many times a button was pressed on the remote */
    var keys = 0

    lateinit var account: Account; private set
    lateinit var saved: Saved; private set
    lateinit var api: Api; private set
    lateinit var guide: GuideSource; private set
    var fromFile = false; private set
    private var countries: Map<String, String> = emptyMap()
    private var loading: Job? = null
    private val shows = HashMap<String, Xtream.Show>()

    /* ---------- small things the screens ask for ---------- */
    fun now(): Long = System.currentTimeMillis() + (info?.clockSkew ?: 0)
    fun toast(text: String) { scope.launch { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() } }
    /** 20:30 or 8:30 PM, whichever this device is set to */
    fun clock(ms: Long): String = java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a", Locale.ENGLISH).format(Date(ms))
    fun date(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, english).format(Date(ms))
    /** English words, with the clock and dates the way this device's country writes them */
    private val english: Locale by lazy { Locale.Builder().setLanguage("en").setRegion(Locale.getDefault().country.takeIf { it.length == 2 } ?: "GB").build() }
    fun day(ms: Long): String {
        val f = java.text.SimpleDateFormat("yyyyDDD", Locale.ROOT); val d = f.format(Date(ms))
        return when (d) {
            f.format(Date(now())) -> "Today"; f.format(Date(now() + DAY)) -> "Tomorrow"; f.format(Date(now() - DAY)) -> "Yesterday"
            else -> java.text.SimpleDateFormat("EEEE d MMMM", english).format(Date(ms))
        }
    }
    fun open(o: Overlay) { overlays.add(o) }
    fun close(o: Overlay) { overlays.remove(o) }
    fun go(p: Page) { query = ""; page = p }

    /* ---------- settings ---------- */
    fun pref(name: String, default: String = ""): String { changes; return store["prefs"].asMap().str(name).ifEmpty { default } }
    fun setPref(name: String, value: String) { store["prefs"] = store["prefs"].asMap() + (name to value); changes++; if (name in listOf("chanVer", "verLang", "verQuality", "merge")) rebuildSoon() }
    fun has(id: String): Boolean {
        changes
        val f = Features.byId(id) ?: return true
        if (f.only.isNotEmpty() && (f.only == "tv") != tv) return false
        if (f.needs != null && !has(f.needs)) return false
        return when (id) {
            "merge" -> pref("merge") != "off"; "chanMerge" -> pref("chanVer") != "off"; "dataSaver" -> pref("dataSaver") != "off"; "bgAudio" -> pref("bgAudio") == "on"
            else -> store["feat"].asMap()[id] as? Boolean ?: Features.default(f, tv)
        }
    }
    fun turn(id: String, on: Boolean) {
        when (id) {
            "merge", "dataSaver", "bgAudio" -> setPref(id, if (on) "on" else "off")
            "chanMerge" -> setPref("chanVer", if (on) "auto" else "off")
            else -> store["feat"] = store["feat"].asMap() + (id to on)
        }
        changes++
        if (id == "countries") rebuildSoon()
        if (id == "bootStart") when (app.reelbox.BootStart.set(ctx, on)) {
            "askOverlay" -> { toast("Allow StreamMe to show over other apps, so it can open when the box starts."); try { ctx.startActivity(app.reelbox.BootStart.overlayIntent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
            "unavailable" -> toast("This TV box doesn’t let apps start by themselves.")
        }
        if (id == "newEps") watchEpisodes()
        syncOutside()
    }
    fun resetFeatures() { store["feat"] = null; store["prefs"] = store["prefs"].asMap() - setOf("merge", "chanVer", "dataSaver", "bgAudio"); changes++; rebuildSoon() }
    fun saverOn(): Boolean = has("dataSaver") && Diag.isMetered(ctx)

    /* ---------- starting and signing in ---------- */
    fun start() {
        if (stage != Stage.START) return
        PlaySession.onPlayed = { json -> scope.launch { played(json) } }
        scope.launch { while (true) { delay(30_000); minute = System.currentTimeMillis() } }
        val l = store["login"].asMap()
        val file = l["fileMode"] == true; val a = Account(l.str("server"), l.str("user"), l.str("pass"))
        if (!file && (a.server.isEmpty() || a.user.isEmpty() || a.pass.isEmpty())) { stage = Stage.SIGN_IN; return }
        use(if (file) Account("file", l.str("fileName"), "") else a, file)
        scope.launch {
            val raw = withContext(Dispatchers.IO) { Cache.load(libraryFile()) }
            if (raw != null) { ready(raw); if (!file) { if (now() - raw.savedAt > refreshEvery()) refresh(true) else checkQuietly() } }
            else if (file) { store["login"] = null; stage = Stage.SIGN_IN } else load()
        }
    }

    val lastServer: String get() = store["login"].asMap().str("server")
    val lastUser: String get() = store["login"].asMap().str("user")

    private fun use(a: Account, file: Boolean) {
        account = a; fromFile = file; saved = Saved(store, a.id) { System.currentTimeMillis() }; info = savedInfo()
        val backups = store["settings"].asMap()["backups"].asList().map { it.toString() }
        api = Api(http, a, backups) { s -> toast("The server wasn’t answering, so StreamMe switched to ${s.substringAfter("://")}") }
        guide = GuideSource(api, { library!! }, { System.currentTimeMillis() }); shows.clear()
    }

    fun signIn(server: String, user: String, pass: String, remember: Boolean) {
        val a = Account.parse(server, user, pass)
        if (a == null) { signInError = "Fill in the server address from your provider."; return }
        if (a.user.isEmpty() || a.pass.isEmpty()) { signInError = "Fill in your username and password."; return }
        store["terms"] = 2L
        store["login"] = if (remember) mapOf("server" to a.server, "user" to a.user, "pass" to a.pass, "remember" to true) else mapOf("server" to a.server, "user" to a.user, "remember" to false)
        use(a, false); load()
    }

    private fun load() {
        signInError = ""; steps = emptyList(); stage = Stage.LOADING
        loading?.cancel()
        loading = scope.launch {
            try {
                val r = loader().load(api)
                info = r.info; saveInfo()
                withContext(Dispatchers.IO) { Cache.save(libraryFile(), r.library) }
                ready(r.library)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { signInError = Loader.explain(e); stage = Stage.SIGN_IN }
        }
    }
    fun cancelLoading() { loading?.cancel(); stage = Stage.SIGN_IN }
    private fun loader() = Loader({ System.currentTimeMillis() }, ::date) { l -> scope.launch { steps = l } }

    fun openPlaylist(uri: Uri, name: String) {
        signInError = ""; steps = listOf(Step("Reading $name", Step.State.ACTIVE)); stage = Stage.LOADING
        loading = scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.reader().use { loader().read(it) } }
                store["login"] = mapOf("fileMode" to true, "fileName" to name, "remember" to true); store["terms"] = 2L
                use(Account("file", name, ""), true)
                withContext(Dispatchers.IO) { Cache.save(libraryFile(), raw) }
                ready(raw)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { signInError = if (e is UserError) "That doesn’t look like a playlist." else "Couldn’t open that file."; stage = Stage.SIGN_IN }
        }
    }

    private suspend fun ready(raw: RawLibrary) {
        profile = saved.profiles(account.user).let { l -> l.firstOrNull { it.id == saved.profile } ?: l[0] }
        unlocked = false; page = Page.HOME; query = ""; overlays.clear()
        for (p in PAGES) category[p] = saved.lastCategory(p).ifEmpty { ALL }
        build(raw); touch(); stage = Stage.READY
        syncOutside(); watchEpisodes(); for (r in reminders()) remind(r)
        val several = saved.profiles(account.user).size > 1
        if (several) open(Overlay.WhoIsWatching)
        else if (askCountries()) open(Overlay.CountryPicker(true))
        if (has("updates")) Updates.check(this, false)
        if (pref("startWith") == "live" && !several) lastWatchedChannel()?.let { play(it) }
        pendingOpen?.let { pendingOpen = null; openKey(it) }
    }

    fun signOut() {
        loading?.cancel(); store["login"] = mapOf("server" to if (fromFile) "" else account.server, "user" to if (fromFile) "" else account.user, "remember" to false)
        val f = libraryFile(); scope.launch(Dispatchers.IO) { f.delete() }
        overlays.clear(); library = null; info = null; signInError = ""; stage = Stage.SIGN_IN
        syncOutside()
    }

    private fun libraryFile(): File = File(libraryDir, MessageDigest.getInstance("SHA-1").digest(account.id.toByteArray()).joinToString("") { "%02x".format(it) } + ".bin")
    fun libraryBytes(): Long = libraryDir.listFiles()?.sumOf { it.length() } ?: 0

    private fun saveInfo() { info?.let { store["info:${account.id}"] = mapOf("status" to it.status, "exp" to it.expiresAt, "max" to it.maxConnections, "formats" to it.formats, "skew" to it.clockSkew) } }
    private fun savedInfo(): AccountInfo? = (store["info:${account.id}"] as? Map<*, *>)?.let { AccountInfo(it.str("status"), it.long("exp"), it.int("max"), 0, it["formats"].asList().map { f -> f.toString() }, it.long("skew")) }
    private fun checkQuietly() { scope.launch { try { info = api.account(System.currentTimeMillis()); saveInfo() } catch (e: CancellationException) { throw e } catch (_: Exception) {} } }

    /* ---------- the library ---------- */
    fun refreshEvery(): Long = when (val v = pref("autoRefresh", "3")) { "off" -> Long.MAX_VALUE; else -> (v.toLongOrNull() ?: 3) * 3_600_000L }
    fun refresh(quiet: Boolean) {
        if (updating || stage != Stage.READY || fromFile) return
        updating = true
        scope.launch {
            try {
                val r = Loader({ System.currentTimeMillis() }, ::date).load(api, before = library!!.raw)
                r.info?.let { info = it; saveInfo() }
                withContext(Dispatchers.IO) { Cache.save(libraryFile(), r.library) }
                shows.clear(); guide.clear(); build(r.library); touch(); syncOutside()
                if (!quiet) toast("Library updated")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) toast("Update failed. ${Loader.explain(e)}") }
            finally { updating = false }
        }
    }
    /** when you come back to the app: a new library if it's old, never on mobile data with the data saver on */
    fun resumed() {
        minute = System.currentTimeMillis()
        val lib = library ?: return
        touch()
        if (!saverOn() && online && System.currentTimeMillis() - lib.raw.savedAt > refreshEvery()) refresh(true)
    }

    private suspend fun build(raw: RawLibrary) {
        val p = profile; val open = unlocked; val saver = saverOn(); val chosen = chosenCountries()
        library = withContext(Dispatchers.Default) {
            countries = Countries.ofCategories(raw)
            val out = if (chosen == null) emptySet() else countries.filterValues { if (it == Countries.OTHER) !chosen.second else it !in chosen.first }.keys
            Library.build(raw, saved.rules(raw, p, open, Device.hevc, out, saver))
        }
    }
    private var building: Job? = null
    fun rebuildSoon() { val raw = library?.raw ?: return; building?.cancel(); building = scope.launch { build(raw); touch() } }

    fun touch() {
        val s = saved; val h = s.history()
        mine = Mine(s.list(), h.associateBy { it.key }, s.continueWatching().filter { w -> library?.let { l -> if (w.kind == "ep") l.title("series:" + w.seriesId) != null else l.title(w.key) != null } ?: true })
    }

    fun chosenCountries(): Pair<Set<String>, Boolean>? {
        if (!has("countries")) return null
        val m = store["countries:${account.id}"] as? Map<*, *> ?: return null
        return m["on"].asList().map { it.toString() }.toSet() to (m["other"] == true)
    }
    fun countryCounts(): List<Countries.Count> = library?.let { Countries.counts(it.raw, countries) }.orEmpty()
    fun chooseCountries(on: Set<String>?, other: Boolean) { store["countries:${account.id}"] = if (on == null) false else mapOf("on" to on.toList(), "other" to other); changes++; rebuildSoon() }
    private fun askCountries() = !fromFile && has("countries") && store["countries:${account.id}"] == null && (library?.raw?.channels?.size ?: 0) >= 1500

    /* ---------- profiles and the PIN ---------- */
    fun profiles(): List<Profile> { changes; return saved.profiles(account.user) }
    fun use(p: Profile) { saved.useProfile(p.id); profile = p; unlocked = false; for (x in PAGES) category[x] = saved.lastCategory(x).ifEmpty { ALL }; page = Page.HOME; query = ""; changes++; touch(); rebuildSoon(); syncOutside() }
    fun save(l: List<Profile>) { saved.saveProfiles(l); changes++; (l.firstOrNull { it.id == profile.id } ?: l[0]).let { if (it.id != profile.id) use(it) else { profile = it; rebuildSoon() } } }
    fun unlock(on: Boolean) { unlocked = on; rebuildSoon() }
    fun setPin(pin: String?) {
        if (pin != null && !saved.hasPin) library?.raw?.categories?.forEach { (k, l) -> l.filter { Names.isAdultCategory(it.name) }.forEach { saved.setCategory("locked", k, it.id, true) } }
        saved.setPin(pin); unlocked = false; changes++; rebuildSoon()
    }
    /** settings and other profiles are behind the PIN while a kids profile is in use */
    fun behindPin(then: () -> Unit) { if (profile.kids && saved.hasPin && !unlocked) open(Overlay.AskPin("Type the PIN to go on") { then() }) else then() }

    /* ---------- categories ---------- */
    fun choose(page: String, kind: Kind, id: String) { category[page] = id; saved.setLastCategory(page, id); if (!id.startsWith("__")) saved.usedCategory(kind, id); changes++ }
    fun mark(what: String, kind: Kind, id: String, on: Boolean) { saved.setCategory(what, kind, id, on); changes++; if (what != "pinned") rebuildSoon() }
    fun marked(what: String, kind: Kind): List<String> { changes; return saved.categories(what, kind) }
    fun setFormat(f: String) { store["settings"] = store["settings"].asMap() + ("liveFmt" to f); changes++ }
    fun setBackups(text: String) {
        val l = text.split(Regex("[\\s,]+")).filter { it.startsWith("http://") || it.startsWith("https://") }.map { it.trimEnd('/') }
        store["settings"] = store["settings"].asMap() + ("backups" to l)
        api = Api(http, account, l) { s -> toast("The server wasn’t answering, so StreamMe switched to ${s.substringAfter("://")}") }
        guide = GuideSource(api, { library!! }, { System.currentTimeMillis() })
    }
    var clearImages: (() -> Unit)? = null
    fun clearPictures() { clearImages?.invoke() }
    fun saveHome(order: List<String>, off: Set<String>) { saved.own("homeRows", mapOf("order" to order, "off" to off.toList())); changes++ }
    fun saveTheme(base: String, accent: String) { val t = mapOf("base" to base, "accent" to accent); saved.own("theme", t); if (profile.id == "main") store["theme"] = t; changes++ }
    fun hideNote(day: String) { store["expnote:${account.id}"] = day; changes++ }
    fun lists(): List<ChannelList> { changes; return saved.ownValue("chanLists").asList().map { it.asMap() }.filter { it.str("id").isNotEmpty() }.map { m -> ChannelList(m.str("id"), m.str("name"), m["keys"].asList().map { it.toString() }) } }
    fun saveLists(l: List<ChannelList>) { saved.own("chanLists", l.map { mapOf("id" to it.id, "name" to it.name, "keys" to it.keys) }); changes++ }

    fun channels(category: String): List<ChannelCard> {
        val l = library ?: return emptyList()
        fun of(keys: List<String>) = keys.mapNotNull { l.channel(it) }.distinct()
        return when {
            category == ALL -> l.channels
            category == FAVORITES -> of(mine.list.filter { it.startsWith("live:") })
            category == RECENT -> of(mine.history.values.filter { it.kind == "live" }.map { it.key })
            category == CATCH_UP -> l.channels.filter { it.catchUp != null }
            category.startsWith(LIST) -> of(lists().firstOrNull { LIST + it.id == category }?.keys.orEmpty())
            else -> l.channelsIn(category)
        }
    }
    fun titles(kind: Kind, category: String): List<TitleCard> {
        val l = library ?: return emptyList()
        return when (category) { ALL -> l.titles(kind); FAVORITES -> mine.list.filter { it.startsWith(kind.id + ":") }.mapNotNull { l.title(it) }.distinct(); else -> l.titlesIn(kind, category) }
    }

    /* ---------- My List, history ---------- */
    fun inList(card: TitleCard) = card.versions.any { it.key in mine.keys }
    fun toggleList(keys: List<String>) {
        val have = keys.filter { it in mine.keys }; val live = keys[0].startsWith("live:")
        if (have.isEmpty()) saved.toggle(keys[0]) else have.forEach { saved.toggle(it) }
        touch(); syncOutside(); if (keys[0].startsWith("series:")) watchEpisodes()
        toast(if (have.isEmpty()) (if (live) "Added to Favorites" else "Added to My List") else if (live) "Removed from Favorites" else "Removed from My List")
    }
    fun setWatched(card: TitleCard, on: Boolean) {
        if (card.item.kind == Kind.MOVIE) {
            if (on) saved.started(mapOf("key" to card.key, "k" to "movie", "id" to card.item.id, "name" to card.name, "logo" to card.item.logo, "ext" to card.item.ext), 1.0, 1.0)
            else saved.forget(card.versions.map { it.key }.toSet())
        } else { val ids = card.versions.map { it.id }.toSet(); saved.forget(mine.history.values.filter { it.kind == "ep" && it.seriesId in ids }.map { it.key }.toSet()) }
        touch()
    }
    fun forget(keys: Set<String>) { saved.forget(keys); touch(); syncOutside() }
    fun clearHistory() { saved.clearHistory(); touch(); syncOutside(); toast("Watch history cleared") }
    fun hide(card: TitleCard) { saved.hide(card.versions.map { it.key }, true); rebuildSoon(); toast("Hidden. Show it again in Settings → Films and series.") }
    fun showHidden() { saved.hide(saved.hidden(), false); changes++; rebuildSoon() }

    /* ---------- playing ---------- */
    private fun request(): PlayRequest {
        val feat = LinkedHashMap<String, Any?>(); for (f in Features.all(tv)) feat[f.id] = has(f.id); for (id in Features.LATER) feat[id] = false
        val local = localFiles()
        return PlayRequest(library!!, saved, api.current, info, accent = app.streamme.ui.accentFor(this), localFile = { local[it] }, extra = mapOf("feat" to feat))
    }
    private fun show(json: String) {
        PlaySession.payload = json
        // the player is its own task, so it can carry on in picture-in-picture while you browse
        try { ctx.startActivity(Intent(ctx, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Diag.log(ctx, "player: ${e.message}"); toast("Couldn’t start the player") }
        touch()
    }
    fun play(card: ChannelCard, list: List<ChannelCard> = channels(category["live"] ?: ALL), version: Channel = card.item) {
        if (card.item.isHeading) return
        if (lastChannel != card.key) { channelBefore = lastChannel; lastChannel = card.key }
        show(request().live(card, list, version, library?.channel(channelBefore)))
    }
    fun play(card: TitleCard, version: Title? = null, from: Double? = null) {
        if (card.item.kind != Kind.MOVIE) { open(Overlay.Details(card.key)); return }
        if (version == null && card.versions.size > 1 && pref("verAsk", "ask") == "ask") { open(Overlay.Versions(card.key)); return }
        show(request().movie(card, version ?: card.item, from))
    }
    fun play(card: TitleCard, series: Title, show: Xtream.Show, episode: Episode, from: Double? = null) = show(request().episode(card, series, show, episode, from))
    fun replay(card: ChannelCard, p: Programme) { request().replay(card, p, "${p.title} · ${day(p.start)} ${clock(p.start)}")?.let { show(it) } }
    fun playFile(title: String, sub: String, url: String, ext: String, hist: Map<*, *>?) {
        val resume = hist?.let { mine.history[it.str("key")]?.resume } ?: 0.0
        val feat = Features.all(tv).associate { it.id to has(it.id) }
        show(Json.write(mapOf("kind" to "movie", "index" to 0, "items" to listOf(mapOf("key" to (hist?.str("key") ?: url), "title" to title, "sub" to sub, "urls" to listOf(mapOf("url" to url, "ext" to ext)), "resume" to (resume * 1000).toLong(), "hist" to hist)),
            "prefs" to store["prefs"].asMap(), "feat" to feat, "accent" to app.streamme.ui.accentFor(this))))
    }
    /** goes on with something from Continue watching */
    fun goOn(w: Watched) {
        val l = library ?: return
        when (w.kind) {
            "live" -> l.channel(w.key)?.let { play(it) } ?: toast("This channel is no longer available")
            "movie" -> l.title(w.key)?.let { c -> play(c, l.item(w.key) as? Title ?: c.item) } ?: toast("This movie is no longer available")
            else -> {
                val c = l.title("series:" + w.seriesId); val s = l.item("series:" + w.seriesId) as? Title
                if (c == null || s == null) { toast("This series is no longer available"); return }
                scope.launch {
                    try { val sh = episodes(s); val e = sh.all.firstOrNull { it.id == w.id }; if (e == null) open(Overlay.Details(c.key)) else play(c, s, sh, e) }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { toast("Couldn’t load this episode") }
                }
            }
        }
    }
    fun lastWatchedChannel(): ChannelCard? = mine.history.values.firstOrNull { it.kind == "live" }?.let { library?.channel(it.key) }

    suspend fun episodes(series: Title): Xtream.Show {
        shows[series.id]?.let { return it }
        val s = api.show(series); shows[series.id] = s
        if (!fromFile) { val c = store["epcount:${account.id}"].asMap(); if (c.str(series.id) != s.all.size.toString()) { store["epcount:${account.id}"] = c + (series.id to s.all.size); watchEpisodes() } }
        return s
    }

    private fun played(json: String) {
        if (!::saved.isInitialized) return
        saved.report(json)
        val live = Json.parseOrNull(json).asList().map { it.asMap()["hist"].asMap() }.filter { it.str("k") == "live" }.map { it.str("key") }
        live.lastOrNull()?.let { k -> if (k != lastChannel) { channelBefore = live.dropLast(1).lastOrNull() ?: lastChannel; lastChannel = library?.channel(k)?.key ?: k } }
        touch(); syncOutside()
    }

    fun canMulti() = has("multiView") && !fromFile && (info?.maxConnections ?: 0) >= 2
    fun multiView(first: ChannelCard) {
        val list = (listOf(first) + channels(category["live"] ?: ALL).filter { !it.item.isHeading && it !== first }.take(600))
        MultiSession.payload = Json.write(mapOf("n" to info!!.maxConnections.coerceIn(2, 4), "first" to first.key, "chans" to list.map { c ->
            mapOf("key" to c.key, "name" to c.item.name, "num" to c.item.number, "urls" to Xtream.liveLinks(c.item, api.current, "auto", info?.formats.orEmpty()).map { mapOf("url" to it.url, "ext" to it.ext) }) }))
        MultiSession.onWatch = { key -> scope.launch { openKey(key) } }
        try { ctx.startActivity(Intent(ctx, MultiViewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("Couldn’t open multi-view") }
    }

    /** the channel number being typed on the remote */
    var typed by mutableStateOf(""); private set
    private var typing: Job? = null
    fun digit(d: Int): Boolean {
        if (stage != Stage.READY || overlays.isNotEmpty() || query.isNotEmpty() || page != Page.LIVE && page != Page.GUIDE || !has("numKeys")) return false
        typed = (typed + d).takeLast(5); typing?.cancel()
        typing = scope.launch {
            delay(1600); val n = typed.toIntOrNull() ?: 0; typed = ""
            val l = channels(category["live"] ?: ALL).filter { !it.item.isHeading }
            l.getOrNull(n - 1)?.let { play(it, l) } ?: toast("No channel $n here")
        }
        return true
    }

    /* ---------- reminders and recordings ---------- */
    fun reminders(): List<Map<*, *>> { changes; return saved.ownValue("reminders").asList().map { it.asMap() }.filter { it.long("end") > now() } }
    fun reminded(c: Channel, p: Programme) = reminders().any { it.str("id") == "${c.id}@${p.start}" }
    fun toggleReminder(c: Channel, p: Programme) {
        val id = "${c.id}@${p.start}"; val l = reminders()
        if (l.any { it.str("id") == id }) { saved.own("reminders", l.filter { it.str("id") != id }); Reminders.cancel(ctx, id); toast("Reminder removed") }
        else { val r = mapOf("id" to id, "sid" to c.id, "ch" to c.name, "title" to p.title, "start" to p.start, "end" to p.end); saved.own("reminders", l + r); remind(r); askNotifications?.invoke(); toast("Reminder set for ${clock(p.start)}") }
        changes++
    }
    private fun remind(r: Map<*, *>) {
        if (has("reminders")) try { Reminders.set(ctx, Json.write(mapOf("id" to r.str("id"), "at" to r.long("start") - 60_000 - (info?.clockSkew ?: 0), "title" to "${r.str("title")} starts soon", "text" to "${r.str("ch")} · ${clock(r.long("start"))}", "key" to "live:" + r.str("sid")))) } catch (_: Exception) {}
    }
    var askNotifications: (() -> Unit)? = null
    /** starts listening; null when this device has no speech input */
    var voice: (() -> Unit)? by mutableStateOf(null)

    fun recordings(): List<Map<*, *>> = try { Json.parse(Recorder.list(ctx)).asList().map { it.asMap() } } catch (_: Exception) { emptyList() }
    fun record(card: ChannelCard, p: Programme) {
        val back = card.catchUp; val skew = info?.clockSkew ?: 0
        val kept = back != null && p.start > now() - maxOf(1, back.catchUpDays) * DAY + 3_600_000
        if (!kept && p.end <= now()) { toast("That programme has ended, and this channel has no catch-up."); return }
        val o = mapOf("id" to card.item.id.filter { it.isLetterOrDigit() } + "_" + p.start / 60000, "key" to card.key, "title" to p.title.ifEmpty { "Programme" }, "ch" to card.item.name, "start" to p.start - skew, "end" to p.end - skew,
            "live" to card.item.url.ifEmpty { api.current.live(card.item.id, "ts") }, "arc" to if (kept) Guide.replayUrl(back!!, p, api.current) else "", "where" to pref("recWhere", "auto"), "maxCons" to (info?.maxConnections ?: 0))
        val ok = try { Recorder.add(ctx, Json.write(o)) } catch (e: Exception) { Diag.log(ctx, "record: ${e.message}"); false }
        askNotifications?.invoke()
        toast(if (!ok) "Couldn’t set the recording" else if (kept) "Recording ${p.title}: it’s copied from catch-up once it has ended." else "Recording ${p.title}" + if (info?.maxConnections == 1) ". Your account allows one stream at a time: watching something else can stop it." else "")
        changes++
    }

    /* ---------- downloads (phones and tablets) ---------- */
    var downloads by mutableStateOf<List<Map<*, *>>>(emptyList()); private set
    fun readDownloads() { if (!tv) downloads = try { Json.parse(Downloads.list(ctx)).asList().map { it.asMap() } } catch (_: Exception) { emptyList() } }
    private fun localFiles(): Map<String, String> { readDownloads(); return downloads.filter { it.str("state") == "done" && it.str("uri").isNotEmpty() }.associate { it.str("key") to it.str("uri") } }
    fun download(key: String, title: String, sub: String, link: Xtream.Link, logo: String, hist: Map<String, Any?>) {
        val mobile = pref("dlMobile") == "on"
        val ok = try { Downloads.add(ctx, Json.write(mapOf("key" to key, "title" to title, "sub" to sub, "url" to link.url, "ext" to link.ext, "logo" to logo, "hist" to hist, "mobile" to mobile))) } catch (_: Exception) { false }
        askNotifications?.invoke(); readDownloads()
        toast(if (!ok) "Couldn’t start the download" else if (Diag.isMetered(ctx) && !mobile) "Saved for later: it downloads when you’re on Wi-Fi" else if (info?.maxConnections == 1) "Downloading. Your account allows one stream, so streaming waits until it’s done." else "Downloading")
    }
    fun removeDownload(key: String) { Downloads.remove(ctx, key); readDownloads() }
    fun retryDownload(key: String) { Downloads.retry(ctx, key); readDownloads() }

    /* ---------- things outside the app: the widget, icon shortcuts, new-episode checks ---------- */
    var shortcuts: ((List<Pair<String, String>>) -> Unit)? = null
    fun syncOutside() {
        val l = library
        if (tv) return
        shortcuts?.invoke(if (l == null || !has("shortcuts")) emptyList() else listOfNotNull("search" to "Search", "live" to "Live TV", if (has("guide")) "guide" to "TV Guide" else null, if (lastWatchedChannel() != null) "last" to "Last channel" else null))
        val on = l != null && has("widget")
        val go = if (!on) emptyList() else mine.goOn.take(3).map { w -> val c = l!!.title(if (w.kind == "ep") "series:" + w.seriesId else w.key); mapOf("key" to (c?.key ?: w.key), "title" to (c?.name ?: w.name), "sub" to if (w.kind == "ep") w.raw.str("label") else "Film", "pct" to (w.fraction * 100).toInt()) }
        val ch = if (!on) emptyList() else channels(FAVORITES).filter { !it.item.isHeading }.take(4).map { c -> mapOf("key" to c.key, "title" to c.item.name, "sub" to (Guide.nowNext(guide.known(c.item.id), now()).current?.title ?: "")) }
        try { WidgetData.save(ctx, Json.write(mapOf("on" to on, "cont" to go, "chans" to ch, "labels" to mapOf("cont" to "Continue watching", "chans" to "Your channels", "empty" to "Open StreamMe")))) } catch (_: Exception) {}
    }
    private fun watchEpisodes() {
        val l = library ?: return; if (fromFile) return
        val ids = if (!has("newEps")) emptyList() else (mine.list.filter { it.startsWith("series:") }.map { it.substring(7) } + mine.history.values.filter { it.kind == "ep" }.map { it.seriesId }).distinct().take(40)
        val counts = store["epcount:${account.id}"].asMap()
        try { Episodes.watch(ctx, Json.write(mapOf("api" to api.current.api(), "items" to ids.mapNotNull { id -> l.title("series:$id")?.let { mapOf("id" to id, "name" to it.name, "count" to counts.int(id)) } }, "hours" to (refreshEvery() / 3_600_000L).coerceIn(1, 12)))) } catch (_: Exception) {}
    }

    /* ---------- opening something from a notification, a shortcut or the TV's home screen ---------- */
    private var pendingOpen: String? = null
    fun openKey(key: String) {
        if (stage != Stage.READY) { pendingOpen = key; return }
        when {
            key.startsWith("play:") -> key.substring(5).let { k -> (mine.history[k] ?: mine.goOn.firstOrNull { it.key == k })?.let { goOn(it) } }
            key.startsWith("setup:") -> key.substring(6).split('|').let { open(Overlay.SendToTv(it[0], it.getOrElse(1) { "" })) }
            key.startsWith("view:") -> when (key.substring(5)) {
                "live" -> go(Page.LIVE); "guide" -> go(Page.GUIDE); "downloads" -> open(Overlay.Downloads); "recordings" -> open(Overlay.Recordings); "last" -> lastWatchedChannel()?.let { play(it) }; "search" -> open(Overlay.Search); else -> go(Page.HOME)
            }
            key.startsWith("live:") -> library?.channel(key)?.let { play(it) }
            else -> library?.title(key)?.let { open(Overlay.Details(it.key)) }
        }
    }

    /* ---------- backups, and setting up a TV from a phone ---------- */
    fun backup(): String = saved.backup(account, java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date()))
    fun restore(text: String) {
        val n = saved.restore(text)
        if (n == null) { toast("That file isn’t a StreamMe backup"); return }
        profile = saved.profiles(account.user).let { l -> l.firstOrNull { it.id == saved.profile } ?: l[0] }
        changes++; touch(); rebuildSoon(); toast("Backup restored")
    }
    fun receivedSetup(json: String) {
        val o = Json.parseOrNull(json).asMap(); val a = Account.parse(o.str("server"), o.str("user"), o.str("pass"))
        overlays.removeAll { it is Overlay.SetupFromPhone }
        val into = if (a != null && a.user.isNotEmpty()) a else if (stage == Stage.READY) account else { toast("Nothing came from the phone"); return }
        (o["backup"] as? Map<*, *>)?.let { Saved(store, into.id) { System.currentTimeMillis() }.restore(Json.write(it)) }
        changes++
        if (stage == Stage.READY && into.id == account.id) { profile = saved.profiles(account.user).let { l -> l.firstOrNull { it.id == saved.profile } ?: l[0] }; touch(); rebuildSoon(); toast("Settings copied from your phone") }
        else { overlays.clear(); library = null; toast("Signing in with the details from your phone"); signIn(into.server, into.user, into.pass, true) }
    }

    companion object {
        const val DAY = 86_400_000L
        const val ALL = "__all"; const val FAVORITES = "__fav"; const val RECENT = "__recent"; const val CATCH_UP = "__arc"; const val LIST = "__l:"
        val PAGES = listOf("live", "movie", "series")
        val VERSION: String get() = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        @SuppressLint("StaticFieldLeak") private var one: AppModel? = null   // (holds the application's own context, never a screen's)
        fun get(c: Context): AppModel = one ?: AppModel(c.applicationContext).also { one = it }
    }
}

class ChannelList(val id: String, val name: String, val keys: List<String>)
