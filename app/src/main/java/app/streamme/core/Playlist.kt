package app.streamme.core

import java.io.BufferedReader
import java.io.Reader

/** Reads an M3U playlist line by line, however big it is. */
object Playlist {
    class NotAPlaylist(val empty: Boolean) : Exception("Not a playlist")

    private val ATTR = Regex("([a-zA-Z0-9_-]+)=\"([^\"]*)\"")
    private val EPISODE = Regex("^(.*?)[\\s._\\-–|:]*\\bS([0-9]{1,3})[\\s._-]*E([0-9]{1,4})\\b[\\s._\\-–|:]*(.*)$", RegexOption.IGNORE_CASE)
    private val FILE_EXT = Regex("\\.[a-zA-Z0-9]+$")

    private class Show(val id: String, val name: String, val logo: String, val cat: String) { val eps = ArrayList<Episode>() }

    fun read(source: Reader, now: Long, onProgress: (Int) -> Unit = {}): RawLibrary {
        val input = if (source is BufferedReader) source else BufferedReader(source, 64 * 1024)
        val channels = ArrayList<Channel>(); val movies = ArrayList<Title>(); val shows = LinkedHashMap<String, Show>()
        val groups = Kind.entries.associateWith { LinkedHashSet<String>() }
        val ids = HashSet<String>()
        var name = ""; var logo = ""; var group = ""; var waiting = false; var n = 0; var started = false

        while (true) {
            val line = (input.readLine() ?: break).trim().trimStart('\uFEFF').trim()
            if (line.isEmpty()) continue
            if (!started) { if (!line.startsWith("#EXTM3U", true)) throw NotAPlaylist(false); started = true; continue }
            if (line[0] == '#') {
                if (line.startsWith("#EXTINF")) {
                    val a = HashMap<String, String>(); var end = 7
                    for (m in ATTR.findAll(line)) { a[m.groupValues[1].lowercase()] = m.groupValues[2]; end = m.range.last + 1 }
                    val comma = line.indexOf(',', end)
                    name = (if (comma >= 0) line.substring(comma + 1).trim() else "").ifEmpty { a["tvg-name"].orEmpty() }.ifEmpty { "Untitled" }
                    logo = a["tvg-logo"].orEmpty(); group = a["group-title"].orEmpty().trim().ifEmpty { "Uncategorized" }
                    waiting = true
                } else if (line.startsWith("#EXTGRP:") && waiting) line.substring(8).trim().let { if (it.isNotEmpty()) group = it }
                continue
            }
            if (!waiting) continue
            waiting = false; n++
            val path = line.substringBefore('?').substringBefore('#')
            val ext = Text.extOf(path)
            // usually the number at the end. In some playlists every address ends the same ("/index.m3u8"): then the whole address
            val last = FILE_EXT.replace(path.substringAfterLast('/'), "")
            val id = if (last.any { it in '0'..'9' } && ids.add(last)) last else ("u" + Text.hash64(line)).also { ids.add(it) }
            when {
                path.contains("/movie/", true) -> {
                    groups.getValue(Kind.MOVIE).add(group)
                    movies.add(Title(Kind.MOVIE, id, name, logo, group, ext.ifEmpty { "mp4" }, line))
                }
                path.contains("/series/", true) -> {
                    groups.getValue(Kind.SERIES).add(group)
                    val m = EPISODE.find(name)
                    val show = m?.groupValues?.get(1)?.trim().orEmpty().ifEmpty { name }
                    val sk = group + "|" + show.lowercase()
                    val s = shows.getOrPut(sk) { Show("m" + Text.hash36(sk), show, logo, group) }
                    val season = m?.groupValues?.get(2)?.toInt() ?: 1
                    val number = m?.groupValues?.get(3)?.toInt() ?: (s.eps.count { it.season == season } + 1)
                    s.eps.add(Episode(id, season, number, m?.groupValues?.get(4)?.trim().orEmpty(), ext.ifEmpty { "mp4" }, line, logo))
                }
                else -> {
                    groups.getValue(Kind.LIVE).add(group)
                    channels.add(Channel(id, name, logo, group, channels.size + 1, line))
                }
            }
            if (n % 3000 == 0) onProgress(n)
        }
        if (!started) throw NotAPlaylist(true)
        return RawLibrary(true, now, groups.mapValues { (_, g) -> g.map { Category(it, it) } }, channels, movies,
            shows.values.map { Title(Kind.SERIES, it.id, it.name, it.logo, it.cat, episodes = it.eps) })
    }
}
