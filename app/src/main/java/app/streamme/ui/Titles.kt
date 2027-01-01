package app.streamme.ui

import app.streamme.Bench
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
private fun grid(): GridCells = GridCells.Adaptive(if (LocalPhone.current) 104.dp else 138.dp)
private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

/** instead of "Nothing here" when the provider left a whole list out */
@Composable
fun DidNotCome(app: AppModel, kind: Kind) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    val what = when (kind) { Kind.LIVE -> "channels"; Kind.MOVIE -> "films"; else -> "series" }
    NothingHere(if (app.updating) "Asking your provider for its $what again…" else "Your provider didn’t send its $what. StreamMe keeps trying by itself.", Icons.info)
    if (!app.updating) Btn("Try again now", look = Look.PRIMARY) { app.refresh(false) }
}

/** something worked out of a long list: beside the screen when it's [big], so nothing stutters; null while the first is on its way */
@Composable
fun <T> worked(big: Boolean, vararg of: Any?, work: () -> T): T? {
    if (!big) return remember(*of) { work() }
    var out by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(*of) { out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { work() } }
    return out
}

@Composable
fun Browse(app: AppModel, kind: Kind, modifier: Modifier) {
    val lib = app.library ?: return; val catalog = app.catalog ?: return; val f = shownOf(kind); val filter = f.filter; val cat = app.category[kind.id] ?: AppModel.ALL; val state = rememberLazyGridState()
    val learned = if (filter.needsDetails) app.learner.learned else 0
    val now = worked(lib.titles(kind).size > 2500, lib, app.mine, cat, f.sort, filter, learned) { app.titles(kind, cat).let { l -> if (filter.count == 0) l else l.filter { filter.fits(it, catalog, app::watched) } }.sortedFor(f.sort, lib.hasDates) }; val list = now.orEmpty()
    // the films these filters are about are looked up first
    if (filter.needsDetails && kind == Kind.MOVIE) LaunchedEffect(filter, cat, lib) { delay(500); app.learner.hurry(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { app.titles(kind, cat).filter { Filter(language = filter.language, fourK = filter.fourK, rating = filter.rating, service = filter.service, unseen = filter.unseen).fits(it, catalog, app::watched) }.sortedFor(f.sort, lib.hasDates) }) }
    LaunchedEffect(lib, cat, now != null) { if (now != null) { withFrameNanos { }; Bench.answer("browse") } }
    var was by rememberSaveable { mutableStateOf(cat) }; LaunchedEffect(cat, f.sort) { if (was != cat + f.sort) { if (was != cat) state.scrollToItem(0); was = cat + f.sort } }
    LazyVerticalGrid(grid(), modifier.fillMaxSize(), state, PaddingValues(start = if (LocalPhone.current) 14.dp else 28.dp, end = if (LocalPhone.current) 14.dp else 34.dp, top = 10.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        wide("head") { Column {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(if (cat == AppModel.ALL) (if (kind == Kind.MOVIE) "Movies" else "Series") else if (cat.startsWith(AppModel.GENRE)) cat.substring(AppModel.GENRE.length) else lib.categoryName(kind, cat).ifEmpty { "My List" }, Modifier.weight(1f, false), 25.sp, weight = FontWeight.Bold, lines = 1); Muted("%,d".format(list.size))
            }
            CategoryBar(app, kind.id, kind)
            Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                Btn(when (f.sort) { Sort.NEWEST -> "Newest first"; Sort.NAME -> "A to Z"; Sort.RATING -> "Best rated" } + if (filter.count > 0) " · ${filter.count} filter${if (filter.count > 1) "s" else ""}" else "", icon = Icons.list, small = true) { app.open(Overlay.SortAndFilter(kind)) }
                if (app.has("surprise") && list.isNotEmpty()) Btn("Surprise me", icon = Icons.spark, small = true) { app.surprise(list) }
                if (filter.count > 0) Btn("Clear filters", icon = Icons.x, small = true, look = Look.GHOST) { f.filter = Filter() }
            }
        } }
        items(list, { it.key }) { c -> Poster(c, if (c === list.firstOrNull()) Modifier.startHere() else Modifier) }
        if (now == null) wide("none") { Spinner(Modifier.padding(20.dp)) } else if (list.isEmpty()) wide("none") { if (filter.count == 0 && kind in app.missing) DidNotCome(app, kind) else NothingHere(if (filter.count > 0) "Nothing matches these filters." else "Nothing here.", if (kind == Kind.MOVIE) Icons.film else Icons.series) }
    }
}

@Composable
fun MyList(app: AppModel, modifier: Modifier) {
    val lib = app.library ?: return; val mine = app.mine
    val vod = remember(lib, mine) { mine.list.filter { !it.startsWith("live:") }.mapNotNull { lib.title(it) }.distinct() }; val live = remember(lib, mine) { app.channels(AppModel.FAVORITES) }
    LazyVerticalGrid(grid(), modifier.fillMaxSize(), contentPadding = PaddingValues(start = if (LocalPhone.current) 14.dp else 28.dp, end = if (LocalPhone.current) 14.dp else 34.dp, top = 10.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        wide("head") { Label("My List", size = 25.sp, weight = FontWeight.Bold) }
        if (vod.isEmpty() && live.isEmpty()) wide("none") { NothingHere("Nothing here yet. Choose My List on a film or series, or hold a channel to make it a favorite.", Icons.star) }
        section("Movies", vod.filter { it.item.kind == Kind.MOVIE }); section("Series", vod.filter { it.item.kind == Kind.SERIES }); channels("Favorite channels", live)
    }
}
private fun LazyGridScope.section(title: String, l: List<TitleCard>, max: Int = 300) { if (l.isEmpty()) return
    wide("t$title") { Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Label(title, size = 18.sp, weight = FontWeight.Bold); Muted("%,d".format(l.size)) } }
    items(l.take(max), { it.key }) { Poster(it, if (title == "Movies" && it === l[0]) Modifier.startHere(LocalApp.current.page == Page.LIST) else Modifier) }; if (l.size > max) wide("m$title") { Muted("Showing the first $max. Keep typing to narrow it down.") } }
private fun LazyGridScope.channels(title: String, l: List<ChannelCard>, max: Int = 120) { if (l.isEmpty()) return
    wide("t$title") { Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Label(title, size = 18.sp, weight = FontWeight.Bold); Muted("%,d".format(l.size)) } }
    items(l.take(max), { "c" + it.key }, { GridItemSpan(minOf(2, maxLineSpan)) }) { NowCard(it, Modifier.fillMaxWidth(), l) } }

@Composable
fun SearchPage(app: AppModel, modifier: Modifier) {
    val lib = app.library ?: return; var only by rememberSaveable { mutableStateOf("all") }
    val r by produceState<Search.Results?>(null, app.query, lib) { delay(180); value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Search.run(lib, app.query) { app.learner.book.of(it) } }; Bench.answer("search") }
    LaunchedEffect(app.query) { delay(2000); app.remember(app.query) }
    val onTv = programmesFor(app.query)
    val x = r; if (x == null) { Waiting(modifier); return }
    LazyVerticalGrid(grid(), modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = if (LocalPhone.current) 14.dp else 28.dp, end = if (LocalPhone.current) 14.dp else 34.dp, top = 10.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        wide("head") { Column { Label("Results for “${app.query}”", size = 23.sp, weight = FontWeight.Bold, lines = 2)
            if (x.size > 0) Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { for ((id, name, n) in listOf(Triple("all", "All", x.size), Triple("movie", "Movies", x.movies.size), Triple("series", "Series", x.series.size), Triple("live", "Channels", x.channels.size), Triple("tv", "On TV", onTv?.size ?: 0))) if (id == "all" || n > 0) Choice("$name  %,d".format(n), only == id) { only = id } }
            if (app.has("ask") && app.query.trim().contains(' ')) Btn("Ask StreamMe instead", Modifier.padding(vertical = 4.dp), Icons.spark, small = true, look = Look.GHOST) { app.open(Overlay.Ask) }
            if (x.closeSpellings) Muted("No exact matches, so these are close spellings.") } }
        if (only == "all" || only == "movie") section("Movies", x.movies, 120); if (only == "all" || only == "series") section("Series", x.series, 120); if (only == "all" || only == "live") channels("Live channels", x.channels)
        if (!onTv.isNullOrEmpty() && (only == "all" || only == "tv")) {
            wide("tv") { Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Label("On TV", size = 18.sp, weight = FontWeight.Bold); Muted("%,d".format(onTv.size)); Spacer(Modifier.weight(1f)); Btn("Search the whole guide", small = true, look = Look.GHOST) { app.open(Overlay.GuideSearch(app.query)) } } }
            items(onTv.take(if (only == "tv") 60 else 12), { "p" + it.channel.key + it.programme.start }, { GridItemSpan(maxLineSpan) }) { ProgrammeRow(it) }
        }
        if (x.size == 0 && onTv != null && onTv.isEmpty()) wide("none") { NothingHere("No matches for “${app.query}”. Try fewer words or a different spelling.", Icons.search) }
    }
}

/* ---------- a film or series ---------- */
private class Near(val series: List<TitleCard>, val name: String, val people: List<Pair<String, List<TitleCard>>>, val alike: List<TitleCard>)

@Composable
fun Details(key: String, close: () -> Unit) = Window(close) {
    val app = LocalApp.current; val lib = app.library ?: return@Window; val card = lib.title(key) ?: return@Window; val p = LocalPalette.current; val phone = LocalPhone.current; val movie = card.item.kind == Kind.MOVIE; val state = rememberLazyListState()
    val more by produceState<Extra?>(null, key) { value = extra(app, card) }
    var again by remember { mutableIntStateOf(0) }
    val show by produceState<Result<Xtream.Show>?>(null, key, again) { if (!movie) { value = null; value = try { Result.success(app.episodes(card.item)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } } }
    val sh = show?.getOrNull(); val side = if (phone) 18.dp else 44.dp
    val last = remember(app.mine, sh) { sh?.let { s -> app.mine.history.values.firstOrNull { h -> h.kind == "ep" && h.seriesId == card.item.id && s.all.any { it.id == h.id } } } }
    val next = remember(last, sh) { sh?.let { s -> val i = s.all.indexOfFirst { it.id == last?.id }; if (last == null || i < 0) s.all.firstOrNull() else if (last.resume > 0 || !last.finished) s.all[i] else s.all.getOrNull(i + 1) ?: s.all[i] } }
    var season by remember { mutableStateOf<Int?>(null) }; val shownSeason = season ?: next?.season
    // the rest of a film series, more with the same people, and titles like this one
    val near by produceState<Near?>(null, key, app.catalog, more) { val cat = app.catalog; value = if (cat == null || !app.has("moreLike")) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        Near(cat.collection(card), cat.collectionName(card), cat.moreWith(card, card.pick { it.director }.ifEmpty { more?.director.orEmpty() }, card.pick { it.cast }.ifEmpty { more?.cast.orEmpty() }), cat.alike(card)) }
        // a few of its neighbours' genres are learned too, for next time
        if (movie && more != null) app.learner.wanted(lib.titlesIn(Kind.MOVIE, card.item.cat).take(30)) }
    Box(Modifier.fillMaxSize().background(p.bg)) {
        LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = 50.dp)) {
            item("hero") { Box(Modifier.fillMaxWidth().heightIn(min = if (phone) 380.dp else 350.dp)) {
                val back = card.pick { it.backdrop }.ifEmpty { more?.backdrop.orEmpty() }.ifEmpty { sh?.backdrop.orEmpty() }
                Box(Modifier.matchParentSize()) { if (back.isNotEmpty()) Picture(back, 1280, Modifier.fillMaxSize(), align = Alignment.TopCenter) else { val h = hueOf(card.name); Box(Modifier.fillMaxSize().background(Brush.linearGradient(if (p.light) listOf(Color.hsl(h, .45f, .72f), Color.hsl((h + 40) % 360, .4f, .84f)) else listOf(Color.hsl(h, .45f, .18f), Color.hsl((h + 40) % 360, .4f, .06f))))) } }
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(.1f to Color.Transparent, .65f to p.bg.copy(alpha = .75f), 1f to p.bg)))
                Row(Modifier.align(Alignment.BottomStart).statusBarsPadding().padding(start = side, end = side, top = 60.dp), Arrangement.spacedBy(20.dp), Alignment.Bottom) {
                    Box(Modifier.width(if (phone) 104.dp else 140.dp).aspectRatio(2 / 3f).clip(RoundedCornerShape(10.dp))) { Blank(card.name, Modifier.fillMaxSize()); Picture(card.pick { it.logo }, 342, Modifier.fillMaxSize()) }
                    Column(Modifier.weight(1f).padding(bottom = 4.dp)) { Tag(if (movie) "Movie" else "Series"); Label(card.name, size = if (phone) 25.sp else 34.sp, weight = FontWeight.ExtraBold, lines = 3, height = if (phone) 30.sp else 39.sp)
                        Facts(card.year.ifEmpty { more?.year.orEmpty() }, if (movie) more?.length.orEmpty() else sh?.seasons?.size?.let { "$it season${if (it == 1) "" else "s"}" }.orEmpty(), card.pick { it.genre }.ifEmpty { more?.genre.orEmpty() }, rating = if (card.rating > 0) card.rating else more?.rating ?: 0.0)
                        val tags = more?.tags.orEmpty(); if (tags.isNotEmpty()) Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(6.dp)) { for (t in tags) Chip(t) } }
                }
            } }
            item("acts") { Buttons(Modifier.padding(horizontal = side)) {
                if (movie) {
                    val h = card.versions.firstNotNullOfOrNull { v -> app.mine.history[v.key]?.takeIf { it.resume > 0 }?.let { v to it } }
                    if (h != null) { Btn("Resume at ${Text.clock(h.second.resume.toLong())}", Modifier.startHere(), Icons.play, Look.PRIMARY) { app.play(card, h.first) }; Btn("Start over", icon = Icons.restart) { app.play(card, h.first, 0.0) } }
                    else Btn("Play", Modifier.startHere(), Icons.play, Look.PRIMARY) { app.play(card) }
                } else if (sh != null && next != null) Btn((if (last?.id == next.id && last.resume > 0) "Resume " else "Play ") + next.label, Modifier.startHere(), Icons.play, Look.PRIMARY) { app.play(card, card.item, sh, next) }
                else if (show == null) Btn("Loading…", enabled = false) {}
                Btn("My List", icon = if (app.inList(card)) Icons.check else Icons.plus) { app.toggleList(card.versions.map { it.key }) }
                if (card.versions.size > 1 && movie) Btn("${card.versions.size} versions", icon = Icons.list) { app.open(Overlay.Versions(key)) }
                if (movie && app.has("downloads")) DownloadBtn(app, card.item.key) { val v = card.item; app.download(v.key, card.name, lib.categoryName(Kind.MOVIE, v.cat), Xtream.movieLinks(v, app.accountFor(v.id))[0], v.logo, mapOf("key" to v.key, "k" to "movie", "id" to v.id, "name" to card.name, "logo" to v.logo, "ext" to v.ext)) }
                if (movie && app.has("cast")) Btn("Cast", icon = Icons.cast) { app.cast(card, card.versions.firstOrNull { app.mine.history[it.key] != null } ?: card.item) }
                if (app.has("surprise")) Btn("Another one", icon = Icons.spark, look = Look.GHOST) { close(); app.surprise(lib.titles(card.item.kind)) }
                IconBtn(Icons.gear, "More choices", back = p.surface2, size = 44.dp) { app.open(Overlay.TitleMenu(key)) }
            } }
            item("text") { Column(Modifier.padding(horizontal = side, vertical = 14.dp).widthIn(max = 860.dp), Arrangement.spacedBy(8.dp)) {
                val plot = card.pick { it.plot }.ifEmpty { more?.plot.orEmpty() }; if (plot.isNotEmpty()) Label(plot, size = 15.sp, color = p.text.copy(alpha = .92f))
                val cast = card.pick { it.cast }.ifEmpty { more?.cast.orEmpty() }; if (cast.isNotEmpty()) Muted("Cast: " + cast.split(',').take(6).joinToString(", ") { it.trim() })
                val dir = card.pick { it.director }.ifEmpty { more?.director.orEmpty() }; if (dir.isNotEmpty()) Muted((if (movie) "Director: " else "Created by: ") + dir)
                if (card.item.fullName != card.name) Label(card.item.fullName, size = 12.5.sp, color = p.dim)
            } }
            if (!movie) {
                if (show == null) item("wait") { Waiting() }
                else if (sh == null) item("fail") { Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) { Muted("Couldn’t load the episodes."); Buttons { Btn("Try again", Modifier.startHere()) { again++ } } } }
                else if (sh.all.isEmpty()) item("no") { NothingHere("No episodes available.") }
                else {
                    if (sh.seasons.size > 1) item("seasons") { Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup().padding(horizontal = side, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { for (n in sh.seasons.keys) Choice("Season $n", n == shownSeason) { season = n } } }
                    items(sh.seasons[shownSeason].orEmpty(), { "e" + it.id }) { e -> EpisodeRow(app, card, sh, e, Modifier.padding(horizontal = side - 8.dp)) }
                }
            }
            val n = near
            if (n != null) {
                if (n.series.isNotEmpty()) row("${n.name} collection", Icons.film) { items(n.series, { it.key }) { Column { Poster(it, Modifier.width(if (LocalPhone.current) 118.dp else 138.dp)); if (it === card) Label("You’re here", Modifier.padding(start = 2.dp), 12.sp, LocalPalette.current.accent, FontWeight.SemiBold) } } }
                for ((who, l) in n.people) row("More with $who", Icons.eye, key = "p:$who") { items(l, { it.key }) { Poster(it, Modifier.width(if (LocalPhone.current) 118.dp else 138.dp)) } }
                if (n.alike.isNotEmpty()) row("More like this", Icons.spark) { items(n.alike, { it.key }) { Poster(it, Modifier.width(if (LocalPhone.current) 118.dp else 138.dp)) } }
            }
        }
        IconBtn(Icons.x, "Close", Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp), Color.White, Color.Black.copy(alpha = .55f), onClick = close)
    }
}

@Composable
private fun DownloadBtn(app: AppModel, key: String, start: () -> Unit) {
    LaunchedEffect(key) { while (true) { app.readDownloads(); delay(2500) } }
    val d = app.downloads.firstOrNull { it.str("key") == key }
    if (d == null) Btn("Download", icon = Icons.download, onClick = start) else Btn(downloadState(d), icon = if (d.str("state") == "done") Icons.check else Icons.download) { app.open(Overlay.Downloads) }
}

@Composable
private fun EpisodeRow(app: AppModel, card: TitleCard, sh: Xtream.Show, e: Episode, modifier: Modifier) { val p = LocalPalette.current; val h = app.mine.history[e.key]; val phone = LocalPhone.current
    Row(modifier.fillMaxWidth().press(11.dp) { app.play(card, card.item, sh, e) }.padding(8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (!phone) Label("${e.number}", Modifier.width(30.dp), 19.sp, p.dim, align = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.width(if (phone) 118.dp else 158.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(8.dp)).background(p.surface2)) { Picture(e.image.ifEmpty { card.pick { it.logo } }, 300, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.Center).size(32.dp).background(Color.Black.copy(alpha = .5f), CircleShape), Alignment.Center) { Icon(if (h?.finished == true) Icons.check else Icons.play, tint = Color.White, size = 15.dp) }; if (h != null && h.fraction > 0) Bar(h.fraction, Modifier.align(Alignment.BottomCenter)) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Label((if (phone) "${e.number}. " else "") + e.title, size = 15.sp, weight = FontWeight.SemiBold, lines = 2); if (e.duration.isNotEmpty()) Muted(e.duration, size = 12.5.sp); if (e.plot.isNotEmpty()) Muted(e.plot, size = 13.sp, lines = 2) }
        if (app.has("downloads") && app.downloads.none { it.str("key") == e.key }) IconBtn(Icons.download, "Download ${e.label}", tint = p.muted) { app.download(e.key, card.name, "${e.label} · ${e.title}", Xtream.episodeLink(e, app.api.current), card.item.logo, mapOf("key" to e.key, "k" to "ep", "id" to e.id, "name" to card.name, "logo" to card.item.logo, "ext" to e.ext, "seriesId" to card.item.id, "label" to e.label, "img" to e.image)) }
    }
}

@Composable
fun VersionPicker(key: String, close: () -> Unit) { val app = LocalApp.current; val lib = app.library ?: return; val c = lib.title(key) ?: return; val p = LocalPalette.current
    Popup(close, wide = true) {
        Tag("${c.versions.size} versions"); Label(c.name, size = 21.sp, weight = FontWeight.Bold); Muted("Pick the version to play. The full name from your provider is shown for each.", Modifier.padding(bottom = 10.dp))
        c.versions.forEachIndexed { i, v -> val t = v.tidy; val h = app.mine.history[v.key]
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).then(if (i == 0) Modifier.startHere() else Modifier).press(10.dp) { close(); app.play(c, v) }.background(p.surface).padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(6.dp)) {
                Row { Label(v.fullName, Modifier.weight(1f), 14.5.sp, weight = FontWeight.SemiBold); if (h != null && (h.resume > 0 || h.finished)) Muted(if (h.finished) "Watched" else "Resume ${Text.clock(h.resume.toLong())}", size = 12.5.sp) }
                Row(Modifier.horizontalScroll(rememberScrollState(), false), Arrangement.spacedBy(6.dp)) { for (x in listOf(lib.categoryName(v.kind, v.cat), if (t.cam) "Cinema recording" else "", if (t.dub == "SV") "Swedish speech" else "", if (t.sub == "SV") "Swedish subtitles" else "", t.service) + t.quality + t.langs + t.extra + v.ext.uppercase()) if (x.isNotEmpty()) Chip(x) }
            } }
    } }

@Composable
fun TitleMenu(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.title(key) ?: return; val movie = c.item.kind == Kind.MOVIE
    val seen = c.versions.any { v -> app.mine.history[v.key]?.finished == true }; val started = if (movie) c.versions.any { app.mine.history[it.key] != null } else app.mine.history.values.any { h -> h.kind == "ep" && c.versions.any { it.id == h.seriesId } }
    Popup(close) { Label(c.name, size = 20.sp, weight = FontWeight.Bold); if (c.year.isNotEmpty()) Muted(c.year); Spacer(Modifier.height(8.dp))
        MenuRow("Details", Icons.info, modifier = Modifier.startHere()) { close(); app.open(Overlay.Details(key)) }
        MenuRow(if (app.inList(c)) "Remove from My List" else "Add to My List", if (app.inList(c)) Icons.check else Icons.plus) { app.toggleList(c.versions.map { it.key }); close() }
        if (movie) MenuRow(if (seen) "Mark as not watched" else "Mark as watched", Icons.eye) { app.setWatched(c, !seen); close() }
        if (started) MenuRow("Remove from Continue watching", Icons.clock) { app.setWatched(c, false); close() }
        if (c.versions.size > 1) MenuRow(if (movie) "Not the same movie? Show them apart" else "Not the same series? Show them apart", Icons.link) { app.saved.splitOff(c); app.rebuildSoon(); close() }
        MenuRow(if (movie) "Same movie as…" else "Same series as…", Icons.link) { close(); app.open(Overlay.SameAs(key)) }
        if (movie) app.tvLink.target?.let { tv -> MenuRow("Play on ${tv.name}", Icons.tv) { close(); val v = c.versions.firstOrNull { (app.mine.history[it.key]?.resume ?: 0.0) > 0 } ?: c.item; app.tvLink.send(v.key, c.name, app.mine.history[v.key]?.resume ?: 0.0) } }
        MenuRow("Hide this title", Icons.eyeOff) { app.hide(c); close(); app.overlays.removeAll { it is Overlay.Details && it.key == key } }
    } }
