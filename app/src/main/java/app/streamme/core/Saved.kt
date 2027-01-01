package app.streamme.core

import java.io.File

/** Settings and lists, saved as JSON under the same names the older StreamMe app uses, so its backups can be restored. */
class Store(private val file: File, private val later: (() -> Unit) -> Unit = { it() }) {
    private val data: LinkedHashMap<String, Any?> = LinkedHashMap()
    init { read(file) ?: read(File(file.path + ".bak"))?.let { } }

    private fun read(f: File): Map<*, *>? = try {
        (Json.parse(f.readText()) as? Map<*, *>)?.also { m -> m.forEach { (k, v) -> data[k.toString()] = v } }
    } catch (_: Exception) { null }

    @Synchronized operator fun get(key: String): Any? = data[key]
    @Synchronized operator fun set(key: String, value: Any?) { if (value == null) data.remove(key) else data[key] = value; write() }
    @Synchronized fun setAll(values: Map<String, Any?>) { for ((k, v) in values) if (v == null) data.remove(k) else data[k] = v; write() }
    @Synchronized fun all(): Map<String, Any?> = LinkedHashMap(data)

    /** [later] can put the slow part (the file) on another thread; the newest values are what's written */
    private fun write() = later { save(all()) }
    private fun save(data: Map<String, Any?>) {   // the last good file stays until the new one is complete
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp"); val bak = File(file.path + ".bak")
        tmp.writeText(Json.write(data))
        if (file.exists()) { bak.delete(); file.renameTo(bak) }
        tmp.renameTo(file)
    }
}

class Profile(val id: String, val name: String, val color: Int = 0, val kids: Boolean = false, val language: String = "app", val allow: Map<Kind, Set<String>>? = null)

/** Something you watched. [raw] is kept as it is, because the player hands it back. */
class Watched(val raw: Map<*, *>) {
    val key: String get() = raw.str("key")
    val kind: String get() = raw.str("k")
    val id: String get() = raw.str("id")
    val name: String get() = raw.str("name")
    val seriesId: String get() = raw.str("seriesId")
    /** seconds */
    val position: Double get() = raw.num("pos")
    val duration: Double get() = raw.num("dur")
    val at: Long get() = raw.long("t")
    val finished: Boolean get() = duration > 0 && position / duration >= 0.94
    /** where to go on, or 0: hardly started and finished ones start again */
    val resume: Double get() = if (duration > 0 && position > 30 && position / duration < 0.94) position else 0.0
    val fraction: Float get() = if (duration > 0) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
}

/** What belongs to one account, and to the profile that's using it: My List, history, categories, PIN. */
class Saved(val store: Store, val accountId: String, private val now: () -> Long) {
    var profile: String = store["profile:$accountId"] as? String ?: "main"; private set

    private fun own(name: String) = "$name:$accountId" + if (profile == "main") "" else ":$profile"
    private fun shared(name: String) = "$name:$accountId"

    /* ---------- profiles (the first one keeps the plain names) ---------- */
    fun profiles(userName: String): List<Profile> = store[shared("profiles")].asList().map { it.asMap() }.filter { it.str("id").isNotEmpty() }.map { m ->
        Profile(m.str("id"), m.str("name"), m.int("color"), m["kids"] == true, m.str("verLang").ifEmpty { "app" },
            (m["allow"] as? Map<*, *>)?.let { a -> Kind.entries.associateWith { k -> a[k.id].asList().map { it.toString() }.toSet() } })
    }.ifEmpty { listOf(Profile("main", userName.ifEmpty { "Me" })) }
    fun saveProfiles(l: List<Profile>) {
        // (fields this version doesn't know stay)
        val old = store[shared("profiles")].asList().map { it.asMap() }.associateBy { it.str("id") }
        store[shared("profiles")] = l.map { p -> LinkedHashMap<Any?, Any?>(old[p.id].orEmpty()).apply {
            put("id", p.id); put("name", p.name); put("color", p.color); put("kids", p.kids); put("verLang", p.language)
            if (p.allow == null) remove("allow") else put("allow", p.allow.entries.associate { it.key.id to it.value.toList() })
        } }
    }
    /** anything else a profile keeps for itself: reminders, channel lists, Home's rows */
    fun own(name: String, value: Any?) { store[own(name)] = value }
    fun ownValue(name: String): Any? = store[own(name)]
    fun useProfile(id: String) { profile = id; store[shared("profile")] = id }

    /* ---------- My List and favourite channels ---------- */
    fun list(): List<String> = store[own("fav")].asList().map { it.asMap().str("key") }.filter { it.isNotEmpty() }
    /** when each was added */
    fun listTimes(): List<Pair<String, Long>> = store[own("fav")].asList().map { it.asMap() }.map { it.str("key") to it.long("t") }
    fun toggle(key: String): Boolean {
        val l = store[own("fav")].asList(); val on = l.none { it.asMap().str("key") == key }
        store[own("fav")] = if (on) listOf(mapOf("key" to key, "t" to now())) + l else l.filter { it.asMap().str("key") != key }
        return on
    }

    /* ---------- history ---------- */
    fun history(): List<Watched> = store[own("hist")].asList().mapNotNull { (it as? Map<*, *>)?.let(::Watched) }
    fun watched(key: String): Watched? = history().firstOrNull { it.key == key }
    fun started(entry: Map<*, *>, position: Double? = null, duration: Double? = null) {
        val key = entry.str("key"); if (key.isEmpty()) return
        val l = history(); val old = l.firstOrNull { it.key == key }?.raw
        val e = LinkedHashMap<Any?, Any?>(); e["pos"] = 0L; e["dur"] = 0L
        old?.let { e.putAll(it) }; e.putAll(entry); e["t"] = now()
        if (position != null && duration != null && duration > 0) { e["pos"] = position; e["dur"] = duration }
        store[own("hist")] = (listOf<Map<*, *>>(e) + l.filter { it.key != key }.map { it.raw }).take(300)
    }
    fun forget(keys: Set<String>) { store[own("hist")] = history().filter { it.key !in keys }.map { it.raw } }
    fun clearHistory() { store[own("hist")] = emptyList<Any>() }

    /** The player's report: what was watched, and how far (milliseconds). */
    fun report(json: String) {
        for (r in Json.parseOrNull(json).asList()) {
            val m = r.asMap(); val h = m["hist"] as? Map<*, *> ?: continue
            if (h.str("k") == "live" || m.num("dur") <= 0) started(h) else started(h, m.num("pos") / 1000, m.num("dur") / 1000)
        }
    }

    /** "Continue watching": what you stopped in, one entry a series, and the next episode after a finished one. */
    fun continueWatching(max: Int = 20): List<Watched> {
        val seen = HashSet<String>(); val out = ArrayList<Watched>(); val all = history(); val keys = all.mapTo(HashSet()) { it.key }
        for (h in all) {
            if (h.kind == "live") continue
            val g = if (h.kind == "ep") "S" + h.seriesId else h.key
            if (g in seen) continue
            if (h.resume > 0) { seen.add(g); out.add(h) }
            else if (h.kind == "ep" && h.finished) {
                val n = h.raw["next"] as? Map<*, *> ?: continue
                if ("ep:" + n.str("id") in keys) continue
                seen.add(g)
                out.add(Watched(mapOf("key" to "ep:" + n.str("id"), "k" to "ep", "id" to n.str("id"), "name" to h.name, "logo" to h.raw["logo"], "ext" to n["ext"], "seriesId" to h.seriesId,
                    "label" to "S${n.int("season")}:E${n.int("num")}", "img" to n["img"], "pos" to 0L, "dur" to 0L, "t" to h.at)))
            }
            if (out.size >= max) break
        }
        return out
    }

    /* ---------- categories: pinned, hidden, locked, and where you were ---------- */
    private fun cats() = store[own("cats")].asMap()
    fun categories(what: String, kind: Kind): List<String> = cats()[what].asMap()[kind.id].asList().map { it.toString() }
    fun setCategory(what: String, kind: Kind, id: String, on: Boolean) = saveCats(what, kind, categories(what, kind).filter { it != id } + if (on) listOf(id) else emptyList())
    fun usedCategory(kind: Kind, id: String) = saveCats("recent", kind, (listOf(id) + categories("recent", kind).filter { it != id }).take(6))
    private fun saveCats(what: String, kind: Kind, l: List<String>) { store[own("cats")] = cats() + (what to cats()[what].asMap() + (kind.id to l)) }
    fun lastCategory(page: String): String = cats()["last"].asMap().str(page)
    fun setLastCategory(page: String, id: String) { store[own("cats")] = cats() + ("last" to cats()["last"].asMap() + (page to id)) }

    /* ---------- titles you hid, and corrections to joined versions ---------- */
    fun hidden(): Set<String> = store[own("hiddenItems")].asList().map { it.toString() }.toSet()
    fun hide(keys: Collection<String>, on: Boolean) { store[own("hiddenItems")] = (if (on) hidden() + keys else hidden() - keys.toSet()).toList() }
    fun split(): Set<String> = store[shared("mergefix")].asMap()["split"].asList().map { it.toString() }.toSet()
    fun join(): Map<String, String> = store[shared("mergefix")].asMap()["join"].asMap().entries.associate { it.key.toString() to it.value.toString() }
    fun splitOff(card: TitleCard) { store[shared("mergefix")] = mapOf("split" to (split() + card.key).toList(), "join" to join() - card.versions.map { it.key }.toSet()) }
    fun joinTo(a: String, b: String) { store[shared("mergefix")] = mapOf("split" to (split() - a).toList(), "join" to join() + (a to b)) }
    fun channelPicks(): Map<String, String> = store[shared("chanpick")].asMap().entries.associate { it.key.toString() to it.value.toString() }
    fun pickChannel(family: String, id: String?) { store[shared("chanpick")] = if (id == null) channelPicks() - family else channelPicks() + (family to id) }

    /* ---------- the parental PIN ---------- */
    val hasPin: Boolean get() = store[shared("pin")] != null
    fun checkPin(p: String) = store[shared("pin")] == pinHash(p)
    /** checks a typed PIN; after five wrong ones there is a wait, longer each time */
    fun tryPin(p: String): Boolean {
        if (pinWait() > 0) return false
        val right = checkPin(p); val n = if (right) 0 else store[shared("pintries")].asMap().int("n") + 1
        store[shared("pintries")] = if (right) null else mapOf("n" to n, "t" to now()); return right
    }
    /** how long until the next try, in milliseconds */
    fun pinWait(): Long {
        val m = store[shared("pintries")].asMap(); val n = m.int("n"); if (n < 5) return 0
        val wait = if (n % 5 != 0) 0L else when (n) { 5 -> 60_000L; 10 -> 5 * 60_000L; else -> 30 * 60_000L }
        return (m.long("t") + wait - now()).coerceIn(0, wait)
    }
    fun setPin(p: String?) { store[shared("pin")] = p?.let(::pinHash) }
    private fun pinHash(p: String) = "h" + Text.hash36("reelbox-pin:$p") + Text.hash36("$p:reelbox")

    /** What the library shows for this profile. [unlocked]: the PIN was typed. */
    fun rules(raw: RawLibrary, profile: Profile, unlocked: Boolean, hevc: Boolean, otherCountries: Set<String> = emptySet(), saveData: Boolean = false): Rules {
        val p = store["prefs"].asMap(); val hide = HashSet<String>(); otherCountries.forEach { hide.add("live:$it") }
        for (k in Kind.entries) {
            categories("hidden", k).forEach { hide.add(k.id + ":" + it) }
            if (hasPin && !unlocked) categories("locked", k).forEach { hide.add(k.id + ":" + it) }
            if (profile.kids) {
                val ok = profile.allow?.let { it[k].orEmpty() }   // the parent's own choice: anything not picked stays out
                val named = raw.categories[k].orEmpty()
                named.filter { if (ok != null) it.id !in ok else !Names.isKidsCategory(it.name) }.forEach { hide.add(k.id + ":" + it.id) }
                // a category without a name can't be known to be for children
                val known = named.mapTo(HashSet()) { it.id }
                (when (k) { Kind.LIVE -> raw.channels; Kind.MOVIE -> raw.movies; Kind.SERIES -> raw.series }).forEach { if (it.cat !in known && (ok == null || it.cat !in ok)) hide.add(k.id + ":" + it.cat) }
            }
        }
        return Rules(hide, hidden(), profile.kids || (hasPin && !unlocked), p.str("merge") != "off", p.str("chanVer").ifEmpty { "auto" }, hevc, channelPicks(),
            profile.language.takeIf { it != "app" } ?: p.str("verLang").ifEmpty { "any" }, p.str("verQuality").ifEmpty { "4k" }.let { if (it == "4k" && saveData) "hd" else it }, split(), join())
    }

    /* ---------- backups: the same file the older app makes ---------- */
    fun backup(account: Account, date: String, passwords: Boolean = false): String {
        val mark = ":$accountId"
        val data = store.all().filter { (k, _) -> !k.startsWith("login") && (k in GENERAL || mark in k) }.mapKeys { it.key.replace(mark, ":{acct}") }
            // the second provider's password isn't written into a file
            .mapValues { (k, v) -> if (k.startsWith("prov2:") && v is Map<*, *> && !passwords) v - "pass" else v } - setOf("pintries:{acct}", "missing:{acct}")
        return Json.write(mapOf("app" to "StreamMe", "v" to 1L, "date" to date, "server" to account.server, "user" to account.user, "data" to data))
    }
    /** How many things were restored; null when it isn't a StreamMe backup. */
    fun restore(text: String): Int? {
        val b = Json.parseOrNull(text).asMap(); val data = b["data"] as? Map<*, *>
        if (b.str("app") != "StreamMe" || data == null) return null
        val ok = data.entries.associate { it.key.toString() to it.value }.filterKeys { it in GENERAL || ":{acct}" in it }
        val p2 = "prov2:{acct}"; val had = store[shared("prov2")].asMap(); val comes = ok[p2] as? Map<*, *>
        val same = comes != null && !comes.has("pass") && comes.str("server") == had.str("server") && comes.str("user") == had.str("user") && had.has("pass")
        // a backup from before 1.3 doesn't say that your own guide was on
        val more = if ("feat" !in ok && ok["xmltvUrls:{acct}"].asList().isNotEmpty()) mapOf("feat" to store["feat"].asMap() + ("xmltv" to true)) else emptyMap()
        store.setAll(more + (if (same) ok + (p2 to comes!! + ("pass" to had["pass"])) else ok).mapKeys { it.key.replace(":{acct}", ":$accountId") })
        profile = store[shared("profile")] as? String ?: "main"
        return ok.size
    }

    companion object { private val GENERAL = setOf("settings", "prefs", "verpref", "feat", "theme")
        /** whose backup it is, and from when; null when it isn't one */
        fun about(text: String): About? { val b = Json.parseOrNull(text).asMap(); return if (b.str("app") != "StreamMe" || b["data"] !is Map<*, *>) null else About(b.str("server"), b.str("user"), b.str("date").take(10)) }
    }
    class About(val server: String, val user: String, val date: String)
}
