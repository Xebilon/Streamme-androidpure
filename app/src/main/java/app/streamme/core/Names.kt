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
    private val YEAR = Regex("^(19|20)[0-9]{2}$")
    private val maxYear = Calendar.getInstance().get(Calendar.YEAR) + 2
    private fun isYear(y: String) = YEAR.matches(y) && y.toInt() <= maxYear

    fun quality(s: String): List<String> {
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
        var s = Text.squeeze(UNDERSCORES.replace(full, " "))
        if (!SPACE.containsMatchIn(s) && DOT_WORD.containsMatchIn(s)) s = DOTS.replace(s, " ")   // "Monsters.Vs.Aliens"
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
            val m = BRACKET_FRONT.find(s) ?: CODE_FRONT.find(s) ?: break
            if (Text.letters(m.groupValues[2]) < 1) break
            for (t in m.groupValues[1].split(SPLIT_FRONT)) if (t.isNotEmpty()) {
                if (t.equals("SD/CAM", true)) take("CAM") else t.split('/').forEach { take(it) }
            }
            s = m.groupValues[2]
        }
        if (IMAX.containsMatchIn(s)) { tags.add("IMAX"); s = IMAX.replace(s, "") }

        // a year in brackets ends the title; everything after it is extra information ("(MULTI) PAUL NEWMAN")
        var after = ""
        val ym = YEAR_BRACKET.find(s)
        if (ym != null && isYear(ym.groupValues[2])) { year = ym.groupValues[2]; after = ym.groupValues[3]; s = ym.groupValues[1] }
        else {
            val bm = YEAR_BARE.find(s)   // "Zootopia 2 2025 (Svensk Text)", "Title 2022 4K HDR"
            if (bm != null && isYear(bm.groupValues[2]) && bm.groupValues[3].isNotBlank()) { year = bm.groupValues[2]; after = bm.groupValues[3]; s = bm.groupValues[1] }
        }
        fun note(txt: String) {
            if (SV_DUB.containsMatchIn(txt)) dub = "SV"
            if (SV_SUB.containsMatchIn(txt)) sub = "SV"
            ENG_SUB.find(txt)?.let { m -> LANG_WORDS[m.groupValues[1].lowercase(Locale.ROOT)]?.let { tags.add(it); if (sub.isEmpty()) sub = "EN" } }
            ONLY.find(txt)?.let { m -> LANG_WORDS[m.groupValues[1].lowercase(Locale.ROOT)]?.let { tags.add(it) } }
            if (MULTI_SUB.containsMatchIn(txt)) tags.add("MULTI-SUB") else if (MULTI.containsMatchIn(txt)) tags.add("MULTI")
            if (DUB.containsMatchIn(txt) && dub.isEmpty()) tags.add("DUB")
        }
        // brackets: "(Svenskt Tal)", "[4K]", "(FHD)", "(ITALIAN ENG-SUB)"; "(US)" stays part of the name
        fun brackets(txt: String, keepCountry: Boolean): String = BRACKETS.replace(txt) { m ->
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
        if (after.isNotEmpty()) {
            after = brackets(after, false)
            note(after)
            after.split(SPACE).forEach { if (MARK_AFTER.matches(it)) tags.add(it.uppercase(Locale.ROOT)) }
        }
        // quality words inside the title: "Dune 4K", "The Running Man FHD"
        s = QUALITY_INSIDE.replace(s) { tags.add(it.groupValues[1].uppercase(Locale.ROOT)); "" }
        // labels at the end, without a year: "Dune - 4K", "Movie HDR MULTI-SUB"
        var sawTag = false
        for (i in 0 until 6) {
            val m = LAST_WORD.find(s) ?: break
            val front = m.groupValues[1]; val w = m.groupValues[2]
            if (front.length < 2) break
            if (isYear(w) && year.isEmpty() && sawTag && Text.letters(front) > 1) { year = w; s = front; continue }
            if (TAG.matches(w) && !(w.length == 4 && w.all { it in '0'..'9' }) && (w == w.uppercase(Locale.ROOT) || LABELISH.containsMatchIn(w)) &&
                (!SHORT_CAPS.matches(w) || w in LANGS || KNOWN_CAPS.matches(w))) { take(w); s = front; sawTag = true; continue }
            break
        }
        if (!SPACE.containsMatchIn(s.trim()) && DOT_WORD.containsMatchIn(s)) s = DOTS.replace(s, " ")
        var title = Text.squeeze(HEAD.replace(TAIL.replace(s, ""), "")).trim()
        if (Text.letters(title) < 1) title = full
        return TitleName(
            title, year, quality(tags.joinToString(" ") + " " + ANY_YEAR.replace(full, "")),
            tags.map { if (it == "SV") "SE" else it }.filter { it in LANGS || it == "NORDIC" }.distinct(),
            tags.filter { EXTRA.matches(it) }.distinct(), dub, sub, service, cam, mv)
    }

    /* ---------- channels ---------- */
    private val PICTURE = listOf(
        Regex("\\b(UHD|4K|2160P?)\\b|ᵁᴴᴰ", I) to 4.0, Regex("\\b(FHD|1080[PI]?|FULL ?HD)\\b|ᶠᴴᴰ", I) to 3.0,
        Regex("\\b(HD|720P?)\\b|ᴴᴰ", I) to 2.0, Regex("\\b(SD|576[PI]?|480P?|LQ)\\b", I) to 1.0)
    private val HEVC = Regex("\\b(HEVC|H\\.?265|X265)\\b", I)
    private val CHANNEL_TAGS = Regex("[\\[(]\\s*(?:UHD|4K|FHD|HD|SD|HEVC|H\\.?265|50 ?FPS|60 ?FPS|RAW)\\s*[\\])]|\\b(?:UHD|4K|2160P?|FHD|FULL ?HD|1080[PI]?|HD|720P?|SD|576[PI]?|480P?|LQ|HQ|HEVC|H\\.?265|X265|H\\.?264|AVC|50 ?FPS|60 ?FPS|RAW|BACKUP|BKP|ALT|MULTI(?:AUDIO)?)\\b|[ᴴᴰᶠᵁ]+", I)
    private val NOT_NAME = Regex("[^\\p{L}\\p{N}+]+")
    private val HEADING = Regex("^\\s*(?:[#=*~_\\-•●★▬|]\\s*){3,}|(?:[#=*~_\\-•●★▬|]\\s*){3,}$")

    fun channel(name: String): ChannelName {
        val hevc = HEVC.containsMatchIn(name)
        // no quality word: between SD and HD (HEVC without one is usually HD)
        val picture = PICTURE.firstOrNull { it.first.containsMatchIn(name) }?.second ?: if (hevc) 2.0 else 1.5
        // "+1" channels stay their own
        return ChannelName(Text.squeeze(NOT_NAME.replace(Text.norm(CHANNEL_TAGS.replace(name, " ")), " ")).trim(), picture, hevc)
    }

    fun isHeading(name: String): Boolean = HEADING.containsMatchIn(name)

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
