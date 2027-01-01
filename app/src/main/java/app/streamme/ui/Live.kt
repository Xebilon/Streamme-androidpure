package app.streamme.ui

import app.streamme.Bench
import app.streamme.ChannelList
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.core.*
import kotlinx.coroutines.delay

/** "Categories" and the quick choices next to it: favourites, your lists, the pinned and latest ones. */
@Composable
fun CategoryBar(app: AppModel, page: String, kind: Kind, modifier: Modifier = Modifier) {
    val p = LocalPalette.current; val lib = app.library ?: return; val now = app.category[page] ?: AppModel.ALL
    val quick = buildList {
        add(AppModel.ALL to if (kind == Kind.LIVE) "All channels" else "All")
        if (kind == Kind.LIVE) { add(AppModel.FAVORITES to "Favorites"); if (now == AppModel.RECENT) add(AppModel.RECENT to "Recently watched"); if (app.has("startOver") && lib.channels.any { it.catchUp != null }) add(AppModel.CATCH_UP to "Catch-up"); for (l in app.lists()) add(AppModel.LIST + l.id to l.name) }
        val ids = (app.marked("pinned", kind) + app.marked("recent", kind)).distinct(); for (id in ids) lib.categories[kind].orEmpty().firstOrNull { it.id == id }?.let { add(id to it.name) }
    }.distinctBy { it.first }
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).focusGroup().padding(vertical = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(Modifier.press(10.dp) { app.open(Overlay.Categories(page, kind)) }.background(p.surface).height(38.dp).padding(horizontal = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(Icons.list, tint = p.muted, size = 17.dp); Label("Categories", size = 14.sp, weight = FontWeight.SemiBold); Icon(Icons.chevD, tint = p.muted, size = 15.dp) }
        for ((id, name) in quick) Choice(name, id == now) { app.choose(page, kind, id) }
        if (now.startsWith(AppModel.LIST)) IconBtn(Icons.gear, "Edit this list", tint = p.muted, size = 38.dp) { app.open(Overlay.EditList(now.substring(AppModel.LIST.length))) }
    }
}

@Composable
private fun LiveTabs(app: AppModel) { if (LocalPhone.current && app.guideOn) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
    val p = LocalPalette.current
    for ((x, name) in listOf(Page.LIVE to "Channels", Page.GUIDE to "TV Guide")) Box(Modifier.weight(1f).press(10.dp) { app.go(x) }.background(if (app.page == x) p.accent else p.surface).height(42.dp), Alignment.Center) { Label(name, size = 14.5.sp, color = if (app.page == x) p.onAccent else p.muted, weight = FontWeight.Bold) }
} }

@Composable
fun LivePage(app: AppModel, modifier: Modifier) {
    val phone = LocalPhone.current; val p = LocalPalette.current; var filter by rememberSaveable { mutableStateOf("") }
    val cat = app.category["live"] ?: AppModel.ALL; val all = remember(app.library, app.mine, cat, app.changes) { app.channels(cat) }
    val list = remember(all, filter) { val q = Text.words(filter); if (q.isEmpty()) all else all.filter { c -> !c.item.isHeading && q.all { it in c.search } } }
    val numbers = remember(all) { HashMap<String, Int>().also { m -> var n = 0; for (c in all) if (!c.item.isHeading) m[c.key] = ++n } }
    val shown = remember(list) { list.count { !it.item.isHeading } }; var picked by remember { mutableStateOf<ChannelCard?>(null) }; val state = rememberLazyListState()
    val current = picked?.let { k -> list.firstOrNull { it.key == k.key } } ?: list.firstOrNull { it.versions.any { v -> v.key == app.lastChannel } } ?: list.firstOrNull { !it.item.isHeading }
    LaunchedEffect(cat, app.library) { androidx.compose.runtime.withFrameNanos { }; Bench.answer("live"); val i = list.indexOfFirst { it.versions.any { v -> v.key == app.lastChannel } }; state.scrollToItem(maxOf(0, i - 2)) }

    @Composable fun channels(m: Modifier) = Column(m) {
        LiveTabs(app)
        CategoryBar(app, "live", Kind.LIVE, Modifier.padding(horizontal = 14.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Field(filter, { filter = it }, "Filter channels", Modifier.weight(1f), icon = Icons.search); Muted("%,d".format(shown), size = 13.sp); if (app.has("record")) IconBtn(Icons.rec, "Recordings", tint = p.muted, size = 38.dp) { app.open(Overlay.Recordings) } }
        if (list.isEmpty()) if (filter.isEmpty() && Kind.LIVE in app.missing) DidNotCome(app, Kind.LIVE) else NothingHere(when { filter.isNotEmpty() -> "No channel matches “$filter”."; cat == AppModel.FAVORITES -> "No favorites yet. Hold a channel to add it."; else -> "No channels here." }, Icons.tv)
        LazyColumn(Modifier.fillMaxSize().focusGroup(), state, PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(list, { it.key }) { c -> ChannelRow(c, numbers[c.key] ?: 0, c === current && !phone, if (app.tv && c === current) Modifier.startHere() else Modifier, { on -> if (on) picked = c }) { if (phone || app.tv || picked === c) app.play(c, all) else picked = c } }
        }
    }
    if (phone) channels(modifier.fillMaxSize())
    else Row(modifier.fillMaxSize()) {
        channels(Modifier.width(if (app.tv) 360.dp else 380.dp).fillMaxHeight())
        Box(Modifier.width(1.dp).fillMaxHeight().background(p.veil.copy(alpha = .06f)))
        if (current != null) ChannelSide(app, current, all, numbers[current.key] ?: 0, Modifier.weight(1f).fillMaxHeight()) else Spacer(Modifier.weight(1f))
    }
}

/** The channel you're on: what's on now, next and later. */
@Composable
private fun ChannelSide(app: AppModel, card: ChannelCard, list: List<ChannelCard>, number: Int, modifier: Modifier) {
    val p = LocalPalette.current
    val day by produceState(app.guide.known(card.item.id), card.key, app.library, app.ownGuides.version) { value = app.guide.known(card.item.id); if (app.guideOn) { delay(450); value = app.guide.upcoming(card.item.id); delay(500); val d = app.guide.day(card.item.id); if (d.isNotEmpty()) value = d } }
    app.minute; val at = app.now(); val now = Guide.nowNext(day, at); val later = day.filter { it.start > (now.next ?: now.current)?.start ?: Long.MAX_VALUE }.take(40)
    val before = if (card.catchUp == null || !app.has("startOver")) emptyList() else day.filter { it.end <= at && it.end > at - 18 * 3_600_000 }.takeLast(24); var showBefore by remember(card.key) { mutableStateOf(false) }
    LazyColumn(modifier.focusGroup(), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { Logo(card.item.logo, card.item.name, Modifier.size(66.dp, 48.dp))
            Column { Label("$number  ${card.item.name}", size = 20.sp, weight = FontWeight.Bold, lines = 2); Muted(app.library?.categoryName(Kind.LIVE, card.item.cat).orEmpty(), size = 13.sp, lines = 1) } } }
        item { ChannelActions(app, card, list, now.current) }
        if (before.isNotEmpty()) { item("before") { Row(Modifier.fillMaxWidth().press(10.dp) { showBefore = !showBefore }.background(p.surface).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(Icons.arc, tint = p.accent, size = 16.dp); Label("Earlier programmes", Modifier.weight(1f), 14.sp, weight = FontWeight.SemiBold); Muted("${before.size}", size = 13.sp); Icon(if (showBefore) Icons.chevU else Icons.chevD, tint = p.muted, size = 15.dp) } }
            if (showBefore) { items(before, { "b" + it.start }) { x -> SideRow(app, card, x) { app.open(Overlay.About(card.key, x)) } }; item("all-before") { Btn("All recorded programmes", icon = Icons.clock, small = true) { app.open(Overlay.CatchUp(card.key)) } } } }
        now.current?.let { x -> item { Box(Modifier.fillMaxWidth().press(12.dp) { app.play(card, list) }.background(p.surface).padding(15.dp)) { Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { Tag("Now"); Label(x.title, size = 16.sp, weight = FontWeight.Bold); Muted("${app.clock(x.start)} – ${app.clock(x.end)}", size = 13.sp); Bar(Guide.progress(x, at)); if (x.description.isNotEmpty()) Label(x.description, size = 13.5.sp, lines = 5) } } } }
        now.next?.let { x -> item { Column(Modifier.fillMaxWidth().press(12.dp) { app.open(Overlay.About(card.key, x)) }.background(p.surface).padding(15.dp), Arrangement.spacedBy(4.dp)) { Label("NEXT", size = 11.sp, color = p.muted, weight = FontWeight.ExtraBold); Label(x.title, weight = FontWeight.SemiBold); Muted("${app.clock(x.start)} – ${app.clock(x.end)}", size = 13.sp) } } }
        if (later.isNotEmpty()) item { Label("LATER", Modifier.padding(top = 8.dp), 11.sp, p.muted, FontWeight.ExtraBold) }
        var last = app.day(at)
        for (x in later) { val d = app.day(x.start); if (d != last) { last = d; item("d$d") { Heading(d) } }; item(x.start) { SideRow(app, card, x) { app.open(Overlay.About(card.key, x)) } } }
        if (day.isEmpty() && app.guideOn) item { Muted("No guide info for this channel." + if (app.ownGuides.on || !app.has("guide")) "" else " None of its versions has one from your provider. You can add a guide of your own (XMLTV) in Settings → Live TV and guide; StreamMe doesn’t provide one.") }
    }
}

@Composable
private fun SideRow(app: AppModel, card: ChannelCard, x: Programme, onClick: () -> Unit) { val p = LocalPalette.current; Row(Modifier.fillMaxWidth().press(8.dp, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp)) { Muted(app.clock(x.start), Modifier.width(66.dp), 13.5.sp, 1); Label(x.title.ifEmpty { "Untitled" }, Modifier.weight(1f), 14.sp, lines = 1)
    if (app.has("reminders") && app.reminded(card.item, x)) Icon(Icons.clock, tint = p.accent, size = 15.dp, name = "Reminder set") } }

@Composable
fun ChannelActions(app: AppModel, card: ChannelCard, list: List<ChannelCard>, now: Programme?, first: Boolean = false, then: () -> Unit = {}) = Buttons {
    Btn("Watch", if (first) Modifier.startHere() else Modifier, Icons.play, Look.PRIMARY) { then(); app.play(card, list) }
    val fav = card.versions.map { it.key }.sortedByDescending { it == card.key }; val on = fav.any { it in app.mine.keys }
    Btn(if (on) "Favorite" else "Add to Favorites", icon = if (on) Icons.starF else Icons.star) { app.toggleList(fav) }
    if (card.catchUp != null && app.has("startOver")) { if (now != null) Btn("Start over", icon = Icons.restart) { then(); app.replay(card, now) }; Btn("Catch-up", icon = Icons.arc) { then(); app.open(Overlay.CatchUp(card.key)) } }
    if (now != null && app.has("record")) Btn("Record", icon = Icons.rec) { then(); app.record(card, now) }
    if (app.canMulti()) Btn("Multi-view", icon = Icons.grid) { then(); app.multiView(card) }
    if (card.versions.size > 1) Btn("${card.versions.size} versions", icon = Icons.list) { then(); app.open(Overlay.ChannelVersions(card.key)) }
    if (app.has("chanLists")) Btn("Add to a list", icon = Icons.plus) { then(); app.open(Overlay.Lists(card.key)) }
    if (app.ownGuides.on) Btn("Guide", icon = Icons.guide) { then(); app.open(Overlay.OwnGuidePicker(card.key)) }
    app.tvLink.target?.let { tv -> Btn("Play on ${tv.name}", icon = Icons.tv) { then(); app.tvLink.send(card.item.key, card.item.name) } }
    app.channelBack?.takeIf { !first && it.key != card.key }?.let { b -> Btn(b.item.name.take(18), icon = Icons.back) { app.play(b, list) } }
}

/* ---------- the guide ---------- */
private const val MIN = 60_000L

@Composable
fun GuidePage(app: AppModel, modifier: Modifier) {
    val phone = LocalPhone.current; val cat = app.category["live"] ?: AppModel.ALL; val asList = app.pref("guideView", if (phone) "list" else "grid") == "list"
    val list = remember(app.library, app.mine, cat, app.changes) { app.channels(cat).filter { !it.item.isHeading } }
    LaunchedEffect(cat) { androidx.compose.runtime.withFrameNanos { }; Bench.answer("guide") }
    @Composable fun tools() { IconBtn(Icons.search, "Search the guide", size = 38.dp) { app.open(Overlay.GuideSearch()) }; IconBtn(if (asList) Icons.grid else Icons.list, if (asList) "Show as a grid" else "Show as a list", size = 38.dp) { app.setPref("guideView", if (asList) "grid" else "list") } }
    if (asList) {
        Column(modifier.fillMaxSize()) {
            LiveTabs(app); val side = if (phone) 14.dp else 26.dp
            Row(Modifier.fillMaxWidth().padding(horizontal = side), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (!phone) { Label("TV Guide", size = 25.sp, weight = FontWeight.Bold); Spacer(Modifier.weight(1f)) } else CategoryBar(app, "live", Kind.LIVE, Modifier.weight(1f)); tools() }
            if (!phone) CategoryBar(app, "live", Kind.LIVE, Modifier.padding(horizontal = side))
            LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = if (phone) 12.dp else side, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { gridItemsIndexed(list, { _, c -> c.key }) { i, c -> PhoneGuideCard(app, c, i + 1, list, if (i == 0) Modifier.startHere() else Modifier) }; if (list.isEmpty()) item { if (Kind.LIVE in app.missing) DidNotCome(app, Kind.LIVE) else NothingHere("No channels here.", Icons.guide) } }
        }
        return
    }
    val p = LocalPalette.current; app.minute; val half = 30 * MIN; val floor = app.now() / half * half
    var shift by rememberSaveable { mutableFloatStateOf(0f) }; val from = floor + (shift * MIN).toLong()
    val move: (Int) -> Unit = { shift = (shift + it).coerceIn(-72 * 60f, 7 * 24 * 60f) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val name = if (phone) 112.dp else 190.dp; val perMin = 3.6.dp; val minutes = ((maxWidth - name) / perMin).toInt(); val pxPerMin = with(LocalDensity.current) { perMin.toPx() }
        Column(Modifier.fillMaxSize()) {
            LiveTabs(app)
            Row(Modifier.fillMaxWidth().padding(start = if (phone) 14.dp else 26.dp, end = if (phone) 8.dp else 30.dp, top = if (phone) 0.dp else 6.dp), Arrangement.spacedBy(if (phone) 4.dp else 12.dp), Alignment.CenterVertically) {
                if (!phone) Label("TV Guide", size = 25.sp, weight = FontWeight.Bold); Muted(app.day(from), Modifier.weight(1f), lines = 1); if (phone) { tools(); if (Math.abs(shift) > 20) Btn("Now", small = true) { shift = 0f }; IconBtn(Icons.chevL, "Earlier", size = 38.dp) { move(-60) }; IconBtn(Icons.chevR, "Later", size = 38.dp) { move(60) } } else { tools(); if (Math.abs(shift) > 20) Btn("Now", small = true) { shift = 0f }; Btn("Earlier", icon = Icons.chevL, small = true) { move(-120) }; Btn("Later", icon = Icons.chevR, small = true) { move(120) } }
            }
            CategoryBar(app, "live", Kind.LIVE, Modifier.padding(horizontal = if (phone) 14.dp else 26.dp))
            Row(Modifier.fillMaxWidth().height(32.dp).background(p.bg2), verticalAlignment = Alignment.CenterVertically) {
                Muted("%,d channels".format(list.size), Modifier.width(name).padding(start = if (phone) 12.dp else 26.dp), 12.5.sp, 1)
                Box(Modifier.weight(1f).clipToBounds()) { var t = from / half * half; while (t < from + minutes * MIN) { Muted(app.clock(t), Modifier.offset(x = perMin * ((t - from) / MIN.toFloat())).padding(start = 6.dp), 12.5.sp, 1); t += half } }
            }
            val now = app.now()
            LazyColumn(Modifier.fillMaxSize().focusGroup().pointerInput(Unit) { detectHorizontalDragGestures { c, d -> c.consume(); shift = (shift - d / pxPerMin).coerceIn(-72 * 60f, 7 * 24 * 60f) } }
                .drawWithContent { drawContent(); val x = name.toPx() + (now - from) / MIN.toFloat() * pxPerMin; if (x > name.toPx() && x < size.width) drawLine(p.accent, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx()) }, contentPadding = PaddingValues(bottom = 30.dp)) {
                itemsIndexed(list, { _, c -> c.key }) { i, c ->
                    val start = app.guide.known(c.item.id)
                    val day by produceState(start, c.key, app.library, app.ownGuides.version) { delay(300); val s = app.guide.upcoming(c.item.id); if (s.isNotEmpty() && value.size <= s.size) value = s; delay(500); app.guide.day(c.item.id); app.guide.known(c.item.id).let { if (it.isNotEmpty()) value = it } }
                    Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.width(name).fillMaxHeight().padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).then(if (i == 0) Modifier.startHere() else Modifier).press(9.dp, onLong = { app.open(Overlay.ChannelMenu(c.key)) }) { app.play(c, list) }.padding(horizontal = 6.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                            if (!phone) { Label("${i + 1}", Modifier.widthIn(min = 20.dp), 11.5.sp, p.dim); Logo(c.item.logo, c.item.name, Modifier.size(38.dp, 29.dp)) }; Label(c.item.name, Modifier.weight(1f), 12.5.sp, weight = FontWeight.SemiBold, lines = 2); if (c.catchUp != null) Icon(Icons.arc, tint = p.accent, size = 12.dp, name = "Catch-up")
                        }
                        val end = from + minutes * MIN; val shown = remember(day, from, end) {
                            // some guides list programmes on top of each other: the first one stays
                            var until = 0L; day.filter { x -> (x.start >= until - MIN).also { if (it) until = maxOf(until, x.end) } }.filter { it.end > from && it.start < end }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 3.dp).clipToBounds()) {
                            if (shown.isEmpty()) Box(Modifier.fillMaxSize().padding(horizontal = 3.dp).press(8.dp) { app.play(c, list) }.background(p.surface.copy(alpha = .5f)).padding(start = 10.dp), Alignment.CenterStart) { Label(if (day.isEmpty()) "No programme info · select to watch" else "Nothing listed at this time", size = 12.sp, color = p.dim, lines = 1) }
                            shown.forEachIndexed { k, x ->
                                val a = maxOf(x.start, from); val b = minOf(x.end, end); val on = x.start <= now && x.end > now
                                key(x.start) {
                                    Column(Modifier.offset(x = perMin * ((a - from) / MIN.toFloat())).width(perMin * ((b - a) / MIN.toFloat())).fillMaxHeight().padding(horizontal = 3.dp, vertical = 2.dp)
                                        // the remote's arrows carry on past the edge of the screen
                                        .onPreviewKeyEvent { e -> if (e.type != KeyEventType.KeyDown) false else if (e.key == Key.DirectionRight && k == shown.lastIndex && shift < 7 * 24 * 60) { move(60); true } else if (e.key == Key.DirectionLeft && k == 0 && x.start < from) { move(-60); true } else false }
                                        .press(8.dp) { if (on) app.play(c, list) else app.open(Overlay.About(c.key, x)) }.background(if (on) p.accent.copy(alpha = .22f) else p.surface).padding(horizontal = 9.dp, vertical = 6.dp)) {
                                        Label(x.title, size = 12.5.sp, weight = FontWeight.SemiBold, lines = 1); Label("${app.clock(x.start)} – ${app.clock(x.end)}", size = 11.sp, color = p.muted, lines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                if (list.isEmpty()) item { if (Kind.LIVE in app.missing) DidNotCome(app, Kind.LIVE) else NothingHere("No channels here.", Icons.guide) }
            }
        }
    }
}

@Composable
private fun PhoneGuideCard(app: AppModel, c: ChannelCard, n: Int, list: List<ChannelCard>, start: Modifier) {
    val p = LocalPalette.current
    val l by produceState(app.guide.known(c.item.id), c.key, app.minute / 120_000, app.library, app.ownGuides.version) { delay(250); value = app.guide.upcoming(c.item.id) }
    val at = app.now(); val shown = l.filter { it.end > at }.take(4)
    Column(Modifier.fillMaxWidth().background(p.surface, RoundedCornerShape(12.dp)).padding(8.dp)) {
        Row(start.fillMaxWidth().press(8.dp, onLong = { app.open(Overlay.ChannelMenu(c.key)) }) { app.play(c, list) }.padding(6.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Label("$n", size = 12.sp, color = p.dim); Logo(c.item.logo, c.item.name); Label(c.item.name, Modifier.weight(1f), weight = FontWeight.SemiBold, lines = 1); c.catchUp?.let { CatchUpMark(it.catchUpDays) } }
        for (x in shown) { val on = x.start <= at
            Row(Modifier.fillMaxWidth().press(8.dp) { if (on) app.play(c, list) else app.open(Overlay.About(c.key, x)) }.padding(horizontal = 8.dp, vertical = 7.dp), Arrangement.spacedBy(12.dp)) { Label(app.clock(x.start), Modifier.width(66.dp), 13.sp, if (on) p.accent else p.muted, lines = 1); Column(Modifier.weight(1f)) { Label(x.title, size = 14.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, lines = 1); if (on) Bar(Guide.progress(x, at), Modifier.padding(top = 4.dp)) } } }
        if (shown.isEmpty()) Label("No guide info", Modifier.padding(8.dp), 13.sp, p.dim)
    }
}

/* ---------- windows for one channel ---------- */
@Composable
fun ChannelMenu(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return
    val now = nowOn(c.item.id, 0).current
    Popup(close) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { Logo(c.item.logo, c.item.name); Column { Label(c.item.name, size = 19.sp, weight = FontWeight.Bold); if (now != null) Muted(now.title, size = 13.sp) } }
        ChannelActions(app, c, app.channels(app.category["live"] ?: AppModel.ALL), now, true, close) } }

@Composable
fun ChannelVersions(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return
    Popup(close) {
        Label(c.item.name, size = 20.sp, weight = FontWeight.Bold); Muted("Pick the version this channel plays. StreamMe remembers it. “Guide” marks the ones with programme info of their own.", Modifier.padding(bottom = 10.dp))
        c.versions.forEachIndexed { i, v -> val t = v.tidy; val q = when { t.picture >= 4 -> "4K"; t.picture >= 3 -> "Full HD"; t.picture >= 2 -> "HD"; t.picture <= 1 -> "SD"; else -> "" }
            val own by produceState(app.guide.hasOwn(v.id), v.id) { if (app.guideOn && value == null) value = app.guide.check(v.id) }
            MenuRow(v.name + if (v.source == 2) " · ${app.secondName}" else "", if (i == 0) Icons.check else Icons.play, listOf(q, if (t.hevc) "HEVC" else "", if (v.catchUp) "Catch-up" else "", if (own == true) "Guide" else "").filter { it.isNotEmpty() }.joinToString(" · "), i == 0, if (i == 0) Modifier.startHere() else Modifier) { app.saved.pickChannel(c.family, v.id); app.rebuildSoon(); close(); app.play(c, version = v) } }
        Buttons { Btn("Choose automatically") { app.saved.pickChannel(c.family, null); app.rebuildSoon(); close() } }
    } }

@Composable
fun ListPicker(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return; var name by remember { mutableStateOf("") }; val lists = app.lists()
    Popup(close) {
        Label("Your lists", size = 20.sp, weight = FontWeight.Bold); Muted("Put ${c.item.name} in lists of your own, like Sport or News. They show next to Favorites.", Modifier.padding(bottom = 10.dp))
        for (l in lists) { val on = c.versions.any { it.key in l.keys }
            Row(verticalAlignment = Alignment.CenterVertically) { MenuRow(l.name, if (on) Icons.check else Icons.plus, "${l.keys.size}", on, Modifier.weight(1f)) { app.saveLists(lists.map { if (it.id != l.id) it else ChannelList(l.id, l.name, if (on) l.keys - c.versions.map { v -> v.key }.toSet() else l.keys + c.key) }) }
                IconBtn(Icons.trash, "Delete ${l.name}", tint = LocalPalette.current.muted) { app.saveLists(lists.filter { it.id != l.id }) } } }
        Spacer(Modifier.height(8.dp)); val add = { if (name.isNotBlank()) { app.saveLists(lists + ChannelList("l" + System.currentTimeMillis().toString(36), name.trim().take(40), listOf(c.key))); name = "" } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(name, { name = it }, "New list", Modifier.weight(1f)) { if (!app.tv) add() }; Btn("Add", enabled = name.isNotBlank(), onClick = add) }
        Buttons { Btn("Done", look = Look.PRIMARY, onClick = close) }
    } }

@Composable
fun CatchUpList(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return; val back = c.catchUp ?: return; val p = LocalPalette.current
    val past by produceState<List<Programme>?>(null, key) { val d = app.guide.day(back.id).ifEmpty { app.guide.day(c.item.id) }; value = Guide.recorded(d, app.now(), back.catchUpDays) }
    Window(close) { Box(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding()) { LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxSize().align(Alignment.TopCenter), contentPadding = PaddingValues(18.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Tag("Catch-up"); Label(c.item.name, size = 23.sp, weight = FontWeight.Bold); Muted("Recorded programmes from the last ${if (back.catchUpDays > 0) back.catchUpDays else "few"} days. Pick one to watch it from the start.") }; IconBtn(Icons.x, "Close", onClick = close) } }
        val l = past
        if (l == null) item { Waiting() } else if (l.isEmpty()) item { NothingHere("No recorded programmes found for this channel.", Icons.arc) }
        else l.groupBy { app.day(it.start) }.forEach { (day, x) -> item("d$day") { Heading(day) }; items(x, { it.start }) { r ->
            Row(Modifier.fillMaxWidth().then(if (r === l[0]) Modifier.startHere() else Modifier).press(10.dp) { app.replay(c, r) }.padding(horizontal = 10.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Muted(app.clock(r.start), Modifier.width(70.dp), lines = 1); Label(r.title.ifEmpty { "Untitled" }, Modifier.weight(1f), lines = 2); Muted("${(r.end - r.start) / MIN} min", size = 13.sp); Icon(Icons.play, tint = p.accent, size = 16.dp) } } }
    } } } }

@Composable
fun ProgrammeInfo(key: String, x: Programme, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.channel(key) ?: return; val now = app.now(); app.changes
    Popup(close) {
        Tag(c.item.name); Label(x.title.ifEmpty { "Untitled" }, size = 21.sp, weight = FontWeight.Bold); Muted("${app.day(x.start)} · ${app.clock(x.start)} – ${app.clock(x.end)}")
        if (x.description.isNotEmpty()) Label(x.description, Modifier.padding(top = 12.dp), 14.5.sp)
        Buttons {
            if (x.start <= now && c.catchUp != null && app.has("startOver")) Btn("Play from the start", Modifier.startHere(), Icons.play, Look.PRIMARY) { close(); app.replay(c, x) }
            if (x.start > now && app.has("reminders")) { val on = app.reminded(c.item, x); Btn(if (on) "Reminder set" else "Remind me", Modifier.startHere(), if (on) Icons.check else Icons.clock, Look.PRIMARY) { app.toggleReminder(c.item, x) } }
            if (app.has("record") && (x.end > now || c.catchUp != null)) Btn("Record", icon = Icons.rec) { app.record(c, x); close() }
            Btn("Watch ${c.item.name} now", icon = Icons.tv) { close(); app.play(c) }
        }
    } }

