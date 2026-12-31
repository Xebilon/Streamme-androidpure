package app.streamme.core

import java.net.URI
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** A sign-in with a provider (Xtream Codes). */
data class Account(val server: String, val user: String, val pass: String) {
    /** what your lists, history and settings are saved under */
    val id: String get() = "$server|$user".lowercase(Locale.ROOT)

    fun api(query: String = ""): String =
        "$server/player_api.php?username=${Text.enc(user)}&password=${Text.enc(pass)}" + if (query.isEmpty()) "" else "&$query"
    fun playlist(output: String): String =
        "$server/get.php?username=${Text.enc(user)}&password=${Text.enc(pass)}&type=m3u_plus&output=$output"
    fun live(id: String, ext: String) = "$server/live/${Text.enc(user)}/${Text.enc(pass)}/$id.$ext"
    fun movie(id: String, ext: String) = "$server/movie/${Text.enc(user)}/${Text.enc(pass)}/$id.$ext"
    fun episode(id: String, ext: String) = "$server/series/${Text.enc(user)}/${Text.enc(pass)}/$id.$ext"
    val catchUpBase: String get() = "$server/timeshift/${Text.enc(user)}/${Text.enc(pass)}/"

    companion object {
        /**
         * What someone typed as the server: "provider.com:8080", or a whole playlist link, which also has the
         * user name and password in it. Null when it isn't an address.
         */
        fun parse(server: String, user: String = "", pass: String = ""): Account? {
            var raw = server.trim()
            if (raw.isEmpty()) return null
            if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true)) raw = "http://$raw"
            val u = try { URI(raw.replace(" ", "%20").replace("|", "%7C")) } catch (_: Exception) { return null }
            val host = u.host ?: return null
            val scheme = u.scheme.lowercase(Locale.ROOT)
            val port = if (u.port < 0 || (scheme == "http" && u.port == 80) || (scheme == "https" && u.port == 443)) "" else ":${u.port}"
            val q = (u.rawQuery ?: "").split('&').associate { p ->
                p.substringBefore('=') to try { java.net.URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") } catch (_: Exception) { "" }
            }
            return Account("$scheme://${host.lowercase(Locale.ROOT)}$port", user.trim().ifEmpty { q["username"].orEmpty() }, pass.ifEmpty { q["password"].orEmpty() })
        }
    }
}

/** What the provider says about your subscription. */
class AccountInfo(
    val status: String, val expiresAt: Long, val maxConnections: Int, val activeConnections: Int,
    val formats: List<String>,
    /** how far the provider's clock is from this device's: cheap TV boxes are often minutes or hours off */
    val clockSkew: Long,
    /** the same server over a secure connection, when it offers one: "https://host:port" */
    val secure: String = "",
)

/** Something went wrong, in words for the screen. */
class UserError(message: String) : Exception(message)

object Xtream {
    fun accountInfo(answer: Any?, now: Long): AccountInfo {
        val ui = answer.asMap()["user_info"] as? Map<*, *>
        if (ui == null || ui.str("auth") == "0" || ui["auth"] == false) throw UserError("Wrong username or password. Check them and try again.")
        val server = answer.asMap()["server_info"].asMap().long("timestamp_now")
        val skew = if (server > 1_000_000_000L) server * 1000 - now else 0
        return AccountInfo(ui.str("status"), ui.long("exp_date") * 1000, ui.int("max_connections"), ui.int("active_cons"),
            ui["allowed_output_formats"].asList().map { it.toString() }, if (Math.abs(skew) > 90_000) skew else 0,
            answer.asMap()["server_info"].asMap().let { si -> val port = si.int("https_port"); val host = si.str("url"); if (port <= 0 || host.isEmpty() || '/' in host) "" else "https://$host" + if (port == 443) "" else ":$port" })
    }

    fun category(m: Map<*, *>): Category? = m.str("category_id").takeIf { it.isNotEmpty() }?.let { Category(it, m.str("category_name").ifEmpty { "Unnamed" }) }

    /** [known]: the names already worked out in the library you have, by the name the provider uses */
    fun channel(m: Map<*, *>, source: Int = 1, known: (String) -> ChannelName? = { null }): Channel? {
        val id = m.str("stream_id"); if (id.isEmpty()) return null
        val name = m.str("name").ifEmpty { "Channel" }
        return Channel(if (source == 2) Backup.PREFIX + id else id, name, m.str("stream_icon"), m.str("category_id"),
            if (source == 2) 0 else m.int("num"), catchUp = m.int("tv_archive") == 1, catchUpDays = m.int("tv_archive_duration"), epgId = m.str("epg_channel_id"), source = source, parsed = known(name))
    }

    fun movie(m: Map<*, *>, source: Int = 1, known: (String) -> TitleName? = { null }): Title? {
        val id = m.str("stream_id"); if (id.isEmpty()) return null
        val name = m.str("name").ifEmpty { "Untitled" }
        return Title(Kind.MOVIE, if (source == 2) Backup.PREFIX + id else id, name,
            Text.firstUrl(m["stream_icon"]).ifEmpty { m.str("stream_icon") }, m.str("category_id"),
            ext = m.str("container_extension").ifEmpty { "mp4" }.lowercase(Locale.ROOT),
            direct = m.str("direct_source").takeIf { source == 1 && (it.startsWith("http://") || it.startsWith("https://")) }.orEmpty(),
            rating = m.num("rating"), added = if (source == 2) 0 else m.long("added"), tmdb = tmdb(m), adult = m.str("is_adult") == "1", source = source, parsed = known(name))
    }

    fun series(m: Map<*, *>, known: (String) -> TitleName? = { null }): Title? {
        val id = m.str("series_id"); if (id.isEmpty()) return null
        val name = m.str("name").ifEmpty { "Untitled" }
        return Title(Kind.SERIES, id, name, m.str("cover"), m.str("category_id"),
            rating = m.num("rating"), added = m.long("last_modified"), tmdb = tmdb(m), adult = m.str("is_adult") == "1",
            year = year(m), plot = m.str("plot"), backdrop = Text.firstUrl(m["backdrop_path"]), genre = Text.genres(m["genre"]).joinToString(", "),
            cast = m.str("cast").take(240), director = m.str("director").take(100), parsed = known(name))
    }

    private fun year(m: Map<*, *>): String = (m.str("releaseDate").ifEmpty { m.str("release_date") }.ifEmpty { m.str("year") }).take(4)

    private val TMDB_ID = Regex("^[0-9]{1,9}$")
    private val TMDB_LINK = Regex("themoviedb\\.org/(?:movie|tv)/([0-9]+)")
    fun tmdb(m: Map<*, *>): String {
        for (k in listOf("tmdb", "tmdb_id", "tmdbId", "tmdb_movie_id", "tmdb_tv_id", "tmdbid")) {
            val v = m.str(k).trim()
            if (v.isNotEmpty() && TMDB_ID.matches(v) && v.any { it != '0' }) return v
        }
        val link = m.str("kinopoisk_url").ifEmpty { m.str("tmdb_url") }.ifEmpty { m.str("tmdb_link") }
        return if (link.isEmpty()) "" else TMDB_LINK.find(link)?.groupValues?.get(1).orEmpty()
    }

    /** Everything about a series, with its seasons in order. */
    class Show(val info: Map<*, *>, val seasons: Map<Int, List<Episode>>) {
        val all: List<Episode> = seasons.values.flatten()
        val plot: String get() = info.str("plot")
        val backdrop: String get() = Text.firstUrl(info["backdrop_path"])
        val cast: String get() = info.str("cast")
        val genre: String get() = Text.genres(info["genre"]).joinToString(", ")
        val year: String get() = year(info)
    }

    fun show(title: Title, answer: Any?): Show {
        val list = ArrayList<Episode>()
        fun add(e: Map<*, *>, seasonKey: String) {
            val id = e.str("id"); if (id.isEmpty()) return
            val inf = e["info"].asMap(); val number = e.int("episode_num")
            val season = (if (e.has("season")) e.int("season") else seasonKey.toIntOrNull() ?: 0).let { if (it == 0) 1 else it }
            list.add(Episode(id, season, number, Names.episode(e.str("title"), title.name, number), e.str("container_extension").ifEmpty { "mp4" }.lowercase(Locale.ROOT),
                image = inf.str("movie_image").ifEmpty { inf.str("cover_big") }, plot = inf.str("plot"), duration = Text.duration(inf.str("duration"), inf.long("duration_secs"))))
        }
        when (val eps = answer.asMap()["episodes"]) {
            is Map<*, *> -> eps.forEach { (season, l) -> l.asList().forEach { add(it.asMap(), season.toString()) } }
            is List<*> -> eps.forEach { x -> if (x is List<*>) x.forEach { add(it.asMap(), "") } else add(x.asMap(), "") }
        }
        return Show(answer.asMap()["info"].asMap(), seasons(list))
    }

    fun show(title: Title): Show = Show(emptyMap<Any, Any>(), seasons(title.episodes.map {
        Episode(it.id, it.season, it.number, Names.episode(it.title, title.name, it.number), it.ext, it.url, it.image)
    }))

    private fun seasons(l: List<Episode>): Map<Int, List<Episode>> = l.groupBy { it.season }.toSortedMap().mapValues { (_, e) -> e.sortedBy { it.number } }

    /* ---------- addresses to play ---------- */
    class Link(val url: String, val ext: String)

    /** "auto" takes HLS when the provider allows it, and keeps the other format to fall back on */
    fun liveLinks(c: Channel, account: Account, format: String, allowed: List<String>): List<Link> {
        val auto = format != "m3u8" && format != "ts"
        val first = if (!auto) format else if (allowed.isEmpty() || "m3u8" in allowed) "m3u8" else "ts"
        val other = if (first == "m3u8") "ts" else "m3u8"
        if (c.url.isNotEmpty()) {
            val e = Text.extOf(c.url)
            val list = arrayListOf(Link(c.url, e.ifEmpty { "ts" }))
            if (auto && (e == "ts" || e == "m3u8")) { val o = if (e == "ts") "m3u8" else "ts"; list.add(Link(c.url.replace(Regex("\\.(ts|m3u8)(?=($|[?#]))", RegexOption.IGNORE_CASE), ".$o"), o)) }
            if (list.size > 1 && list[0].ext != first) list.reverse()
            return list
        }
        val id = Backup.rawId(c.id)
        return if (auto) listOf(Link(account.live(id, first), first), Link(account.live(id, other), other)) else listOf(Link(account.live(id, first), first))
    }

    fun movieLinks(m: Title, account: Account): List<Link> {
        val url = m.url.ifEmpty { account.movie(Backup.rawId(m.id), m.ext) }
        return listOf(Link(url, m.ext)) + if (m.direct.isNotEmpty()) listOf(Link(m.direct, Text.extOf(m.direct).ifEmpty { m.ext })) else emptyList()
    }

    fun episodeLink(e: Episode, account: Account) = Link(e.url.ifEmpty { account.episode(e.id, e.ext) }, e.ext)
}

/** A programme in the TV guide. [raw] is its start as the provider wrote it, in the provider's own time. */
class Programme(val start: Long, val end: Long, val title: String, val description: String, val raw: String = "", val recorded: Boolean = false)

object Guide {
    /** The answer to get_short_epg or get_simple_data_table. */
    fun read(answer: Any?): List<Programme> = answer.asMap()["epg_listings"].asList().mapNotNull { x ->
        val m = x.asMap()
        val start = m.long("start_timestamp").times(1000).takeIf { it > 0 } ?: time(m.str("start"))
        val end = (m.long("stop_timestamp").takeIf { it > 0 } ?: m.long("end_timestamp")).times(1000).takeIf { it > 0 } ?: time(m.str("end").ifEmpty { m.str("stop") })
        if (start <= 0 || end <= start) null
        else Programme(start, end, text(m.str("title")), text(m.str("description")), m.str("start"), m.int("has_archive") == 1)
    }.distinctBy { it.start }.sortedBy { it.start }   // some guides have two programmes at the same time

    private fun time(s: String): Long {
        if (s.isEmpty()) return 0
        val t = s.replace('T', ' ')
        for (p in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")) SimpleDateFormat(p, Locale.ROOT).parse(t, ParsePosition(0))?.let { return it.time }
        return 0
    }

    /** Titles come in Base64; some providers send them as they are. */
    fun text(s: String): String {
        if (s.isEmpty()) return ""
        val bytes = base64(s) ?: return s
        return try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: Exception) { s }
    }

    // (java.util.Base64 needs Android 8, and StreamMe runs from Android 6)
    private fun base64(s: String): ByteArray? {
        val t = s.filterNot { it.isWhitespace() }.trimEnd('=')
        if (t.isEmpty() || t.length % 4 == 1) return null
        val out = ByteArray(t.length * 3 / 4); var o = 0; var acc = 0; var bits = 0
        for (c in t) {
            val v = when (c) { in 'A'..'Z' -> c - 'A'; in 'a'..'z' -> c - 'a' + 26; in '0'..'9' -> c - '0' + 52; '+' -> 62; '/' -> 63; else -> return null }
            acc = (acc shl 6) or v; bits += 6
            if (bits >= 8) { bits -= 8; if (o < out.size) out[o++] = (acc shr bits).toByte(); acc = acc and ((1 shl bits) - 1) }
        }
        return out.copyOf(o)
    }

    class Now(val current: Programme?, val next: Programme?)
    fun nowNext(list: List<Programme>, at: Long): Now {
        val i = list.indexOfFirst { it.end > at }
        if (i < 0) return Now(null, null)
        val first = list[i]
        return if (first.start <= at) Now(first, list.getOrNull(i + 1)) else Now(null, first)
    }
    fun progress(p: Programme, at: Long): Float = ((at - p.start).toFloat() / (p.end - p.start)).coerceIn(0f, 1f)

    /** The short list and the full one together, each programme once. */
    fun merge(a: List<Programme>, b: List<Programme>): List<Programme> = if (a.isEmpty()) b else if (b.isEmpty()) a else (a + b).distinctBy { it.start }.sortedBy { it.start }

    /* ---------- watching back ---------- */
    private val RAW = Regex("^([0-9]{4}-[0-9]{2}-[0-9]{2})[ T]([0-9]{2}):([0-9]{2})")

    /** The address of a recorded programme. The provider's own local time is used, as listed in its guide. */
    fun replayUrl(c: Channel, p: Programme, account: Account): String {
        val m = RAW.find(p.raw)
        val start = if (m != null) m.groupValues.let { "${it[1]}:${it[2]}-${it[3]}" } else stamp(p.start)
        return "${account.catchUpBase}${maxOf(1, Math.round((p.end - p.start) / 60000.0))}/$start/${Backup.rawId(c.id)}.ts"
    }

    private fun stamp(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        fun two(f: Int, add: Int = 0) = (c.get(f) + add).toString().padStart(2, '0')
        return "${c.get(Calendar.YEAR)}-${two(Calendar.MONTH, 1)}-${two(Calendar.DAY_OF_MONTH)}:${two(Calendar.HOUR_OF_DAY)}-${two(Calendar.MINUTE)}"
    }

    /** What can be watched back, newest first. */
    fun recorded(list: List<Programme>, now: Long, days: Int): List<Programme> {
        val since = now - (if (days > 0) days else 7) * 86_400_000L
        val flagged = list.any { it.recorded }
        return list.filter { it.end <= now && it.start >= since && (it.recorded || !flagged) }.reversed()
    }
}
