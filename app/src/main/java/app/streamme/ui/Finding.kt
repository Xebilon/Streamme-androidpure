package app.streamme.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.streamme.AppModel
import app.streamme.core.*
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* ---------- sort and filter ---------- */
/** What the pages with films and series show. It stays for as long as the app is open. */
class Shown { var sort by mutableStateOf(Sort.NEWEST); var filter by mutableStateOf(Filter()) }
private val shown = mapOf(Kind.MOVIE to Shown(), Kind.SERIES to Shown())
fun shownOf(k: Kind) = shown.getValue(k)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, content: @Composable FlowRowScope.() -> Unit) { Heading(title); FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), content = content) }

@Composable
fun SortAndFilter(kind: Kind, close: () -> Unit) {
    val app = LocalApp.current; val cat = app.catalog ?: return; val s = shownOf(kind); val f = s.filter; val movie = kind == Kind.MOVIE; val more = app.has("genreFilter"); val p = LocalPalette.current; val now = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val genres = remember(cat, app.learner.learned) { cat.genreChoices(kind) }; val services = remember(cat) { cat.services(kind) }
    var years by remember { mutableStateOf("") }
    Popup(close, wide = true) {
        Row(verticalAlignment = Alignment.CenterVertically) { Label("Sort and filter", Modifier.weight(1f), 21.sp, weight = FontWeight.Bold); IconBtn(Icons.x, "Close", onClick = close) }
        Heading("Sort"); Segments(listOf("NEWEST" to "Newest first", "NAME" to "A to Z", "RATING" to "Best rated"), s.sort.name) { s.sort = Sort.valueOf(it) }
        if (more) {
            Group("Genre") { genres.forEachIndexed { i, g -> val out = g in f.notGenres
                Choice(if (out) "Not $g" else g, g in f.genres || out, if (i == 0) Modifier.startHere() else Modifier) { s.filter = if (g in f.genres) f.copy(genres = f.genres - g, notGenres = f.notGenres + g) else if (out) f.copy(notGenres = f.notGenres - g) else f.copy(genres = f.genres + g) } } }
            Muted("Once to include a genre, twice to rule it out.", Modifier.padding(top = 6.dp), 12.5.sp)
        }
        Group("Released") {
            for ((n, a, b) in listOf(Triple("Last 2 years", now - 1, 0), Triple("2020s", 2020, 2029), Triple("2010s", 2010, 2019), Triple("2000s", 2000, 2009), Triple("1990s", 1990, 1999), Triple("1980s", 1980, 1989), Triple("Before 1980", 0, 1979))) { val on = f.from == a && f.to == b; Choice(n, on) { s.filter = if (on) f.copy(from = 0, to = 0) else f.copy(from = a, to = b) } }
            Choice("From ${if (f.from > 0) f.from else "any year"}", f.from > 0) { years = "from" }; Choice("To ${if (f.to > 0) f.to else "any year"}", f.to > 0) { years = "to" }
        }
        if (movie && more) Group("Length") { for ((id, n) in listOf("short" to "Under 90 min", "mid" to "90 min – 2 h", "long" to "Over 2 h")) Choice(n, f.length == id) { s.filter = f.copy(length = if (f.length == id) "" else id) } }
        if (more || !movie) { Heading("With"); Field(f.person, { s.filter = s.filter.copy(person = it) }, "An actor or a director", action = ImeAction.Search) }
        if (movie && f.needsDetails) { val all = app.library!!.movies.size; val known = app.learner.known
            if (known < all) Muted((if (app.learner.getting) "Getting the film list… " else "") + "Details known for %,d of %,d films so far. StreamMe looks up more in the background; until then a film without them is left out.".format(known, all), Modifier.padding(top = 10.dp), 12.5.sp) }
        Group("Language") { for ((id, n) in listOf("sv" to "Swedish", "sv-dub" to "Swedish speech", "sv-sub" to "Swedish subtitles", "nordic" to "Nordic", "en" to "English")) Choice(n, f.language == id) { s.filter = f.copy(language = if (f.language == id) "" else id) } }
        Group("Quality and rating") { Choice("4K", f.fourK) { s.filter = f.copy(fourK = !f.fourK) }; for (r in 6..8) Choice("★ $r+", f.rating == r) { s.filter = f.copy(rating = if (f.rating == r) 0 else r) } }
        if (services.isNotEmpty()) Group("Service") { for (x in services) Choice(x, f.service == x) { s.filter = f.copy(service = if (f.service == x) "" else x) } }
        Group("Show") { Choice("Not watched yet", f.unseen) { s.filter = f.copy(unseen = !f.unseen) } }
        Buttons { Btn("Show", if (more) Modifier else Modifier.startHere(), look = Look.PRIMARY, onClick = close); if (f.count > 0) Btn("Clear filters") { s.filter = Filter() } }
    }
    if (years.isNotEmpty()) Popup({ years = "" }) { val from = years == "from"; val cur = if (from) f.from else f.to
        fun set(y: Int) { s.filter = if (from) f.copy(from = y) else f.copy(to = y); years = "" }
        Label(if (from) "Released from" else "Released up to", size = 20.sp, weight = FontWeight.Bold); Spacer(Modifier.height(10.dp))
        Choice("Any year", cur == 0, Modifier.startHere(cur == 0)) { set(0) }; Spacer(Modifier.height(10.dp))
        @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (y in now downTo 1920) if (if (from) f.to == 0 || y <= f.to else y >= f.from) Choice("$y", y == cur, Modifier.startHere(y == cur)) { set(y) } }
    }
}

/* ---------- Ask StreamMe ---------- */
private class Said(val mine: Boolean, val text: String, val titles: List<TitleCard> = emptyList())
/** the conversation stays while the app is open */
private object Talk { val log = mutableStateListOf<Said>(); var wish by mutableStateOf<Wish?>(null); var busy by mutableStateOf(false) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskWindow(close: () -> Unit) = Window(close) {
    val app = LocalApp.current; val cat = app.catalog ?: return@Window; val p = LocalPalette.current; val phone = LocalPhone.current; val scope = rememberCoroutineScope(); var text by remember { mutableStateOf("") }; val list = rememberLazyListState()
    val last = remember(app.mine) { app.mine.history.values.firstOrNull { it.kind == "movie" || it.kind == "ep" }?.let { app.library?.title(if (it.kind == "ep") "series:" + it.seriesId else it.key) } }
    LaunchedEffect(Unit) { app.learner.hurry() }
    fun say(t: String) {
        if (t.isBlank() || Talk.busy) return
        text = ""; Talk.log.add(Said(true, t.trim())); Talk.busy = true
        scope.launch { try {
            val ask = Ask(cat, { app.watched(it) }); val h = withContext(Dispatchers.Default) { ask.hear(t, Talk.wish) }
            // "like Alien": its own genres, director and cast first, when they haven't been looked up yet
            app.library?.title(h.wish.like)?.let { if (cat.fact(it) == null) kotlinx.coroutines.withTimeoutOrNull(7000) { extra(app, it) } }
            // the first time: the film list is still coming, and a moment's wait gives a far better answer
            if (app.learner.getting || !app.learner.ready) kotlinx.coroutines.withTimeoutOrNull(25_000) { while (app.learner.getting || !app.learner.ready) delay(200) }
            val a = withContext(Dispatchers.Default) { ask.answer(h) }
            // what could fit but isn't known yet is looked up first
            val more = withContext(Dispatchers.Default) { a.wish?.let { ask.worthAsking(it) } }; if (!more.isNullOrEmpty()) app.learner.hurry(more)
            if (a.wish != null) Talk.wish = a.wish; Talk.log.add(Said(false, a.text, a.titles)); while (Talk.log.size > 30) Talk.log.removeAt(0)
        } finally { Talk.busy = false } }
    }
    LaunchedEffect(Talk.log.size) { if (Talk.log.isNotEmpty()) { delay(60); list.animateScrollToItem(maxOf(0, Talk.log.size - 1)) } }
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding().padding(horizontal = if (phone) 14.dp else 40.dp), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 1000.dp).fillMaxSize()) {
        Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(Icons.spark, tint = p.accent, size = 22.dp); Label("Ask StreamMe", Modifier.weight(1f), 22.sp, weight = FontWeight.Bold); if (Talk.log.isNotEmpty()) Btn("Start over", small = true) { Talk.log.clear(); Talk.wish = null }; IconBtn(Icons.x, "Close", onClick = close) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Said(false, "What are you in the mood for? Say it in your own words: a mood or genre, “like” a title, an actor or director, years, a language, what it’s about. Then narrow it down: “only series”, “newer”, “something else”.").let { Bubble(it) } }
            items(Talk.log.toList()) { x -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), if (x.mine) Alignment.End else Alignment.Start) { Bubble(x)
                if (x.titles.isNotEmpty()) LazyRow(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) { items(x.titles, { it.key }) { Poster(it, Modifier.width(if (phone) 112.dp else 126.dp)) } } } }
            if (Talk.busy) item { Row(verticalAlignment = Alignment.CenterVertically) { Spinner(Modifier.padding(6.dp)); if (app.learner.getting) Muted("Getting the film list. This is only needed once in a while.") } }
        }
        val ideas = remember(Talk.wish, cat) { Ask(cat, { false }).ideas(Talk.wish, last) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).focusGroup().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { ideas.forEachIndexed { i, x -> Choice(x, false, if (i == 0) Modifier.startHere() else Modifier) { say(x) } } }
        Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Field(text, { text = it; if (app.tv) say(it) }, "A funny film from the 90s…", Modifier.weight(1f), action = ImeAction.Send, round = 23.dp) { if (!app.tv) say(text) }
            if (app.has("voice") && app.voice != null) IconBtn(Icons.mic, "Ask by voice") { app.listen { say(it) } }
            if (!app.tv) Btn("Ask", look = Look.PRIMARY, enabled = text.isNotBlank()) { say(text) }
        }
    } }
}
@Composable private fun Bubble(x: Said) { val p = LocalPalette.current; Label(x.text, Modifier.widthIn(max = 620.dp).background(if (x.mine) p.accent else p.surface, RoundedCornerShape(16.dp)).padding(horizontal = 15.dp, vertical = 11.dp), 15.sp, if (x.mine) p.onAccent else p.text) }

/* ---------- searches ---------- */
/** the last things you searched for, under the search field */
@Composable
fun RecentSearches(modifier: Modifier = Modifier, pick: (String) -> Unit) { val app = LocalApp.current; val l = app.searches(); if (l.isEmpty()) return; val p = LocalPalette.current
    Column(modifier) { Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) { Muted("Recent searches", Modifier.weight(1f), 12.5.sp); Label("Clear", Modifier.press(8.dp) { app.forgetSearches() }.padding(10.dp), 13.sp, p.accent, FontWeight.SemiBold) }
        for (x in l) MenuRow(x, Icons.clock) { pick(x) } } }

/** a programme in a list, with its channel */
@Composable
fun ProgrammeRow(h: AppModel.Hit, modifier: Modifier = Modifier) { val app = LocalApp.current; val p = LocalPalette.current; val x = h.programme; val c = h.channel; val now = app.now(); val on = x.start <= now && x.end > now; val past = x.end <= now
    Row(modifier.fillMaxWidth().press(10.dp) { if (on) app.play(c, listOf(c)) else app.open(Overlay.About(c.key, x)) }.background(p.surface).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Column(Modifier.width(78.dp)) { if (on) Label("NOW", size = 12.sp, color = p.accent, weight = FontWeight.ExtraBold) else { Muted(app.day(x.start).substringBefore(' ').let { if (it.length > 9) it.take(3) else it }, size = 12.sp, lines = 1); Label(app.clock(x.start), size = 13.sp, lines = 1) } }
        Logo(c.item.logo, c.item.name); Column(Modifier.weight(1f)) { Label(x.title.ifEmpty { "Untitled" }, size = 14.5.sp, weight = FontWeight.SemiBold, lines = 1); Muted("${c.item.name} · ${(x.end - x.start) / 60_000} min" + if (past) " · watch again" else "", size = 12.5.sp, lines = 1) }
        if (app.reminded(c.item, x)) Icon(Icons.clock, tint = p.accent, size = 15.dp, name = "Reminder set") } }

/** what's on TV with these words in the title; null while it's still looking and has nothing */
@Composable
fun programmesFor(q: String): List<AppModel.Hit>? { val app = LocalApp.current
    if (!app.has("guideSearch") || !app.guideOn) return emptyList()
    val r by produceState<List<AppModel.Hit>?>(null, q, app.library) { value = null; delay(700); val l = app.yourChannels(120); app.findProgrammes(q, l) { h, n -> if (h.isNotEmpty() || n >= l.size) value = h } }
    return r }

@Composable
fun GuideSearch(start: String, close: () -> Unit) = Window(close) { val app = LocalApp.current; val p = LocalPalette.current; var q by remember { mutableStateOf(start) }; val cat = app.category["live"] ?: AppModel.ALL
    val list = remember(app.library, app.mine, cat) { (app.channels(AppModel.FAVORITES) + app.channels(cat)).filter { !it.item.isHeading }.distinct().take(240) }
    val r by produceState<Pair<List<AppModel.Hit>, Int>?>(null, q) { value = null; if (Text.compact(Text.norm(q)).length < 3) return@produceState; delay(400); value = emptyList<AppModel.Hit>() to 0; app.findProgrammes(q, list) { h, n -> value = h to n } }
    Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().imePadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) { Column(Modifier.widthIn(max = 860.dp).fillMaxSize()) {
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Label("Search the guide", Modifier.weight(1f), 22.sp, weight = FontWeight.Bold); IconBtn(Icons.x, "Close", onClick = close) }
        Field(q, { q = it }, "football", Modifier.startHere(), icon = Icons.search, action = ImeAction.Search)
        val x = r; Muted(if (x == null) "Looks through your favorite channels and the category you’re in." else if (x.second < list.size) "Searching ${x.second} of ${list.size} channels…" else "${x.first.size} programme${if (x.first.size == 1) "" else "s"} found in ${list.size} channels", Modifier.padding(vertical = 10.dp), 13.sp)
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(bottom = 24.dp)) { items(x?.first.orEmpty().take(60)) { ProgrammeRow(it) }
            if (x != null && x.first.isEmpty() && x.second >= list.size) item { NothingHere("Nothing found. The guide only covers the next day or so.", Icons.guide) } }
    } } }

/** "Same movie as…": the version the app didn't see belongs with another title */
@Composable
fun SameAs(key: String, close: () -> Unit) { val app = LocalApp.current; val c = app.library?.title(key) ?: return; var q by remember { mutableStateOf(c.name) }; val movie = c.item.kind == Kind.MOVIE
    val found = remember(q, app.library) { val w = Text.words(q); if (w.isEmpty()) emptyList() else app.library!!.titles(c.item.kind).filter { x -> x !== c && w.all { it in x.item.search } }.take(30) }
    Popup(close, wide = true) { Label(if (movie) "Same movie as…" else "Same series as…", size = 21.sp, weight = FontWeight.Bold); Muted("Find the title that “${c.item.fullName}” belongs with.", Modifier.padding(bottom = 10.dp))
        Field(q, { q = it }, "Search titles", Modifier.startHere(), icon = Icons.search); Spacer(Modifier.height(10.dp))
        for (x in found) MenuRow(x.name + if (x.year.isNotEmpty()) " (${x.year})" else "", Icons.link, "${x.versions.size} version${if (x.versions.size == 1) "" else "s"}") { app.joinTitles(c, x); close() }
        if (found.isEmpty()) Muted("No matching titles.", Modifier.padding(12.dp)) } }
