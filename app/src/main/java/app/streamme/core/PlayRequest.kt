package app.streamme.core

/** Tells the full-screen player what to play. The player takes one JSON message; this writes it. */
class PlayRequest(
    private val library: Library, private val saved: Saved, private val account: Account, private val info: AccountInfo?,
    private val backup: Account? = null, private val backupName: String = "Backup provider",
    private val accent: Map<String, Any?>? = null, private val localFile: (String) -> String? = { null },
    /** your own guide (XMLTV): its programmes for a channel, and the channels you chose it for */
    private val ownGuide: ((String) -> List<Programme>)? = null, private val ownPicks: Set<String> = emptySet(), private val now: Long = 0,
    private val extra: Map<String, Any?> = emptyMap(),
) {
    private val prefs get() = saved.store["prefs"].asMap()
    private val features get() = saved.store["feat"].asMap()
    private fun on(id: String) = features[id] != false
    private val format get() = saved.store["settings"].asMap().str("liveFmt").ifEmpty { "auto" }
    private fun owner(id: String) = if (Backup.isBackup(id) && backup != null) backup else account
    private fun links(l: List<Xtream.Link>) = l.map { mapOf("url" to it.url, "ext" to it.ext) }
    private fun links(c: Channel) = Xtream.liveLinks(c, owner(c.id), format, info?.formats.orEmpty())

    private fun version(v: Item, urls: List<Xtream.Link>, recorded: Boolean) = mapOf(
        "name" to v.name.let { if (v is Title) v.fullName else it } + if (v.source == 2) " · $backupName" else "", "sid" to v.id, "rid" to Backup.rawId(v.id),
        "ats" to if (v.source == 2) owner(v.id).catchUpBase else "", "urls" to links(urls), "arc" to if (recorded) 1 else 0)

    private fun channel(card: ChannelCard, c: Channel = card.item, number: Int = c.number): Map<String, Any?> {
        val back = if (c.catchUp) c else card.catchUp
        val guide = library.guideSources(c.id).filter { !Backup.isBackup(it) }
        return mapOf(
            "key" to c.key, "title" to c.name, "sub" to library.categoryName(Kind.LIVE, c.cat), "resume" to 0,
            "urls" to links(links(c)), "vers" to if (!on("verSwitch")) null else (listOf(c) + card.versions.filter { it !== c && !it.isHeading }).map { version(it, links(it), it.catchUp) },
            "sid" to c.id, "gsid" to (guide.firstOrNull()?.takeIf { it != c.id } ?: ""), "galt" to if (library.raw.fromPlaylist) emptyList() else guide, "num" to number, "logo" to c.logo,
            "arc" to if (back != null) 1 else 0, "asid" to (back?.let { Backup.rawId(it.id) } ?: ""), "ats" to if (back?.source == 2) owner(back.id).catchUpBase else "", "adays" to (back?.catchUpDays ?: 0),
            "hist" to mapOf("key" to c.key, "k" to "live", "id" to c.id, "name" to c.name, "logo" to c.logo))
    }

    private fun message(kind: String, index: Int, items: List<Map<String, Any?>>, more: Map<String, Any?> = emptyMap()): String {
        val feat = LinkedHashMap<Any?, Any?>(features).apply { put("bgAudio", prefs.str("bgAudio") == "on") }
        return Json.write(mapOf<String, Any?>("kind" to kind, "index" to index, "items" to items, "prefs" to prefs, "feat" to feat, "skew" to (info?.clockSkew ?: 0L), "maxCons" to (info?.maxConnections ?: 0),
            "accent" to accent, "tsBase" to if (!library.raw.fromPlaylist && on("startOver")) account.catchUpBase else null) + extra + more)
    }

    /** A channel, with the list you're in for channel up and down. [previous]: the one you watched before. */
    fun live(card: ChannelCard, list: List<ChannelCard>, version: Channel = card.item, previous: ChannelCard? = null): String {
        val all = list.filter { !it.item.isHeading }.let { l -> if (l.any { it === card }) l else listOf(card) }
        val at = all.indexOfFirst { it === card }; val lo = maxOf(0, at - 1500); val part = all.subList(lo, minOf(all.size, at + 1500))
        saved.started(mapOf("key" to version.key, "k" to "live", "id" to version.id, "name" to version.name, "logo" to version.logo))
        // the numbers are the ones you see in the list, so typing one works the same in the player
        fun number(i: Int, c: Channel) = if (all.size > 1) lo + i + 1 else c.number
        return message("live", at - lo, part.mapIndexed { i, c -> if (c === card) channel(c, version, number(i, version)) else channel(c, number = number(i, c.item)) }, own(part) + mapOf(
            "epgApi" to if (library.raw.fromPlaylist || !on("guide")) null else account.api(), "prev" to previous?.takeIf { it !== card }?.let { channel(it) }))
    }

    /** your own guide's next day or so, for the channel list and info in the player */
    private fun own(part: List<ChannelCard>): Map<String, Any?> {
        val ask = ownGuide ?: return emptyMap(); val out = LinkedHashMap<String, Any?>()
        for (c in part) {
            val l = ask(c.item.id).filter { it.end > now - 3_600_000 && it.start <= now + 30 * 3_600_000L }.take(30)
            if (l.isNotEmpty()) out[c.item.id] = l.map { listOf(it.start, it.end, it.title, it.description.take(120)) }
            if (out.size >= 600) break
        }
        return if (out.isEmpty()) emptyMap() else mapOf("xmltv" to out, "xmltvForced" to out.keys.filter { it in ownPicks })
    }

    fun movie(card: TitleCard, version: Title = card.item, fromSeconds: Double? = null): String {
        val hist = mapOf("key" to version.key, "k" to "movie", "id" to version.id, "name" to card.name, "logo" to version.logo, "ext" to version.ext, "url" to version.url, "img" to card.pick { it.backdrop })
        val resume = fromSeconds ?: saved.watched(version.key)?.resume ?: 0.0
        saved.started(hist)
        val own = Xtream.movieLinks(version, owner(version.id))
        val file = localFile(version.key)?.let { listOf(Xtream.Link(it, version.ext)) }.orEmpty()
        val versions = if (!on("verSwitch")) null else (listOf(version) + card.versions.filter { it !== version }).map { version(it, Xtream.movieLinks(it, owner(it.id)), false) }
        return message("movie", 0, listOf(mapOf("key" to version.key, "title" to card.name, "sub" to library.categoryName(Kind.MOVIE, version.cat), "urls" to links(file + own), "resume" to (resume * 1000).toLong(), "hist" to hist, "vers" to versions,
            "subq" to mapOf("type" to "movie", "tmdb" to card.pick { it.tmdb }, "name" to card.name, "year" to card.year))))
    }

    /** An episode, with the rest of the series as a queue. */
    fun episode(card: TitleCard, series: Title, show: Xtream.Show, episode: Episode, fromSeconds: Double? = null): String {
        val all = show.all; val at = maxOf(0, all.indexOfFirst { it.id == episode.id }); val past = saved.history().associateBy { it.key }
        fun hist(i: Int): Map<String, Any?> {
            val e = all[i]; val n = all.getOrNull(i + 1)
            return mapOf("key" to e.key, "k" to "ep", "id" to e.id, "name" to card.name, "logo" to series.logo, "ext" to e.ext, "url" to e.url, "seriesId" to series.id, "label" to e.label, "img" to e.image,
                "next" to n?.let { mapOf("id" to it.id, "ext" to it.ext, "season" to it.season, "num" to it.number, "img" to it.image) })
        }
        val items = all.mapIndexed { i, e ->
            val resume = if (i == at && fromSeconds != null) fromSeconds else past[e.key]?.resume ?: 0.0
            mapOf("key" to e.key, "title" to card.name, "sub" to "${e.label} · ${e.title}", "resume" to (resume * 1000).toLong(), "hist" to hist(i),
                "urls" to links(localFile(e.key)?.let { listOf(Xtream.Link(it, e.ext)) }.orEmpty() + Xtream.episodeLink(e, account)),
                "skip" to mapOf("tmdb" to card.pick { it.tmdb }, "s" to e.season, "e" to e.number),
                "subq" to mapOf("type" to "tv", "tmdb" to card.pick { it.tmdb }, "name" to card.name, "year" to card.year, "s" to e.season, "e" to e.number))
        }
        saved.started(hist(at))
        return message("ep", at, items)
    }

    /** A programme that has been on. */
    fun replay(card: ChannelCard, p: Programme, subtitle: String): String? {
        val c = card.catchUp ?: return null
        val url = Guide.replayUrl(c, p, owner(c.id))
        return message("movie", 0, listOf(mapOf("key" to url, "title" to card.item.name, "sub" to subtitle, "resume" to 0, "hist" to null, "urls" to links(listOf(Xtream.Link(url, "ts"))))))
    }
}
