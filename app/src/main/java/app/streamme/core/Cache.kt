package app.streamme.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * The library, saved on the device in a compact form with the names already worked out: that is the slow part of
 * opening a big library on a TV box.
 */
object Cache {
    private const val MAGIC = 0x534D4C42
    /** goes up when the format, or how names are read, changes: an older file is then left alone and downloaded again */
    const val VERSION = 2

    fun save(file: File, lib: RawLibrary) {
        val tmp = File(file.path + ".tmp")
        file.parentFile?.mkdirs()
        try {
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 64 * 1024)).use { o ->
                o.writeInt(MAGIC); o.writeInt(VERSION); o.writeBoolean(lib.fromPlaylist); o.writeLong(lib.savedAt)
                for (k in Kind.entries) o.list(lib.categories[k].orEmpty()) { text(it.id); text(it.name) }
                for (c in lib.channels) { o.writeByte(1); o.channel(c) }; o.writeByte(0)
                for (t in lib.movies) { o.writeByte(1); o.title(t) }; o.writeByte(0)
                for (t in lib.series) { o.writeByte(1); o.title(t) }; o.writeByte(0)
                o.writeInt(MAGIC)   // the whole file made it
            }
            replace(tmp, file)
        } finally { tmp.delete() }
    }
    private fun replace(tmp: File, file: File) { if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw IOException("Couldn't save") } }

    /**
     * A new library written one item at a time, so an update never has to hold a second library in memory. Each kind goes to
     * a file of its own; [finish] puts them together.
     */
    class Writer(private val file: File) {
        inner class Part(name: String) {
            internal val at = File(file.path + ".$name")
            private var out = start(); var size = 0; private set
            private fun start(): DataOutputStream { at.parentFile?.mkdirs(); return DataOutputStream(BufferedOutputStream(at.outputStream(), 64 * 1024)) }
            fun add(c: Channel) { out.writeByte(1); out.channel(c); size++ }
            fun add(t: Title) { out.writeByte(1); out.title(t); size++ }
            fun again() { out.close(); size = 0; out = start() }
            internal fun close() = out.close()
        }
        val live = Part("l"); val movies = Part("m"); val series = Part("s")
        private val parts = listOf(live, movies, series)
        fun finish(savedAt: Long, categories: Map<Kind, List<Category>>) {
            val tmp = File(file.path + ".tmp"); parts.forEach { it.close() }
            BufferedOutputStream(tmp.outputStream(), 64 * 1024).use { b ->
                val o = DataOutputStream(b)
                o.writeInt(MAGIC); o.writeInt(VERSION); o.writeBoolean(false); o.writeLong(savedAt)
                for (k in Kind.entries) o.list(categories[k].orEmpty()) { text(it.id); text(it.name) }
                for (p in parts) { p.at.inputStream().use { it.copyTo(o, 64 * 1024) }; o.writeByte(0) }
                o.writeInt(MAGIC); o.flush()
            }
            replace(tmp, file)
        }
        fun clean() { for (p in parts) { try { p.close() } catch (_: IOException) {}; p.at.delete() }; File(file.path + ".tmp").delete() }
    }

    /** when the saved library came, without reading it all; 0 when there is none */
    fun savedAt(file: File): Long = try { DataInputStream(file.inputStream()).use { i -> if (i.readInt() != MAGIC || i.readInt() != VERSION) 0 else { i.readBoolean(); i.readLong() } } } catch (_: IOException) { 0 }

    /** null when there is none, or it's from another version, or damaged */
    fun load(file: File): RawLibrary? {
        if (!file.exists()) return null
        return try {
            In(BufferedInputStream(file.inputStream(), 64 * 1024)).use { i ->
                if (i.readInt() != MAGIC || i.readInt() != VERSION) return null
                val playlist = i.readBoolean(); val at = i.readLong()
                val cats = Kind.entries.associateWith { i.list { Category(text(), text()) } }
                val channels = i.items {
                    val id = text(); val name = text(); val logo = text(); val cat = short(); val n = readInt(); val url = text(); val cu = readBoolean(); val days = readInt(); val epg = text(); val src = readByte().toInt()
                    Channel(id, name, logo, cat, n, url, cu, days, epg, src, ChannelName(text(), readDouble(), readBoolean()))
                }
                val movies = i.items { title(Kind.MOVIE) }; val series = i.items { title(Kind.SERIES) }
                if (i.readInt() != MAGIC) null else RawLibrary(playlist, at, cats, channels, movies, series)
            }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }

    /** Years, categories and the like are the same few words over and over: each is kept once, not with every title. */
    private class In(i: java.io.InputStream) : DataInputStream(i) {
        private val words = HashMap<String, String>(); private val lists = HashMap<List<String>, List<String>>()
        fun one(s: String): String = if (s.length > 40) s else words[s] ?: s.also { if (words.size < 20_000) words[s] = s }
        fun one(l: List<String>): List<String> = if (l.isEmpty()) emptyList() else lists[l] ?: l.also { if (lists.size < 5_000) lists[l] = l }
    }
    private fun In.short(): String = one(text())
    private fun In.shorts(): List<String> = one(list { short() })
    private fun DataOutputStream.text(s: String) { val b = s.toByteArray(Charsets.UTF_8); writeInt(b.size); write(b) }
    private fun DataInputStream.text(): String {
        val n = readInt(); if (n == 0) return ""
        if (n < 0 || n > 4_000_000) throw IOException("Damaged")
        val b = ByteArray(n); readFully(b); return String(b, Charsets.UTF_8)
    }
    private inline fun <T> DataOutputStream.list(l: List<T>, each: DataOutputStream.(T) -> Unit) { writeInt(l.size); for (x in l) each(x) }
    private inline fun <T> In.list(each: In.() -> T): List<T> {
        val n = readInt(); if (n < 0 || n > 5_000_000) throw IOException("Damaged")
        if (n == 0) return emptyList()
        val out = ArrayList<T>(minOf(n, 100_000)); repeat(n) { out.add(each()) }; return out
    }

    private inline fun <T> In.items(each: In.() -> T): List<T> {
        val out = ArrayList<T>(); while (true) { when (readByte().toInt()) { 0 -> return out; 1 -> out.add(each()); else -> throw IOException("Damaged") } }
    }

    private fun DataOutputStream.channel(c: Channel) {
        text(c.id); text(c.name); text(c.logo); text(c.cat); writeInt(c.number); text(c.url); writeBoolean(c.catchUp); writeInt(c.catchUpDays); text(c.epgId); writeByte(c.source)
        text(c.tidy.base); writeDouble(c.tidy.picture); writeBoolean(c.tidy.hevc)
    }
    private fun DataOutputStream.title(t: Title) {
        text(t.id); text(t.fullName); text(t.logo); text(t.cat); text(t.ext); text(t.url); text(t.direct); writeDouble(t.rating); writeLong(t.added); text(t.tmdb); writeBoolean(t.adult)
        text(t.year); text(t.plot); text(t.backdrop); text(t.genre); text(t.cast); text(t.director); writeByte(t.source)
        list(t.episodes) { e -> text(e.id); writeInt(e.season); writeInt(e.number); text(e.title); text(e.ext); text(e.url); text(e.image) }
        val n = t.tidy
        text(n.title); text(n.year); list(n.quality) { text(it) }; list(n.langs) { text(it) }; list(n.extra) { text(it) }; text(n.dub); text(n.sub); text(n.service); writeBoolean(n.cam); writeBoolean(n.musicVideo)
    }
    private fun In.title(k: Kind): Title {
        val id = text(); val full = text(); val logo = text(); val cat = short(); val ext = short(); val url = text(); val direct = text(); val rating = readDouble(); val added = readLong(); val tmdb = text(); val adult = readBoolean()
        val year = short(); val plot = text(); val bd = text(); val genre = short(); val cast = text(); val dir = text(); val src = readByte().toInt()
        val eps = list { Episode(text(), readInt(), readInt(), text(), text(), text(), text()) }
        val n = TitleName(text().let { if (it == full) full else it }, short(), shorts(), shorts(), shorts(), short(), short(), short(), readBoolean(), readBoolean())
        // (version 1.1 didn't read the year in "Title - 2019")
        return Title(k, id, full, logo, cat, ext, url, direct, rating, added, tmdb, adult, year, plot, bd, genre, cast, dir, src, eps, if (n.year.isEmpty() && Names.dashYear(n.title)) null else n)
    }
}
