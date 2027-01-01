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
import app.streamme.BuildConfig
import app.streamme.player.CastMedia
import app.streamme.player.Diag
import app.streamme.player.Downloads
import app.streamme.player.Episodes
import app.streamme.player.MultiSession
import app.streamme.player.MultiViewActivity
import app.streamme.player.PlaySession
import app.streamme.player.PlayerActivity
import app.streamme.player.Recorder
import app.streamme.player.Reminders
import app.streamme.player.WatchNext
import app.streamme.player.WidgetData
import app.streamme.player.isTvDevice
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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Stage { START, SIGN_IN, LOADING, READY }

/** Your own things, ready for the screens: worked out once after every change instead of for every card. */
class Mine(val list: List<String>, val history: Map<String, Watched>, val goOn: List<Watched>) { val keys: Set<String> = list.toHashSet() }

/**
 * When the last library updates were tried. It's written down before an update starts, so if Android closes the app in the
 * middle of one (too little memory), the next one waits longer instead of starting again at once.
 */
class Tries(ctx: Context) {
    private val p = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)
    @SuppressLint("ApplySharedPref") fun start() { p.edit().putInt("fails", p.getInt("fails", 0) + 1).putLong("at", System.currentTimeMillis()).commit() }
    fun worked() { p.edit().putInt("fails", 0).putLong("at", System.currentTimeMillis()).apply() }
    fun mayTry(): Boolean {
        val wait = when (p.getInt("fails", 0)) { 0 -> 1L; 1 -> 2L; 2 -> 10L; 3 -> 60L; else -> 180L } * 60_000
        return Math.abs(System.currentTimeMillis() - p.getLong("at", 0)) > wait
    }
}

/** The whole app's state. The screens read it; everything that happens goes through here. */
class AppModel(val ctx: Context, private val http: Http = AndroidHttp(), dir: File = ctx.filesDir, val tv: Boolean = ctx.isTvDevice()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val writer = Executors.newSingleThreadExecutor()
    /** small jobs with files, one after the other */
    fun later(job: () -> Unit) { writer.execute(job) }
    private val libraryDir = File(dir, "library")
    val store = Store(File(dir, "streamme.json")) { writer.execute(it) }

    var stage by mutableStateOf(Stage.START); private set
    var steps by mutableStateOf<List<Step>>(emptyList()); private set
    var signInError by mutableStateOf(""); private set
    var library by mutableStateOf<Library?>(null); private set
    /** the library by genre, people and film series */
    var catalog by mutableStateOf<Catalog?>(null); private set
    val learner = Learner(this); val ownGuides = OwnGuides(this, http); val tvLink = TvLink(this)
    /** the app is on the screen, and nothing is playing */
    var visible = true; set(v) { if (field && !v) hiddenSince = System.currentTimeMillis(); field = v }
    private var hiddenSince = 0L
    val watching: Boolean get() = Recorder.watching
    var mine by mutableStateOf(Mine(emptyList(), emptyMap(), emptyList())); private set
    var profile by mutableStateOf(Profile("main", "Me")); private set
    var info by mutableStateOf<AccountInfo?>(null); private set
    var updating by mutableStateOf(false); private set
    /** lists the provider didn't send, so they are empty here for now */
    var missing by mutableStateOf<Set<Kind>>(emptySet()); private set
    /** a new library is saved, but this device has too little memory to change to it while you use the app */
    private var newOneWaits = false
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
    /** the channel you watched before this one */
    val channelBack: ChannelCard? get() { lastChannel; return library?.channel(channelBefore) }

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
    fun toast(text: String) { Bench.mark("toast $text"); scope.launch { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() } }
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
    fun open(o: Overlay) { if (query.isNotEmpty() && o is Overlay.Details) remember(query); overlays.add(o) }
    fun changed() { changes++ }
    fun close(o: Overlay) { overlays.remove(o); if (o is Overlay.CountryPicker && o.first && overlays.isEmpty() && store["tourDone"] == null) open(Overlay.Tour) }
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
            "merge" -> pref("merge") != "off"; "chanMerge" -> pref("chanVer") != "off"; "dataSaver" -> pref("dataSaver") != "off"; "bgAudio" -> pref("bgAudio") == "on"; "cast" -> canCast && stored(f)
            else -> stored(f)
        }
    }
    private fun stored(f: Feature) = store["feat"].asMap()[f.id] as? Boolean ?: Features.default(f, tv)
    fun turn(id: String, on: Boolean) {
        when (id) {
            "merge", "dataSaver", "bgAudio" -> setPref(id, if (on) "on" else "off")
            "chanMerge" -> setPref("chanVer", if (on) "auto" else "off")
            else -> store["feat"] = store["feat"].asMap() + (id to on)
        }
        changes++
        if (id == "countries" || id == "kids") rebuildSoon()
        if (stage == Stage.READY) when (id) {
            "xmltv" -> { ownGuides.apply(); if (on && ownGuides.urls.isEmpty()) open(Overlay.OwnGuideSetup) }
            "prov2" -> { guide = newGuide(); if (on && secondAccount() == null) open(Overlay.SecondProvider) else refresh(true) }
            "genreFilter", "ask" -> if (on) learner.start()
            "nightLookup" -> if (!on) Night.forget(ctx)
            "reminders", "guide" -> for (r in reminders()) if (has("reminders")) remind(r) else Reminders.cancel(ctx, r.str("id"))
        }
        if (id == "subSearch" && on && subtitleSites().isEmpty()) open(Overlay.SubtitleSites)
        if (id == "playOnTv") tvLink.listen(on)
        if (id == "bootStart") when (app.streamme.player.BootStart.set(ctx, on)) {
            "askOverlay" -> { toast("Allow StreamMe to show over other apps, so it can open when the box starts."); try { ctx.startActivity(app.streamme.player.BootStart.overlayIntent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
            "unavailable" -> toast("This TV box doesn’t let apps start by themselves.")
        }
        if (id == "newEps") watchEpisodes()
        syncOutside()
    }
    /** the ones this device can do */
    fun features(): List<Feature> = Features.all(tv).filter { (it.id != "cast" || canCast) && (it.id != "voice" || voice != null) }
    fun resetFeatures() { store["feat"] = null; store["prefs"] = store["prefs"].asMap() - setOf("merge", "chanVer", "dataSaver", "bgAudio"); changes++; if (stage == Stage.READY) ownGuides.apply(); tvLink.listen(true); rebuildSoon() }
    /** one button for when something new misbehaves */
    fun betaOff(): Int { val l = Features.all(tv).filter { it.beta && has(it.id) }; store["feat"] = store["feat"].asMap() + l.associate { it.id to false }; changes++; ownGuides.apply(); tvLink.listen(false); rebuildSoon(); syncOutside(); return l.size }
    fun saverOn(): Boolean = has("dataSaver") && Diag.isMetered(ctx)

    /* ---------- starting and signing in ---------- */
    fun start() {
        if (stage != Stage.START) return
        PlaySession.onPlayed = { json -> scope.launch { played(json) } }
        scope.launch { while (true) { delay(30_000); minute = System.currentTimeMillis(); if (stage == Stage.READY) { checkReminders(); dimIfQuiet(); if (visible) { refreshIfOld(); ownGuides.daily() } } } }
        val l = store["login"].asMap()
        val file = l["fileMode"] == true; val a = Account(l.str("server"), l.str("user"), l.str("pass"))
        scope.launch(Dispatchers.IO) { try { Recorder.restore(ctx) } catch (_: Exception) {} }   // one that was cut off carries on
        if (!file && (a.server.isEmpty() || a.user.isEmpty() || a.pass.isEmpty())) { stage = Stage.SIGN_IN; return }
        use(if (file) Account("file", l.str("fileName"), "") else a, file)
        scope.launch {
            val raw = withContext(Dispatchers.IO) { Cache.load(libraryFile()) }; Bench.mark("cache-read")
            if (raw != null) { ready(raw); if (!file) { if (isDue()) refreshIfOld() else checkQuietly() } }
            else if (file) { store["login"] = null; stage = Stage.SIGN_IN } else load()
        }
    }

    val lastServer: String get() = store["login"].asMap().str("server")
    val lastUser: String get() = store["login"].asMap().str("user")

    private fun use(a: Account, file: Boolean) {
        refreshing?.cancel(); refreshing = null; updating = false; newOneWaits = false   // an update for the account before this one
        account = a; missing = if (file) emptySet() else store["missing:${a.id}"].asList().mapNotNull { x -> Kind.entries.firstOrNull { it.id == x } }.toSet()
         fromFile = file; saved = Saved(store, a.id) { System.currentTimeMillis() }; info = savedInfo()
        api = newApi(); guide = newGuide(); shows.clear()
    }
    private fun newApi(http: Http = this.http): Api {
        val backups = store["settings"].asMap()["backups"].asList().map { it.toString() }; val safe = secureAddress
        return Api(http, if (safe.isEmpty()) account else account.copy(server = safe), if (safe.isEmpty()) backups else listOf(account.server) + backups) { s -> toast("The server wasn’t answering, so StreamMe switched to ${s.substringAfter("://")}") }
    }
    private fun newGuide() = GuideSource(api, { library!! }, { System.currentTimeMillis() }).also { it.own = if (::guide.isInitialized) guide.own else null; it.picks = if (::guide.isInitialized) guide.picks else emptyMap() }

    /* ---------- a secure connection, when the server offers one ---------- */
    val secureAddress: String get() { changes; return if (fromFile) "" else store["secure:${account.id}"] as? String ?: "" }
    val canBeSecure: Boolean get() = secureAddress.isNotEmpty() || !fromFile && account.server.startsWith("http://") && info?.secure.orEmpty().isNotEmpty()
    fun setSecure(on: Boolean) {
        fun use(address: String?) { store["secure:${account.id}"] = address; api = newApi(); guide = newGuide(); changes++ }
        if (!on) { use(null); toast("Back to the normal connection"); return }
        val address = info?.secure.orEmpty(); if (address.isEmpty()) return
        scope.launch {
            try { Api(http, account.copy(server = address)).account(System.currentTimeMillis()); use(address); toast("Using a secure connection") }
            catch (e: CancellationException) { throw e } catch (_: Exception) { toast("The secure address didn’t answer, so the normal one stays") }
        }
    }

    /* ---------- a second provider: only extra versions of what you have ---------- */
    fun secondAccount(): Account? { changes; return (store["prov2:${account.id}"] as? Map<*, *>)?.let { Account(it.str("server"), it.str("user"), it.str("pass")) }?.takeIf { it.server.isNotEmpty() && it.user.isNotEmpty() && it.pass.isNotEmpty() } }
    val second: Account? get() = if (fromFile || !has("prov2")) null else secondAccount()
    val secondName: String get() = store["prov2:${account.id}"].asMap().str("name").ifEmpty { "Backup provider" }
    fun accountFor(id: String): Account = if (Backup.isBackup(id)) second ?: api.current else api.current
    fun apiFor(id: String): Api = if (Backup.isBackup(id)) second?.let { Api(http, it) } ?: api else api
    /** null when it worked, else what's wrong */
    suspend fun setSecond(server: String, user: String, pass: String, name: String): String? {
        val a = Account.parse(server, user, pass); if (a == null || a.user.isEmpty()) return "Fill in the server address and the username."
        if (a.id == account.id) return "That’s your main account."
        val i = try { Api(http, a).account(System.currentTimeMillis()) } catch (e: CancellationException) { throw e } catch (e: Exception) { return if (e is UserError) "The second provider didn’t accept the user name or password." else "Couldn’t reach that server." }
        store.setAll(mapOf("prov2:${account.id}" to mapOf("server" to a.server, "user" to a.user, "pass" to a.pass, "name" to name.trim()), "prov2max:${account.id}" to i.maxConnections)); changes++
        toast("Updating the library with the second provider…"); refresh(true); return null
    }
    fun removeSecond() { store.setAll(mapOf("prov2:${account.id}" to null, "prov2max:${account.id}" to null)); turn("prov2", false) }
    /** how many streams at once, with the second provider's own */
    val streams: Int get() = (info?.maxConnections ?: 0) + if (second != null) (store["prov2max:${account.id}"] as? Number)?.toInt() ?: 0 else 0

    /* ---------- subtitles from the internet: your own accounts ---------- */
    fun subtitleSites(): List<String> { changes; val c = store["subweb"].asMap(); return listOfNotNull(if (c.str("subdl").isNotEmpty()) "SubDL" else null, if (c.str("osKey").isNotEmpty()) "OpenSubtitles" else null) }
    fun subtitleLanguages(): List<String> { val own = Locale.getDefault().language.take(2).lowercase(Locale.ROOT); return store["subweb"].asMap().str("langs").ifEmpty { if (own == "en" || own.length != 2) "en" else "$own, en" }.lowercase(Locale.ROOT).split(Regex("[\\s,;]+")).filter { it.matches(Regex("[a-z]{2,3}(-[a-z]{2})?")) }.take(4) }
    fun saveSubtitleSites(v: Map<String, String>) { store["subweb"] = v; changes++; toast("Saved") }

    fun signIn(server: String, user: String, pass: String, remember: Boolean) {
        val a = Account.parse(server, user, pass)
        if (a == null) { signInError = "Fill in the server address from your provider."; return }
        if (a.user.isEmpty() || a.pass.isEmpty()) { signInError = "Fill in your username and password."; return }
        store["terms"] = 2L
        store["login"] = if (remember) mapOf("server" to a.server, "user" to a.user, "pass" to a.pass, "remember" to true) else mapOf("server" to a.server, "user" to a.user, "remember" to false)
        use(a, false); if (!remember) { Episodes.forget(ctx); Night.forget(ctx) }; load()
    }

    private fun load() {
        signInError = ""; steps = emptyList(); stage = Stage.LOADING
        loading?.cancel()
        loading = scope.launch {
            try {
                val b = second?.let { Api(http, it) }; val careful = littleMemory()
                val r = if (careful) withContext(Dispatchers.IO) { loader().loadCarefully(api, b, libraryFile()) } else loader().load(api, b)
                Bench.mark("downloaded"); Bench.heap("downloaded")
                info = r.info; saveInfo(); if (r.missing.isEmpty()) tries.worked(); nowMissing(r.missing)
                if (!careful || r.library.fromPlaylist) withContext(Dispatchers.IO) { Cache.save(libraryFile(), r.library) }
                Bench.mark("saved"); putBack(); ready(r.library)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { signInError = Loader.explain(e); stage = Stage.SIGN_IN }
        }
    }
    /* a backup picked at the sign-in: it has no password, so it waits until you're signed in */
    class Waiting(val about: Saved.About, val text: String)
    var waiting by mutableStateOf<Waiting?>(null)
    fun pickBackup(uri: Uri, then: (Saved.About) -> Unit) {
        scope.launch {
            val text = try { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.toString(Charsets.UTF_8) } } catch (e: CancellationException) { throw e } catch (_: Exception) { toast("Couldn’t open that file"); return@launch }
            val a = withContext(Dispatchers.Default) { Saved.about(text) }; if (a == null) { toast("That file isn’t a StreamMe backup"); return@launch }
            signInError = ""; waiting = Waiting(a, text); then(a)
        }
    }
    private fun putBack() {
        val w = waiting ?: return; waiting = null
        if (saved.restore(w.text) != null) { saveInfo(); api = newApi(); guide = newGuide(); changes++; toast("Backup restored") }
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
                putBack(); ready(raw)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { signInError = if (e is UserError) "That doesn’t look like a playlist." else "Couldn’t open that file."; stage = Stage.SIGN_IN }
        }
    }

    private suspend fun ready(raw: RawLibrary) {
        profile = saved.profiles(account.user).let { l -> l.firstOrNull { it.id == saved.profile } ?: l[0] }
        unlocked = false; page = Page.HOME; query = ""; overlays.clear()
        for (p in PAGES) category[p] = saved.lastCategory(p).ifEmpty { ALL }
        val f = libraryFile().path.removeSuffix(".bin"); ownGuides.open(File("$f.guide")); learner.open(File("$f.facts"))
        build(raw); Bench.mark("built"); touch(); stage = Stage.READY; learner.start(); Bench.heap("ready")
        syncOutside(); watchEpisodes(); for (r in reminders()) remind(r)
        val several = saved.profiles(account.user).size > 1
        if (several) open(Overlay.WhoIsWatching)
        else if (askCountries()) open(Overlay.CountryPicker(true))
        if (has("updates")) Updates.check(this, false)
        if (pref("startWith") == "live" && !several) lastWatchedChannel()?.let { play(it) }
        if (store["tourDone"] == null) { if (mine.list.isNotEmpty() || mine.history.isNotEmpty()) store["tourDone"] = 1L else if (overlays.isEmpty() && pendingOpen == null) open(Overlay.Tour) }
        pendingOpen?.let { pendingOpen = null; openKey(it) }
    }

    fun signOut() {
        loading?.cancel(); refreshing?.cancel(); refreshing = null; updating = false; newOneWaits = false
        // nothing that can reach the provider stays on the device
        Episodes.forget(ctx); Night.forget(ctx); Recorder.signedOut(ctx); Downloads.signedOut(ctx); Reminders.clear(ctx)
        (store["prov2:${account.id}"] as? Map<*, *>)?.let { store["prov2:${account.id}"] = it - "pass" }
        store["login"] = mapOf("server" to if (fromFile) "" else account.server, "user" to if (fromFile) "" else account.user, "remember" to false)
        val f = libraryFile(); learner.close(); later { f.delete() }
        overlays.clear(); library = null; catalog = null; info = null; signInError = ""; stage = Stage.SIGN_IN
        syncOutside()
    }

    private fun libraryFile(): File = File(libraryDir, MessageDigest.getInstance("SHA-1").digest(account.id.toByteArray()).joinToString("") { "%02x".format(it) } + ".bin")
    fun libraryBytes(): Long = libraryDir.listFiles()?.sumOf { it.length() } ?: 0

    private fun saveInfo() { info?.let { store["info:${account.id}"] = mapOf("status" to it.status, "exp" to it.expiresAt, "max" to it.maxConnections, "formats" to it.formats, "skew" to it.clockSkew, "secure" to it.secure) } }
    private fun savedInfo(): AccountInfo? = (store["info:${account.id}"] as? Map<*, *>)?.let { AccountInfo(it.str("status"), it.long("exp"), it.int("max"), 0, it["formats"].asList().map { f -> f.toString() }, it.long("skew"), it.str("secure")) }
    private fun checkQuietly() { scope.launch { try { info = api.account(System.currentTimeMillis()); saveInfo() } catch (e: CancellationException) { throw e } catch (_: Exception) {} } }

    /* ---------- the library ---------- */
    fun refreshEvery(): Long = when (val v = pref("autoRefresh", "3")) { "off" -> Long.MAX_VALUE; else -> (v.toLongOrNull() ?: 3) * 3_600_000L }
    private var refreshing: Job? = null
    private val tries = Tries(ctx)
    /** in the background and out of the way */
    private val quietHttp by lazy { if (http is AndroidHttp) AndroidHttp(Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "update") }.asCoroutineDispatcher()) else http }
    fun refresh(quiet: Boolean) {
        if (updating || stage != Stage.READY || fromFile || quiet && watching) return
        val old = library?.raw ?: return; val a = account; val file = libraryFile()
        updating = true; tries.start()
        val h = if (quiet) quietHttp else http
        lateinit var job: Job
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val u = withContext(Dispatchers.Default) { Loader({ System.currentTimeMillis() }, ::date).update(newApi(h), second?.let { Api(h, it) }, old, file) }
                if (account != a || refreshing !== job) return@launch
                Bench.mark("refresh-saved"); Bench.heap("refresh-loaded")
                u.second?.let { store["prov2max:${a.id}"] = it.maxConnections }
                info = u.info; saveInfo(); if (u.missing.isEmpty()) tries.worked(); nowMissing(u.missing)
                if (!roomForTwo(u.size)) { if (quiet && !waitsForLists(old)) { newOneWaits = true; Bench.mark("refresh-waits") } else openAgain() }
                else {
                    val raw = withContext(Dispatchers.IO) { Cache.load(file) } ?: throw java.io.IOException("Couldn't read the new library")
                    shows.clear(); guide.clear(); build(raw); touch(); syncOutside(); Bench.mark("refreshed"); Bench.heap("refreshed")
                }
                if (!quiet) toast("Library updated")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) toast("Update failed. ${Loader.explain(e)}") }
            finally { if (refreshing === job) { updating = false; refreshing = null } }
        }
        refreshing = job; job.start()
    }
    /** something was missing here and has come now: worth a short wait on the screen */
    private fun waitsForLists(old: RawLibrary) = missing.isEmpty() && !old.fromPlaylist && (old.channels.isEmpty() || old.movies.isEmpty()) && !watching && overlays.isEmpty()
    private fun nowMissing(m: Set<Kind>) { missing = m; store["missing:${account.id}"] = if (m.isEmpty()) null else m.map { it.id } }
    /** can the old and the new library be in memory together for a moment? A cheap TV box can't with a very big one. */
    private fun totalMemory() = android.app.ActivityManager.MemoryInfo().also { (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }.totalMem
    private fun littleMemory() = totalMemory() < 1_700_000_000L || Runtime.getRuntime().maxMemory() < 300_000_000L
    private fun roomForTwo(size: Int): Boolean {
        val max = Runtime.getRuntime().maxMemory()
        return size * 2400L < if (totalMemory() > 1_700_000_000L) max * 6 / 10 else max * 3 / 10
    }
    /** lets go of the old library first, then opens the new one */
    private fun openAgain() {
        newOneWaits = false; steps = listOf(Step("Opening your new library", Step.State.ACTIVE)); stage = Stage.LOADING
        overlays.clear(); library = null; catalog = null; shows.clear(); guide.clear()
        loading = scope.launch { val raw = withContext(Dispatchers.IO) { Cache.load(libraryFile()) }; if (raw != null) ready(raw) else load() }
    }
    /** when you come back to the app */
    fun resumed() {
        minute = System.currentTimeMillis()
        if (library == null) return
        if (newOneWaits && !watching && System.currentTimeMillis() - hiddenSince > 10 * 60_000) { openAgain(); return }
        touch(); refreshIfOld()
    }
    /** a new library if it's old: never while you watch, and not on mobile data with the data saver on */
    private fun refreshIfOld() { if (isDue() && !watching && (missing.isNotEmpty() || !saverOn()) && online && tries.mayTry()) refresh(true) }
    private fun isDue(): Boolean { val at = library?.raw?.savedAt ?: return false; return !newOneWaits && (missing.isNotEmpty() || System.currentTimeMillis() + Bench.aged - at > refreshEvery()) }

    private suspend fun build(all: RawLibrary) {
        val p = if (has("kids")) profile else Profile(profile.id, profile.name, profile.color, profile.kids, profile.language)
        val raw = if (second != null || all.channels.none { it.source == 2 } && all.movies.none { it.source == 2 }) all else RawLibrary(all.fromPlaylist, all.savedAt, all.categories, all.channels.filter { it.source == 1 }, all.movies.filter { it.source == 1 }, all.series)
        val open = unlocked; val saver = saverOn(); val chosen = chosenCountries()
        library = withContext(Dispatchers.Default) {
            countries = Countries.ofCategories(raw)
            val out = if (chosen == null) emptySet() else countries.filterValues { if (it == Countries.OTHER) !chosen.second else it !in chosen.first }.keys
            Library.build(raw, saved.rules(raw, p, open, Device.hevc, out, saver)).also { it.newestMovies; it.newestSeries; it.hasDates; Text.forgetKeys() }   // sorted here, not while Home is drawn
        }.also { catalog = Catalog(it, learner.book) }
    }
    private var building: Job? = null
    fun rebuildSoon() { val raw = library?.raw ?: return; building?.cancel(); building = scope.launch { build(raw); touch() } }

    fun touch() {
        val s = saved; val h = s.history()
        lastSeen = HashMap<String, Long>().also { m -> for ((k, t) in s.listTimes()) if (k.startsWith("series:")) m[k.substring(7)] = t; for (w in h) if (w.kind == "ep") m[w.seriesId] = maxOf(m[w.seriesId] ?: 0, w.at) }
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
    fun behindPin(then: () -> Unit) { if (profile.kids && has("kids") && saved.hasPin && !unlocked) open(Overlay.AskPin("Type the PIN to go on") { then() }) else then() }

    /* ---------- categories ---------- */
    fun choose(page: String, kind: Kind, id: String) { category[page] = id; saved.setLastCategory(page, id); if (!id.startsWith("__")) saved.usedCategory(kind, id); changes++ }
    fun mark(what: String, kind: Kind, id: String, on: Boolean) { saved.setCategory(what, kind, id, on); changes++; if (what != "pinned") rebuildSoon() }
    fun marked(what: String, kind: Kind): List<String> { changes; return saved.categories(what, kind) }
    fun setFormat(f: String) { store["settings"] = store["settings"].asMap() + ("liveFmt" to f); changes++ }
    fun setBackups(text: String) {
        val l = text.split(Regex("[\\s,]+")).filter { it.startsWith("http://") || it.startsWith("https://") }.map { it.trimEnd('/') }
        store["settings"] = store["settings"].asMap() + ("backups" to l)
        api = newApi(); guide = newGuide()
    }
    var clearImages: (() -> Unit)? = null
    fun clearPictures() { clearImages?.invoke() }
    fun saveHome(order: List<String>, off: Set<String>) { saved.own("homeRows", mapOf("order" to order, "off" to off.toList())); changes++ }
    fun saveTheme(base: String, accent: String) { val t = mapOf("base" to base, "accent" to accent); saved.own("theme", t); if (profile.id == "main") store["theme"] = t; changes++ }
    fun hideNote(day: String) { store["expnote:${account.id}"] = day; changes++ }
    fun lists(): List<ChannelList> { changes; return if (!has("chanLists")) emptyList() else saved.ownValue("chanLists").asList().map { it.asMap() }.filter { it.str("id").isNotEmpty() }.map { m -> ChannelList(m.str("id"), m.str("name"), m["keys"].asList().map { it.toString() }) } }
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
        return when { category.startsWith(GENRE) -> catalog?.genreRows(kind)?.firstOrNull { it.first == category.substring(GENRE.length) }?.second.orEmpty(); category == ALL -> l.titles(kind); category == FAVORITES -> mine.list.filter { it.startsWith(kind.id + ":") }.mapNotNull { l.title(it) }.distinct(); else -> l.titlesIn(kind, category) }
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
            offTheRow(card.versions.map { it.key })
            if (on) saved.started(mapOf("key" to card.key, "k" to "movie", "id" to card.item.id, "name" to card.name, "logo" to card.item.logo, "ext" to card.item.ext), 1.0, 1.0)
            else saved.forget(card.versions.map { it.key }.toSet())
        } else { val ids = card.versions.map { it.id }.toSet(); val keys = mine.history.values.filter { it.kind == "ep" && it.seriesId in ids }.map { it.key }; offTheRow(keys); saved.forget(keys.toSet()) }
        touch()
    }
    /** out of the TV home screen's Continue watching too */
    private fun offTheRow(keys: List<String>) { if (tv) later { for (k in keys) WatchNext.remove(ctx, k) } }
    fun clearHistory() { offTheRow(mine.history.keys.toList()); saved.clearHistory(); touch(); syncOutside(); toast("Watch history cleared") }
    fun joinTitles(a: TitleCard, b: TitleCard) { saved.joinTo(a.key, b.key); overlays.removeAll { it is Overlay.Details && it.key == a.key }; rebuildSoon(); toast("Joined. They’re one card now.") }
    fun hide(card: TitleCard) { saved.hide(card.versions.map { it.key }, true); rebuildSoon(); toast("Hidden. Show it again in Settings → Films and series.") }
    fun showHidden() { saved.hide(saved.hidden(), false); changes++; rebuildSoon() }

    /** series you follow with episodes newer than the last time you watched */
    fun hasNew(card: TitleCard): Boolean {
        if (card.item.kind != Kind.SERIES || card.item.added <= 0) return false
        val seen = card.versions.mapNotNull { lastSeen[it.id] }.maxOrNull() ?: return false
        return card.item.added * 1000 > seen
    }
    private var lastSeen: Map<String, Long> = emptyMap()
    fun watched(card: TitleCard) = card.versions.any { mine.history[it.key]?.finished == true }

    /** something well rated that you haven't seen, leaning towards the genres you watch most */
    fun surprise(from: List<TitleCard>) {
        val cat = catalog ?: return; val l = library ?: return; val seen = mine.history.values.filter { it.kind != "live" }.mapNotNull { l.title(if (it.kind == "ep") "series:" + it.seriesId else it.key) }.distinct()
        scope.launch { val c = withContext(Dispatchers.Default) { cat.surprise(from, seen, ::watched) }; if (c == null) toast("Nothing to suggest yet") else open(Overlay.Details(c.key)) }
    }

    /* ---------- searches ---------- */
    fun searches(): List<String> { changes; return saved.ownValue("recentq").asList().map { it.toString() } }
    fun remember(q: String) { val t = q.trim(); if (t.length >= 2) { saved.own("recentq", (listOf(t) + searches().filter { !it.equals(t, true) }).take(8)); changes++ } }
    fun forgetSearches() { saved.own("recentq", null); changes++ }
    val guideOn: Boolean get() = has("guide") && (library?.raw?.fromPlaylist != true || ownGuides.on)
    /** your channels: favourites, your lists and the ones you watched, then the first ones */
    fun yourChannels(max: Int): List<ChannelCard> { val l = library ?: return emptyList(); val own = channels(FAVORITES) + lists().flatMap { channels(LIST + it.id) } + channels(RECENT); return (own + if (own.size < 12) l.channels.take(60) else emptyList()).filter { !it.item.isHeading }.distinct().take(max) }
    class Hit(val channel: ChannelCard, val programme: Programme)
    /** programmes with these words in the title, channel by channel */
    suspend fun findProgrammes(q: String, list: List<ChannelCard>, found: (List<Hit>, Int) -> Unit) {
        val words = Text.norm(q).split(' ').filter { it.length > 1 }; val whole = Text.compact(Text.norm(q)); if (whole.length < 3) { found(emptyList(), list.size); return }
        val hits = ArrayList<Hit>(); var n = 0
        for (part in list.chunked(20)) {
            kotlinx.coroutines.coroutineScope { for (c in part) launch { guide.upcoming(c.item.id, 24) } }
            for (c in part) for (p in guide.known(c.item.id)) { val t = Text.norm(p.title); if ((p.end > now() || c.catchUp != null) && (words.all { it in t } || whole in Text.compact(t))) hits.add(Hit(c, p)) }
            n += part.size; found(hits.sortedWith(compareBy({ it.programme.end <= now() }, { it.programme.start })), n)
        }
    }

    /* ---------- playing ---------- */
    private fun request(): PlayRequest {
        val feat = LinkedHashMap<String, Any?>(); for (f in Features.all(tv)) feat[f.id] = has(f.id); 
        val local = localFiles()
        val own = if (ownGuides.on) ownGuides.data else null; val picks = ownGuides.picks
        return PlayRequest(library!!, saved, api.current, info, second, secondName, app.streamme.ui.accentFor(this), { local[it] }, if (own == null) null else { id -> (picks[id] ?: own.map[id])?.let { own.programmes[it] }.orEmpty() }, picks.keys, now(), outside() + ("feat" to feat))
    }
    /** what the player needs for things outside the library: your TV and your subtitle sites */
    private fun outside(): Map<String, Any?> = mapOf("tv" to tvLink.target?.raw, "maxCons" to (info?.maxConnections ?: 0), "subweb" to if (has("subSearch") && subtitleSites().isNotEmpty()) store["subweb"].asMap() + ("langs" to subtitleLanguages().joinToString(",")) else null)
    private fun show(json: String) {
        PlaySession.payload = json
        // the player is its own task, so it can carry on in picture-in-picture while you browse
        try { ctx.startActivity(Intent(ctx, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Diag.log(ctx, "player: ${e.message}"); toast("Couldn’t start the player") }
        touch()
    }
    fun play(card: ChannelCard, list: List<ChannelCard> = channels(category["live"] ?: ALL), version: Channel = card.item) {
        if (card.item.isHeading) return
        if (query.isNotEmpty()) remember(query)
        if (lastChannel != card.key) { channelBefore = lastChannel; lastChannel = card.key }
        show(request().live(card, list, version, library?.channel(channelBefore)))
    }
    fun play(card: TitleCard, version: Title? = null, from: Double? = null, sure: Boolean = false) {
        if (card.item.kind != Kind.MOVIE) { open(Overlay.Details(card.key)); return }
        if (version == null && card.versions.size > 1 && pref("verAsk", "ask") == "ask") { open(Overlay.Versions(card.key)); return }
        val v = version ?: card.item
        if (!sure && saverOn() && "4K" in v.tidy.quality) { open(Overlay.BigFilm(card.key, v.key, from)); return }
        show(request().movie(card, v, from))
    }
    /** casts a film to a Chromecast; set while the app is on the screen of a phone that can */
    var caster: ((CastMedia) -> Unit)? = null
    var canCast by mutableStateOf(false)
    /** what the Chromecast is doing, or empty */
    var casting by mutableStateOf<Map<*, *>>(emptyMap<Any, Any>())
    fun castControl(what: String) = app.streamme.player.Cast.control(ctx, what)
    fun castState(json: String) { val o = Json.parseOrNull(json).asMap(); casting = if (o.str("state") in listOf("playing", "paused", "loading")) o else emptyMap<Any, Any>() }
    fun cast(card: TitleCard, version: Title = card.item) {
        val l = Xtream.movieLinks(version, accountFor(version.id))[0]
        caster?.invoke(CastMedia(l.url, l.ext, card.name, listOf(card.year, library?.categoryName(Kind.MOVIE, version.cat).orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), version.logo, false, ((mine.history[version.key]?.resume ?: 0.0) * 1000).toLong()))
    }
    fun play(card: TitleCard, series: Title, show: Xtream.Show, episode: Episode, from: Double? = null) = show(request().episode(card, series, show, episode, from))
    fun replay(card: ChannelCard, p: Programme) { request().replay(card, p, "${p.title} · ${day(p.start)} ${clock(p.start)}")?.let { show(it) } }
    fun playFile(title: String, sub: String, url: String, ext: String, hist: Map<*, *>?) {
        val resume = hist?.let { mine.history[it.str("key")]?.resume } ?: 0.0
        val feat = Features.all(tv).associate { it.id to has(it.id) }
        show(Json.write(mapOf("kind" to "movie", "index" to 0, "items" to listOf(mapOf("key" to (hist?.str("key") ?: url), "title" to title, "sub" to sub, "urls" to listOf(mapOf("url" to url, "ext" to ext)), "resume" to (resume * 1000).toLong(), "hist" to hist)),
            "prefs" to store["prefs"].asMap(), "feat" to feat, "accent" to app.streamme.ui.accentFor(this)) + outside()))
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

    fun canMulti() = has("multiView") && !fromFile && streams >= 2
    fun multiView(first: ChannelCard) {
        val list = (listOf(first) + channels(category["live"] ?: ALL).filter { !it.item.isHeading && it !== first }.take(600))
        MultiSession.payload = Json.write(mapOf("n" to streams.coerceIn(2, 4), "first" to first.key, "chans" to list.map { c ->
            mapOf("key" to c.key, "name" to c.item.name, "num" to c.item.number, "urls" to (listOf(c.item) + c.versions).distinctBy { it.id }.take(4).flatMap { v -> Xtream.liveLinks(v, accountFor(v.id), "auto", info?.formats.orEmpty()) }.map { mapOf("url" to it.url, "ext" to it.ext) }) }))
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
    /** while StreamMe is open: a word a minute before, and (if you like) a countdown that switches to the channel */
    private fun checkReminders() {
        if (!has("reminders")) return
        val l = saved.ownValue("reminders").asList().map { it.asMap() }; val at = now(); var changed = false
        val out = l.filter { it.long("end") > at }.map { r ->
            if (r["fired"] == true || r.long("start") - 60_000 > at) r
            else { changed = true; if (visible || watching) { nudge(r); if (has("remSwitch")) scope.launch { delay(maxOf(0L, r.long("start") - now())); switchTo(r) } }; r + ("fired" to true) }
        }
        if (changed || out.size != l.size) { saved.own("reminders", out); changes++ }
    }
    /** a programme you asked to be reminded of, for the message on a phone */
    var reminder by mutableStateOf<Map<*, *>?>(null)
    private fun already(r: Map<*, *>) = watching && lastChannel == library?.channel("live:" + r.str("sid"))?.key
    private fun nudge(r: Map<*, *>) { if (already(r) || watching) return; if (tv) { if (overlays.none { it is Overlay.Reminder }) open(Overlay.Reminder(r, false)) } else { reminder = r; scope.launch { delay(60_000); if (reminder === r) reminder = null } } }
    private fun switchTo(r: Map<*, *>) {
        val c = library?.channel("live:" + r.str("sid")) ?: return; if (already(r)) return; reminder = null
        overlays.removeAll { it is Overlay.Reminder }
        val ask = PlaySession.ask
        if (watching) ask?.invoke(r.str("title"), "${r.str("ch")} · ${clock(r.long("start"))}") { scope.launch { play(c) } }
        else if (visible) open(Overlay.Reminder(r, true))
    }
    var askNotifications: (() -> Unit)? = null
    /** starts listening; null when this device has no speech input */
    var voice: (() -> Unit)? by mutableStateOf(null)
    private var onVoice: ((String) -> Unit)? = null
    fun listen(to: (String) -> Unit) { onVoice = to; voice?.invoke() }
    fun heard(text: String) { val to = onVoice; onVoice = null; if (text.isNotBlank()) { if (to != null) to(text) else query = text } }

    /** the last time a button was pressed or the screen touched: a TV dims its menus after a while */
    private var lastTouch = System.currentTimeMillis()
    var dimmed by mutableStateOf(false); private set
    /** true: that press only woke the screen */
    fun touched(): Boolean { lastTouch = System.currentTimeMillis(); val was = dimmed; dimmed = false; return was }
    fun dimIfQuiet() { if (!tv || !has("dim") || stage != Stage.READY || !visible || watching) { lastTouch = System.currentTimeMillis(); dimmed = false } else if (System.currentTimeMillis() - lastTouch > 5 * 60_000) dimmed = true }

    fun recordings(): List<Map<*, *>> = try { Json.parse(Recorder.list(ctx)).asList().map { it.asMap() } } catch (_: Exception) { emptyList() }
    fun record(card: ChannelCard, p: Programme) {
        val back = card.catchUp; val skew = info?.clockSkew ?: 0
        val kept = back != null && p.start > now() - maxOf(1, back.catchUpDays) * DAY + 3_600_000
        if (!kept && p.end <= now()) { toast("That programme has ended, and this channel has no catch-up."); return }
        val o = mapOf("id" to card.item.id.filter { it.isLetterOrDigit() } + "_" + p.start / 60000, "key" to card.key, "title" to p.title.ifEmpty { "Programme" }, "ch" to card.item.name, "start" to p.start - skew, "end" to p.end - skew,
            "live" to card.item.url.ifEmpty { accountFor(card.item.id).live(Backup.rawId(card.item.id), "ts") }, "arc" to if (kept) Guide.replayUrl(back!!, p, accountFor(back.id)) else "", "where" to pref("recWhere", "auto"), "maxCons" to (info?.maxConnections ?: 0))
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
        val l = library ?: return; if (fromFile || store["login"].asMap()["remember"] != true) return   // not remembered: nothing may ask the provider while the app is closed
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
            // (any web page can open such a link: only an address on your home network is taken)
            key.startsWith("setup:") -> key.substring(6).split('|').let { if (TvLink.atHome(it[0])) open(Overlay.SendToTv(it[0], it.getOrElse(1) { "" })) else toast("That link isn’t from a TV on your home network, so nothing was sent.") }
            key.startsWith("view:") -> when (key.substring(5)) {
                "live" -> go(Page.LIVE); "guide" -> go(Page.GUIDE); "downloads" -> open(Overlay.Downloads); "recordings" -> open(Overlay.Recordings); "last" -> lastWatchedChannel()?.let { play(it) }; "search" -> open(Overlay.Search); else -> go(Page.HOME)
            }
            key.startsWith("live:") -> library?.channel(key)?.let { play(it) }
            else -> library?.title(key)?.let { open(Overlay.Details(it.key)) }
        }
    }

    /* ---------- backups, and setting up a TV from a phone ---------- */
    /** facts for a problem report: no passwords, names or server addresses */
    fun report(): String {
        val i = info; val l = library; val p = store["prefs"].asMap(); val settings = store["settings"].asMap()
        var t = Diag.report(ctx, listOf("Screen: ${if (tv) "TV" else "phone or tablet"} · text size ${pref("uiScale", "m")}") + if (l == null) emptyList() else listOf(
            "Account: ${i?.status ?: "?"} · streams ${i?.activeConnections ?: "?"} of ${i?.maxConnections ?: "?"} · ${if (fromFile) "playlist file" else if (l.raw.fromPlaylist) "playlist" else "account"}${if (secureAddress.isNotEmpty()) " · secure" else ""}${if (second != null) " · second provider" else ""} · backup addresses ${settings["backups"].asList().size} · clock offset ${(i?.clockSkew ?: 0) / 1000} s",
            "Library: %,d channels, %,d movies, %,d series · shown %,d/%,d/%,d · updated ${(System.currentTimeMillis() - l.raw.savedAt) / 60_000} min ago".format(l.raw.channels.size, l.raw.movies.size, l.raw.series.size, l.channels.size, l.movies.size, l.series.size),
            "Film details known: ${learner.known} of ${library?.movies?.size ?: 0}, list ${if (learner.listFrom > 0) java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(learner.listFrom)) else "none"} · own guide ${if (ownGuides.on) "on, ${ownGuides.data?.map?.size ?: 0} channels" else "off"} · profiles ${profiles().size}${if (profile.kids) " (kids now)" else ""} · PIN ${if (saved.hasPin) "set" else "off"}",
            "Settings: live ${settings.str("liveFmt").ifEmpty { "auto" }} · versions ${p.str("verAsk").ifEmpty { "ask" }}/${p.str("verLang").ifEmpty { "any" }}/${p.str("verQuality").ifEmpty { "4k" }} · picture ${p.str("picMode").ifEmpty { "fit" }}")
            + "Features off: ${Features.all(tv).filter { !has(it.id) }.joinToString(", ") { it.id }.ifEmpty { "none" }}")
        if (::account.isInitialized) for (x in listOf(account.user, account.pass, secondAccount()?.user.orEmpty(), secondAccount()?.pass.orEmpty())) if (x.length > 2) t = t.replace(x, "***")
        return t
    }
    fun reportLink(): String { val e = { x: String -> Text.enc(x) }
        return "https://github.com/${Updates.REPO}/issues/new?title=${e("[${if (tv) "Android TV" else "Android"} ${BuildConfig.VERSION_NAME}] ")}&body=${e("**What happened?**\n\n\n**What did you expect?**\n\n\n**Diagnostics**\n```\n${report().take(if (tv) 520 else 1300)}\n```\n")}" }

    /** [passwords]: only for setting up your own TV */
    fun backup(passwords: Boolean = false): String = saved.backup(account, java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date()), passwords)
    fun restore(text: String) {
        val n = saved.restore(text)
        if (n == null) { toast("That file isn’t a StreamMe backup"); return }
        profile = saved.profiles(account.user).let { l -> l.firstOrNull { it.id == saved.profile } ?: l[0] }
        changes++; ownGuides.apply(); touch(); rebuildSoon(); toast("Backup restored")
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
        const val ALL = "__all"; const val FAVORITES = "__fav"; const val RECENT = "__recent"; const val CATCH_UP = "__arc"; const val LIST = "__l:"; const val GENRE = "__g:"
        val PAGES = listOf("live", "movie", "series")
        val VERSION: String get() = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        @SuppressLint("StaticFieldLeak") private var one: AppModel? = null   // (holds the application's own context, never a screen's)
        fun get(c: Context): AppModel = one ?: AppModel(c.applicationContext).also { one = it }
    }
}

class ChannelList(val id: String, val name: String, val keys: List<String>)
