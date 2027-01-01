package app.streamme.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Asks for programmes a few channels at a time and remembers them for a while. A row that scrolls away cancels its
 * question, so what's on screen comes first. When a channel has no guide of its own, its other versions are asked.
 */
class GuideSource(private val api: Api, private val library: () -> Library, private val now: () -> Long) {
    private class Entry(val at: Long, val limit: Int, val list: List<Programme>)
    private val short = ConcurrentHashMap<String, Entry>(); private val full = ConcurrentHashMap<String, Entry>()
    private val worked = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val shortGate = Semaphore(3); private val fullGate = Semaphore(2)

    /** your own guide, and the channels you chose it for: those use it even when the provider has a guide */
    @Volatile var own: OwnGuide? = null
    @Volatile var picks: Map<String, String> = emptyMap()
    private fun ofOwn(channelId: String): List<Programme> = own?.let { g -> (picks[channelId] ?: g.map[channelId])?.let { g.programmes[it] } }.orEmpty()
    private fun forced(channelId: String) = own != null && channelId in picks

    /** a list that ended hours ago is no guide: some providers go on sending one */
    private fun goesOn(l: List<Programme>) = now().let { at -> l.any { it.end > at } }
    /** what the provider has is over: your own guide goes on from there */
    private fun goOn(old: List<Programme>, channelId: String): List<Programme> { val o = ofOwn(channelId); val until = old.maxOfOrNull { it.end } ?: return o; return old + o.filter { it.start >= until } }

    /** what's known now, without asking */
    fun known(channelId: String): List<Programme> {
        if (forced(channelId)) return ofOwn(channelId)
        var old = emptyList<Programme>()
        for (id in library().guideSources(channelId, worked[channelId])) {
            val l = Guide.merge(short[id]?.list.orEmpty(), full[id]?.list.orEmpty()); if (goesOn(l)) return l; if (old.isEmpty()) old = l
        }
        return goOn(old, channelId)
    }
    /** whether this very channel has listings of its own at the provider: null until it's been asked */
    fun hasOwn(channelId: String): Boolean? = (short[channelId] ?: full[channelId])?.list?.isNotEmpty()
    suspend fun check(channelId: String): Boolean { if (!Backup.isBackup(channelId) && !library().raw.fromPlaylist) ask(short, "s", channelId, 4, 20 * 60_000L, shortGate) { api.shortGuide(channelId, 4) }; return hasOwn(channelId) == true }
    /** What's on and next. Some providers answer this with nothing, or with old programmes, but do have the whole day: with [look] that is asked for too. */
    suspend fun upcoming(channelId: String, limit: Int = 4, look: Boolean = limit <= 4): List<Programme> {
        val ids = library().guideSources(channelId, worked[channelId])
        val l = first(channelId, ids) { id -> ask(short, "s", id, limit, 20 * 60_000L, shortGate) { api.shortGuide(id, limit) } }
        if (!look || goesOn(l) || forced(channelId) || library().raw.fromPlaylist || ids.none { (library().item("live:$it") as? Channel)?.epgId?.isNotEmpty() == true }) return l
        return day(channelId).ifEmpty { l }
    }
    suspend fun day(channelId: String): List<Programme> = first(channelId, library().guideSources(channelId, worked[channelId]).take(3)) { id -> ask(full, "f", id, 0, 30 * 60_000L, fullGate) { api.fullGuide(id) } }

    private suspend fun first(channelId: String, ids: List<String>, get: suspend (String) -> List<Programme>): List<Programme> {
        if (forced(channelId) || library().raw.fromPlaylist) return ofOwn(channelId)
        var old = emptyList<Programme>()
        for (id in ids) if (!Backup.isBackup(id)) { val l = get(id); if (goesOn(l)) { worked[channelId] = id; return l }; if (old.isEmpty()) old = l }
        return goOn(old, channelId)
    }

    private suspend fun ask(cache: ConcurrentHashMap<String, Entry>, tag: String, id: String, limit: Int, keepMs: Long, gate: Semaphore, load: suspend () -> List<Programme>): List<Programme> {
        fun fresh() = cache[id]?.takeIf { it.limit >= limit && now() - it.at < keepMs }
        fresh()?.let { return it.list }
        return locks.getOrPut(tag + id) { Mutex() }.withLock {
            fresh()?.list ?: gate.withPermit {
                try { load().also { cache[id] = Entry(now(), limit, it) } }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
        }
    }
    fun clear() { short.clear(); full.clear(); worked.clear() }
}
