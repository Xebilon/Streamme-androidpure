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
    const val VERSION = 1

    fun save(file: File, lib: RawLibrary) {
        val tmp = File(file.path + ".tmp")
        file.parentFile?.mkdirs()
        try {
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 64 * 1024)).use { o ->
                o.writeInt(MAGIC); o.writeInt(VERSION); o.writeBoolean(lib.fromPlaylist); o.writeLong(lib.savedAt)
                for (k in Kind.entries) o.list(lib.categories[k].orEmpty()) { text(it.id); text(it.name) }
                o.list(lib.channels) { c ->
                    text(c.id); text(c.name); text(c.logo); text(c.cat); writeInt(c.number); text(c.url); writeBoolean(c.catchUp); writeInt(c.catchUpDays); text(c.epgId); writeByte(c.source)
                    text(c.tidy.base); writeDouble(c.tidy.picture); writeBoolean(c.tidy.hevc)
                }
                o.list(lib.movies) { title(it) }
                o.list(lib.series) { title(it) }
                o.writeInt(MAGIC)   // the whole file made it
            }
            if (!tmp.renameTo(file)) { file.delete(); if (!tmp.renameTo(file)) throw IOException("Couldn't save") }
        } finally { tmp.delete() }
    }

    /** null when there is none, or it's from another version, or damaged */
    fun load(file: File): RawLibrary? {
        if (!file.exists()) return null
        return try {
            DataInputStream(BufferedInputStream(file.inputStream(), 64 * 1024)).use { i ->
                if (i.readInt() != MAGIC || i.readInt() != VERSION) return null
                val playlist = i.readBoolean(); val at = i.readLong()
                val cats = Kind.entries.associateWith { i.list { Category(text(), text()) } }
                val channels = i.list {
                    val id = text(); val name = text(); val logo = text(); val cat = text(); val n = readInt(); val url = text(); val cu = readBoolean(); val days = readInt(); val epg = text(); val src = readByte().toInt()
                    Channel(id, name, logo, cat, n, url, cu, days, epg, src, ChannelName(text(), readDouble(), readBoolean()))
                }
                val movies = i.list { title(Kind.MOVIE) }; val series = i.list { title(Kind.SERIES) }
                if (i.readInt() != MAGIC) null else RawLibrary(playlist, at, cats, channels, movies, series)
            }
        } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    }

    private fun DataOutputStream.text(s: String) { val b = s.toByteArray(Charsets.UTF_8); writeInt(b.size); write(b) }
    private fun DataInputStream.text(): String {
        val n = readInt(); if (n == 0) return ""
        if (n < 0 || n > 4_000_000) throw IOException("Damaged")
        val b = ByteArray(n); readFully(b); return String(b, Charsets.UTF_8)
    }
    private inline fun <T> DataOutputStream.list(l: List<T>, each: DataOutputStream.(T) -> Unit) { writeInt(l.size); for (x in l) each(x) }
    private inline fun <T> DataInputStream.list(each: DataInputStream.() -> T): List<T> {
        val n = readInt(); if (n < 0 || n > 5_000_000) throw IOException("Damaged")
        val out = ArrayList<T>(minOf(n, 100_000)); repeat(n) { out.add(each()) }; return out
    }

    private fun DataOutputStream.title(t: Title) {
        text(t.id); text(t.fullName); text(t.logo); text(t.cat); text(t.ext); text(t.url); text(t.direct); writeDouble(t.rating); writeLong(t.added); text(t.tmdb); writeBoolean(t.adult)
        text(t.year); text(t.plot); text(t.backdrop); text(t.genre); text(t.cast); text(t.director); writeByte(t.source)
        list(t.episodes) { e -> text(e.id); writeInt(e.season); writeInt(e.number); text(e.title); text(e.ext); text(e.url); text(e.image) }
        val n = t.tidy
        text(n.title); text(n.year); list(n.quality) { text(it) }; list(n.langs) { text(it) }; list(n.extra) { text(it) }; text(n.dub); text(n.sub); text(n.service); writeBoolean(n.cam); writeBoolean(n.musicVideo)
    }
    private fun DataInputStream.title(k: Kind): Title {
        val id = text(); val full = text(); val logo = text(); val cat = text(); val ext = text(); val url = text(); val direct = text(); val rating = readDouble(); val added = readLong(); val tmdb = text(); val adult = readBoolean()
        val year = text(); val plot = text(); val bd = text(); val genre = text(); val cast = text(); val dir = text(); val src = readByte().toInt()
        val eps = list { Episode(text(), readInt(), readInt(), text(), text(), text(), text()) }
        val n = TitleName(text(), text(), list { text() }, list { text() }, list { text() }, text(), text(), text(), readBoolean(), readBoolean())
        return Title(k, id, full, logo, cat, ext, url, direct, rating, added, tmdb, adult, year, plot, bd, genre, cast, dir, src, eps, n)
    }
}
