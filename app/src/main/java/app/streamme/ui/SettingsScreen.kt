package app.streamme.ui

import app.streamme.Stage
import app.streamme.player.Downloads
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.Features
import app.streamme.Updates
import app.streamme.core.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class Section(val id: String, val name: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val about: String)
private val SECTIONS by lazy { listOf(
    Section("player", "Player, picture and sound", Icons.play, "Picture, subtitles, languages and the buttons in the player"),
    Section("live", "Live TV and guide", Icons.tv, "Stream format, countries, channel versions, the guide and recordings"),
    Section("films", "Films and series", Icons.film, "Versions, merging and hidden titles"),
    Section("home", "Home and search", Icons.home, "Home rows, the banner, voice search and where StreamMe starts"),
    Section("data", "Downloads and data", Icons.download, "Downloads, mobile data and storage"),
    Section("profiles", "Profiles and parental lock", Icons.lock, "Who’s watching, and a PIN for adult categories"),
    Section("features", "Features", Icons.spark, "Turn any feature on or off"),
    Section("app", "App", Icons.gear, "Theme, text size, updates, backup and help")) }

@Composable
fun Settings(start: String?, close: () -> Unit) = Window(close) {
    val p = LocalPalette.current; var section by rememberSaveable { mutableStateOf(start) }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding()) {
        if (maxWidth >= 700.dp) {
            val now = section ?: "player"
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(310.dp).fillMaxHeight().focusGroup().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 22.dp), Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) { Label("Settings", Modifier.weight(1f).padding(start = 12.dp), 26.sp, weight = FontWeight.Bold); if (!LocalTv.current) IconBtn(Icons.x, "Close", onClick = close) }
                    // on a TV the section opens as soon as you move onto it
                    for (s in SECTIONS) Row(Modifier.fillMaxWidth().then(if (s.id == now) Modifier.startHere() else Modifier).press(12.dp, onFocus = { if (it) section = s.id }) { section = s.id }.background(if (s.id == now) p.accent.copy(alpha = .16f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(s.icon, tint = p.accent); Label(s.name, size = 15.sp, color = if (s.id == now) p.text else p.muted, weight = FontWeight.SemiBold, lines = 1) }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(p.line))
                key(now) { Column(Modifier.weight(1f).fillMaxHeight().focusGroup().verticalScroll(rememberScrollState()).padding(horizontal = 34.dp, vertical = 24.dp).widthIn(max = 880.dp)) { Label(SECTIONS.first { it.id == now }.name, size = 25.sp, weight = FontWeight.Bold); SectionBody(now, close) } }
            }
        } else {
            BackHandler(section != null) { section = null }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { if (section != null) IconBtn(Icons.back, "Back") { section = null }; Label(section?.let { x -> SECTIONS.first { it.id == x }.name } ?: "Settings", Modifier.weight(1f).padding(start = 10.dp), 21.sp, weight = FontWeight.Bold, lines = 1); IconBtn(Icons.x, "Close", onClick = close) }
                key(section) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
                    if (section == null) for (s in SECTIONS) Row(Modifier.fillMaxWidth().press(12.dp) { section = s.id }.padding(horizontal = 8.dp, vertical = 13.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Icon(s.icon, tint = p.accent, size = 22.dp); Column(Modifier.weight(1f)) { Label(s.name, size = 15.5.sp, weight = FontWeight.SemiBold); Muted(s.about, size = 13.sp) }; Icon(Icons.chevR, tint = p.dim, size = 16.dp) }
                    else SectionBody(section!!, close)
                } }
            }
        }
    }
}

@Composable
private fun Switches(vararg ids: String) { val app = LocalApp.current; Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (f in app.features()) if (f.id in ids) FeatureRow(app, f) } }
@Composable
private fun FeatureRow(app: AppModel, f: app.streamme.Feature) { val need = f.needs?.takeIf { !app.has(it) }?.let { Features.byId(it) }
    SwitchRow(f.name, f.about + if (need != null) " Turn on “${need.name}” first." else "", app.has(f.id), f.beta, need == null) { app.turn(f.id, it) } }
@Composable private fun Pick(name: String, default: String, options: List<Pair<String, String>>, label: String = "") { val app = LocalApp.current; Segments(options, app.pref(name, default), label) { app.setPref(name, it) } }

/** where something stands, with the way to its setup */
@Composable private fun Setup(status: String, button: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Muted(status, Modifier.weight(1f), 13.5.sp); Btn(button, small = true, onClick = onClick) }

/** "Show me": goes to where the feature is */
private val SHOW = setOf("guide", "startOver", "reminders", "remSwitch", "record", "chanMerge", "chanLists", "countries", "xmltv", "prov2", "numKeys", "merge", "genreFilter", "ask", "moreLike", "badges", "newEps", "hero", "focusBg", "surprise", "voice", "guideSearch", "downloads", "kids", "themes", "updates", "tvSetup", "multiView", "subSearch", "playOnTv", "cast", "tips", "dim")
private fun showMe(app: AppModel, id: String) {
    val lib = app.library; val stay = { o: Overlay -> app.open(o) }; val page = { x: Page -> app.overlays.clear(); app.go(x) }
    when (id) {
        "guide", "startOver", "reminders", "remSwitch", "record" -> page(if (app.guideOn) Page.GUIDE else Page.LIVE); "chanMerge", "chanLists", "numKeys", "multiView" -> page(Page.LIVE); "merge", "badges" -> page(Page.MOVIES); "newEps" -> page(Page.LIST)
        "countries" -> stay(Overlay.CountryPicker(false)); "xmltv" -> stay(Overlay.OwnGuideSetup); "prov2" -> stay(Overlay.SecondProvider); "subSearch" -> stay(Overlay.SubtitleSites); "playOnTv" -> stay(if (app.tv) Overlay.Settings("player") else Overlay.FindTv)
        "genreFilter" -> { page(Page.MOVIES); app.open(Overlay.SortAndFilter(Kind.MOVIE)) }; "ask" -> { app.overlays.clear(); app.open(Overlay.Ask) }; "surprise" -> { app.overlays.clear(); if (lib != null) app.surprise(lib.movies + lib.series) }
        "moreLike", "cast" -> lib?.movies?.let { l -> (l.firstOrNull { app.learner.book.of(it) != null } ?: l.firstOrNull())?.let { app.overlays.clear(); app.open(Overlay.Details(it.key)) } }
        "voice" -> { app.overlays.clear(); app.listen { app.query = it } }; "guideSearch" -> { app.overlays.clear(); app.open(Overlay.Search) }; "downloads" -> stay(Overlay.Downloads); "kids" -> stay(Overlay.Profiles); "themes", "dim" -> stay(Overlay.Settings("app")); "updates" -> Updates.check(app, true)
        "tvSetup" -> stay(if (app.tv) Overlay.SetupFromPhone else Overlay.SendToTv("", "")); "tips" -> { app.store["tips"] = null; page(Page.LIVE) }
        else -> page(Page.HOME)
    }
}

@Composable
private fun SectionBody(id: String, close: () -> Unit) {
    val app = LocalApp.current; val p = LocalPalette.current
    when (id) {
        "player" -> {
            Heading("Picture on screen"); Muted("Fit shows the whole picture, with black bars if needed. Zoom fills the screen and trims the edges. Stretch fills the screen and changes the shape. You can also change it in the player.")
            Pick("picMode", "fit", listOf("fit" to "Fit", "zoom" to "Zoom", "stretch" to "Stretch", "16:9" to "16:9", "4:3" to "4:3")); Switches("picMemory", "frameRate")
            Heading("Subtitles"); Pick("subSize", "m", listOf("s" to "Small", "m" to "Normal", "l" to "Large", "xl" to "Extra large"), "Size"); Pick("subBg", "shadow", listOf("none" to "None", "shadow" to "Shadow", "box" to "Dark box"), "Background")
            Switches("subSearch"); if (app.has("subSearch")) Setup(app.subtitleSites().let { if (it.isEmpty()) "No account added yet." else "Searches ${it.joinToString(", ")} · languages ${app.subtitleLanguages().joinToString(", ")}" }, "Accounts and languages") { app.open(Overlay.SubtitleSites) }
            Heading("Sound and languages"); Switches("langMemory", "passthrough", "evenSound", "nightSound", "bgAudio")
            Heading("While watching"); Switches("autoNext", "skipIntro", "pauseLive", "liveBar", "scenePreview", "multiView", "pip", "cast", "gestures", "touchLock", "sleep", "speed", "sync", "streamInfo", "watchNext")
            Heading("Play on your TV"); Switches("playOnTv")
            if (app.has("playOnTv")) { val t = app.tvLink.target
                if (app.tv) Muted(if (app.tvLink.listeningAs.isEmpty()) "This TV couldn’t start listening on the home network." else "This TV is ready: on your phone, choose ${app.tvLink.listeningAs} under Settings → Player → Play on your TV. StreamMe needs to be open on the TV.", Modifier.padding(vertical = 8.dp), 13.sp)
                else { Setup(if (t == null) "Open StreamMe on your Android TV box, and find it here." else "Your TV: ${t.name}. Open a film’s or channel’s menu, or use the player’s options, to play it there.", if (t == null) "Find my TV" else "Find another TV") { app.open(Overlay.FindTv) }; if (t != null) Btn("Forget it", small = true) { app.tvLink.forget() } } }
            Heading("When something won’t play"); Switches("verSwitch"); Pick("verWait", "normal", listOf("quick" to "Quick · 5 s", "normal" to "Normal · 8 s", "patient" to "Patient · 15 s"), "Switch after")
        }
        "live" -> {
            Heading("Stream format"); val now = app.store["settings"].asMap().str("liveFmt").ifEmpty { "auto" }; app.changes
            Segments(listOf("auto" to "Automatic", "m3u8" to "HLS", "ts" to "MPEG-TS"), now) { app.setFormat(it) }; Muted("Automatic uses HLS when your provider allows it, and switches by itself if a channel won’t start. MPEG-TS has a little less delay.", size = 13.sp)
            Heading("Channels"); Switches("countries")
            if (app.has("countries") && !app.fromFile) Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { val c = app.chosenCountries(); Muted(if (c == null) "All countries" else (c.first.map { Countries.label(it) } + if (c.second) listOf("Other channels") else emptyList()).joinToString(", "), Modifier.weight(1f)); Btn("Change", small = true) { app.open(Overlay.CountryPicker(false)) } }
            Switches("chanMerge"); if (app.has("chanMerge")) Pick("chanVer", "auto", listOf("auto" to "Automatic", "best" to "HD first", "hevc" to "HEVC first"), "Plays")
            Switches("chanLists", "numKeys"); Heading("TV guide"); Switches("guide", "startOver", "reminders", "remSwitch")
            if (app.has("guide")) { Heading("Your own guide (XMLTV)"); Switches("xmltv"); if (app.has("xmltv")) { Setup(ownGuideStatus(app), "Guide addresses") { app.open(Overlay.OwnGuideSetup) }
                if (app.ownGuides.urls.isNotEmpty()) Btn(if (app.ownGuides.updating) "Updating…" else "Update now", icon = Icons.refresh, small = true, enabled = !app.ownGuides.updating) { app.scope.launch { try { val d = app.ownGuides.update(); app.toast("Matched %,d of your channels".format(d.map.size)) } catch (e: CancellationException) { throw e } catch (_: Exception) { app.toast("Couldn’t load the guide") } } } } }
            if (!app.fromFile) { Heading("A second provider"); Switches("prov2"); if (app.has("prov2")) Setup(app.secondAccount().let { a -> if (a == null) "No second provider yet." else "${app.secondName} · ${a.server.substringAfter("://")}" + (app.library?.raw?.let { r -> " · %,d channels and %,d films match yours".format(r.channels.count { it.source == 2 }, r.movies.count { it.source == 2 }) }.orEmpty()) }, if (app.secondAccount() == null) "Set it up" else "Change") { app.open(Overlay.SecondProvider) } }
            Heading("Recordings"); Switches("record"); if (app.has("record")) { Pick("recWhere", "auto", listOf("auto" to "USB drive, when one is in", "device" to "This device"), "Save on"); Btn("Recordings", icon = Icons.list, small = true) { app.open(Overlay.Recordings) } }
        }
        "films" -> {
            Heading("Versions"); Muted("When a title exists in several versions (languages, 4K…).", Modifier.padding(bottom = 6.dp)); Switches("merge")
            Pick("verAsk", "ask", listOf("ask" to "Ask me", "auto" to "My preferred version"), "Play"); Pick("verLang", "any", listOf("any" to "Any", "sv-dub" to "Swedish speech", "sv-sub" to "Swedish subtitles", "nordic" to "Nordic", "en" to "English"), "Language"); Pick("verQuality", "4k", listOf("4k" to "Best (4K)", "hd" to "Full HD", "any" to "Any"), "Quality")
            app.changes; val n = app.saved.hidden().size; if (n > 0) { Heading("Hidden titles"); Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Muted("$n hidden", Modifier.weight(1f)); Btn("Show them again", small = true) { app.showHidden() } } }
            Heading("Finding something"); Switches("genreFilter", "ask", "nightLookup"); if (app.library != null && (app.has("genreFilter") || app.has("ask"))) { val l = app.learner; Muted((if (l.getting) "Getting the film list… " else "") + "Details known for %,d of your %,d films.".format(l.known, app.library!!.movies.size) + (if (l.listFrom > 0) " Film list from Wikidata (free for everyone, CC0)." else ""), Modifier.padding(top = 6.dp), 12.5.sp) }
            Heading("Details and posters"); Switches("moreLike", "badges", "newEps")
        }
        "home" -> {
            Heading("Home"); Btn("Show, hide and order rows", icon = Icons.list, small = true) { app.open(Overlay.HomeRows) }; Spacer(Modifier.height(8.dp)); Switches("hero", "focusBg", "surprise")
            Heading("Search"); if (app.voice != null) Switches("voice") else Muted("Voice search isn’t available on this device.")
            Spacer(Modifier.height(6.dp)); Switches("guideSearch")
            Heading("When StreamMe starts"); Pick("startWith", "home", listOf("home" to "Home", "live" to "Last channel"))
        }
        "data" -> {
            if (!app.tv) { Heading("Downloads"); Switches("downloads"); if (app.has("downloads")) { Pick("dlMobile", "off", listOf("off" to "Wi-Fi only", "on" to "Mobile data too"), "Download over"); Btn("Downloads", icon = Icons.download, small = true) { app.open(Overlay.Downloads) } } }
            if (!app.fromFile) { Heading("Refresh the library"); Muted("StreamMe downloads your provider’s list again this often, so new titles show up."); Pick("autoRefresh", "3", listOf("off" to "Off", "1" to "1 hour", "3" to "3 hours", "6" to "6 hours", "12" to "12 hours")); Btn("Refresh now", icon = Icons.refresh, small = true, enabled = !app.updating) { app.refresh(false) } }
            Heading("Mobile data"); Switches("dataSaver")
            Heading("Storage"); var look by remember { mutableIntStateOf(0) }
            val sizes by produceState<List<Pair<String, String>>?>(null, look) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { listOfNotNull("Library" to Text.bytes(app.libraryBytes()), "Pictures" to Text.bytes(File(app.ctx.cacheDir, "pictures").walkBottomUp().filter { it.isFile }.sumOf { it.length() }), if (app.tv) null else "Downloads" to Text.bytes(Downloads.usedBytes(app.ctx)), "Free on this device" to Text.bytes(Downloads.freeBytes(app.ctx))) } }
            for ((a, b) in sizes.orEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Muted(a, Modifier.weight(1f)); Label(b, size = 14.sp, weight = FontWeight.SemiBold) }
            Btn("Clear pictures", small = true) { app.clearPictures(); look++ }
        }
        "profiles" -> {
            Heading("Profiles"); Muted("Everyone gets their own My List, history and Home. A kids profile shows only the categories you allow."); Buttons { Btn("Manage profiles", icon = Icons.gear) { app.open(Overlay.Profiles) } }; Spacer(Modifier.height(10.dp)); Switches("kids")
            Heading("Parental lock"); app.changes; val on = app.saved.hasPin
            Muted(if (on) "A PIN is set. ${Kind.entries.sumOf { app.marked("locked", it).size }} categories are locked. Lock or unlock more in Categories." else "Set a PIN to hide adult categories (found automatically) and any others you choose. They stay hidden until the PIN is typed.")
            Buttons { if (on) { Btn("Change PIN") { app.open(Overlay.AskPin("Type your PIN") { app.open(Overlay.NewPin()) }) }; Btn("Remove PIN") { app.open(Overlay.AskPin("Type your PIN") { app.setPin(null); app.toast("The PIN is removed") }) }
                if (app.unlocked) Btn("Lock again", icon = Icons.lock) { app.unlock(false) } else Btn("Show locked categories", icon = Icons.lock) { app.open(Overlay.AskPin("Type your PIN") { app.unlock(true) }) } } else Btn("Set a PIN", icon = Icons.lock) { app.open(Overlay.NewPin()) } }
        }
        "features" -> {
            Muted("Every feature can be turned off. If something doesn’t work, turn that feature off and the rest of StreamMe keeps working. Features marked Beta are new, or haven’t been tried on enough devices yet.", Modifier.padding(top = 8.dp))
            Buttons { Btn("Turn off all beta features", icon = Icons.x) { val n = app.betaOff(); app.toast("$n beta feature${if (n == 1) "" else "s"} turned off") } }
            for (s in SECTIONS) { val l = app.features().filter { it.section == s.id }; if (l.isNotEmpty()) { Heading(s.name); Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (f in l) { FeatureRow(app, f); if (app.has(f.id) && f.id in SHOW) Btn("Show me", icon = Icons.chevR, small = true, look = Look.GHOST) { showMe(app, f.id) } } } } }
            Buttons { Btn("Turn everything back to normal", icon = Icons.restart) { app.resetFeatures() } }
        }
        "app" -> AppSection(app, p, close)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppSection(app: AppModel, p: Palette, close: () -> Unit) {
    val (base, accent) = themeOf(app)
    Heading("Theme"); Switches("themes"); if (app.has("themes")) { Segments(listOf("dark" to "Dark", "black" to "True black", "light" to "Light"), base) { app.saveTheme(it, accent) }
    FlowRow(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(12.dp)) { for ((n, c) in ACCENTS) Box(Modifier.press(19.dp) { app.saveTheme(base, n) }.background(Color(c), CircleShape).size(38.dp), Alignment.Center) { if (n == accent) Icon(Icons.check, tint = Color.White, size = 17.dp, name = n) } } }
    Heading("Text size"); Pick("uiScale", "m", listOf("s" to "Small", "m" to "Normal", "l" to "Large", "xl" to "Extra large"))
    Heading("Updates"); Muted("StreamMe ${AppModel.VERSION}", Modifier.padding(bottom = 6.dp)); Switches("updates"); Buttons { Btn("Check for updates", icon = Icons.refresh) { Updates.check(app, true) } }
    if (app.stage == Stage.READY && app.canBeSecure) { Heading("Connection"); SwitchRow("Secure connection (https)", "Your provider’s server offers it: what goes between StreamMe and the server is then encrypted. If the secure address doesn’t answer, the normal one stays.", app.secureAddress.isNotEmpty()) { app.setSecure(it) } }
    if (!app.fromFile) { Heading("Backup server addresses"); Muted("Many providers give you a second address. If your main server stops answering, StreamMe switches by itself. Separate them with a space."); var v by remember { mutableStateOf(app.store["settings"].asMap()["backups"].asList().joinToString(" ")) }; Field(v, { v = it; app.setBackups(it) }, "http://backup.example.com:8080", Modifier.padding(top = 8.dp)) }
    if (app.has("tvSetup")) { Heading(if (app.tv) "From a phone" else "Set up a TV"); Muted(if (app.tv) "Copy your profiles, My List and settings from StreamMe on a phone." else "Send your sign-in, profiles, My List and settings to StreamMe on a TV."); Buttons { Btn(if (app.tv) "Copy from a phone" else "Set up a TV", icon = Icons.tv) { app.open(if (app.tv) Overlay.SetupFromPhone else Overlay.SendToTv("", "")) } } }
    if (app.tv) { Spacer(Modifier.height(10.dp)); Switches("bootStart", "dim") } else { Heading("Outside the app"); Switches("shortcuts", "widget") }
    Heading("Backup"); Muted("Save your profiles, My List, history, categories, reminders and settings to a file, and bring them back on another device. Backups from the older StreamMe app work too.")
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) try { app.ctx.contentResolver.openOutputStream(u)!!.use { it.write(app.backup().toByteArray()) }; app.toast("Backup saved") } catch (_: Exception) { app.toast("Couldn’t save the backup") } }
    var file by remember { mutableStateOf<String?>(null) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) try { file = app.ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }.toString(Charsets.UTF_8) } catch (_: Exception) { app.toast("Couldn’t open that file") } }
    Buttons { Btn("Save backup", icon = Icons.download) { try { save.launch("StreamMe-backup.json") } catch (_: Exception) { app.toast("This device has no file picker.") } }; Btn("Restore from file") { try { restore.launch("*/*") } catch (_: Exception) { app.toast("This device has no file picker.") } } }
    file?.let { f -> Label("Restore this backup? It replaces your profiles, My List, history, categories, reminders and settings on this device.", Modifier.padding(top = 10.dp), 14.sp); Buttons { Btn("Restore", look = Look.PRIMARY) { app.restore(f); file = null }; Btn("Cancel") { file = null } } }
    Muted("A backup has no passwords in it: after restoring on another device, type a second provider’s password again. It does show what you watch, so keep it private.", Modifier.padding(top = 6.dp), 12.5.sp)
    Heading("Watch history"); var sure by remember { mutableStateOf(false) }; Buttons { if (sure) { Btn("Yes, clear it", look = Look.PRIMARY) { app.clearHistory(); sure = false }; Btn("Keep it") { sure = false } } else Btn("Clear watch history") { sure = true } }
    Heading("Help"); Muted("If something doesn’t work, copy a short report to send along. It has no passwords or account names.")
    Switches("tips", "offline")
    Buttons { Btn("Report a problem", icon = Icons.info) { if (app.tv) app.open(Overlay.Report) else link(app, app.reportLink()) }; Btn("Copy diagnostics") { copy(app, app.report()) }; Btn("Take the tour", icon = Icons.play) { app.open(Overlay.Tour) }; Btn("Show the tips again") { app.store["tips"] = null; app.toast("The tips show again as you open each page") } }
    Heading("About StreamMe"); Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { SunLogo(56.dp); Column { WordMark(24.sp); Muted("Your world. Your next obsession.", size = 13.sp) } }
    Muted("StreamMe ${AppModel.VERSION}. It is a player only: it has no channels, films or series of its own, it isn’t linked to any provider, and it has no servers of its own and collects nothing. Free software under the GNU GPL version 3, without any warranty. Source code: github.com/${Updates.REPO}"); Buttons { for ((t, k) in listOf("Terms of use" to "terms", "Privacy" to "privacy", "Licences" to "licences")) Btn(t, small = true) { app.open(Overlay.Reading(t, k)) } }
    if (app.stage == Stage.READY) { Heading("Account"); Btn("Sign out", icon = Icons.logout) { close(); app.signOut() } }
}

fun copy(app: AppModel, text: String) { (app.ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("StreamMe", text)); app.toast("Copied") }
fun link(app: AppModel, url: String) = try { app.ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { app.toast(url) }
