package app.streamme.core

enum class Kind(val id: String) { LIVE("live"), MOVIE("movie"), SERIES("series") }

data class Category(val id: String, val name: String)

/** Something in the library. [key] ("movie:123") is how lists and history point to it. */
sealed interface Item {
    val kind: Kind
    val id: String
    val name: String
    val logo: String
    val cat: String
    /** 1 = your provider, 2 = the backup provider */
    val source: Int
    /** what the search looks through: lower case, without accents */
    val search: String
    val key: String
}

class Channel(
    override val id: String,
    override val name: String,
    override val logo: String = "",
    override val cat: String = "",
    val number: Int = 0,
    /** a playlist's own address; empty when it's made from the account */
    val url: String = "",
    val catchUp: Boolean = false,
    val catchUpDays: Int = 0,
    val epgId: String = "",
    override val source: Int = 1,
    parsed: ChannelName? = null,
) : Item {
    override val kind get() = Kind.LIVE
    override val key: String = "live:" + id
    /** the name without quality words, the picture's size and whether it's HEVC: which channels are the same one */
    val tidy: ChannelName = parsed ?: Names.channel(name)
    override val search: String = Text.norm(name)
    /** a heading between channels ("##### SPORT #####"), not a channel */
    val isHeading: Boolean = Names.isHeading(name)
}

/** A film or a series. */
class Title(
    override val kind: Kind,
    override val id: String,
    /** the provider's own name for it, always kept */
    val fullName: String,
    override val logo: String = "",
    override val cat: String = "",
    val ext: String = "",
    val url: String = "",
    /** a second address some providers give */
    val direct: String = "",
    val rating: Double = 0.0,
    val added: Long = 0,
    val tmdb: String = "",
    val adult: Boolean = false,
    year: String = "",
    val plot: String = "",
    val backdrop: String = "",
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    override val source: Int = 1,
    /** a playlist's episodes; an account's are asked for when the series opens */
    val episodes: List<Episode> = emptyList(),
    parsed: TitleName? = null,
) : Item {
    override val key: String = kind.id + ":" + id   // (kept: it's asked for again and again)
    val tidy: TitleName = parsed ?: Names.title(fullName)
    override val name: String get() = tidy.title
    val year: String = year.ifEmpty { tidy.year }
    override val search: String = Text.norm(buildString {
        append(tidy.title).append(' ').append(fullName)
        if (cast.isNotEmpty()) append(' ').append(cast)
        if (director.isNotEmpty()) append(' ').append(director)
    })
}

class Episode(
    val id: String, val season: Int, val number: Int, val title: String, val ext: String,
    val url: String = "", val image: String = "", val plot: String = "", val duration: String = "",
) {
    val key: String get() = "ep:$id"
    val label: String get() = "S$season:E$number"
}

/** What the provider sent, before anything is hidden or joined. */
class RawLibrary(
    val fromPlaylist: Boolean,
    val savedAt: Long,
    val categories: Map<Kind, List<Category>>,
    val channels: List<Channel>,
    val movies: List<Title>,
    val series: List<Title>,
) {
    val size: Int get() = channels.size + movies.size + series.size
}
