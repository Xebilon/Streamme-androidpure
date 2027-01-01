package app.streamme.ui

import app.streamme.TvLink
import app.streamme.player.Recorder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.player.SetupServer
import app.streamme.AppModel
import app.streamme.Updates
import app.streamme.core.*
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* ---------- the account menu ---------- */
@Composable
fun AccountMenu(close: () -> Unit) = Popup(close, Alignment.TopEnd) {
    val app = LocalApp.current; val i = app.info; val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { Face(app.profile, 46.dp); Column { Label(app.profile.name, size = 18.sp, weight = FontWeight.Bold); Muted(if (app.fromFile) app.account.user else "${app.account.user} · ${app.account.server.substringAfter("://")}", size = 12.5.sp, lines = 1) } }
    if (i != null && !app.fromFile) Column(Modifier.padding(vertical = 10.dp)) { @Composable fun kv(a: String, b: String, good: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Muted(a, Modifier.weight(1f), 13.sp); Label(b, size = 13.sp, color = if (good) p.ok else p.text, weight = FontWeight.SemiBold) }
        if (i.status.isNotEmpty()) kv("Account", i.status, i.status.equals("Active", true)); kv("Expires", if (i.expiresAt > 0) app.date(i.expiresAt) else "Never"); if (i.maxConnections > 0) kv("Streams at once", "${i.maxConnections}") }
    val titles = app.library?.raw?.size ?: 0; Muted("%,d channels and titles".format(titles), size = 12.5.sp); Spacer(Modifier.height(8.dp))
    MenuRow("Switch profile", Icons.eye, modifier = Modifier.startHere()) { app.behindPin { close(); app.open(Overlay.WhoIsWatching) } }
    if (app.has("downloads")) MenuRow("Downloads", Icons.download) { close(); app.open(Overlay.Downloads) }
    if (app.has("record")) MenuRow("Recordings", Icons.rec) { close(); app.open(Overlay.Recordings) }
    if (!app.fromFile) MenuRow("Refresh the library", Icons.refresh, if (app.updating) "Updating…" else "") { app.refresh(false); close() }
    if (app.saved.hasPin && !app.profile.kids) MenuRow(if (app.unlocked) "Hide locked categories" else "Show locked categories", Icons.lock) { close(); if (app.unlocked) app.unlock(false) else app.open(Overlay.AskPin("Type your PIN") { app.unlock(true) }) }
    MenuRow("Settings", Icons.gear) { app.behindPin { close(); app.open(Overlay.Settings()) } }
    MenuRow("Sign out", Icons.logout) { app.behindPin { close(); app.signOut() } }
}

/* ---------- categories ---------- */
@Composable
fun CategoryPicker(page: String, kind: Kind, close: () -> Unit) = Window(close) {
    val app = LocalApp.current; val p = LocalPalette.current; val lib = app.library ?: return@Window; var q by remember { mutableStateOf("") }; var edit by remember { mutableStateOf(false) }; val now = app.category[page] ?: AppModel.ALL; var group by remember { mutableStateOf("") }
    val pinned = app.marked("pinned", kind); val hidden = app.marked("hidden", kind); val locked = app.marked("locked", kind); val pin = app.saved.hasPin
    val terms = Text.words(q); val all = if (edit) lib.raw.categories[kind].orEmpty() else lib.categories[kind].orEmpty()
    val list = remember(all, q, pinned, edit, group) { all.filter { c -> (group.isEmpty() || Countries.fromName(c.name) == group) && (terms.isEmpty() || Text.norm(c.name).let { n -> terms.all { it in n } }) }.let { if (edit) it else it.sortedBy { c -> if (c.id in pinned) 0 else 1 } } }
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Label("Categories", Modifier.weight(1f), 23.sp, weight = FontWeight.Bold); Btn(if (edit) "Done" else "Edit", small = true, look = if (edit) Look.PRIMARY else Look.NORMAL) { if (edit) edit = false else app.behindPin { edit = true } }; IconBtn(Icons.x, "Close", onClick = close) }
        Field(q, { q = it }, "Find a category", icon = Icons.search)
        // long lists are grouped by the country or language in front of the names
        val groups = remember(all) { if (all.size < 25) emptyList() else all.groupingBy { Countries.fromName(it.name).orEmpty() }.eachCount().filter { it.key.isNotEmpty() && it.value > 1 }.entries.sortedByDescending { it.value }.map { it.key } }
        if (groups.size > 1) Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Choice("All", group.isEmpty()) { group = "" }; for (g in groups) Choice(Countries.label(g), group == g) { group = if (group == g) "" else g } }
        if (edit) Muted("Pin puts a category first. Hide takes it away everywhere. Lock hides it behind your PIN.", Modifier.padding(top = 8.dp), 13.sp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (q.isEmpty() && !edit) item { MenuRow(if (kind == Kind.LIVE) "All channels" else "All", Icons.list, on = now == AppModel.ALL, modifier = Modifier.startHere()) { app.choose(page, kind, AppModel.ALL); close() } }
            items(list, { it.id }) { c ->
                if (!edit) MenuRow(c.name, if (c.id in pinned) Icons.starF else null, "%,d".format(if (kind == Kind.LIVE) lib.channelsIn(c.id).count { !it.item.isHeading } else lib.titlesIn(kind, c.id).size), c.id == now) { app.choose(page, kind, c.id); close() }
                else Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Label(c.name, Modifier.weight(1f), 14.5.sp, if (c.id in hidden) p.dim else p.text, lines = 2)
                    IconBtn(if (c.id in pinned) Icons.starF else Icons.star, "Pin", tint = if (c.id in pinned) p.accent else p.muted) { app.mark("pinned", kind, c.id, c.id !in pinned) }
                    IconBtn(if (c.id in hidden) Icons.eyeOff else Icons.eye, "Hide", tint = if (c.id in hidden) p.accent else p.muted) { app.mark("hidden", kind, c.id, c.id !in hidden) }
                    IconBtn(Icons.lock, "Lock", tint = if (c.id in locked) p.accent else p.muted) { val on = c.id !in locked; if (!pin) app.open(Overlay.NewPin { app.mark("locked", kind, c.id, true) }) else if (on || app.unlocked) app.mark("locked", kind, c.id, on) else app.open(Overlay.AskPin("Type your PIN to unlock it") { app.mark("locked", kind, c.id, false) }) } }
            }
            if (list.isEmpty()) item { NothingHere("No category matches “$q”.") }
        }
    }
}

@Composable
fun CountryPicker(first: Boolean, close: () -> Unit) = Window(close) {
    val app = LocalApp.current; val p = LocalPalette.current; val counts = remember(app.library) { app.countryCounts() }; val total = counts.sumOf { it.channels }; var q by remember { mutableStateOf("") }
    val home = java.util.Locale.getDefault().country; val had = remember { app.chosenCountries() }
    var on by remember { mutableStateOf(had?.first ?: counts.map { it.code }.filter { it == home || (it == "NORDIC" && home in listOf("SE", "NO", "DK", "FI", "IS")) }.toSet()) }; var other by remember { mutableStateOf(had?.second ?: false) }
    val chosen: (Countries.Count) -> Boolean = { c -> if (c.code == Countries.OTHER) other else (c.code in on) }
    val n = counts.filter(chosen).sumOf { it.channels }
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
        Label(if (first) "Which countries do you watch?" else "Channel countries", Modifier.padding(top = 18.dp), 24.sp, weight = FontWeight.Bold)
        Muted("You have %,d channels. Pick the countries you watch, and StreamMe hides the rest from Live TV, the guide and search. You can change this in Settings.".format(total), Modifier.padding(vertical = 8.dp)); Field(q, { q = it }, "Find a country", icon = Icons.search)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { val nq = Text.norm(q).trim()
            items(counts.filter { nq.isEmpty() || nq in Text.norm(it.label) || nq in Text.norm(it.code) }, { it.code }) { c -> Row((if (c === counts[0]) Modifier.startHere() else Modifier).fillMaxWidth().press(10.dp) { if (c.code == Countries.OTHER) other = !other else on = if (c.code in on) on - c.code else on + c.code }.background(p.surface).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Tick(chosen(c)); Label(if (c.code == Countries.OTHER) "Other channels (no country found)" else c.label, Modifier.weight(1f), weight = FontWeight.SemiBold); Muted("%,d".format(c.channels), size = 13.sp) } } }
        Muted("%,d of %,d channels".format(n, total)); Buttons(Modifier.padding(bottom = 14.dp)) { Btn("Save", look = Look.PRIMARY, enabled = n > 0) { app.chooseCountries(on, other); close() }; Btn("Show all channels") { app.chooseCountries(null, false); close() } }
    } }
}

/* ---------- the PIN ---------- */
@Composable
fun PinWindow(why: String, check: Boolean, close: () -> Unit, done: (String) -> Unit) = Popup(close) {
    val app = LocalApp.current; val p = LocalPalette.current; var pin by remember { mutableStateOf("") }; var wrong by remember { mutableStateOf("") }
    fun type(d: String) { if (pin.length >= 4) return; wrong = ""; pin += d; if (pin.length == 4) { fun wait() = app.saved.pinWait().let { w -> if (w == 0L) "" else "Too many tries. Wait ${if (w > 90_000) "${(w + 59_999) / 60_000} minutes" else "${(w + 999) / 1000} seconds"}." }
        val held = if (check) wait() else ""; if (held.isNotEmpty()) { pin = ""; wrong = held } else if (check && !app.saved.tryPin(pin)) { pin = ""; wrong = wait().ifEmpty { "That PIN isn’t right. Try again." } } else { val x = pin; close(); done(x) } } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(why, size = 19.sp, weight = FontWeight.Bold, align = TextAlign.Center); Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(14.dp)) { repeat(4) { Box(Modifier.size(15.dp).background(if (it < pin.length) p.accent else p.surface2, CircleShape)) } }
        Label(wrong.ifEmpty { " " }, size = 13.sp, color = p.live)
        for (row in listOf("123", "456", "789", " 0<")) Row(Modifier.padding(5.dp), Arrangement.spacedBy(12.dp)) { for (d in row) when (d) { ' ' -> Spacer(Modifier.size(62.dp, 50.dp)); '<' -> Box(Modifier.press(12.dp) { pin = pin.dropLast(1) }.size(62.dp, 50.dp), Alignment.Center) { Icon(Icons.back, name = "Delete") }; else -> Box((if (d == '5') Modifier.startHere() else Modifier).press(12.dp) { type("$d") }.background(p.surface).size(62.dp, 50.dp), Alignment.Center) { Label("$d", size = 20.sp, weight = FontWeight.SemiBold) } } }
    }
}

/* ---------- profiles ---------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhoIsWatching(close: () -> Unit) = Window(close) { val app = LocalApp.current; val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Label("Who’s watching?", size = 30.sp, weight = FontWeight.Bold)
        FlowRow(Modifier.padding(vertical = 30.dp), Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(20.dp)) { for (x in app.profiles()) Column((if (x.id == app.profile.id) Modifier.startHere() else Modifier).press(16.dp, grow = true) { val go = { close(); if (x.id != app.profile.id) app.use(x) }; if (app.profile.kids && !x.kids && app.saved.hasPin) app.open(Overlay.AskPin("Type the PIN to leave the kids profile") { go() }) else go() }.width(116.dp).padding(8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { Face(x, 88.dp); Label(x.name, size = 16.sp, weight = FontWeight.SemiBold, lines = 1); if (x.kids) Chip("KIDS") } }
        Btn("Manage profiles", look = Look.GHOST) { app.behindPin { app.open(Overlay.Profiles) } }
    }
}

@Composable
fun ManageProfiles(close: () -> Unit) = Popup(close) { val app = LocalApp.current; val l = app.profiles()
    Label("Profiles", size = 21.sp, weight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
    l.forEachIndexed { i, x -> Row((if (i == 0) Modifier.startHere() else Modifier).fillMaxWidth().press(12.dp) { app.open(Overlay.EditProfile(x.id)) }.padding(9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Face(x, 40.dp); Label(x.name, Modifier.weight(1f), 16.sp, weight = FontWeight.SemiBold); if (x.kids) Chip("KIDS"); Icon(Icons.chevR, tint = LocalPalette.current.dim, size = 16.dp) } }
    Buttons { if (l.size < 8) Btn("Add a profile", icon = Icons.plus) { app.open(Overlay.EditProfile(null)) }; Btn("Done", look = Look.PRIMARY, onClick = close) }
}

@Composable
fun EditProfile(id: String?, close: () -> Unit) = Popup(close) { val app = LocalApp.current; val l = app.profiles(); val old = l.firstOrNull { it.id == id }
    var name by remember { mutableStateOf(old?.name ?: "") }; var color by remember { mutableIntStateOf(old?.color ?: l.size % FACES.size) }; var kids by remember { mutableStateOf(old?.kids ?: false) }; var allow by remember { mutableStateOf(old?.allow) }; var lang by remember { mutableStateOf(old?.language ?: "app") }; var sure by remember { mutableStateOf(false) }
    Label(if (old == null) "New profile" else "Edit profile", size = 21.sp, weight = FontWeight.Bold); Spacer(Modifier.height(12.dp)); Field(name, { name = it.take(24) }, "Name", Modifier.startHere(old == null))
    Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) { FACES.forEachIndexed { i, c -> Box(Modifier.press(19.dp) { color = i }.background(c, CircleShape).size(38.dp), Alignment.Center) { if (i == color) Icon(Icons.check, tint = Color.White, size = 17.dp) } } }
    if (id != "main") SwitchRow("Kids profile", "Shows only children’s categories, or the ones you pick.", kids) { kids = it }
    if (kids) { val lib = app.library; Heading("Categories they see")
        if (app.has("kids")) Segments(listOf("auto" to "Children’s categories", "pick" to "I pick them"), if (allow == null) "auto" else "pick") { v -> allow = if (v == "auto") null else Kind.entries.associateWith { k -> lib?.raw?.categories?.get(k).orEmpty().filter { Names.isKidsCategory(it.name) }.map { it.id }.toSet() } }
        if (app.has("kids")) allow?.let { a -> for (k in Kind.entries) { val cs = lib?.raw?.categories?.get(k).orEmpty().filter { !Names.isAdultCategory(it.name) }; if (cs.isNotEmpty()) { Heading(when (k) { Kind.LIVE -> "Channels"; Kind.MOVIE -> "Movies"; Kind.SERIES -> "Series" })
            for (c in cs) { val on = c.id in a[k].orEmpty(); Row(Modifier.fillMaxWidth().press(8.dp) { allow = a + (k to if (on) a[k].orEmpty() - c.id else a[k].orEmpty() + c.id) }.padding(horizontal = 8.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Tick(on); Label(c.name, size = 14.sp, lines = 1) } } } } }
        if (!app.saved.hasPin) Muted("Tip: set a PIN in Settings, so a child can’t switch to another profile.", Modifier.padding(top = 8.dp), 13.sp) }
    else { Heading("Preferred version of films"); Segments(listOf("app" to "Same as the app", "sv-dub" to "Swedish speech", "sv-sub" to "Swedish subtitles", "en" to "English"), lang) { lang = it } }
    Buttons { Btn("Save", look = Look.PRIMARY, enabled = name.isNotBlank()) { val x = Profile(id ?: ("p" + System.currentTimeMillis().toString(36)), name.trim(), color, kids, lang, if (kids) allow else null); app.save(if (old == null) l + x else l.map { if (it.id == id) x else it }); close() }; Btn("Cancel", onClick = close)
        if (old != null && old.id != "main" && l.size > 1) Btn(if (sure) "Delete ${old.name}, with its list and history" else "Delete") { if (sure) { app.save(l.filter { it.id != id }); close() } else sure = true } }
}

/* ---------- setting up a TV from a phone ---------- */
@Composable
fun SetupFromPhone(close: () -> Unit) { val app = LocalApp.current; val addr = remember { SetupServer.address() }
    val server = remember { if (addr.isEmpty()) null else SetupServer { json -> app.scope.launch { app.receivedSetup(json) } }.let { if (it.start()) it else null } }; DisposableEffect(Unit) { onDispose { server?.stop() } }
    Popup(close, wide = true) { Label("Set up from your phone", size = 22.sp, weight = FontWeight.Bold)
        if (server == null) { Muted(if (addr.isEmpty()) "Connect this device to your home network first, then try again." else "Couldn’t start the setup page on this device."); Buttons { Btn("OK", Modifier.startHere(), look = Look.PRIMARY, onClick = close) } }
        else { val url = "http://$addr:${server.port}/?c=${server.code}"
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(22.dp)) { QrCode(url, Modifier.size(180.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f), Arrangement.spacedBy(9.dp)) { Label("1. Connect your phone to the same Wi-Fi as this TV.", size = 14.5.sp); Label("2. Scan the code with the phone’s camera, or open $addr:${server.port} in its browser.", size = 14.5.sp); Label("3. Sign in there. With StreamMe on the phone, you can send your profiles, My List and settings too.", size = 14.5.sp); Muted("Code"); Label(server.code.chunked(3).joinToString(" "), size = 28.sp, weight = FontWeight.ExtraBold) } }
            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Spinner(size = 15.dp); Muted("Waiting for your phone… This page closes in 10 minutes.") }; Buttons { Btn("Cancel", Modifier.startHere(), onClick = close) } } } }

@Composable
fun QrCode(text: String, modifier: Modifier) { val bmp = remember(text) { val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 2)); android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).apply { for (y in 0 until m.height) for (x in 0 until m.width) setPixel(x, y, if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE) } }
    Image(bmp.asImageBitmap(), "The code to scan", modifier, filterQuality = FilterQuality.None) }

@Composable
fun SendToTv(address: String, code0: String, close: () -> Unit) = Popup(close) { val app = LocalApp.current; val scope = rememberCoroutineScope(); var host by remember { mutableStateOf(address) }; var code by remember { mutableStateOf(code0) }; var all by remember { mutableStateOf(true) }; var note by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    Label("Set up a TV", size = 21.sp, weight = FontWeight.Bold); Muted("On the TV, open “Set up from your phone” on the sign-in screen (or Settings → App). Then scan its code with this phone’s camera, or type the address and code it shows.", Modifier.padding(bottom = 12.dp))
    Field(host, { host = it }, "192.168.1.20:8790", label = "TV address", type = KeyboardType.Uri); Spacer(Modifier.height(10.dp)); Field(code, { code = it }, "123 456", label = "Code on the TV", type = KeyboardType.Number)
    Row(Modifier.padding(top = 10.dp).press { all = !all }.padding(6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Tick(all); Label("Also send profiles, My List, history and settings", size = 14.sp) }; if (note.isNotEmpty()) Muted(note)
    Buttons { Btn("Send to the TV", icon = Icons.tv, look = Look.PRIMARY, enabled = !busy) { val h = host.trim().substringAfter("://").substringBefore('/'); val c = code.filter { it.isDigit() }
        if (h.isEmpty() || c.length != 6) note = "Type the address and the 6-digit code from the TV." else if (!TvLink.atHome(h)) note = "Type the numbers the TV shows, like 192.168.1.20:8790. Your sign-in is only sent inside your home network." else { busy = true; note = "Sending…"
            val a = app.account; val body = Json.write(mapOf("code" to c, "server" to if (app.fromFile) "" else a.server, "user" to if (app.fromFile) "" else a.user, "pass" to if (app.fromFile) "" else a.pass) + if (all) mapOf("backup" to Json.parse(app.backup(true))) else emptyMap())
            scope.launch { val r = try { withContext(Dispatchers.IO) { val u = URL("http://$h/setup").openConnection() as HttpURLConnection; u.connectTimeout = 8000; u.readTimeout = 10000; u.requestMethod = "POST"; u.doOutput = true; u.setRequestProperty("Content-Type", "application/json"); val b = body.toByteArray(); u.setFixedLengthStreamingMode(b.size); u.outputStream.use { it.write(b) }; u.responseCode.also { u.disconnect() } } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { 0 }
                busy = false; when (r) { 200 -> { app.toast("Sent. The TV is signing in."); close() }; 403 -> note = "That code didn’t match. Check the code on the TV."; 0 -> note = "Couldn’t reach the TV. Check the address, and that both are on the same Wi-Fi."; else -> note = "The TV didn’t accept it. Open the setup screen on the TV again." } } } }; Btn("Cancel", onClick = close) }
}

/* ---------- downloads and recordings ---------- */
fun downloadState(d: Map<*, *>): String = when (d.str("state")) { "done" -> "Downloaded" + if (d.long("size") > 0) " · ${Text.bytes(d.long("size"))}" else ""; "running" -> if (d.has("paused")) "Waiting for the network…" else if (d.long("total") > 0) "${d.long("done") * 100 / d.long("total")}% of ${Text.bytes(d.long("total"))}" else "Starting…"; "queued" -> "Waiting to download"; "missing" -> "The file is gone"; else -> "Download failed" }

@Composable
private fun FullList(title: String, about: String, close: () -> Unit, body: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) = Window(close) { Box(Modifier.fillMaxSize().background(LocalPalette.current.bg).safeDrawingPadding()) { LazyColumn(Modifier.widthIn(max = 860.dp).fillMaxSize().align(Alignment.TopCenter), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { item { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Label(title, size = 24.sp, weight = FontWeight.Bold); Muted(about, size = 13.5.sp) }; IconBtn(Icons.x, "Close", Modifier.startHere(), onClick = close) } }; body() } } }

@Composable
fun DownloadsWindow(close: () -> Unit) { val app = LocalApp.current; LaunchedEffect(Unit) { while (true) { app.readDownloads(); delay(1500) } }; val l = app.downloads.sortedByDescending { it.long("added") }
    FullList("Downloads", "On this device, to watch without a connection. They go away if you uninstall StreamMe.", close) { if (l.isEmpty()) item { NothingHere("Nothing downloaded yet. Choose Download on a film or episode.", Icons.download) }
        items(l, { it.str("key") }) { d -> val p = LocalPalette.current; val done = d.str("state") == "done"
            Row(Modifier.fillMaxWidth().press(12.dp) { if (done) app.playFile(d.str("title"), d.str("sub"), d.str("uri"), d.str("ext"), d["hist"] as? Map<*, *>) else if (d.str("state") in listOf("failed", "missing")) app.retryDownload(d.str("key")) }.background(p.surface).padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.size(50.dp, 74.dp).clip(RoundedCornerShape(7.dp))) { Blank(d.str("title"), Modifier.fillMaxSize()); Picture(d.str("logo"), 185, Modifier.fillMaxSize()) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Label(d.str("title"), weight = FontWeight.SemiBold, lines = 1); if (d.str("sub").isNotEmpty()) Muted(d.str("sub"), size = 13.sp, lines = 1); Muted(downloadState(d), size = 12.5.sp); if (d.str("state") == "running" && d.long("total") > 0) Bar(d.long("done").toFloat() / d.long("total")) }; if (done) Icon(Icons.play, tint = p.accent); IconBtn(Icons.trash, "Remove", tint = p.muted) { app.removeDownload(d.str("key")) } } } } }

@Composable
fun RecordingsWindow(close: () -> Unit) { val app = LocalApp.current; val l by produceState(app.recordings(), app.changes) { while (true) { value = app.recordings(); delay(3000) } }
    FullList("Recordings", "To record, open a programme in the guide and choose Record.", close) { if (l.isEmpty()) item { NothingHere("Nothing recorded yet.", Icons.rec) }
        items(l.sortedByDescending { it.long("start") }, { it.str("id") }) { r -> val p = LocalPalette.current; val s = r.str("state"); val at = r.long("start")
            Row(Modifier.fillMaxWidth().press(12.dp) { if (s == "done") app.playFile(r.str("title"), "${r.str("ch")} · ${app.day(at)} ${app.clock(at)}", "file://" + r.str("file"), "ts", null) else if (s == "recording") Recorder.stop(app.ctx, r.str("id")) }.background(p.surface).padding(13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Muted("${app.day(at)}\n${app.clock(at)}", Modifier.width(96.dp), 13.sp)
                Column(Modifier.weight(1f)) { Label(r.str("title"), weight = FontWeight.SemiBold, lines = 1); Muted(r.str("ch") + " · " + when (s) { "scheduled" -> if (r.str("arc").isNotEmpty()) "Copied after it ends" else "Will record"; "recording" -> "Recording now. Press to stop"; "done" -> "Recorded" + if (r.long("size") > 0) " · ${Text.bytes(r.long("size"))}" else ""; "gone" -> "The file is gone (a USB drive taken out?)"; else -> "Didn’t record" }, size = 13.sp) }; if (s == "done") Icon(Icons.play, tint = p.accent) else if (s == "recording") Box(Modifier.size(11.dp).background(p.live, CircleShape)); IconBtn(Icons.trash, "Remove", tint = p.muted) { Recorder.remove(app.ctx, r.str("id")) } } } } }

/* ---------- a new version ---------- */
@Composable
fun UpdateWindow(close: () -> Unit) = Popup(close) { val app = LocalApp.current; val r = Updates.available; val pc = Updates.progress
    val wrong = Updates.problem; val page = { link(app, Releases.PAGE) }
    if (r == null && wrong.isNotEmpty()) {
        Label("Couldn’t check for updates", size = 21.sp, weight = FontWeight.Bold); Muted(wrong, Modifier.padding(top = 8.dp))
        Buttons { Btn("Try again", Modifier.startHere(), Icons.refresh, Look.PRIMARY) { Updates.check(app, true) }; Btn("Open the download page", onClick = page); Btn("Close", onClick = close) }; return@Popup
    }
    if (r == null) { Muted(if (Updates.checking) "Checking…" else "You have the newest version."); return@Popup }
    Tag("New version"); Label("StreamMe ${r.version}", size = 23.sp, weight = FontWeight.Bold); Muted("You have ${AppModel.VERSION}.")
    for (x in Updates.newer) { if (Updates.newer.size > 1) Heading("StreamMe ${x.version}"); Notes(x.notes) }
    if (pc != null) { Muted("Downloading… $pc%", Modifier.padding(top = 10.dp)); Bar(pc / 100f, Modifier.padding(top = 6.dp), 4.dp) }
    if (wrong.isNotEmpty()) Muted("$wrong Or get it with your browser.", Modifier.padding(top = 10.dp))
    Buttons { Btn(if (pc == null) (if (wrong.isEmpty()) "Install" else "Try again") else "Downloading…", Modifier.startHere(), Icons.download, Look.PRIMARY, enabled = pc == null) { Updates.install(app) }; if (wrong.isNotEmpty()) Btn("Open the download page", onClick = page); Btn("Later", onClick = close) }
}
/** release notes: the little of Markdown that they use */
@Composable
private fun Notes(md: String) = Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(5.dp)) { for (raw in md.lines()) { val l = raw.trim(); if (l.isEmpty() || l.startsWith("---") || l.startsWith("Install:", true) || l.startsWith("Built from", true)) continue; val t = l.replace("**", "").replace("`", ""); if (l.startsWith("#")) Label(t.trimStart('#', ' '), size = 15.sp, weight = FontWeight.Bold) else Label(if (l.startsWith("- ") || l.startsWith("* ")) "•  " + t.drop(2) else t, size = 14.sp) } }

/* ---------- texts ---------- */
@Composable
fun Reading(title: String, what: String, close: () -> Unit) = Popup(close, wide = true) { Label(title, size = 22.sp, weight = FontWeight.Bold); for ((h, t) in Texts.of(what)) { Label(h, Modifier.padding(top = 12.dp), 15.sp, weight = FontWeight.Bold); Muted(t) }; Buttons { Btn("Close", Modifier.startHere(), look = Look.PRIMARY, onClick = close) } }

object Texts {
    fun of(what: String) = when (what) { "terms" -> TERMS; "privacy" -> PRIVACY; else -> LICENCES }
    private val TERMS = listOf(
        "What StreamMe is" to "StreamMe is a media player. It has no channels, films, series, playlists or guides of its own, and it doesn’t host, sell, link to or recommend any. Nothing to watch comes with it.",
        "Your own sources" to "You sign in with an account or a playlist you already have, from a provider you chose yourself. StreamMe isn’t made, approved or paid by any provider, and it isn’t responsible for what a provider offers, how well it works or whether it keeps working.",
        "Your responsibility" to "Only play content you have the right to watch, and follow the law where you live. Using StreamMe with sources that break copyright is not allowed under these terms.",
        "Names and pictures" to "Titles, posters, descriptions and guides come from your provider, or from a guide address you add yourself. Names of channels and streaming services appear only because they are in your provider’s lists. They belong to their owners, who have nothing to do with StreamMe.",
        "Free, and as it is" to "StreamMe is free, open-source software under the GNU General Public License version 3. It comes as it is, without any warranty. As far as the law allows, its authors aren’t liable for any loss or damage from using it.",
        "Privacy" to "StreamMe has no servers of its own and collects nothing. See Privacy for what it connects to.",
        "Rights holders" to "StreamMe hosts nothing, so there is nothing in it to take down. If you think StreamMe’s own code, texts or pictures infringe your rights, open an issue on GitHub.",
        "Changes" to "The latest version of these terms is in the GitHub repository. Version 2 · 31 December 2026")
    private val PRIVACY = listOf(
        "Nothing is collected" to "StreamMe has no servers of its own, no accounts, no ads and no tracking. Your settings, lists and history stay on your device.",
        "What it connects to" to "Your provider’s server, and the picture addresses in your provider’s lists. GitHub, to look for a new version and to fetch the film list (made from Wikidata; the whole list is fetched and compared on your device, so nothing about your films is sent). TheIntroDB, for the intro and recap times of the episode you watch (only the series’ TMDB number and the season and episode number are sent).",
        "Only if you turn them on or use them" to "Your own guide addresses (XMLTV) are only downloaded from. A second provider you add is asked the same things as your main one. Subtitles from the internet: SubDL and OpenSubtitles, with your own keys, are sent only the title’s name, year, TMDB number, season and episode. A Chromecast plays the stream straight from your provider over your network, using Google Play services on the phone. Play on your TV and setting up a TV from a phone stay on your home network.",
        "Your sign-in" to "Your provider address, username and password are kept on this device only, and sent only to your provider. The same goes for a second provider and for your subtitle site keys: each is sent only to its own site.")
    private val LICENCES = listOf("StreamMe" to "GNU GPL 3.0 · github.com/${Updates.REPO}", "AndroidX, Jetpack Compose and Media3 (ExoPlayer)" to "Apache 2.0", "Coil" to "Apache 2.0", "Kotlin coroutines" to "Apache 2.0", "Jellyfin Media3 FFmpeg decoder, with FFmpeg" to "GNU GPL 3.0 · FFmpeg: GNU LGPL 2.1 or later", "libVLC (VideoLAN)" to "GNU LGPL 2.1 or later", "ZXing" to "Apache 2.0", "Wikidata (film list)" to "CC0, free for everyone", "Google Play services (Cast)" to "Google’s own terms")
}
