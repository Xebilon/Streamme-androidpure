package app.streamme.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.streamme.core.Text as T
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/* ---------- text ---------- */
@Composable
fun Label(text: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, color: Color = LocalPalette.current.text, weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, align: TextAlign? = null, height: TextUnit = TextUnit.Unspecified) =
    Text(text, modifier, color, size, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align, lineHeight = if (height == TextUnit.Unspecified) size * 1.35f else height)

@Composable fun Muted(text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) = Label(text, modifier, size, LocalPalette.current.muted, lines = lines, align = align)
@Composable fun Tag(text: String, modifier: Modifier = Modifier) = Label(text.uppercase(), modifier, 11.sp, LocalPalette.current.accent, FontWeight.ExtraBold)
@Composable fun Heading(text: String, modifier: Modifier = Modifier) = Label(text.uppercase(), modifier.padding(top = 18.dp, bottom = 8.dp), 12.sp, LocalPalette.current.muted, FontWeight.Bold)

@Composable
fun Icon(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = LocalPalette.current.text, size: Dp = 20.dp, name: String? = null) =
    Image(icon, name, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/* ---------- pressing and focus ---------- */
/** Something you can press, by touch or with OK on a remote. With a remote it gets a clear frame when you're on it. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.press(round: Dp = 10.dp, enabled: Boolean = true, grow: Boolean = false, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }; val focused by source.collectIsFocusedAsState(); val c = LocalPalette.current.accent
    this.then(if (grow && focused) Modifier.scale(1.04f) else Modifier)
        .drawWithContent {
            drawContent()
            if (focused) { val o = 3.dp.toPx(); val r = round.toPx() + o; drawRoundRect(c, Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o), CornerRadius(r, r), Stroke(2.5.dp.toPx())) }
        }
        .then(if (onFocus != null) Modifier.onFocusChanged { onFocus(it.isFocused) } else Modifier)
        .then(if (onLong != null) Modifier.onKeyEvent { e -> if (e.key == Key.Menu) { if (e.type == KeyEventType.KeyUp) onLong(); true } else false } else Modifier)
        .clip(RoundedCornerShape(round))
        .combinedClickable(source, LocalIndication.current, enabled, role = Role.Button, onLongClick = onLong, onClick = onClick)
}

/** Where the remote starts on a page or in a window. */
class Start { var at by mutableStateOf<FocusRequester?>(null); var inside = false }
private val LocalStart = staticCompositionLocalOf<Start?> { null }

/** On a TV, the remote starts here when the page or window opens. */
fun Modifier.startHere(on: Boolean = true): Modifier = composed {
    val start = LocalStart.current
    if (!on || !LocalTv.current || start == null) return@composed this
    val f = remember { FocusRequester() }
    DisposableEffect(f) { start.at = f; onDispose { if (start.at === f) start.at = null } }
    this.focusRequester(f)
}

/**
 * A page or window that looks after where the remote starts. The page before it takes the focus along when it goes, and a
 * box can start in touch mode, where nothing gets it: so this keeps at it for a moment, until a button is pressed.
 */
@Composable
fun StartArea(key: Any, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val app = LocalApp.current; val start = remember { Start() }; val all = remember { FocusRequester() }; val mode = LocalInputModeManager.current; val pressed = remember(key) { app.keys }
    if (LocalTv.current) LaunchedEffect(key, start.at) {
        fun ask(f: FocusRequester?) { mode.requestInputMode(InputMode.Keyboard); try { f?.requestFocus() } catch (_: IllegalStateException) {} }
        if (app.keys == pressed) ask(start.at)
        repeat(45) { if (app.keys != pressed) return@LaunchedEffect; if (!start.inside) ask(start.at); withFrameNanos { } }
        if (!start.inside) ask(all)   // nothing to start on: whatever is there
    }
    CompositionLocalProvider(LocalStart provides start) { Box(modifier.onPreviewKeyEvent { app.keys++; false }.onFocusChanged { start.inside = it.hasFocus }.focusRequester(all).focusGroup(), content = content) }
}

/* ---------- buttons ---------- */
enum class Look { PRIMARY, NORMAL, GHOST }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, look: Look = Look.NORMAL, small: Boolean = false, pill: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current; val r = if (pill) 26.dp else 9.dp
    val back = when (look) { Look.PRIMARY -> p.accent; Look.NORMAL -> p.surface2; Look.GHOST -> p.veil.copy(alpha = .12f) }
    val ink = if (look == Look.PRIMARY) p.onAccent else p.text
    Row(modifier.press(r, enabled, onClick = onClick).background(back.copy(alpha = if (enabled) back.alpha else back.alpha * .4f)).heightIn(min = if (small) 36.dp else if (pill) 50.dp else 44.dp).padding(horizontal = if (small) 13.dp else if (pill) 26.dp else 18.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, tint = ink, size = if (small) 16.dp else 19.dp)
        if (text.isNotEmpty()) Label(text, size = if (small) 13.5.sp else 15.sp, color = ink.copy(alpha = if (enabled) 1f else .5f), weight = FontWeight.SemiBold, lines = 1)
    }
}

@Composable
fun IconBtn(icon: ImageVector, name: String, modifier: Modifier = Modifier, tint: Color = LocalPalette.current.text, back: Color = Color.Transparent, size: Dp = 42.dp, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.press(size / 2, enabled, onClick = onClick).background(back, CircleShape).size(size), Alignment.Center) { Icon(icon, tint = tint.copy(alpha = if (enabled) tint.alpha else .25f), size = size * .5f, name = name) }

/** The round choices above a list: "All channels", "Favorites"… */
@Composable
fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(modifier.press(20.dp, onClick = onClick).background(if (on) p.accent else p.surface).height(38.dp).padding(horizontal = 15.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, tint = if (on) p.onAccent else p.muted, size = 15.dp)
        Label(text, size = 14.sp, color = if (on) p.onAccent else p.muted, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1)
    }
}

@Composable fun Chip(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.text) =
    Box(modifier.background(LocalPalette.current.veil.copy(alpha = .12f), RoundedCornerShape(4.dp)).padding(horizontal = 7.dp, vertical = 2.dp)) { Label(text, size = 11.sp, color = color, weight = FontWeight.Bold, lines = 1) }

/* ---------- switches and choices in Settings ---------- */
@Composable
fun SwitchRow(name: String, about: String, on: Boolean, beta: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().press(12.dp, enabled) { onChange(!on) }.background(p.surface).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(name, Modifier.weight(1f, false), weight = FontWeight.SemiBold, color = p.text.copy(alpha = if (enabled) 1f else .5f))
                if (beta) Box(Modifier.background(p.gold.copy(alpha = .16f), RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 1.dp)) { Label("BETA", size = 10.sp, color = if (p.light) Color(0xFF8A6500) else p.gold, weight = FontWeight.Bold) }
            }
            if (about.isNotEmpty()) Muted(about, size = 13.sp)
        }
        Box(Modifier.size(44.dp, 25.dp).background(if (on && enabled) p.accent else p.surface2, CircleShape).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(19.dp).background(Color.White, CircleShape)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Segments(options: List<Pair<String, String>>, current: String, label: String = "", onChange: (String) -> Unit) {
    val p = LocalPalette.current
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (label.isNotEmpty()) Label(label, Modifier.widthIn(min = 88.dp), 14.sp, p.muted)
        for ((id, name) in options) Box(Modifier.press(9.dp) { onChange(id) }.background(if (id == current) p.accent else p.surface).padding(horizontal = 13.dp, vertical = 9.dp)) {
            Label(name, size = 13.5.sp, color = if (id == current) p.onAccent else p.muted, weight = if (id == current) FontWeight.Bold else FontWeight.Medium, lines = 1)
        }
    }
}

/* ---------- typing ---------- */
/**
 * A text box. On a TV it's a button that opens a box of its own: a box in the middle of a page would hold on to the
 * remote's arrows.
 */
/** on a TV: the keyboard's Next was pressed, so the next box opens by itself when the remote gets there */
private var goOn = false

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, label: String = "", password: Boolean = false, type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Done, icon: ImageVector? = null, round: Dp = 9.dp, onFocus: ((Boolean) -> Unit)? = null, /** shown under the box while typing on a TV; it gets a way to close that window */ below: @Composable (() -> Unit) -> Unit = {}, onDone: () -> Unit = {}) {
    val p = LocalPalette.current; var typing by remember { mutableStateOf(false) }; var seen by remember { mutableStateOf(false) }
    val keys = if (password) KeyboardType.Password else type
    Column(modifier) {
        if (label.isNotEmpty()) Label(label.uppercase(), Modifier.padding(bottom = 6.dp), 11.5.sp, p.muted, FontWeight.Bold)
        val box = Modifier.fillMaxWidth().background(p.bg2, RoundedCornerShape(round)).border(1.dp, p.line, RoundedCornerShape(round)).heightIn(min = 46.dp).padding(start = 14.dp, end = if (password) 2.dp else 14.dp)
        @Composable fun inside(field: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, tint = p.muted, size = 17.dp)
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) { if (value.isEmpty()) Label(hint, color = p.dim, lines = 1); field() }
            if (password && !LocalTv.current) IconBtn(if (seen) Icons.eyeOff else Icons.eye, if (seen) "Hide password" else "Show password", tint = p.muted) { seen = !seen }
        }
        if (LocalTv.current) {
            val focus = LocalFocusManager.current; var next by remember { mutableStateOf(false) }
            if (next) LaunchedEffect(Unit) { delay(150); next = false; goOn = true; if (!focus.moveFocus(FocusDirection.Down)) goOn = false; delay(300); goOn = false }
            Box(Modifier.press(round, onFocus = { if (it && goOn) { goOn = false; typing = true } }) { typing = true }.then(box), Alignment.CenterStart) { inside { if (value.isNotEmpty()) Label(if (password) "•".repeat(value.length.coerceAtMost(24)) else value, lines = 1) } }
            if (typing) Typing(label.ifEmpty { hint }, value, password, keys, { typing = false }, action == ImeAction.Next, { below { typing = false } }) { onChange(it); typing = false; if (action == ImeAction.Next) next = true; onDone() }
        } else BasicTextField(value, onChange, Modifier.fillMaxWidth().onFocusChanged { onFocus?.invoke(it.isFocused) }, singleLine = true, textStyle = TextStyle(p.text, 15.sp), cursorBrush = SolidColor(p.accent),
            visualTransformation = if (password && !seen) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = keys, imeAction = action, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }, onSearch = { onDone() }, onSend = { onDone() }), decorationBox = { f -> Box(box, Alignment.CenterStart) { inside(f) } })
    }
}

/** Typing on a TV: one box, with the keyboard up. */
@Composable
fun Typing(title: String, start: String, password: Boolean = false, type: KeyboardType = KeyboardType.Text, onClose: () -> Unit, next: Boolean = false, below: @Composable () -> Unit = {}, onDone: (String) -> Unit) = Popup(onClose, Alignment.TopCenter) {
    val p = LocalPalette.current; var v by remember { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val f = remember { FocusRequester() }; val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { delay(120); try { f.requestFocus() } catch (_: IllegalStateException) {} }
    Label(title, size = 20.sp, weight = FontWeight.Bold)
    BasicTextField(v, { v = it }, Modifier.fillMaxWidth().padding(vertical = 14.dp).focusRequester(f).onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) focus.moveFocus(FocusDirection.Down) else false
    }, singleLine = true, textStyle = TextStyle(p.text, 18.sp), cursorBrush = SolidColor(p.accent), visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (next) ImeAction.Next else ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions { onDone(v.text) },
        decorationBox = { b -> Box(Modifier.fillMaxWidth().border(2.dp, p.accent, RoundedCornerShape(10.dp)).background(p.surface, RoundedCornerShape(10.dp)).padding(14.dp)) { b() } })
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("OK", look = Look.PRIMARY) { onDone(v.text) }; Btn("Cancel", onClick = onClose) }
    below()
}

/* ---------- windows on top ---------- */
/** Each is a window of its own, so the page behind keeps its place, also for the remote. */
@Composable
fun Window(onClose: () -> Unit, content: @Composable () -> Unit) {
    val app = LocalApp.current; val phone = LocalPhone.current
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { AppTheme(app, phone) { StartArea(Unit, Modifier.fillMaxSize().onPreviewKeyEvent { app.touched() }) { content() } } }
}

@Composable
fun Popup(onClose: () -> Unit, at: Alignment = Alignment.Center, wide: Boolean = false, closable: Boolean = true, content: @Composable ColumnScope.() -> Unit) = Window({ if (closable) onClose() }) {
    val p = LocalPalette.current; val phone = LocalPhone.current
    val shape = if (phone) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp) else RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if (closable) onClose() } }.background(Color.Black.copy(alpha = .5f)).statusBarsPadding().then(if (phone) Modifier.padding(top = 30.dp) else Modifier.navigationBarsPadding().padding(20.dp)).imePadding(), if (phone) Alignment.BottomCenter else at) {
        Column(Modifier.widthIn(max = if (wide) 760.dp else 520.dp).fillMaxWidth().clip(shape).background(p.bg2).border(1.dp, p.line, shape).pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp).then(if (phone) Modifier.navigationBarsPadding() else Modifier), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun Buttons(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) = FlowRow(modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp), content = content)

/** A line in a menu */
@Composable
fun MenuRow(text: String, icon: ImageVector? = null, detail: String = "", on: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().press(10.dp, onClick = onClick).background(if (on) p.accent.copy(alpha = .14f) else Color.Transparent).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, tint = if (on) p.accent else p.muted)
        Label(text, Modifier.weight(1f), color = if (on) p.accent else p.text, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, lines = 2)
        if (detail.isNotEmpty()) Muted(detail, size = 13.sp, lines = 1)
    }
}

/* ---------- waiting ---------- */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = LocalPalette.current.accent) {
    val t by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "spin")
    Box(modifier.size(size).rotate(t).drawBehind { val w = this.size.width * .11f; drawArc(color, 0f, 270f, false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round)) })
}
@Composable fun Waiting(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { Spinner(size = 34.dp) }
@Composable
fun NothingHere(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(vertical = 60.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (icon != null) Icon(icon, tint = LocalPalette.current.dim, size = 40.dp); Muted(text, align = TextAlign.Center)
}

/* ---------- progress ---------- */
@Composable
fun Bar(part: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) { val p = LocalPalette.current
    Box(modifier.fillMaxWidth().height(height).background(p.veil.copy(alpha = .16f), CircleShape)) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(p.accent, CircleShape)) } }

/* ---------- pictures ---------- */
private val TMDB = Regex("^(https?://image\\.tmdb\\.org/t/p/)([a-z0-9_]+)(/.+)$", RegexOption.IGNORE_CASE)
/** Providers often link the full-size original (several MB): ask for the size this spot needs, never bigger than what they gave. */
fun sized(url: String, width: Int): String {
    val m = TMDB.find(url) ?: return url
    val have = m.groupValues[2].let { if (it == "original") 100_000 else Regex("^w([0-9]+)").find(it)?.groupValues?.get(1)?.toInt() ?: 600 }
    val want = listOf(185, 342, 500, 780, 1280).firstOrNull { it >= width } ?: 1280
    return if (have <= want) url else m.groupValues[1] + "w" + want + m.groupValues[3]
}

@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, align: Alignment = Alignment.Center, alpha: Float = 1f) {
    if (url.isEmpty()) return
    var src by remember(url) { mutableStateOf(sized(url, width)) }
    AsyncImage(src, null, modifier, contentScale = scale, alignment = align, alpha = alpha, onError = { if (src != url) src = url })
}

fun hueOf(s: String) = (T.hash(s) % 360).toFloat()

/** What a poster looks like before (or without) its picture */
@Composable
fun Blank(name: String, modifier: Modifier = Modifier) {
    val h = hueOf(name)
    Box(modifier.background(Brush.linearGradient(listOf(Color.hsl(h, .42f, .30f), Color.hsl((h + 50) % 360, .48f, .11f)))), Alignment.BottomStart) { Label(name, Modifier.padding(10.dp).padding(bottom = 18.dp), 14.sp, Color.White, FontWeight.Bold, 4) }
}

@Composable
fun Logo(url: String, name: String, modifier: Modifier = Modifier.size(48.dp, 36.dp)) { val p = LocalPalette.current
    Box(modifier.background(if (p.light) Color(0xFF2A2A33) else Color(0xFF1D1D26), RoundedCornerShape(6.dp)), Alignment.Center) {
        if (url.isEmpty()) Label(name.filter { it.isLetterOrDigit() }.take(2), size = 14.sp, color = Color(0xFF9B9BAB), weight = FontWeight.ExtraBold)
        else Picture(url, 185, Modifier.fillMaxSize().padding(4.dp), ContentScale.Fit)
    } }

@Composable
fun SunLogo(size: Dp, modifier: Modifier = Modifier) = Image(androidx.compose.ui.res.painterResource(app.streamme.R.drawable.ic_launcher_foreground), "StreamMe", modifier.size(size).scale(1.5f))
@Composable
fun WordMark(size: TextUnit) = Row { Label("Stream", size = size, weight = FontWeight.ExtraBold, lines = 1); Label("Me", size = size, weight = FontWeight.ExtraBold, color = LocalPalette.current.accent, lines = 1) }

fun Modifier.fadeDown(color: Color, from: Float = 0f) = drawWithContent { drawContent(); drawRect(Brush.verticalGradient(from to Color.Transparent, 1f to color)) }
