package app.streamme.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.core.*
import java.util.Locale
import kotlinx.coroutines.delay

fun stars(v: Double): String = String.format(Locale.ENGLISH, "%.1f", v)

@Composable
fun Poster(card: TitleCard, modifier: Modifier = Modifier, onFocus: ((Boolean) -> Unit)? = null) {
    val app = LocalApp.current; val p = LocalPalette.current
    Column(modifier.press(9.dp, grow = true, onFocus = onFocus, onLong = { app.open(Overlay.TitleMenu(card.key)) }) { app.open(Overlay.Details(card.key)) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2 / 3f).clip(RoundedCornerShape(9.dp)).background(p.surface)) {
            Blank(card.name, Modifier.fillMaxSize()); Picture(card.pick { it.logo }, if (app.saverOn()) 185 else 342, Modifier.fillMaxSize())
            if (app.has("badges")) {
                val done = card.item.kind == Kind.MOVIE && card.versions.any { app.mine.history[it.key]?.finished == true }
                val text = if (done) "Watched" else if (card.versions.any { "4K" in it.tidy.quality }) "4K" else ""
                if (text.isNotEmpty()) Box(Modifier.padding(7.dp).background(Color.Black.copy(alpha = .75f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) { Label(text.uppercase(), size = 10.sp, color = p.accent, weight = FontWeight.ExtraBold) }
            }
            if (card.rating > 0) Box(Modifier.align(Alignment.BottomEnd).padding(7.dp).background(Color.Black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) { Label("★ " + stars(card.rating), size = 11.sp, color = p.gold, weight = FontWeight.Bold) }
            if (app.inList(card)) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).background(Color.Black.copy(alpha = .7f), CircleShape), Alignment.Center) { Icon(Icons.check, tint = p.accent, size = 14.dp) }
            card.versions.firstNotNullOfOrNull { app.mine.history[it.key]?.takeIf { w -> w.resume > 0 } }?.let { Bar(it.fraction, Modifier.align(Alignment.BottomCenter), 4.dp) }
        }
        Label(card.name, Modifier.padding(top = 7.dp, start = 2.dp), 13.5.sp, lines = 1)
        Label(card.year.ifEmpty { " " }, Modifier.padding(start = 2.dp, bottom = 3.dp), 12.sp, p.dim, lines = 1)
    }
}

/** Continue watching: a wide picture, what's left, and OK goes straight on. */
@Composable
fun GoOnCard(w: Watched, modifier: Modifier = Modifier, onFocus: ((Boolean) -> Unit)? = null) {
    val app = LocalApp.current; val p = LocalPalette.current; val card = app.library?.title(if (w.kind == "ep") "series:" + w.seriesId else w.key)
    val still = w.raw.str("img").ifEmpty { card?.pick { it.backdrop }.orEmpty() }; val name = card?.name ?: w.name
    Box(modifier.width(264.dp).press(12.dp, grow = true, onFocus = onFocus, onLong = { card?.let { app.open(Overlay.TitleMenu(it.key)) } }) { app.goOn(w) }.aspectRatio(16 / 9f).background(p.surface)) {
        val h = hueOf(name)
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.hsl(h, .4f, .24f), Color.hsl((h + 40) % 360, .4f, .08f)))))
        if (still.isNotEmpty()) Picture(still, 500, Modifier.fillMaxSize()) else Picture(card?.pick { it.logo } ?: w.raw.str("logo"), 185, Modifier.align(Alignment.TopEnd).padding(10.dp).fillMaxHeight(.86f).aspectRatio(2 / 3f).clip(RoundedCornerShape(7.dp)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color.Black.copy(alpha = .85f))))
        Row(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = .45f), CircleShape).background(Color.White.copy(alpha = .12f), CircleShape), Alignment.Center) { Icon(Icons.play, tint = Color.White, size = 17.dp) }
            Column { Label(name, size = 14.5.sp, color = Color.White, weight = FontWeight.Bold, lines = 1)
                val left = ((w.duration - w.position) / 60).toInt()
                Label(listOf(w.raw.str("label"), if (w.resume > 0) "$left min left" else "Next episode").filter { it.isNotEmpty() }.joinToString(" · "), size = 12.5.sp, color = Color(0xFFD0D0D8), lines = 1) }
        }
        if (w.resume > 0) Bar(w.fraction, Modifier.align(Alignment.BottomCenter), 4.dp)
    }
}

/** What's on now and next on a channel. Asked for only when it's been on the screen for a moment. */
@Composable
fun nowOn(channelId: String, wait: Long = 250): Guide.Now {
    val app = LocalApp.current; if (!app.has("guide") || app.fromFile) return Guide.Now(null, null)
    val list by produceState(app.guide.known(channelId), channelId, app.minute / 120_000, app.library) { delay(wait); value = app.guide.upcoming(channelId) }
    app.minute
    return Guide.nowNext(list, app.now())
}

@Composable
fun NowCard(card: ChannelCard, modifier: Modifier = Modifier, list: List<ChannelCard>, onFocus: ((Boolean) -> Unit)? = null) {
    val app = LocalApp.current; val p = LocalPalette.current; val now = nowOn(card.item.id); val cur = now.current
    Column(modifier.width(236.dp).press(12.dp, grow = true, onFocus = onFocus, onLong = { app.open(Overlay.ChannelMenu(card.key)) }) { app.play(card, list) }.background(p.surface).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Logo(card.item.logo, card.item.name); Label(card.item.name, Modifier.weight(1f), 14.sp, weight = FontWeight.SemiBold, lines = 2) }
        Column { Label(cur?.title ?: if (app.has("guide")) "No guide info" else " ", size = 13.sp, color = if (cur == null) p.dim else p.text, lines = 1); Label(now.next?.let { "${app.clock(it.start)} ${it.title}" } ?: " ", size = 12.sp, color = p.dim, lines = 1) }
        Bar(cur?.let { Guide.progress(it, app.now()) } ?: 0f)
    }
}

/** One channel in a list. */
@Composable
fun ChannelRow(card: ChannelCard, number: Int, on: Boolean, modifier: Modifier = Modifier, onFocus: ((Boolean) -> Unit)? = null, onClick: () -> Unit) {
    val app = LocalApp.current; val p = LocalPalette.current; val c = card.item
    if (c.isHeading) { Label(c.name.trim { !it.isLetterOrDigit() }, modifier.fillMaxWidth().padding(start = 12.dp, top = 16.dp, bottom = 6.dp), 13.sp, p.accent, FontWeight.Bold, 1); return }
    val now = nowOn(c.id); val cur = now.current
    Row(modifier.fillMaxWidth().press(10.dp, onFocus = onFocus, onLong = { app.open(Overlay.ChannelMenu(card.key)) }, onClick = onClick).background(if (on) p.accent.copy(alpha = .13f) else Color.Transparent).heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Label("$number", Modifier.widthIn(min = 26.dp), 12.sp, p.dim, lines = 1, align = androidx.compose.ui.text.style.TextAlign.End)
        Logo(c.logo, c.name)
        Column(Modifier.weight(1f)) {
            Label(c.name, size = 14.sp, color = if (on) p.accent else p.text, weight = if (on) FontWeight.SemiBold else FontWeight.Medium, lines = 1)
            if (cur != null) { Label(cur.title, size = 12.5.sp, color = p.text.copy(alpha = .85f), lines = 1); Bar(Guide.progress(cur, app.now()), Modifier.padding(vertical = 2.dp), 2.dp) }
            now.next?.let { Label("${app.clock(it.start)} ${it.title}", size = 11.5.sp, color = p.dim, lines = 1) }
        }
        card.catchUp?.let { CatchUpMark(it.catchUpDays) }
        if (card.versions.any { it.key in app.mine.keys }) Icon(Icons.starF, tint = p.accent, size = 15.dp, name = "Favorite")
    }
}

@Composable fun CatchUpMark(days: Int) { val p = LocalPalette.current
    Row(Modifier.background(p.accent.copy(alpha = .13f), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Icon(Icons.arc, tint = p.accent, size = 12.dp, name = "Catch-up"); if (days > 0) Label("$days d", size = 11.sp, color = p.accent, weight = FontWeight.Bold) } }

@Composable
fun Facts(vararg parts: String, rating: Double = 0.0, size: Dp = 14.dp) = Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    if (rating > 0) Label("★ ${stars(rating)}", size = size.value.sp, color = LocalPalette.current.gold, weight = FontWeight.Bold, lines = 1)
    for (x in parts) if (x.isNotEmpty()) Label(x, Modifier.weight(1f, false), size.value.sp, LocalPalette.current.muted, lines = 1)
}

