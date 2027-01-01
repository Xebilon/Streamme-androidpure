package app.streamme.core

import java.util.Calendar
import java.util.Locale

/** A film's or series' name, taken apart: "SE-4K - Dune (2021) (Svensk Text)" */
class TitleName(
    val title: String, val year: String = "", val quality: List<String> = emptyList(), val langs: List<String> = emptyList(),
    val extra: List<String> = emptyList(), val dub: String = "", val sub: String = "", val service: String = "",
    val cam: Boolean = false, val musicVideo: Boolean = false,
)

/** A channel's name without its quality ("SWE| TV 6 HD" -> "swe tv 6"), so its versions can be joined. */
class ChannelName(val base: String, val picture: Double, val hevc: Boolean)

/**
 * Works with any provider: names are tidied with general rules, and the full original name is always kept.
 */
object Names {
    private val I = RegexOption.IGNORE_CASE

    private val QUALITY = listOf(
        Regex("\\b(4k|uhd|2160p)\\b", I) to "4K", Regex("\\b(1080p|fhd|full ?hd)\\b", I) to "FHD", Regex("\\b(720p)\\b", I) to "HD",
        Regex("\\bhdr(10\\+?)?\\b|\\bdolby ?vision\\b|\\bdv\\b", I) to "HDR", Regex("\\b3d\\b", I) to "3D")
    private val TAG = Regex("^(4k|uhd|2160p|1080p|720p|480p|fhd|full ?hd|hd|sd|hq|hdr|hdr10\\+?|dv|dolby ?vision|hevc|h\\.?26[45]|x26[45]|3d|imax|multi(?:[- ]?(?:sub|subs|audio|lang))?|multisub|dual(?:[- ]?audio)?|subbed|dubbed|sub|subs|dub|vostfr|vost|extended|remastered|uncut|directors? ?cut|theatrical|nordic|cam|ts|web(?:-?dl|rip)?|blu-?ray|bdrip|dvdrip|only|eng-?sub|[a-z]{2}(?:[-/+][a-z]{2})*)$", I)
    private val LANGS = "SE SV EN UK GB US DE FR ES IT NL NO DK DA FI PL PT BR RU TR AR GR EL HU CZ CS RO HR SR BG UA JP JA KR KO CN ZH HI FA IS EE LT LV SK SL AL SQ MK BA LAT LATAM ESP MX CA AU IE BE CH AT HE TH VN VI ID KU SO".split(' ').toSet()
    private val LANG_WORDS = mapOf("swedish" to "SV", "svensk" to "SV", "svenska" to "SV", "english" to "EN", "french" to "FR", "italian" to "IT", "spanish" to "ES", "german" to "DE", "japanese" to "JA", "korean" to "KO", "hindi" to "HI", "portuguese" to "PT", "danish" to "DA", "norwegian" to "NO", "finnish" to "FI", "turkish" to "TR", "chinese" to "ZH", "arabic" to "AR", "russian" to "RU", "polish" to "PL", "dutch" to "NL", "persian" to "FA", "thai" to "TH")
    private val SERVICES = mapOf("NF" to "Netflix", "NETFLIX" to "Netflix", "D+" to "Disney+", "DSNP" to "Disney+", "A+" to "Apple TV+", "ATVP" to "Apple TV+", "HBO" to "HBO Max", "HMAX" to "HBO Max", "AMZ" to "Prime Video", "PRIME" to "Prime Video", "P+" to "Paramount+", "SKY" to "SkyShowtime", "VIAPLAY" to "Viaplay")
    private val NORDIC = setOf("SC", "SCA", "NORDIC", "NRD")
    private val maxYear = Calendar.getInstance().get(Calendar.YEAR) + 2
    private fun isYear(y: String) = y.length == 4 && y.all { it in '0'..'9' } && (y.startsWith("19") || y.startsWith("20")) && y.toInt() <= maxYear

    /*
     * Patterns are slow on Android, and a big library has a hundred thousand names. So each pattern below runs only when
     * a quick look says it could fit; the answers stay the same.
     */
    /** could one of these words start somewhere in the text? */
    private fun may(s: String, words: Array<String>): Boolean {
        for (i in s.indices) {
            val c = s[i]
            if (i > 0) { val p = s[i - 1]; if (p in 'a'..'z' || p in 'A'..'Z' || p in '0'..'9') continue }
            for (w in words) if (c.equals(w[0], true) && s.regionMatches(i, w, 0, w.length, true)) return true
        }
        return false
    }
    private fun has(s: String, part: String) = s.contains(part, true)
    private val QUALITY_HINTS = arrayOf("4k", "uhd", "2160p", "1080p", "fhd", "full", "720p", "hdr", "dolby", "dv", "3d")
    private val INSIDE_HINTS = arrayOf("4k", "uhd", "2160p", "1080p", "fhd", "hdr")
    private fun firstAt(s: String): Int { for (i in s.indices) if (!Text.isSpace(s[i])) return i; return -1 }
    private fun lastAt(s: String): Int { for (i in s.indices.reversed()) if (!Text.isSpace(s[i])) return i; return -1 }
    private fun isMark(c: Char) = c == '-' || c == '–' || c == '|' || c == ':'
    private fun bracketFront(s: String): MatchResult? = firstAt(s).let { if (it >= 0 && (s[it] == '[' || s[it] == '|' || s[it] == '(')) BRACKET_FRONT.find(s) else null }
    /** "EN - ", "SE-4K - ", "En: ": short, and a mark right after it */
    private fun codeFront(s: String): MatchResult? {
        var i = firstAt(s); if (i < 0) return null
        fun code(c: Char) = c in 'A'..'Z' || c in '0'..'9' || c == '+'
        if (!code(s[i])) return null
        val from = i; var mark = false; i++
        while (i < s.length && (code(s[i]) || s[i] == '-' || s[i] == '/' || i == from + 1 && s[i] in 'a'..'z')) { if (s[i] == '-') mark = true; i++ }
        while (i < s.length && Text.isSpace(s[i])) i++
        return if (mark || i < s.length && isMark(s[i])) CODE_FRONT.find(s) else null
    }
    /** "Dune (2021) …": the text before the year, the year, and what comes after */
    private fun yearInBrackets(s: String): Triple<String, String, String>? {
        var i = s.indexOf('('); if (i < 0) return null
        while (i >= 0) {
            if (i + 4 < s.length && (1..4).all { s[i + it] in '0'..'9' }) {
                val plain = i > 0 && i + 5 < s.length && s[i + 5] == ')' && s.none { it == '\n' || it == '\r' || it.code >= 128 && Text.isSpace(it) }
                if (!plain) return YEAR_BRACKET.find(s)?.groupValues?.let { Triple(it[1], it[2], it[3]) }
                var e = i; while (e > 0 && Text.isSpace(s[e - 1])) e--
                if (e > 0) return Triple(s.substring(0, e), s.substring(i + 1, i + 5), s.substring(i + 6))
            }
            i = s.indexOf('(', i + 1)
        }
        return null
    }
    /** "Title - 2019" ("Blade Runner 2049" has no dash, and is a title) */
    fun dashYear(s: String): Boolean {
        val n = s.length; if (n < 8 || !isYear(s.substring(n - 4))) return false
        var i = n - 5; if (!Text.isSpace(s[i])) return false; while (i > 0 && Text.isSpace(s[i])) i--
        return i > 1 && (s[i] == '-' || s[i] == '\u2013') && Text.isSpace(s[i - 1]) && Text.hasLetters(s.substring(0, i))
    }
    private fun mayBareYear(s: String): Boolean { for (i in 1 until s.length - 3) if (s[i] in '1'..'2' && Text.isSpace(s[i - 1]) && (1..3).all { s[i + it] in '0'..'9' }) return true; return false }
    private val PLAIN_TAGS = ("4k uhd 2160p 1080p 720p 480p fhd fullhd hd sd hq hdr hdr10 dv dolbyvision hevc h264 h265 x264 x265 3d imax multi multisub multisubs multiaudio multilang dual dualaudio " +
        "subbed dubbed sub subs dub vostfr vost extended remastered uncut directorcut directorscut theatrical nordic cam ts web webdl webrip bluray bdrip dvdrip only engsub").split(' ').toSet()
    /** could the last word be a label ("4K", "SE", "MULTI-SUB"), or a year after one? */
    private fun mayEndWithLabel(s: String, sawTag: Boolean): Boolean {
        val z = lastAt(s); if (z < 0) return false
        var a = z; var plain = true
        while (a >= 0) { val c = s[a]; if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') a-- else if (c == '+' || c == '.' || c == '-') { plain = false; a-- } else break }
        if (!plain) return true
        val w = s.substring(a + 1, z + 1)
        if (w.length < 2 || w.length > 12) return false
        if (sawTag && isYear(w)) return true
        if (w.length == 2 && w.all { it in 'A'..'Z' }) return true
        return w.lowercase(Locale.ROOT) in PLAIN_TAGS
    }

    fun quality(s: String): List<String> {
        if (!may(s, QUALITY_HINTS)) return emptyList()
        val out = QUALITY.filter { it.first.containsMatchIn(s) }.map { it.second }
        return when { "4K" in out -> out.filter { it != "FHD" && it != "HD" }; "FHD" in out -> out.filter { it != "HD" }; else -> out }
    }

    private val UNDERSCORES = Regex("_+")
    private val DOTS = Regex("\\.(?=\\w)")
    private val DOT_WORD = Regex("\\.\\w")
    private val BRACKET_FRONT = Regex("^\\s*[\\[|(]\\s*([A-Za-z0-9+/ -]{1,14}?)\\s*[\\]|)]\\s*(?:[-–:|]\\s*)?(.+)$")
    private val CODE_FRONT = Regex("^\\s*([A-Z0-9+]{1,6}(?:[-/][A-Z0-9+]{1,6}){0,2}|[A-Z][a-z])\\s*[-–:|]\\s*(.+)$")
    private val IMAX = Regex("^imax\\s+", I)
    private val YEAR_BRACKET = Regex("^(.*?\\S)\\s*\\(([0-9]{4})(?:\\s*-\\s*(?:[0-9]{4}|\\s*))?\\)(.*)$")
    private val YEAR_BARE = Regex("^(.*?\\S)\\s+([0-9]{4})((?:\\s*\\(.*|\\s+[A-Z0-9][A-Z0-9 ,.&'-]*)?)$")
    private val SPLIT_FRONT = Regex("[\\s-]+")
    private val SV_DUB = Regex("svenskt?\\s*tal|swedish\\s*(dub|audio|speech)", I)
    private val SV_SUB = Regex("svensk\\s*text|swe-?sub|swedish\\s*sub", I)
    private val ENG_SUB = Regex("\\b([a-z]+)\\s+(eng|en)-?\\s*sub", I)
    private val ONLY = Regex("\\b([a-z]+)\\s+only\\b", I)
    private val MULTI_SUB = Regex("\\bmulti[- ]?sub|\\bmultisub\\b", I)
    private val MULTI = Regex("\\bmulti\\b", I)
    private val DUB = Regex("\\b(dub|dubbed)\\b", I)
    private val BRACKETS = Regex("[\\[(]([^\\])]{1,40})[\\])]")
    private val COUNTRY = Regex("^[A-Z]{2}$")
    private val WORDS = Regex("[\\s,/|+]+")
    private val NOTE = Regex("svensk|swedish|eng-?sub|only|multi|dub|sub", I)
    private val MARK = Regex("^(4k|uhd|fhd|hd|hdr|3d|imax|cam)$", I)
    private val MARK_AFTER = Regex("^(4k|uhd|fhd|hdr|imax|3d)$", I)
    private val QUALITY_INSIDE = Regex("\\s+\\b(4k|uhd|2160p|1080p|fhd|hdr10\\+?|hdr)\\b(?=\\s|$)", I)
    private val LAST_WORD = Regex("^(.*?\\S)\\s*(?:[-–|:]\\s*)?\\b([A-Za-z0-9+.-]{2,12})\\s*$")
    private val LABELISH = Regex("[0-9]|^(multi|sub|dub|hdr|hevc)", I)
    private val SHORT_CAPS = Regex("^[A-Z]{2,3}$")
    private val KNOWN_CAPS = Regex("^(HD|SD|HQ|DV|UHD|FHD|HDR|CAM|SUB|DUB|WEB|IMAX|TS)$")
    private val TAIL = Regex("\\s*[-–|:]+\\s*$")
    private val HEAD = Regex("^\\s*[-–|:]+\\s*")
    private val ANY_YEAR = Regex("\\b(19|20)[0-9]{2}\\b")
    private val EXTRA = Regex("^(multi|multi-sub|dub|imax)$", I)
    private val SPACE = Regex("\\s")

    fun title(raw: String): TitleName {
        val full = raw.trim()
        var s = Text.squeeze(if ('_' in full) UNDERSCORES.replace(full, " ") else full)
        if ('.' in s && !SPACE.containsMatchIn(s) && DOT_WORD.containsMatchIn(s)) s = DOTS.replace(s, " ")   // "Monsters.Vs.Aliens"
        val tags = ArrayList<String>()
        var service = ""; var cam = false; var mv = false; var dub = ""; var sub = ""; var year = ""

        fun take(t: String) {
            val u = t.uppercase(Locale.ROOT)
            when {
                u == "MV" -> mv = true
                u == "CAM" || u == "SD/CAM" || u == "TS" -> cam = true
                u in SERVICES -> service = SERVICES.getValue(u)
                u in NORDIC -> tags.add("NORDIC")
                else -> tags.add(u)
            }
        }
        // what stands in front: "EN - ", "|EN| ", "[SE]", "SE-4K - ", "4K-SC - ", "D+ - ", "[MV][4K]", "SD/CAM - "
        for (i in 0 until 4) {
            val m = bracketFront(s) ?: codeFront(s) ?: break
            if (!Text.hasLetters(m.groupValues[2])) break
            for (t in m.groupValues[1].split(SPLIT_FRONT)) if (t.isNotEmpty()) {
                if (t.equals("SD/CAM", true)) take("CAM") else t.split('/').forEach { take(it) }
            }
            s = m.groupValues[2]
        }
        if (s.startsWith("imax", true) && IMAX.containsMatchIn(s)) { tags.add("IMAX"); s = IMAX.replace(s, "") }

        // a year in brackets ends the title; everything after it is extra information ("(MULTI) PAUL NEWMAN")
        var after = ""
        val ym = yearInBrackets(s)
        if (ym != null && isYear(ym.second)) { year = ym.second; after = ym.third; s = ym.first }
        else if (mayBareYear(s)) {
            val bm = YEAR_BARE.find(s)   // "Zootopia 2 2025 (Svensk Text)", "Title 2022 4K HDR"
            if (bm != null && isYear(bm.groupValues[2]) && bm.groupValues[3].isNotBlank()) { year = bm.groupValues[2]; after = bm.groupValues[3]; s = bm.groupValues[1] }
            else if (dashYear(s)) { year = s.takeLast(4); s = s.dropLast(4).trimEnd().dropLast(1).trimEnd() }
        }
        fun note(txt: String) {
            val aSub = has(txt, "sub")
            if (has(txt, "sv") || has(txt, "sw")) { if (SV_DUB.containsMatchIn(txt)) dub = "SV"; if (SV_SUB.containsMatchIn(txt)) sub = "SV" }
            if (aSub) ENG_SUB.find(txt)?.let { m -> LANG_WORDS[m.groupValues[1].lowercase(Locale.ROOT)]?.let { tags.add(it); if (sub.isEmpty()) sub = "EN" } }
            if (has(txt, "only")) ONLY.find(txt)?.let { m -> LANG_WORDS[m.groupValues[1].lowercase(Locale.ROOT)]?.let { tags.add(it) } }
            if (has(txt, "multi")) { if (MULTI_SUB.containsMatchIn(txt)) tags.add("MULTI-SUB") else if (MULTI.containsMatchIn(txt)) tags.add("MULTI") }
            if (has(txt, "dub") && DUB.containsMatchIn(txt) && dub.isEmpty()) tags.add("DUB")
        }
        // brackets: "(Svenskt Tal)", "[4K]", "(FHD)", "(ITALIAN ENG-SUB)"; "(US)" stays part of the name
        fun brackets(txt: String, keepCountry: Boolean): String = if ('(' !in txt && '[' !in txt) txt else BRACKETS.replace(txt) { m ->
            val t = m.groupValues[1].trim()
            if (isYear(t) && year.isEmpty()) { year = t; return@replace " " }
            if (keepCountry && m.value[0] == '(' && COUNTRY.matches(t)) return@replace m.value
            val words = t.split(WORDS)
            if (NOTE.containsMatchIn(t) || words.all { TAG.matches(it) || it.lowercase(Locale.ROOT) in LANG_WORDS }) {
                note(t)
                words.forEach { if (MARK.matches(it)) tags.add(it.uppercase(Locale.ROOT)) }
                " "
            } else m.value
        }
        s = brackets(s, true)
        if (after.isNotBlank()) {
            after = brackets(after, false)
            note(after)
            after.split(SPACE).forEach { if (MARK_AFTER.matches(it)) tags.add(it.uppercase(Locale.ROOT)) }
        }
        // quality words inside the title: "Dune 4K", "The Running Man FHD"
        if (may(s, INSIDE_HINTS)) s = QUALITY_INSIDE.replace(s) { tags.add(it.groupValues[1].uppercase(Locale.ROOT)); "" }
        // labels at the end, without a year: "Dune - 4K", "Movie HDR MULTI-SUB"
        var sawTag = false
        for (i in 0 until 6) {
            if (!mayEndWithLabel(s, sawTag)) break
            val m = LAST_WORD.find(s) ?: break
            val front = m.groupValues[1]; val w = m.groupValues[2]
            if (front.length < 2) break
            if (isYear(w) && year.isEmpty() && sawTag && Text.letters(front) > 1) { year = w; s = front; continue }
            if (TAG.matches(w) && !(w.length == 4 && w.all { it in '0'..'9' }) && (w == w.uppercase(Locale.ROOT) || LABELISH.containsMatchIn(w)) &&
                (!SHORT_CAPS.matches(w) || w in LANGS || KNOWN_CAPS.matches(w))) { take(w); s = front; sawTag = true; continue }
            break
        }
        if ('.' in s && !SPACE.containsMatchIn(s.trim()) && DOT_WORD.containsMatchIn(s)) s = DOTS.replace(s, " ")
        lastAt(s).let { if (it >= 0 && isMark(s[it])) s = TAIL.replace(s, "") }; firstAt(s).let { if (it >= 0 && isMark(s[it])) s = HEAD.replace(s, "") }
        var title = Text.squeeze(s).trim()
        if (!Text.hasLetters(title)) title = full
        return TitleName(
            title, year, if (tags.isEmpty() && !may(full, QUALITY_HINTS)) emptyList() else quality(tags.joinToString(" ") + " " + ANY_YEAR.replace(full, "")),
            if (tags.isEmpty()) emptyList() else tags.map { if (it == "SV") "SE" else it }.filter { it in LANGS || it == "NORDIC" }.distinct(),
            if (tags.isEmpty()) emptyList() else tags.filter { EXTRA.matches(it) }.distinct(), dub, sub, service, cam, mv)
    }

    /* ---------- channels ---------- */
    private val PICTURE = listOf(
        Regex("\\b(UHD|4K|2160P?)\\b|ᵁᴴᴰ", I) to 4.0, Regex("\\b(FHD|1080[PI]?|FULL ?HD)\\b|ᶠᴴᴰ", I) to 3.0,
        Regex("\\b(HD|720P?)\\b|ᴴᴰ", I) to 2.0, Regex("\\b(SD|576[PI]?|480P?|LQ)\\b", I) to 1.0)
    private val HEVC = Regex("\\b(HEVC|H\\.?265|X265)\\b", I)
    private val CHANNEL_TAGS = Regex("[\\[(]\\s*(?:UHD|4K|FHD|HD|SD|HEVC|H\\.?265|50 ?FPS|60 ?FPS|RAW)\\s*[\\])]|\\b(?:UHD|4K|2160P?|FHD|FULL ?HD|1080[PI]?|HD|720P?|SD|576[PI]?|480P?|LQ|HQ|HEVC|H\\.?265|X265|H\\.?264|AVC|50 ?FPS|60 ?FPS|RAW|BACKUP|BKP|ALT|MULTI(?:AUDIO)?)\\b|[ᴴᴰᶠᵁ]+", I)
    private val HEADING = Regex("^\\s*(?:[#=*~_\\-•●★▬|]\\s*){3,}|(?:[#=*~_\\-•●★▬|]\\s*){3,}$")

    fun channel(name: String): ChannelName {
        val hevc = (has(name, "hevc") || "265" in name) && HEVC.containsMatchIn(name)
        // no quality word: between SD and HD (HEVC without one is usually HD)
        val picture = PICTURE.firstOrNull { it.first.containsMatchIn(name) }?.second ?: if (hevc) 2.0 else 1.5
        // "+1" channels stay their own
        return ChannelName(Text.squeeze(Text.spaced(Text.norm(CHANNEL_TAGS.replace(name, " ")), '+'.code)).trim(), picture, hevc)
    }

    private const val LINES = "#=*~_-•●★▬|"
    fun isHeading(name: String): Boolean {
        val a = firstAt(name); if (a < 0) return false
        return (name[a] in LINES || name[lastAt(name)] in LINES) && HEADING.containsMatchIn(name)
    }

    /* ---------- categories: most start with a country or language code ("SE | Sport", "|UK| News") ---------- */
    private val CAT_BRACKET = Regex("^\\s*[|\\[(«]\\s*([A-Za-z]{2,4})\\s*[|\\])»]\\s*[-–:|]?\\s*(.*)$")
    private val CAT_CODE = Regex("^\\s*([A-Z]{2,4})\\s*[|:\\-–]\\s*(.*)$")
    /** the code and the rest of the name, or null */
    fun categoryCode(name: String): Pair<String, String>? {
        val m = CAT_BRACKET.find(name) ?: CAT_CODE.find(name) ?: return null
        return m.groupValues[1].uppercase(Locale.ROOT) to m.groupValues[2].trim().ifEmpty { name }
    }

    private val KIDS = Regex("\\b(kids?|child(ren)?|barn|børn|kinder|enfants|cartoons?|tecknat|junior|family|familj|familie|anim\\w*|disney|nick(elodeon)?|boomerang|baby)\\b", I)
    fun isKidsCategory(name: String): Boolean = KIDS.containsMatchIn(name)
    private val ADULT = Regex("(\\badult|\\bxxx\\b|\\b18\\s*\\+|\\+\\s*18\\b|\\bporn|\\berotic|\\bfor adults\\b)", I)
    fun isAdultCategory(name: String): Boolean = ADULT.containsMatchIn(name)

    /* ---------- episodes ---------- */
    private val EPISODE_FRONT = Regex("^.*?\\bS[0-9]{1,3}\\s*[._-]?\\s*E[0-9]{1,4}\\b\\s*[-–:|.]?\\s*", I)
    private val JOINER = Regex("^\\s*[-–:|]\\s*")
    fun episode(title: String, show: String, number: Int): String {
        var x = EPISODE_FRONT.replace(title, "")
        if (show.isNotEmpty() && x.startsWith(show, true)) x = JOINER.replace(x.substring(show.length), "")
        return x.trim().ifEmpty { "Episode $number" }
    }
}
