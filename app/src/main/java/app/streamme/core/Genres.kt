package app.streamme.core

/** The same genre in different languages has one name. */
object Genres {
    // (not \b: that one doesn't see the same letters on every Android version)
    private fun word(s: String) = Regex("(?<![\\p{L}\\p{N}])(?:$s)(?![\\p{L}\\p{N}])")
    private val LIST: List<Pair<String, Regex>> = listOf(
        "Action" to "action|akcija|akcio", "Adventure" to "adventure|aventyr|eventyr|abenteuer|aventure|aventura", "Comedy" to "comed(?:y|ie)|komedi|komodie|komedie|commedia|comedia|humor", "Drama" to "drama|dram",
        "Horror" to "horror|skrack|skrekk|gyser|terror|epouvante", "Thriller" to "thriller|spanning|spænding|suspense", "Crime" to "crime|krim|kriminal|deckare|krimi|policier", "Sci-Fi" to "sci-?fi|science[- ]fiction", "Fantasy" to "fantasy|fantasi|fantastique",
        "Mystery" to "myster(?:y|ies)|mysteri\\w*", "History" to "history|historical|histori\\w*", "Romance" to "romance|romantik|romantisk|romantic|romantique", "Family" to "family|familj|familie|famille|familia",
        "Kids" to "kids|children|barn|børn|kinder|enfants|ninos|cartoons?|tecknat", "Animation" to "animat\\w*|animerad|anime", "Documentary" to "documentar\\w*|dokument\\w*|docs?", "War" to "war|krig|krieg|guerre", "Western" to "western",
        "Music" to "music|musik|musical", "Christmas" to "christmas|jul|xmas|weihnacht\\w*|noel").map { (n, r) -> n to word(r) }
    val NAMES: List<String> = LIST.map { it.first }

    fun find(text: String): String { val s = Text.norm(text); return LIST.firstOrNull { it.second.containsMatchIn(s) }?.first.orEmpty() }
    /** every genre in it: "romantic comedy" is two */
    fun all(text: String): List<String> { val s = Text.norm(text); return LIST.filter { it.second.containsMatchIn(s) }.map { it.first } }
    fun of(value: Any?): List<String> = Text.genres(value).map { g -> find(g).ifEmpty { g.replaceFirstChar { it.uppercase() } } }.distinct()
}
