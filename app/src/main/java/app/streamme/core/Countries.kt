package app.streamme.core

import java.util.Locale

/** Which country each Live TV category belongs to, so a provider's thousands of channels can be cut down to the ones you watch. */
object Countries {
    const val OTHER = "OTHER"
    private val ISO = Locale.getISOCountries().toSet() + "XK"
    private val NOT_CODES = setOf("TV", "HD", "SD", "FHD", "UHD", "VIP", "PPV", "VOD", "NEW", "ALL", "LIVE", "XXX", "HEVC", "TOP", "BEIN", "DAZN", "EPL", "NBA", "NFL", "NHL", "MLB", "UFC", "WWE", "24")
    private val GROUPS = mapOf("NORDIC" to "Nordic", "EN" to "English", "ARABIC" to "Arabic", "LATAM" to "Latin America", "EXYU" to "Ex-Yugoslavia", "AFRICA" to "Africa", "ASIA" to "Asia", "KURDISH" to "Kurdish", "CARIB" to "Caribbean", OTHER to "Other channels")
    // words providers use for a country or a group of countries
    private val WORDS: Map<String, String> = ("GB=UK ENGLAND SCOTLAND WALES BRITAIN BRITISH;US=USA AMERICA AMERICAN;SE=SWE SVERIGE SWEDISH SVENSK;NO=NOR NORGE NORWEGIAN;DK=DEN DANMARK DANISH;FI=FIN SUOMI FINNISH;" +
        "DE=GER DEU DEUTSCHLAND GERMAN;FR=FRA FRENCH FRANCAIS;IT=ITA ITALIA ITALIAN;ES=ESP ESPANA SPANISH;PT=POR;PL=POL POLSKA POLISH;NL=NLD HOLLAND DUTCH;TR=TUR TURK TURKIYE TURKISH;GR=GRE GREEK;RU=RUS RUSSIAN;AE=UAE;IE=IRE IRISH;CA=CAN;AU=AUS;" +
        "BR=BRA;MX=MEX;AR=ARG;IN=IND INDIA INDIAN HINDI;PK=PAK;IR=IRAN PERSIAN;AL=ALB;RO=ROU ROMANIA;BG=BUL;HU=HUN;CZ=CZE;SK=SVK;BE=BEL;CH=SUI SWISS;AT=AUT;IS=ISL;EE=EST;LV=LAT;LT=LTU;UA=UKR;HR=CRO;RS=SRB;BA=BIH;MK=MKD;SI=SLO;CY=CYP;IL=ISR;" +
        "KR=KOR KOREA KOREAN;JP=JAP JAPAN;CN=CHINA CHINESE;VN=VIET;TH=THAI;PH=PHIL;MY=MAL;AF=AFG;CARIB=CARIBBEAN CARIB;NORDIC=NORDIC NORDICS SCANDINAVIA SCANDINAVIAN NORDEN SC;EN=EN ENG ENGLISH;ARABIC=AR ARA ARAB ARABIC;" +
        "LATAM=LATINO LATAM LATIN;EXYU=EXYU EX-YU YU BALKAN;AFRICA=AFRICA AFRICAN;ASIA=ASIA ASIAN;KURDISH=KURD KURDISH KURDISTAN").split(';').flatMap { g -> g.substringAfter('=').split(' ').map { it to g.substringBefore('=') } }.toMap()
    private fun plain(s: String) = Text.norm(s).uppercase(Locale.ROOT)
    private val NAMES: Map<String, String> by lazy { ISO.associateBy({ plain(Locale("", it).getDisplayCountry(Locale.ENGLISH)) }, { it }) }
    private val SPLIT = Regex("[^A-Z-]+")
    private val FRONT = Regex("^\\s*[|\\[(]?\\s*([A-Za-z]{2,4})\\s*[|\\]):]")

    private fun code(token: String): String? { val t = token.uppercase(Locale.ROOT); return if (t in NOT_CODES) null else WORDS[t] ?: t.takeIf { it.length == 2 && it in ISO } }

    fun fromName(name: String): String? {
        Names.categoryCode(name)?.let { code(it.first) }?.let { return it }
        val words = plain(name).split(SPLIT).filter { it.isNotEmpty() }
        for (i in words.indices) {
            for (n in 3 downTo 2) if (i + n <= words.size) NAMES[words.subList(i, i + n).joinToString(" ")]?.let { return it }
            val w = words[i]
            if (w.length >= 4) NAMES[w]?.let { return it }
            if (w.length >= 3 && w !in NOT_CODES) WORDS[w]?.let { return it }
        }
        return null
    }

    /** category id -> country; a category that doesn't say is read from its channels' names */
    fun ofCategories(raw: RawLibrary): Map<String, String> {
        val some = HashMap<String, MutableList<String>>()
        for (c in raw.channels) some.getOrPut(c.cat) { ArrayList() }.let { if (it.size < 40) it.add(c.name) }
        val names = raw.categories[Kind.LIVE].orEmpty().associate { it.id to it.name }
        return some.mapValues { (id, l) ->
            fromName(names[id].orEmpty()) ?: l.mapNotNull { n -> FRONT.find(n)?.let { code(it.groupValues[1]) } }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.key ?: OTHER
        }
    }

    fun label(code: String): String = GROUPS[code] ?: Locale("", code).getDisplayCountry(Locale.ENGLISH).ifEmpty { code }
    class Count(val code: String, val label: String, val channels: Int)
    fun counts(raw: RawLibrary, of: Map<String, String>): List<Count> = raw.channels.groupingBy { of[it.cat] ?: OTHER }.eachCount()
        .map { Count(it.key, label(it.key), it.value) }.sortedWith(compareBy<Count> { it.code == OTHER }.thenByDescending { it.channels })
}
