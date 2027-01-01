package app.streamme.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.Stage
import app.streamme.core.*
import kotlinx.coroutines.delay

@Composable
fun StreamMe(app: AppModel) = BoxWithConstraints(Modifier.fillMaxSize()) {
    AppTheme(app, phone = !app.tv && maxWidth < 700.dp) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { app.keys++; app.touched() }.background(LocalPalette.current.bg)) {
            when (app.stage) {
                Stage.START -> Box(Modifier.fillMaxSize(), Alignment.Center) { SunLogo(120.dp) }
                Stage.SIGN_IN -> SignIn(app)
                Stage.LOADING -> Loading(app)
                Stage.READY -> Main(app)
            }
            if (app.typed.isNotEmpty()) Label(app.typed, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(28.dp).background(LocalPalette.current.surface2, RoundedCornerShape(14.dp)).padding(horizontal = 26.dp, vertical = 12.dp), 40.sp, weight = FontWeight.ExtraBold)
            Overlays(app)
            if (app.dimmed) Dimmed(app)
        }
    }
}

/* ---------- signing in ---------- */
@Composable
private fun SignInCard(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    StartArea("signin") { Box(Modifier.fillMaxSize().drawBehind {
        drawRect(Brush.radialGradient(listOf(p.accent.copy(alpha = .16f), Color.Transparent), Offset(size.width * .05f, 0f), 1000.dp.toPx()))
        drawRect(Brush.radialGradient(listOf(Color(0xFF7C5CFF).copy(alpha = .14f), Color.Transparent), Offset(size.width, size.height), 900.dp.toPx()))
    }.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Alignment.Center) {
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.widthIn(max = 430.dp).fillMaxWidth().background(p.surface.copy(alpha = .9f), shape).border(1.dp, p.line, shape).padding(horizontal = 28.dp, vertical = 26.dp), content = content)
    } }
}

@Composable
private fun SignIn(app: AppModel) {
    val p = LocalPalette.current
    var server by rememberSaveable { mutableStateOf(app.lastServer) }; var user by rememberSaveable { mutableStateOf(app.lastUser) }; var pass by rememberSaveable { mutableStateOf("") }; var remember by rememberSaveable { mutableStateOf(true) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) app.openPlaylist(uri, fileName(app, uri)) }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) app.pickBackup(uri) { b -> if (b.server.startsWith("http")) { server = b.server; user = b.user } } }
    val go = { app.signIn(server, user, pass, remember) }
    var agreed by remember { mutableStateOf(app.store["terms"].let { (it as? Number)?.toInt() ?: 0 } >= 2) }
    if (!agreed) { SignInCard { FirstStart { app.store["terms"] = 2L; agreed = true } }; return }
    SignInCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (app.tv) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { SunLogo(54.dp); WordMark(28.sp) }
            else { SunLogo(92.dp); Spacer(Modifier.height(6.dp)); WordMark(36.sp); Muted("Your world. Your next obsession.", size = 15.sp) }
        }
        Label("Sign in", Modifier.padding(top = if (app.tv) 8.dp else 20.dp), if (app.tv) 20.sp else 24.sp, weight = FontWeight.Bold)
        Muted("Use the details from your IPTV provider.", Modifier.padding(bottom = 16.dp))
        app.waiting?.let { w -> val own = w.about.server.startsWith("http")
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).background(p.accent.copy(alpha = .12f), RoundedCornerShape(8.dp)).border(1.dp, p.accent.copy(alpha = .4f), RoundedCornerShape(8.dp)).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label("Your backup" + if (w.about.date.isEmpty()) "" else " from ${w.about.date}", size = 14.sp, weight = FontWeight.Bold); Muted((if (own) "Type your password and sign in." else "Open your playlist file again.") + " Your profiles, My List, history and settings then come back by themselves.", size = 13.sp) }
                IconBtn(Icons.x, "Don’t use the backup", size = 34.dp) { app.waiting = null } } }
        if (app.signInError.isNotEmpty()) Label(app.signInError, Modifier.fillMaxWidth().padding(bottom = 14.dp).background(p.live.copy(alpha = .1f), RoundedCornerShape(8.dp)).border(1.dp, p.live.copy(alpha = .35f), RoundedCornerShape(8.dp)).padding(12.dp), 14.sp, if (p.light) Color(0xFFA01624) else Color(0xFFFFC2C8))
        Field(server, { v ->
            // a whole playlist link fills in the rest by itself
            val a = if ("username=" in v) Account.parse(v) else null
            if (a != null && a.user.isNotEmpty()) { server = a.server; user = a.user; pass = a.pass } else server = v
        }, "http://provider.com:8080", Modifier.startHere(), "Server", type = KeyboardType.Uri, action = ImeAction.Next)
        Spacer(Modifier.height(12.dp)); Field(user, { user = it }, "", label = "Username", action = ImeAction.Next)
        Spacer(Modifier.height(12.dp)); Field(pass, { pass = it }, "", label = "Password", password = true, action = ImeAction.Go, onDone = { if (!app.tv) go() })
        Row(Modifier.padding(vertical = 10.dp).press { remember = !remember }.padding(vertical = 6.dp, horizontal = 4.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Tick(remember); Muted("Remember me on this device") }
        Btn("Sign in", Modifier.fillMaxWidth(), look = Look.PRIMARY, onClick = go)
        if (app.tv && app.has("tvSetup")) { Spacer(Modifier.height(10.dp)); Btn("Set up from your phone", Modifier.fillMaxWidth(), Icons.tv) { app.open(Overlay.SetupFromPhone) } }
        if (!app.tv) Label("Tip: paste your full playlist link (the one with get.php?username=…) into Server and the rest fills in by itself.", Modifier.padding(top = 12.dp), 12.5.sp, p.dim)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
            Muted("Have a playlist file?"); Label("Open an M3U file", Modifier.press { try { file.launch("*/*") } catch (_: Exception) { app.toast("This device has no file picker.") } }.padding(8.dp), 14.sp, p.accent, FontWeight.SemiBold)
        }
        if (app.waiting == null) Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            Muted("Have a backup?"); Label("Restore it here", Modifier.press { try { backup.launch("*/*") } catch (_: Exception) { app.toast(if (app.tv && app.has("tvSetup")) "This device has no file picker. Use “Set up from your phone” instead." else "This device has no file picker.") } }.padding(8.dp), 14.sp, p.accent, FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.Center) { for ((t, k) in listOf("Terms of use" to "terms", "Privacy" to "privacy")) Label(t, Modifier.press { app.open(Overlay.Reading(t, k)) }.padding(8.dp), 12.5.sp, p.accent, FontWeight.SemiBold) }
    }
}

/** once on a new device: what StreamMe is */
@Composable
private fun ColumnScope.FirstStart(ok: () -> Unit) { val app = LocalApp.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { SunLogo(if (app.tv) 60.dp else 92.dp); Spacer(Modifier.height(6.dp)); WordMark(32.sp) }
    Label("Before you start", Modifier.padding(top = 16.dp, bottom = 6.dp), 22.sp, weight = FontWeight.Bold)
    for (t in listOf("StreamMe is a player only. It has no channels, films or series of its own, and it isn’t linked to any provider.", "You sign in with a subscription or playlist you already have.", "Only play content you have the right to watch, and follow the law where you live."))
        Row(Modifier.padding(vertical = 5.dp), Arrangement.spacedBy(10.dp)) { Icon(Icons.check, Modifier.padding(top = 2.dp), LocalPalette.current.accent, 16.dp); Muted(t) }
    Buttons { Btn("I understand", Modifier.startHere(), look = Look.PRIMARY, onClick = ok); Btn("Read the terms") { app.open(Overlay.Reading("Terms of use", "terms")) } }
    Muted("By continuing you accept the terms of use.", Modifier.padding(top = 12.dp), 12.5.sp)
}

fun fileName(app: AppModel, uri: android.net.Uri): String = try {
    app.ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
} catch (_: Exception) { null } ?: uri.lastPathSegment ?: "Playlist"

@Composable fun Tick(on: Boolean) { val p = LocalPalette.current
    Box(Modifier.size(20.dp).background(if (on) p.accent else Color.Transparent, RoundedCornerShape(6.dp)).border(2.dp, if (on) p.accent else p.line, RoundedCornerShape(6.dp)), Alignment.Center) { if (on) Icon(Icons.check, tint = p.onAccent, size = 13.dp) } }

@Composable
private fun Loading(app: AppModel) = SignInCard {
    val p = LocalPalette.current
    BackHandler { app.cancelLoading() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { SunLogo(92.dp); Spacer(Modifier.height(6.dp)); WordMark(32.sp) }
    Spacer(Modifier.height(20.dp))
    for (s in app.steps) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        when (s.state) {
            Step.State.ACTIVE -> Spinner()
            Step.State.DONE -> Box(Modifier.size(22.dp).background(p.ok, CircleShape), Alignment.Center) { Icon(Icons.check, tint = Color(0xFF05261A), size = 13.dp) }
            Step.State.FAILED -> Box(Modifier.size(22.dp).background(p.live, CircleShape), Alignment.Center) { Icon(Icons.x, tint = Color.White, size = 13.dp) }
            Step.State.WAITING -> Box(Modifier.size(22.dp).border(2.dp, p.line, CircleShape))
        }
        Label(s.label, Modifier.weight(1f), color = if (s.state == Step.State.WAITING) p.dim else p.text); Muted(s.detail, size = 13.sp)
    }
    val done = app.steps.count { it.state == Step.State.DONE || it.state == Step.State.FAILED }
    Bar(if (app.steps.isEmpty()) 0f else done / app.steps.size.toFloat(), Modifier.padding(vertical = 14.dp), 4.dp)
    Btn("Cancel", Modifier.fillMaxWidth().startHere()) { app.cancelLoading() }
}

/* ---------- the pages ---------- */
private fun iconOf(p: Page): ImageVector = when (p) { Page.HOME -> Icons.home; Page.LIVE -> Icons.tv; Page.GUIDE -> Icons.guide; Page.MOVIES -> Icons.film; Page.SERIES -> Icons.series; Page.LIST -> Icons.star }
private val RAIL = 84.dp

@Composable
private fun Main(app: AppModel) {
    val phone = LocalPhone.current; val p = LocalPalette.current; val keep = rememberSaveableStateHolder()
    val scrolled = remember { mutableStateOf(false) }
    // Back on a TV: from a page to the menu on the left, from the menu to Home, and from there out
    val menu = remember { FocusRequester() }; var inMenu by remember { mutableStateOf(false) }
    BackHandler(app.query.isNotEmpty() || app.page != Page.HOME || app.tv && !inMenu) {
        if (app.query.isNotEmpty()) app.query = "" else if (app.tv && !inMenu) try { menu.requestFocus() } catch (_: IllegalStateException) { app.page = Page.HOME } else app.page = Page.HOME
    }
    val pages = Page.entries.filter { it != Page.GUIDE || app.guideOn }
    val safe = remember { FocusRequester() }; var parked by remember { mutableStateOf(false) }
    if (app.tv) DisposableEffect(Unit) { app.park = { parked = true; Snapshot.sendApplyNotifications(); try { safe.requestFocus() } catch (_: IllegalStateException) {} }; onDispose { app.park = null } }
    Box(Modifier.fillMaxSize().then(if (phone) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)))) {
        val top = if (phone) 58.dp else 64.dp
        Column(Modifier.fillMaxSize().padding(start = if (phone) 0.dp else RAIL)) {
            Box(Modifier.weight(1f)) {
                val what = if (app.query.isNotEmpty()) "search" else app.page.name
                key(what) { StartArea(what, Modifier.fillMaxSize()) { keep.SaveableStateProvider(what) {
                    val under = Modifier.statusBarsPadding().padding(top = top)
                    if (app.library == null) Waiting(under)
                    else if (app.query.isNotEmpty()) SearchPage(app, under)
                    else when (app.page) {
                        Page.HOME -> Home(app, top) { scrolled.value = it }
                        Page.LIVE -> LivePage(app, under)
                        Page.GUIDE -> GuidePage(app, under)
                        Page.MOVIES -> Browse(app, Kind.MOVIE, under)
                        Page.SERIES -> Browse(app, Kind.SERIES, under)
                        Page.LIST -> MyList(app, under)
                    }
                } } }
                TopBar(app, Modifier.background(if (app.page == Page.HOME && app.query.isEmpty() && !scrolled.value) Brush.verticalGradient(listOf(p.bg.copy(alpha = .75f), Color.Transparent)) else Brush.verticalGradient(listOf(p.bg, p.bg))).statusBarsPadding().height(top))
            }
            CastBar(app); ReminderBar(app)
            if (!app.online && app.has("offline")) Row(Modifier.fillMaxWidth().background(p.surface2).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(Icons.wifiOff, tint = p.gold, size = 17.dp); Label("No internet connection", Modifier.weight(1f), 13.5.sp)
                if (!app.tv && app.has("downloads")) Label("Downloads", Modifier.press { app.open(Overlay.Downloads) }.padding(6.dp), 13.5.sp, p.accent, FontWeight.SemiBold)
            }
            if (phone) TabBar(app)
        }
        if (!phone) SideMenu(app, pages, menu) { inMenu = it }
        Tip(app, Modifier.align(Alignment.BottomCenter).padding(bottom = if (phone) 74.dp else 22.dp))
        // (nobody can walk onto it: it only takes the remote when a page is about to go)
        if (app.tv) Box(Modifier.align(Alignment.Center).size(1.dp).focusRequester(safe).onFocusChanged { if (!it.isFocused) parked = false }.focusProperties { canFocus = parked }.focusable())
    }
}

@Composable
private fun SideMenu(app: AppModel, pages: List<Page>, here: FocusRequester, onInside: (Boolean) -> Unit) {
    val p = LocalPalette.current; var inside by remember { mutableStateOf(false) }
    val w by animateDpAsState(if (inside) 236.dp else RAIL, label = "menu")
    Column(Modifier.fillMaxHeight().width(w).then(if (inside) Modifier.shadow(30.dp) else Modifier).background(p.side).onFocusChanged { inside = it.hasFocus && app.tv; onInside(inside) }.focusProperties { onEnter = { if (app.tv) here.requestFocus() } }.focusGroup().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 14.dp), Arrangement.spacedBy(5.dp)) {
        Row(Modifier.height(58.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { SunLogo(54.dp); if (inside) WordMark(23.sp) }
        Spacer(Modifier.height(10.dp))
        for (x in pages) SideItem(iconOf(x), x.title, app.page == x && app.query.isEmpty(), inside, if (app.page == x) Modifier.focusRequester(here) else Modifier) { app.go(x) }
        Spacer(Modifier.height(14.dp))
        SideItem(Icons.gear, "Settings", false, inside) { app.behindPin { app.open(Overlay.Settings()) } }
    }
}

@Composable
private fun SideItem(icon: ImageVector, name: String, on: Boolean, wide: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current; val shape = RoundedCornerShape(14.dp)
    Row(modifier.fillMaxWidth().press(14.dp, onClick = onClick).then(if (on) Modifier.background(Brush.horizontalGradient(listOf(p.accent.copy(alpha = .30f), p.accent.copy(alpha = .10f)))).border(1.5.dp, p.accent.copy(alpha = .55f), shape) else Modifier).height(50.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(icon, tint = if (on) p.accent else p.muted, size = 23.dp, name = name)
        if (wide) Label(name, size = 16.sp, color = if (on) p.text else p.muted, weight = FontWeight.SemiBold, lines = 1)
    }
}

@Composable
private fun TabBar(app: AppModel) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().background(if (p.light) p.bg2 else p.side).navigationBarsPadding().height(62.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (x in listOf(Page.HOME, Page.LIVE, Page.MOVIES, Page.SERIES, Page.LIST)) {
            val on = app.query.isEmpty() && (app.page == x || x == Page.LIVE && app.page == Page.GUIDE)
            Column(Modifier.weight(1f).press(12.dp) { app.go(x) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(iconOf(x), tint = if (on) p.accent else p.muted, size = 24.dp); Label(x.title, size = 11.sp, color = if (on) p.text else p.muted, weight = FontWeight.SemiBold, lines = 1) }
        }
        Column(Modifier.weight(1f).press(12.dp) { app.open(Overlay.Menu) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { Face(app.profile, 24.dp); Label(app.profile.name, size = 11.sp, color = p.muted, weight = FontWeight.SemiBold, lines = 1) }
    }
}

val FACES = listOf(0xFFEF2D56, 0xFF7C5CFF, 0xFF20B486, 0xFFF5A623, 0xFF2D9CDB, 0xFFE056FD).map { Color(it) }
@Composable fun Face(pr: Profile, size: Dp) = Box(Modifier.size(size).background(FACES[pr.color.mod(FACES.size)], CircleShape), Alignment.Center) { Label(pr.name.take(1).uppercase(), size = (size.value * .45f).sp, color = Color.White, weight = FontWeight.ExtraBold) }

@Composable
private fun TopBar(app: AppModel, modifier: Modifier) {
    val phone = LocalPhone.current; val p = LocalPalette.current; var open by rememberSaveable { mutableStateOf(false) }; var typing by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().focusGroup().padding(start = if (phone) 14.dp else 26.dp, end = if (phone) 8.dp else 30.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val searching = open || app.query.isNotEmpty()
        if (phone && !searching) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { SunLogo(36.dp); WordMark(20.sp) }
            if (app.updating) Spinner(size = 16.dp)
            if (app.has("ask")) IconBtn(Icons.spark, "Ask StreamMe", tint = p.accent) { app.open(Overlay.Ask) }
            IconBtn(Icons.search, "Search") { open = true }
        } else {
            Field(app.query, { app.query = it }, "Search movies, series and channels", if (phone) Modifier.weight(1f) else Modifier.width(360.dp), action = ImeAction.Search, icon = Icons.search, round = 23.dp, onFocus = { typing = it }, below = { done -> RecentSearches(Modifier.padding(top = 10.dp)) { app.query = it; done() } }) { app.remember(app.query) }
            // the last searches, until you type
            if (!app.tv && app.query.isEmpty() && (typing || phone && open) && app.searches().isNotEmpty()) androidx.compose.ui.window.Popup(Alignment.TopStart, androidx.compose.ui.unit.IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { 58.dp.roundToPx() })) { RecentSearches(Modifier.padding(horizontal = 12.dp).width(340.dp).shadow(16.dp, RoundedCornerShape(14.dp)).background(p.bg2, RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(6.dp)) { app.query = it } }
            if (searching) IconBtn(Icons.x, "Close the search") { app.query = ""; open = false }
            if (app.has("voice") && app.voice != null) IconBtn(Icons.mic, "Voice search") { app.listen { app.query = it } }
            if (!phone && app.has("ask")) Btn("Ask StreamMe", icon = Icons.spark, small = true, look = Look.GHOST) { app.open(Overlay.Ask) }
            if (!phone) { Spacer(Modifier.weight(1f)); if (app.updating) Row(Modifier.background(p.surface, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Spinner(size = 13.dp); Muted("Updating the library", size = 12.5.sp) } }
        }
        if (phone) IconBtn(Icons.gear, "Settings") { app.behindPin { app.open(Overlay.Settings()) } }
        else Box(Modifier.press(22.dp) { app.open(Overlay.Menu) }.border(2.dp, p.accent, CircleShape).padding(4.dp)) { Face(app.profile, 36.dp) }
    }
}


/* ---------- small things on top of the pages ---------- */
/** what plays on the Chromecast, with pause and stop */
@Composable
private fun CastBar(app: AppModel) { val c = app.casting; if (c.isEmpty()) return; val p = LocalPalette.current; val plays = c.str("state") == "playing"
    Row(Modifier.fillMaxWidth().background(p.surface2).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.cast, tint = p.accent)
        Column(Modifier.weight(1f)) { Label(c.str("title"), size = 14.5.sp, weight = FontWeight.SemiBold, lines = 1); Muted("On ${c.str("device")}" + if (c.str("state") == "loading") " · Starting…" else "", size = 12.5.sp, lines = 1) }
        IconBtn(if (plays) Icons.pause else Icons.play, if (plays) "Pause" else "Play") { app.castControl("toggle") }; IconBtn(Icons.x, "Stop casting") { app.castControl("stop") } } }

/** on a phone: a programme you asked for starts in a minute */
@Composable
private fun ReminderBar(app: AppModel) { val r = app.reminder ?: return; val p = LocalPalette.current; val at = r.long("start")
    Row(Modifier.fillMaxWidth().background(p.surface2).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.clock, tint = p.accent)
        Column(Modifier.weight(1f)) { Label(r.str("title"), size = 14.5.sp, weight = FontWeight.SemiBold, lines = 1); Muted((if (at > app.now()) "Starts at ${app.clock(at)}" else "Starts now") + " on ${r.str("ch")}", size = 12.5.sp, lines = 1) }
        Btn("Watch", small = true, look = Look.PRIMARY) { app.reminder = null; app.library?.channel("live:" + r.str("sid"))?.let { app.play(it) } }; IconBtn(Icons.x, "Close") { app.reminder = null } } }

@Composable
private fun Tip(app: AppModel, modifier: Modifier) { val p = LocalPalette.current; var text by remember { mutableStateOf<String?>(null) }; val page = app.page; val busy = app.overlays.isNotEmpty() || app.query.isNotEmpty()
    LaunchedEffect(page, busy) {
        if (busy || !app.has("tips") || app.store["tourDone"] == null) return@LaunchedEffect
        val seen = app.store["tips"].asList().map { it.toString() }; val t = tipFor(app, page) ?: return@LaunchedEffect; if (page.name in seen) return@LaunchedEffect
        delay(900); app.store["tips"] = seen + page.name; text = t; try { delay(14_000) } finally { text = null }
    }
    text?.let { t -> Row(modifier.padding(horizontal = 14.dp).widthIn(max = 560.dp).shadow(18.dp, RoundedCornerShape(14.dp)).background(p.surface2, RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(Icons.info, tint = p.accent); Label(t, Modifier.weight(1f, false).padding(vertical = 6.dp), 14.sp); if (!app.tv) Btn("Got it", small = true) { text = null } else Spacer(Modifier.width(8.dp)) } } }

/** the menus after a few quiet minutes on a TV: dark, with a clock that moves now and then */
@Composable
private fun Dimmed(app: AppModel) = Window({ app.touched() }) { app.minute; val x = remember(app.minute) { .1f + Math.random().toFloat() * .7f }; val y = remember(app.minute) { .1f + Math.random().toFloat() * .7f }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) { Column(Modifier.offset(maxWidth * x, maxHeight * y).alpha(.45f), horizontalAlignment = Alignment.CenterHorizontally) { SunLogo(44.dp); Label(app.clock(System.currentTimeMillis()), size = 26.sp, color = Color.White, weight = FontWeight.SemiBold) }
        Box(Modifier.size(1.dp).startHere().focusable()) } }
