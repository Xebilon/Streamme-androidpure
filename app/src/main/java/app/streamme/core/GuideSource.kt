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

    /** what's known now, without asking */
    fun known(channelId: String): List<Programme> {
        for (id in library().guideSources(channelId, worked[channelId])) {
            val l = Guide.merge(short[id]?.list.orEmpty(), full[id]?.list.orEmpty()); if (l.isNotEmpty()) return l
        }
        return emptyList()
    }
    suspend fun upcoming(channelId: String, limit: Int = 4): List<Programme> = first(channelId, library().guideSources(channelId, worked[channelId])) { id -> ask(short, "s", id, limit, 20 * 60_000L, shortGate) { api.shortGuide(id, limit) } }
    suspend fun day(channelId: String): List<Programme> = first(channelId, library().guideSources(channelId, worked[channelId]).take(3)) { id -> ask(full, "f", id, 0, 30 * 60_000L, fullGate) { api.fullGuide(id) } }

    private suspend fun first(channelId: String, ids: List<String>, get: suspend (String) -> List<Programme>): List<Programme> {
        if (library().raw.fromPlaylist) return emptyList()
        for (id in ids) if (!Backup.isBackup(id)) { val l = get(id); if (l.isNotEmpty()) { worked[channelId] = id; return l } }
        return emptyList()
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
