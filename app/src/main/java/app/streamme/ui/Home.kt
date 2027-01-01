package app.streamme.ui

import app.streamme.Bench
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.core.*
import java.util.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

val HOME_ROWS = listOf("continue" to "Continue watching", "channels" to "On now and your channels", "mylist" to "My List", "recent" to "Recently added", "because" to "Because you watched",
    "collection" to "Collections", "newep" to "New episodes", "services" to "From Netflix, Disney+ and more", "toprated" to "Top rated", "genres" to "Genres and categories")

/** which rows Home shows, in which order */
class HomeLayout(val order: List<String>, val off: Set<String>)
fun homeLayout(app: AppModel): HomeLayout {
    app.changes; val m = app.saved.ownValue("homeRows").asMap(); val ids = HOME_ROWS.map { it.first }
    val order = m["order"].asList().map { it.toString() }.filter { it in ids }.toMutableList()
    ids.forEachIndexed { i, id -> if (id !in order) { val before = ids.take(i).lastOrNull { it in order }; order.add(if (before == null) 0 else order.indexOf(before) + 1, id) } }
    return HomeLayout(order, m["off"].asList().map { it.toString() }.toSet())
}

/** what a title's own page at the provider adds: its wide picture, plot and length */
class Extra(val backdrop: String, val plot: String, val length: String, val genre: String, val year: String, val cast: String, val director: String, val rating: Double, val tags: List<String> = emptyList())
private val extras = HashMap<String, Extra>()
suspend fun extra(app: AppModel, card: TitleCard): Extra? {
    extras[card.key]?.let { return it }
    if (app.fromFile || card.item.url.isNotEmpty() || card.item.episodes.isNotEmpty()) return null
    val i = try { if (card.item.kind == Kind.MOVIE) app.apiFor(card.item.id).movieInfo(card.item) else app.episodes(card.item).info } catch (e: CancellationException) { throw e } catch (_: Exception) { return null }
    if (card.item.kind == Kind.MOVIE) app.learner.book.learn(card, i)
    return Extra(Text.firstUrl(i["backdrop_path"]), i.str("plot").ifEmpty { i.str("description") }, Text.duration(i.str("duration"), i.long("duration_secs")), Text.genres(i["genre"]).take(3).joinToString(", "),
        (i.str("releasedate").ifEmpty { i.str("release_date") }.ifEmpty { i.str("releaseDate") }).take(4), i.str("cast").ifEmpty { i.str("actors") }, i.str("director"), i.num("rating"), Tech.tags(i)).also { extras[card.key] = it }
}

/**
 * On a TV the page moves so that what the remote is on is a third of the way down. Not while it's on something you can see
 * with the page at its very top: then the page goes there, so the featured title isn't cut off.
 */
@OptIn(ExperimentalFoundationApi::class)
private class FromTheTop(val rows: BringIntoViewSpec, private val list: androidx.compose.foundation.lazy.LazyListState) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (list.firstVisibleItemIndex == 0) { val down = list.firstVisibleItemScrollOffset; if (offset + down + size <= containerSize) return -down.toFloat() }
        return rows.calculateScrollDistance(offset, size, containerSize)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Home(app: AppModel, top: Dp, onScroll: (Boolean) -> Unit) {
    val lib = app.library ?: return; val mine = app.mine; val p = LocalPalette.current; val phone = LocalPhone.current; val layout = homeLayout(app)
    val seed = rememberSaveable { System.nanoTime() }; androidx.compose.runtime.LaunchedEffect(lib) { androidx.compose.runtime.withFrameNanos { }; Bench.mark("home-shown") }
    val heroes = remember(lib, app.has("hero")) {
        if (!app.has("hero")) emptyList() else {
            val r = Random(seed); val m = lib.newestMovies.take(30).filter { c -> c.versions.any { it.logo.isNotEmpty() } }.shuffled(r); val s = lib.newestSeries.take(20).filter { c -> c.versions.any { it.logo.isNotEmpty() } }.shuffled(r)
            (m.take(if (s.isEmpty()) 5 else 3) + s.take(5 - minOf(3, m.size))).shuffled(r).take(5)
        }
    }
    val channels = remember(lib, mine) { (mine.list.filter { it.startsWith("live:") } + mine.history.values.filter { it.kind == "live" }.map { it.key }).mapNotNull { lib.channel(it) }.filter { !it.item.isHeading }.distinct().take(24) }
    val myList = remember(lib, mine) { mine.list.filter { !it.startsWith("live:") }.mapNotNull { lib.title(it) }.distinct().take(30) }
    val fresh = remember(lib) { (lib.newestMovies.take(30) + lib.newestSeries.take(30)).sortedByDescending { it.item.added }.take(36) }
    val best by produceState(emptyList<TitleCard>(), lib) { if (value.isEmpty()) delay(if (app.tv) 700 else 200); value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { (lib.movies.asSequence() + lib.series.asSequence()).filter { it.rating in 7.0..9.9 && it.versions.any { v -> v.logo.isNotEmpty() } }.sortedByDescending { it.item.added }.take(400).sortedByDescending { it.rating }.take(30).toList() } }
    // worked out in the background: they look through the whole library
    val found by produceState<Found?>(null, app.catalog, mine.history.keys.firstOrNull { !it.startsWith("live:") }, app.learner.learned / 8) { val cat = app.catalog; if (value == null) delay(if (app.tv) 1200 else 400)   // what you see first comes first
        if (cat != null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { find(cat, mine) }; Bench.mark("home-rows") } }
    val cats = remember(lib) { val m = lib.categories[Kind.MOVIE].orEmpty().map { Kind.MOVIE to it }; val s = lib.categories[Kind.SERIES].orEmpty().map { Kind.SERIES to it }
        buildList { var i = 0; var j = 0; while (size < 18 && (i < m.size || j < s.size)) { repeat(2) { if (i < m.size) add(m[i++]) }; if (j < s.size) add(s[j++]) } } }
    var behind by remember { mutableStateOf<TitleCard?>(null) }; val follow = app.has("focusBg")
    val onTitle: (TitleCard) -> (Boolean) -> Unit = { c -> { on -> if (on && follow) behind = c } }

    val list = rememberLazyListState(); val away by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 150 } }; LaunchedEffect(away) { onScroll(away) }
    if (app.tv) LaunchedEffect(Unit) { list.scrollToItem(0) }   // coming back Home starts at the top, where the remote starts
    Box(Modifier.fillMaxSize()) {
        if (follow) Crossfade(behind, animationSpec = tween(500), label = "behind") { c -> if (c != null) Box(Modifier.fillMaxSize()) { Picture(c.pick { it.backdrop }.ifEmpty { extras[c.key]?.backdrop?.ifEmpty { null } ?: c.pick { it.logo } }, 780, Modifier.fillMaxSize(), alpha = .28f); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, p.bg)))) } }
        val usual = LocalBringIntoViewSpec.current; val spec = remember(usual, list) { if (app.tv) FromTheTop(usual, list) else usual }
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 50.dp)) {
            if (heroes.isNotEmpty()) item("hero") { Hero(app, heroes, Modifier.fillParentMaxHeight(if (phone) .74f else .84f)) } else item("top") { Spacer(Modifier.statusBarsPadding().height(top + 8.dp)) }
            item("notes") { Notes(app) }
            for (id in layout.order) if (id !in layout.off) when (id) {
                "continue" -> if (mine.goOn.isNotEmpty()) row("Continue watching", Icons.clock) { items(mine.goOn, { it.key }) { w -> GoOnCard(w) { on -> if (on && follow) lib.title(if (w.kind == "ep") "series:" + w.seriesId else w.key)?.let { behind = it } } } }
                "channels" -> if (channels.isNotEmpty()) row(if (app.guideOn) "On now" else "Your channels", Icons.tv, { app.choose("live", Kind.LIVE, if (mine.list.any { it.startsWith("live:") }) AppModel.FAVORITES else AppModel.RECENT); app.go(Page.LIVE) }) { items(channels, { it.key }) { NowCard(it, list = channels) { on -> if (on) behind = null } } }
                "mylist" -> if (myList.isNotEmpty()) row("My List", Icons.star, { app.go(Page.LIST) }) { posters(myList, onTitle) }
                "recent" -> if (lib.hasDates) { if (fresh.isNotEmpty()) row("Recently added", Icons.spark) { posters(fresh, onTitle) } } else {
                    if (lib.movies.isNotEmpty()) row("Movies", Icons.film, { app.go(Page.MOVIES) }) { posters(lib.movies.take(30), onTitle) }; if (lib.series.isNotEmpty()) row("Series", Icons.series, { app.go(Page.SERIES) }) { posters(lib.series.take(30), onTitle) } }
                "toprated" -> if (best.size >= 5) row("Top rated", Icons.starF) { posters(best, onTitle) }
                "because" -> found?.let { f -> if (f.because.size >= 4) row("Because you watched ${f.last?.name}", Icons.spark, key = "because") { posters(f.because, onTitle) } }
                "collection" -> found?.let { f -> if (f.series.isNotEmpty()) row("${f.seriesName} collection", Icons.film, key = "collection") { posters(f.series, onTitle) } }
                "newep" -> found?.let { f -> if (f.fresh.size >= 4) row("New episodes this week", Icons.series) { posters(f.fresh, onTitle) } }
                "services" -> for ((s, l) in found?.services.orEmpty()) row("From $s", Icons.tv, key = "from:$s") { posters(l, onTitle) }
                "genres" -> { for ((k, g, l) in found?.genres.orEmpty()) row(if (k == Kind.MOVIE) "$g movies" else "$g series", if (k == Kind.MOVIE) Icons.film else Icons.series, { app.choose(k.id, k, AppModel.GENRE + g); app.go(if (k == Kind.MOVIE) Page.MOVIES else Page.SERIES) }, "genre:${k.id}:$g") { posters(l, onTitle) }
                    if (found != null) for ((k, c) in cats) if (app.catalog?.genreOfCategory(k, c.id).isNullOrEmpty()) row(c.name, if (k == Kind.MOVIE) Icons.film else Icons.series, { app.choose(k.id, k, c.id); app.go(if (k == Kind.MOVIE) Page.MOVIES else Page.SERIES) }, "cat:${k.id}:${c.id}") { posters(lib.titlesIn(k, c.id).take(24), onTitle) } }
            }
            if (lib.movies.isEmpty() && lib.series.isEmpty()) row("Live channels", Icons.tv, { app.go(Page.LIVE) }) { val l = lib.channels.filter { !it.item.isHeading }.take(30); items(l, { "l" + it.key }) { NowCard(it, list = l) } }
            item("end") { Row(Modifier.fillMaxWidth().padding(top = 26.dp), Arrangement.Center) { if (app.has("surprise")) { Btn("Surprise me", icon = Icons.spark, small = true, look = Look.GHOST) { app.surprise(lib.movies + lib.series) }; Spacer(Modifier.width(10.dp)) }; Btn("Customize Home", icon = Icons.gear, small = true, look = Look.GHOST) { app.open(Overlay.HomeRows) } } }
        } }
    }
}

private class Found(val last: TitleCard?, val because: List<TitleCard>, val series: List<TitleCard>, val seriesName: String, val fresh: List<TitleCard>, val services: List<Pair<String, List<TitleCard>>>, val genres: List<Triple<Kind, String, List<TitleCard>>>)
private fun find(cat: Catalog, mine: app.streamme.Mine): Found {
    val lib = cat.library; val watched = mine.history.values.filter { it.kind != "live" }.mapNotNull { lib.title(if (it.kind == "ep") "series:" + it.seriesId else it.key) }.toHashSet(); val last = mine.history.values.firstOrNull { it.kind != "live" }?.let { lib.title(if (it.kind == "ep") "series:" + it.seriesId else it.key) }
    val week = System.currentTimeMillis() / 1000 - 7 * 86_400; val follow = mine.keys + mine.history.values.filter { it.kind == "ep" }.map { "series:" + it.seriesId }
    val genres = listOf(Kind.MOVIE, Kind.SERIES).flatMap { k -> cat.genreRows(k).map { (g, l) -> Triple(k, g, l) } }.sortedByDescending { it.third.size }.take(10).map { (k, g, l) -> Triple(k, g, l.take(24)) }
    return Found(last, last?.let { cat.alike(it) }.orEmpty().filter { it !in watched }, last?.let { cat.collection(it) }.orEmpty(), last?.let { cat.collectionName(it) }.orEmpty(),
        lib.series.filter { it.item.added > week }.sortedWith(compareByDescending<TitleCard> { c -> c.versions.any { it.key in follow } }.thenByDescending { it.item.added }).take(30), cat.serviceRows(), genres)
}

private fun LazyListScope.posters(l: List<TitleCard>, onTitle: (TitleCard) -> (Boolean) -> Unit) = items(l.distinctBy { it.key }, { it.key }) { Poster(it, Modifier.width(if (LocalPhone.current) 124.dp else 146.dp), onTitle(it)) }

@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
fun LazyListScope.row(title: String, icon: ImageVector, more: (() -> Unit)? = null, key: String = title, cards: LazyListScope.() -> Unit) = item("row:$key", "row") {
    val p = LocalPalette.current; val side = if (LocalPhone.current) 16.dp else 28.dp
    Column(Modifier.padding(top = 22.dp)) {
        Row(Modifier.padding(horizontal = side).then(if (more != null && !LocalTv.current) Modifier.press(8.dp, onClick = more) else Modifier).padding(vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(icon, tint = p.accent); Label(title, Modifier.weight(1f, false), 19.sp, weight = FontWeight.Bold, lines = 1); if (more != null && !LocalTv.current) Icon(Icons.chevR, tint = p.muted, size = 17.dp)
        }
        val tv = LocalTv.current
        val spec = LocalBringIntoViewSpec.current
        // Right on the last card stays there, instead of jumping to something above
        CompositionLocalProvider(LocalBringIntoViewSpec provides ((spec as? FromTheTop)?.rows ?: spec)) { LazyRow(Modifier.fillMaxWidth().focusRestorer().focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange() } }.focusGroup(), contentPadding = PaddingValues(horizontal = side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            cards()
            // with a remote the row's title can't be pressed, so the way to all of it is the last card
            if (more != null && tv) item("all") { Column(Modifier.padding(vertical = 3.dp).press(12.dp, onClick = more).background(p.surface).size(104.dp, 78.dp), Arrangement.Center, Alignment.CenterHorizontally) { Icon(Icons.chevR, tint = p.accent, size = 24.dp); Label("See all", size = 14.sp, weight = FontWeight.SemiBold) } }
        } }
    }
}

@Composable
private fun Hero(app: AppModel, list: List<TitleCard>, modifier: Modifier) {
    val p = LocalPalette.current; val phone = LocalPhone.current; var at by rememberSaveable { mutableIntStateOf(0) }; var held by remember { mutableStateOf(false) }
    val i = at.mod(list.size); val card = list[i]
    LaunchedEffect(i, held) { if (!held && list.size > 1) { delay(9000); at = i + 1 } }
    Box(modifier.fillMaxWidth().onFocusChanged { held = it.hasFocus }.pointerInput(list) { var dx = 0f; detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (dx > 90) at-- else if (dx < -90) at++ }) { _, d -> dx += d } }) {
        val more by produceState(extras[card.key], card.key) { value = extra(app, card) }
        val wide = card.pick { it.backdrop }.ifEmpty { more?.backdrop.orEmpty() }
        Crossfade(Triple(card, wide, card.pick { it.logo }), animationSpec = tween(700), label = "hero") { (c, back, poster) ->
            Box(Modifier.fillMaxSize()) {
                if (back.isNotEmpty()) Picture(back, 1280, Modifier.fillMaxSize(), align = Alignment.TopCenter)
                else { val h = hueOf(c.name); Box(Modifier.fillMaxSize().background(Brush.linearGradient(if (p.light) listOf(Color.hsl(h, .45f, .72f), Color.hsl((h + 40) % 360, .4f, .84f)) else listOf(Color.hsl(h, .45f, .16f), Color.hsl((h + 40) % 360, .4f, .05f)))))
                    Picture(poster, 780, if (phone) Modifier.fillMaxSize() else Modifier.align(Alignment.CenterEnd).padding(end = 40.dp).fillMaxHeight().aspectRatio(2 / 3f), align = Alignment.TopCenter) }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to p.bg.copy(alpha = .35f), .3f to Color.Transparent, .62f to p.bg.copy(alpha = if (phone) .7f else .35f), 1f to p.bg)))
        if (!phone) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to p.bg.copy(alpha = .92f), .35f to p.bg.copy(alpha = .6f), .7f to Color.Transparent)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = if (phone) 18.dp else 30.dp, end = 18.dp, bottom = if (phone) 22.dp else 46.dp).then(if (phone) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(.62f))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Box(Modifier.size(7.dp).background(p.accent, CircleShape)); Label(if (card.item.kind == Kind.SERIES) "FEATURED SERIES" else if (app.library!!.hasDates) "NEW MOVIE" else "FEATURED MOVIE", size = 12.sp, weight = FontWeight.Bold) }
            Label(card.name, Modifier.padding(top = 8.dp), if (phone) 32.sp else 46.sp, weight = FontWeight.ExtraBold, lines = 2, height = if (phone) 36.sp else 50.sp)
            Facts(card.year.ifEmpty { more?.year.orEmpty() }, more?.length.orEmpty(), card.pick { it.genre }.ifEmpty { more?.genre.orEmpty() }, rating = card.rating)
            Label(card.pick { it.plot }.ifEmpty { more?.plot.orEmpty() }, Modifier.widthIn(max = 560.dp), 15.sp, p.text.copy(alpha = .9f), lines = if (phone) 2 else 3)
            Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Btn(if (card.item.kind == Kind.MOVIE) "Play" else "Episodes", Modifier.startHere(), Icons.play, Look.PRIMARY, pill = true) { app.play(card) }
                val on = app.inList(card); Btn("My List", icon = if (on) Icons.check else Icons.plus, look = Look.GHOST, pill = true) { app.toggleList(card.versions.map { it.key }) }
                IconBtn(Icons.info, "More info", back = p.veil.copy(alpha = .12f), size = 50.dp) { app.open(Overlay.Details(card.key)) }
            }
        }
        if (list.size > 1) Row(Modifier.align(if (phone) Alignment.BottomCenter else Alignment.BottomEnd).padding(end = if (phone) 0.dp else 40.dp, bottom = if (phone) 4.dp else 56.dp), Arrangement.spacedBy(8.dp)) { list.forEachIndexed { k, _ -> Box(Modifier.size(if (k == i) 24.dp else 8.dp, 8.dp).background(if (k == i) p.accent else p.veil.copy(alpha = .35f), CircleShape)) } }
    }
}

/** A subscription that's about to end */
@Composable
private fun Notes(app: AppModel) {
    val end = app.info?.expiresAt ?: 0; if (end <= 0 || app.fromFile) return
    val days = Math.ceil((end - app.now()) / 86_400_000.0).toInt(); val today = app.date(app.now()); app.changes
    if (days > 7 || days < -30 || app.store["expnote:${app.account.id}"] == today) return
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).background(p.surface, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(Icons.info, tint = p.gold)
        Label(if (days > 0) "Your subscription ends on ${app.date(end)} (in $days day${if (days == 1) "" else "s"}). Renew it with your provider so nothing stops working." else "Your subscription ended on ${app.date(end)}. Renew it with your provider.", Modifier.weight(1f), 14.sp)
        IconBtn(Icons.x, "Hide for today") { app.hideNote(today) }
    }
}

@Composable
fun HomeRowsEditor(close: () -> Unit) = Popup(close) {
    val app = LocalApp.current; val p = LocalPalette.current; val l = homeLayout(app)
    fun save(order: List<String>, off: Set<String>) = app.saveHome(order, off)
    Label("Customize Home", size = 21.sp, weight = FontWeight.Bold); Muted("Show or hide rows, and move them up or down. Each profile has its own Home.", Modifier.padding(bottom = 12.dp))
    SwitchRow("Featured banner", "", app.has("hero"), modifier = Modifier.startHere()) { app.turn("hero", it) }
    l.order.forEachIndexed { i, id ->
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).background(p.surface, RoundedCornerShape(10.dp)).padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Label(HOME_ROWS.first { it.first == id }.second, Modifier.weight(1f), 14.5.sp, if (id in l.off) p.dim else p.text, FontWeight.SemiBold, 1)
            IconBtn(Icons.chevU, "Move up", size = 38.dp, enabled = i > 0) { save(l.order.toMutableList().apply { add(i - 1, removeAt(i)) }, l.off) }
            IconBtn(Icons.chevD, "Move down", size = 38.dp, enabled = i < l.order.size - 1) { save(l.order.toMutableList().apply { add(i + 1, removeAt(i)) }, l.off) }
            Btn(if (id in l.off) "Hidden" else "Shown", small = true, look = if (id in l.off) Look.NORMAL else Look.PRIMARY) { save(l.order, if (id in l.off) l.off - id else l.off + id) }
        }
    }
    Buttons { Btn("Done", look = Look.PRIMARY, onClick = close); Btn("Reset") { save(emptyList(), emptySet()); app.turn("hero", true) } }
}

