package app.streamme.ui

import app.streamme.core.Kind
import app.streamme.core.Account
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
import app.streamme.core.Profile
import app.streamme.core.Step

@Composable
fun StreamMe(app: AppModel) = BoxWithConstraints(Modifier.fillMaxSize()) {
    AppTheme(app, phone = !app.tv && maxWidth < 700.dp) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { app.keys++; false }.background(LocalPalette.current.bg)) {
            when (app.stage) {
                Stage.START -> Box(Modifier.fillMaxSize(), Alignment.Center) { SunLogo(120.dp) }
                Stage.SIGN_IN -> SignIn(app)
                Stage.LOADING -> Loading(app)
                Stage.READY -> Main(app)
            }
            if (app.typed.isNotEmpty()) Label(app.typed, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(28.dp).background(LocalPalette.current.surface2, RoundedCornerShape(14.dp)).padding(horizontal = 26.dp, vertical = 12.dp), 40.sp, weight = FontWeight.ExtraBold)
            Overlays(app)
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
    val go = { app.signIn(server, user, pass, remember) }
    SignInCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (app.tv) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { SunLogo(54.dp); WordMark(28.sp) }
            else { SunLogo(92.dp); Spacer(Modifier.height(6.dp)); WordMark(36.sp); Muted("Your world. Your next obsession.", size = 15.sp) }
        }
        Label("Sign in", Modifier.padding(top = if (app.tv) 8.dp else 20.dp), if (app.tv) 20.sp else 24.sp, weight = FontWeight.Bold)
        Muted("Use the details from your IPTV provider.", Modifier.padding(bottom = 16.dp))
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
        Muted("StreamMe is a player only and brings no content of its own. By signing in you accept the terms of use.", Modifier.fillMaxWidth().padding(top = 6.dp), 12.5.sp, align = TextAlign.Center)
        Row(Modifier.fillMaxWidth(), Arrangement.Center) { for ((t, k) in listOf("Terms of use" to "terms", "Privacy" to "privacy")) Label(t, Modifier.press { app.open(Overlay.Reading(t, k)) }.padding(8.dp), 12.5.sp, p.accent, FontWeight.SemiBold) }
    }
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
    BackHandler(app.query.isNotEmpty() || app.page != Page.HOME) { if (app.query.isNotEmpty()) app.query = "" else app.page = Page.HOME }
    val pages = Page.entries.filter { it != Page.GUIDE || app.has("guide") && !app.fromFile }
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
            if (!app.online && app.has("offline")) Row(Modifier.fillMaxWidth().background(p.surface2).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(Icons.wifiOff, tint = p.gold, size = 17.dp); Label("No internet connection", Modifier.weight(1f), 13.5.sp)
                if (!app.tv && app.has("downloads")) Label("Downloads", Modifier.press { app.open(Overlay.Downloads) }.padding(6.dp), 13.5.sp, p.accent, FontWeight.SemiBold)
            }
            if (phone) TabBar(app)
        }
        if (!phone) SideMenu(app, pages)
        // (nobody can walk onto it: it only takes the remote when a page is about to go)
        if (app.tv) Box(Modifier.align(Alignment.Center).size(1.dp).focusRequester(safe).onFocusChanged { if (!it.isFocused) parked = false }.focusProperties { canFocus = parked }.focusable())
    }
}

@Composable
private fun SideMenu(app: AppModel, pages: List<Page>) {
    val p = LocalPalette.current; val here = remember { FocusRequester() }; var inside by remember { mutableStateOf(false) }
    val w by animateDpAsState(if (inside) 236.dp else RAIL, label = "menu")
    Column(Modifier.fillMaxHeight().width(w).then(if (inside) Modifier.shadow(30.dp) else Modifier).background(p.side).onFocusChanged { inside = it.hasFocus && app.tv }.focusProperties { onEnter = { if (app.tv) here.requestFocus() } }.focusGroup().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 14.dp), Arrangement.spacedBy(5.dp)) {
        Row(Modifier.height(58.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { SunLogo(54.dp); if (inside) WordMark(23.sp) }
        Spacer(Modifier.height(10.dp))
        for (x in pages) SideItem(iconOf(x), x.title, app.page == x && app.query.isEmpty(), inside, if (app.page == x) Modifier.focusRequester(here) else Modifier) { app.go(x) }
        Spacer(Modifier.height(14.dp))
        SideItem(Icons.gear, "Settings", false, inside) { app.behindPin { app.open(Overlay.Settings) } }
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
    val phone = LocalPhone.current; val p = LocalPalette.current; var open by rememberSaveable { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().focusGroup().padding(start = if (phone) 14.dp else 26.dp, end = if (phone) 8.dp else 30.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val searching = open || app.query.isNotEmpty()
        if (phone && !searching) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { SunLogo(36.dp); WordMark(20.sp) }
            if (app.updating) Spinner(size = 16.dp)
            IconBtn(Icons.search, "Search") { open = true }
        } else {
            Field(app.query, { app.query = it }, "Search movies, series and channels", if (phone) Modifier.weight(1f) else Modifier.width(360.dp), action = ImeAction.Search, icon = Icons.search, round = 23.dp)
            if (searching) IconBtn(Icons.x, "Close the search") { app.query = ""; open = false }
            if (app.has("voice") && app.voice != null) IconBtn(Icons.mic, "Voice search") { app.voice?.invoke() }
            if (!phone) { Spacer(Modifier.weight(1f)); if (app.updating) Row(Modifier.background(p.surface, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Spinner(size = 13.dp); Muted("Updating the library", size = 12.5.sp) } }
        }
        if (phone) IconBtn(Icons.gear, "Settings") { app.behindPin { app.open(Overlay.Settings) } }
        else Box(Modifier.press(22.dp) { app.open(Overlay.Menu) }.border(2.dp, p.accent, CircleShape).padding(4.dp)) { Face(app.profile, 36.dp) }
    }
}

