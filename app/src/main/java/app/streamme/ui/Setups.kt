package app.streamme.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.ChannelList
import app.streamme.TvLink
import app.streamme.Updates
import app.streamme.core.*
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable private fun Step(n: Int, text: String) = Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(10.dp)) { Label("$n.", size = 14.sp, color = LocalPalette.current.accent, weight = FontWeight.Bold); Muted(text, size = 14.sp) }

/* ---------- your own guide (XMLTV) ---------- */
@Composable
fun OwnGuideSetup(close: () -> Unit) {
    val app = LocalApp.current; val g = app.ownGuides; val scope = rememberCoroutineScope()
    var urls by remember { mutableStateOf(g.urls.ifEmpty { listOf("") }) }; var note by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var done by remember { mutableStateOf(false) }
    val end = { close(); if (g.urls.isEmpty()) app.turn("xmltv", false) }
    Popup(end, wide = true) {
        Label("Your own guide (XMLTV)", size = 21.sp, weight = FontWeight.Bold); Muted("Your provider’s guide always comes first. A guide of your own fills in channels where your provider has none, and you can choose it for single channels too.", Modifier.padding(vertical = 8.dp))
        Step(1, "StreamMe doesn’t provide a guide. Get the address of an XMLTV guide from your provider (some have one) or from another source you trust. It usually ends in .xml or .xml.gz.")
        Step(2, "Type it below and choose Load. You can add up to five: a channel takes its guide from the first one that has it.")
        Step(3, "StreamMe matches it to your channels by guide id and name, keeps the next two days, and updates it once a day. To change a match, open a channel’s menu and choose Guide.")
        urls.forEachIndexed { i, u -> Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Field(u, { v -> done = false; val l = v.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }; urls = if (l.size > 1) (urls.take(i) + l + urls.drop(i + 1)).distinct().take(OwnGuide.MAX) else urls.toMutableList().also { it[i] = v } }, "https://…/guide.xml.gz", Modifier.weight(1f).then(if (i == 0) Modifier.startHere() else Modifier), type = KeyboardType.Uri)
            if (urls.size > 1) IconBtn(Icons.trash, "Remove this address") { urls = urls.toMutableList().also { it.removeAt(i) } } } }
        if (urls.size < OwnGuide.MAX && urls.last().isNotBlank()) Btn("Add another address", Modifier.padding(top = 8.dp), Icons.plus, small = true) { urls = urls + "" }
        if (note.isNotEmpty()) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { if (busy) Spinner(size = 15.dp); Muted(note) }
        Buttons {
            if (done) Btn("Done", look = Look.PRIMARY, onClick = end) else Btn("Load", look = Look.PRIMARY, enabled = !busy) {
                val l = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (l.isEmpty() || l.any { !it.matches(Regex("(?i)https?://\\S+")) }) note = "That doesn’t look like a web address (it starts with http:// or https://)."
                else { busy = true; note = "Loading the guide… a big guide can take a minute."
                    scope.launch { try {
                        val d = g.update(l) { i, n -> note = "Loading the guide…" + (if (l.size > 1) " (${i + 1}/${l.size})" else "") + " " + Text.bytes(n) }
                        note = "Done. Matched %,d of your channels (%,d channels in the guide, %,d programmes).".format(d.map.size, d.inGuide, d.listed) + if (d.failed.isEmpty()) "" else " Couldn’t load: " + d.failed.joinToString(", ") { it.substringAfter("://").take(40) } + "."; done = true
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { note = "Couldn’t load the guide${if (e is HttpStatus) " (HTTP ${e.code})" else ""}. Check the address and try again." } finally { busy = false } } }
            }
            if (!done) Btn("Cancel", onClick = end); if (g.urls.isNotEmpty()) Btn("Remove my guide") { g.stop(); app.turn("xmltv", false); close() }
        }
    }
}
fun ownGuideStatus(app: AppModel): String { val g = app.ownGuides; val d = g.data; return if (g.urls.isEmpty()) "No guide address yet." else if (d == null) "Not loaded yet." else "Matched %,d of your channels".format(d.map.size) + (if (g.urls.size > 1) " · ${g.urls.size} addresses" else " · %,d channels in the guide".format(d.inGuide)) + " · updated ${app.day(d.at).lowercase(Locale.ROOT)} ${app.clock(d.at)}" }

/** which channel in your own guide belongs to this one */
@Composable
fun OwnGuidePicker(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return; val g = app.ownGuides; val now = g.picks[c.item.id]; var q by remember { mutableStateOf(c.item.name.replace(Regex("(?i)^[A-Z]{2,4}\\s*[|:]\\s*"), "")) }
    val found = remember(q, g.data) { val n = OwnGuide.tidy(q); g.data?.channels.orEmpty().filter { n.isEmpty() || n in OwnGuide.tidy(it.second) || n in OwnGuide.tidy(it.first) }.take(60) }
    Popup(close, wide = true) { Label("Guide for ${c.item.name}", size = 20.sp, weight = FontWeight.Bold); Muted("Choose the channel in your own guide that matches. It is then used for this channel even when your provider has a guide.", Modifier.padding(vertical = 8.dp))
        Btn("Use the provider’s guide", Modifier.startHere(), small = true) { g.pick(c.item.id, null); close() }; Spacer(Modifier.height(10.dp)); Field(q, { q = it }, "Search the guide", icon = Icons.search)
        for ((id, name) in found) MenuRow(name, Icons.guide, id.take(28), id == now) { g.pick(c.item.id, id); close() }
        if (found.isEmpty()) Muted("Nothing found.", Modifier.padding(12.dp)) } }

/* ---------- a second provider ---------- */
@Composable
fun SecondProvider(close: () -> Unit) { val app = LocalApp.current; val scope = rememberCoroutineScope(); val old = remember { app.secondAccount() }
    var server by remember { mutableStateOf(old?.server.orEmpty()) }; var user by remember { mutableStateOf(old?.user.orEmpty()) }; var pass by remember { mutableStateOf(old?.pass.orEmpty()) }; var name by remember { mutableStateOf(if (old == null) "" else app.secondName) }; var note by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val end = { close(); if (app.secondAccount() == null) app.turn("prov2", false) }
    Popup(end, wide = true) {
        Label("A second provider", size = 21.sp, weight = FontWeight.Bold); Muted("Another subscription you have (Xtream Codes). Its channels and films become extra versions of the same channels and films in your library, to fall back on when one doesn’t play. What only it has isn’t added. It also has its own connections, if your main account allows only one.", Modifier.padding(vertical = 8.dp))
        Field(server, { v -> val a = if ("username=" in v) Account.parse(v) else null; if (a != null && a.user.isNotEmpty()) { server = a.server; user = a.user; pass = a.pass } else server = v }, "http://provider.com:8080", Modifier.startHere(), "Server address", type = KeyboardType.Uri, action = ImeAction.Next)
        Spacer(Modifier.height(10.dp)); Field(user, { user = it }, "", label = "Username", action = ImeAction.Next); Spacer(Modifier.height(10.dp)); Field(pass, { pass = it }, "", label = "Password", password = true, action = ImeAction.Next)
        Spacer(Modifier.height(10.dp)); Field(name, { name = it.take(30) }, "Backup provider", label = "Name it (shown on its versions)")
        if (note.isNotEmpty()) Muted(note, Modifier.padding(top = 10.dp))
        Buttons { Btn(if (busy) "Checking…" else "Save and update the library", look = Look.PRIMARY, enabled = !busy) { busy = true; note = "Checking the account…"; scope.launch { val wrong = app.setSecond(server, user, pass, name); busy = false; if (wrong == null) close() else note = wrong } }
            if (old != null) Btn("Remove") { close(); app.removeSecond() }; Btn("Cancel", onClick = end) }
    } }

/* ---------- subtitles from the internet ---------- */
@Composable
fun SubtitleSites(close: () -> Unit) { val app = LocalApp.current; val c = remember { app.store["subweb"].asMap() }
    var subdl by remember { mutableStateOf(c.str("subdl")) }; var key by remember { mutableStateOf(c.str("osKey")) }; var user by remember { mutableStateOf(c.str("osUser")) }; var pass by remember { mutableStateOf(c.str("osPass")) }; var langs by remember { mutableStateOf(c.str("langs")) }
    val end = { close(); if (app.subtitleSites().isEmpty()) app.turn("subSearch", false) }
    Popup(end, wide = true) {
        Label("Subtitles from the internet", size = 21.sp, weight = FontWeight.Bold); Muted("For films and episodes without the subtitles you want: in the player’s subtitle menu, choose Find subtitles. StreamMe has no account of its own on these sites, so you use your own free one.", Modifier.padding(vertical = 8.dp))
        Step(1, "SubDL (searched first): make a free account at subdl.com and copy the API key from your account page.")
        Step(2, "OpenSubtitles (the backup, if SubDL has nothing): make a free account at opensubtitles.com and create an API key under API consumers. Your user name and password give you more downloads a day.")
        Spacer(Modifier.height(8.dp)); Field(subdl, { subdl = it.trim() }, "", Modifier.startHere(), "SubDL API key", action = ImeAction.Next); Spacer(Modifier.height(10.dp)); Field(key, { key = it.trim() }, "", label = "OpenSubtitles API key", action = ImeAction.Next)
        Spacer(Modifier.height(10.dp)); Field(user, { user = it.trim() }, "", label = "OpenSubtitles user name (optional)", action = ImeAction.Next); Spacer(Modifier.height(10.dp)); Field(pass, { pass = it }, "", label = "OpenSubtitles password (optional)", password = true, action = ImeAction.Next)
        Spacer(Modifier.height(10.dp)); Field(langs, { langs = it }, app.subtitleLanguages().joinToString(", "), label = "Languages, in order"); Muted("Two-letter codes, like sv, en, de.", Modifier.padding(top = 5.dp), 12.5.sp)
        Buttons { Btn("Save", look = Look.PRIMARY) { app.saveSubtitleSites(mapOf("subdl" to subdl, "osKey" to key, "osUser" to user, "osPass" to pass, "langs" to langs)); end() }; Btn("Cancel", onClick = end) }
    } }

/* ---------- Play on your TV ---------- */
@Composable
fun FindTv(close: () -> Unit) { val app = LocalApp.current; val link = app.tvLink; val scope = rememberCoroutineScope(); var again by remember { mutableIntStateOf(0) }; var address by remember { mutableStateOf("") }; var tv by remember { mutableStateOf<TvLink.Tv?>(null) }; var note by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val found by produceState<List<TvLink.Tv>?>(null, again) { value = null; value = link.find() }
    fun choose(t: TvLink.Tv) { busy = true; note = ""; scope.launch { if (link.askForCode(t)) tv = t else note = "The TV didn’t answer. Is StreamMe open on it, on the same network?"; busy = false } }
    Popup(close) { val t = tv
        if (t == null) {
            Label("Find your TV", size = 21.sp, weight = FontWeight.Bold); val l = found
            Muted(if (l == null) "Looking on your home network… Make sure StreamMe is open on the TV." else if (l.isEmpty()) "No TV found. Is StreamMe open on it, with Play on your TV turned on, and on the same network?" else "Pick your TV:", Modifier.padding(vertical = 8.dp)); if (l == null || busy) Spinner(size = 18.dp)
            for (x in l.orEmpty()) MenuRow(x.name, Icons.tv, x.host) { choose(x) }
            if (l != null) Btn("Look again", icon = Icons.refresh, small = true) { again++ }
            Heading("Or type the TV’s address"); Field(address, { address = it }, "192.168.1.20", type = KeyboardType.Uri); if (note.isNotEmpty()) Muted(note, Modifier.padding(top = 8.dp))
            Buttons { Btn("Connect", enabled = address.isNotBlank() && !busy) { val a = address.trim().substringAfter("://").substringBefore('/'); choose(TvLink.Tv(a, a.substringBefore(':'), a.substringAfter(':', "").toIntOrNull() ?: 47631)) }; Btn("Close", onClick = close) }
        } else {
            Label(t.name, size = 21.sp, weight = FontWeight.Bold); Muted("Type the 4-digit code shown on the TV.", Modifier.padding(vertical = 8.dp)); Field(code, { code = it.filter { c -> c.isDigit() }.take(4) }, "1234", type = KeyboardType.Number); if (note.isNotEmpty()) Muted(note, Modifier.padding(top = 8.dp))
            Buttons { Btn("Pair", look = Look.PRIMARY, enabled = code.length == 4 && !busy) { busy = true; scope.launch { val wrong = link.pair(t, code); busy = false; if (wrong == null) { app.toast("Paired with ${link.target?.name ?: t.name}"); close() } else { note = wrong; code = "" } } }; Btn("Cancel", onClick = close) }
        }
    } }
@Composable
fun PairCode(close: () -> Unit) = Popup(close) { val app = LocalApp.current; Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Label("Pair your phone", size = 22.sp, weight = FontWeight.Bold); Muted("Type this code on your phone:", Modifier.padding(top = 6.dp)); Label(app.tvLink.code.toList().joinToString(" "), Modifier.padding(vertical = 10.dp), 54.sp, LocalPalette.current.accent, FontWeight.ExtraBold); Muted("It works for 2 minutes."); Buttons { Btn("Close", Modifier.startHere(), onClick = close) } } }

/* ---------- short questions ---------- */
@Composable
fun BigFilm(o: Overlay.BigFilm, close: () -> Unit) = Popup(close) { val app = LocalApp.current; val c = app.library?.title(o.key); val v = app.library?.item(o.version) as? Title; val smaller = c?.versions?.firstOrNull { "4K" !in it.tidy.quality }
    Label("You’re on mobile data", size = 21.sp, weight = FontWeight.Bold); Muted("This is a 4K version. 4K uses about 7 GB an hour, Full HD about 3 GB.", Modifier.padding(top = 8.dp))
    Buttons { if (c != null && smaller != null) Btn("Play a smaller version", Modifier.startHere(), Icons.play, Look.PRIMARY) { close(); app.play(c, smaller, o.from, true) }; if (c != null && v != null) Btn("Play in 4K") { close(); app.play(c, v, o.from, true) }; Btn("Cancel", onClick = close) } }

/** a programme you asked for starts soon, or now */
@Composable
fun ReminderWindow(r: Map<*, *>, counts: Boolean, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel("live:" + r.str("sid")); var left by remember { mutableIntStateOf(10) }; val go = { close(); if (c != null) app.play(c) }
    if (counts) LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- }; go() }
    Popup(close) { val at = r.long("start"); Tag(if (counts) "Starting now" else "Reminder"); Label(r.str("title"), size = 21.sp, weight = FontWeight.Bold); Muted("${r.str("ch")} · ${if (counts) app.clock(at) else if (at > app.now()) "starts at ${app.clock(at)}" else "starts now"}", Modifier.padding(top = 4.dp)); if (counts) Label("Switching in $left s…", Modifier.padding(top = 10.dp))
        Buttons { Btn("Watch now", Modifier.startHere(), Icons.play, Look.PRIMARY, onClick = go); Btn(if (counts) "Stay here" else "Close", onClick = close) } } }

/** the way to a problem report: on a phone GitHub opens, on a TV the phone does it */
@Composable
fun ReportWindow(close: () -> Unit) = Popup(close, wide = true) { val app = LocalApp.current; val url = remember { app.reportLink() }
    Label("Report a problem", size = 21.sp, weight = FontWeight.Bold); Muted("Scan the code with your phone. It opens a new report on GitHub with this device’s diagnostics filled in (no passwords or account names). Write what happened, and send it.", Modifier.padding(vertical = 10.dp))
    Box(Modifier.fillMaxWidth(), Alignment.Center) { QrCode(url, Modifier.size(300.dp).clip(RoundedCornerShape(10.dp))) }; Muted("Or go to github.com/${Updates.REPO}/issues", Modifier.fillMaxWidth().padding(top = 10.dp), 13.sp, align = TextAlign.Center); Buttons { Btn("Done", Modifier.startHere(), look = Look.PRIMARY, onClick = close) } }

/* ---------- your own channel list: its name and order ---------- */
private fun <T> List<T>.move(i: Int, by: Int): List<T> = toMutableList().apply { add(i + by, removeAt(i)) }
@Composable
fun EditList(id: String, close: () -> Unit) = Window(close) { val app = LocalApp.current; val p = LocalPalette.current; val lists = app.lists(); val l = lists.firstOrNull { it.id == id } ?: return@Window; var name by remember { mutableStateOf(l.name) }; val at = lists.indexOf(l); var sure by remember { mutableStateOf(false) }
    fun save(x: ChannelList) = app.saveLists(lists.map { if (it.id == id) x else it })
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Label("Your list", Modifier.weight(1f), 22.sp, weight = FontWeight.Bold); IconBtn(Icons.x, "Close", Modifier.startHere(), onClick = close) }
        Field(name, { name = it.take(40); if (name.isNotBlank()) save(ChannelList(l.id, name.trim(), l.keys)) }, "Name")
        Buttons { if (at > 0) Btn("Earlier among your lists", small = true, icon = Icons.chevL) { app.saveLists(lists.move(at, -1)) }; if (at < lists.lastIndex) Btn("Later among your lists", small = true, icon = Icons.chevR) { app.saveLists(lists.move(at, 1)) }
            Btn(if (sure) "Yes, delete it" else "Delete this list", small = true, icon = Icons.trash) { if (sure) { close(); app.choose("live", Kind.LIVE, AppModel.ALL); app.saveLists(lists.filter { it.id != id }) } else sure = true } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { items(l.keys, { it }) { k -> val i = l.keys.indexOf(k); val c = app.library?.channel(k)?.item
            Row(Modifier.fillMaxWidth().background(p.surface, RoundedCornerShape(10.dp)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Logo(c?.logo.orEmpty(), c?.name ?: "?"); Label(c?.name ?: "No longer available", Modifier.weight(1f).padding(start = 8.dp), 14.5.sp, if (c == null) p.dim else p.text, lines = 1)
                IconBtn(Icons.chevU, "Move up", enabled = i > 0) { save(ChannelList(l.id, l.name, l.keys.move(i, -1))) }; IconBtn(Icons.chevD, "Move down", enabled = i < l.keys.lastIndex) { save(ChannelList(l.id, l.name, l.keys.move(i, 1))) }; IconBtn(Icons.trash, "Take it out", tint = p.muted) { save(ChannelList(l.id, l.name, l.keys - k)) } } }
            if (l.keys.isEmpty()) item { NothingHere("This list is empty. Open a channel’s menu and choose Lists to add it.", Icons.tv) } }
    } } }

/* ---------- a first look around ---------- */
@Composable
fun Tour(close: () -> Unit) { val app = LocalApp.current; val phone = LocalPhone.current; val p = LocalPalette.current; var at by remember { mutableIntStateOf(0) }; LaunchedEffect(Unit) { app.store["tourDone"] = 1L }
    val hold = if (app.tv) "Press the Menu key (or hold OK) on" else "Hold"
    val steps: List<Triple<ImageVector?, String, String>> = listOf(
        Triple(null, "Welcome to StreamMe", "Films, series and live TV from your provider, all in one place. Here’s a quick look around. It takes a minute."),
        Triple(Icons.home, "Find your way", if (phone) "The tabs at the bottom take you to Home, Live TV, Movies, Series and My List. Your profile is in the last tab, and Settings at the top." else if (app.tv) "Press left for the menu: Home, Live TV, TV Guide, Movies, Series, My List and Settings. Search is at the top. Your profile is behind the picture at the top right." else "The menu on the left takes you to Home, Live TV, TV Guide, Movies, Series, My List and Settings. Search is at the top. Your profile is behind the picture at the top right."),
        Triple(Icons.tv, "Live TV and the guide", (if (app.tv) "Press OK on a channel to watch. Channel up and down zap, and the number keys jump straight to a channel." else "Tap a channel to watch. In the player, the arrows zap and the list button shows all channels.") + " The TV Guide shows the next hours. On channels your provider records, you can start a programme over or watch one from earlier."),
        Triple(Icons.list, "More on everything", "$hold a poster or a channel for its menu: My List, Favorites, your own channel lists, the versions, and Hide."),
        Triple(Icons.play, "In the player", if (app.tv) "Press OK while watching for the controls. The ⋯ button has the picture (Fit, Zoom…), speed, sleep timer, sound sync and stream info." else "Tap for the controls. Swipe on the left for brightness and on the right for volume, and double-tap the sides to skip. The ⋯ button has the picture, speed, sleep timer, sound sync and the touch lock."),
        Triple(Icons.spark, "Make it yours", "Add a profile for everyone, choose your Home rows and channel countries, and turn any feature on or off in Settings → Features."))
    Popup(close) { val (icon, title, text) = steps[at]; val last = at == steps.lastIndex
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(84.dp), Alignment.Center) { if (icon == null) SunLogo(84.dp) else Box(Modifier.size(64.dp).background(p.accent.copy(alpha = .16f), CircleShape), Alignment.Center) { Icon(icon, tint = p.accent, size = 30.dp) } }
            Label(title, Modifier.padding(top = 8.dp), 22.sp, weight = FontWeight.Bold, align = TextAlign.Center); Muted(text, Modifier.padding(top = 8.dp), 15.sp, align = TextAlign.Center)
            Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(7.dp)) { steps.indices.forEach { Box(Modifier.size(if (it == at) 20.dp else 7.dp, 7.dp).background(if (it == at) p.accent else p.surface2, CircleShape)) } }
            Buttons { Btn(if (last) "Start watching" else "Continue", Modifier.startHere(), if (last) Icons.play else null, Look.PRIMARY) { if (last) close() else at++ }; if (last) Btn("See all features", icon = Icons.spark) { close(); app.behindPin { app.open(Overlay.Settings("features")) } }; if (at > 0) Btn("Back") { at-- }; if (!last) Btn("Skip the tour", look = Look.GHOST, onClick = close) }
        }
    } }

/** a hint the first time you open a page */
fun tipFor(app: AppModel, page: Page): String? { val hold = if (app.tv) "Press the Menu key on" else "Hold"
    return when (page) { Page.LIVE -> "$hold a channel for Favorites, your lists and its versions." + if (app.tv) " Type a number to jump to a channel." else ""; Page.GUIDE -> "Pick a programme to read about it, set a reminder or watch it from the start."; Page.MOVIES -> "$hold a poster for My List, versions and Hide. Filters narrow the list by genre, year and more."
        Page.SERIES -> "$hold a poster for My List and Hide. Series you follow get a New episodes badge."; Page.LIST -> "Films and series you add with + are here. Channels you star go to Favorites in Live TV."; else -> null } }
