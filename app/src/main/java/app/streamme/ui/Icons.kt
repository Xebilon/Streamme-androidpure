package app.streamme.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** StreamMe's own line icons, kept as the small SVG drawings they were made as. */
object Icons {
    val play by svg("""<path d="M7 4.6v14.8a1 1 0 0 0 1.5.86l12.3-7.4a1 1 0 0 0 0-1.72L8.5 3.74A1 1 0 0 0 7 4.6z"/>""", true)
    val back by svg("""<path d="M19 12H5M12 19l-7-7 7-7"/>""", false)
    val link by svg("""<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>""", false)
    val plus by svg("""<path d="M12 5v14M5 12h14"/>""", false)
    val check by svg("""<path d="M20 6 9 17l-5-5"/>""", false)
    val star by svg("""<path d="m12 2.5 2.94 5.96 6.56.95-4.75 4.63 1.12 6.54L12 17.5l-5.87 3.08 1.12-6.54L2.5 9.41l6.56-.95L12 2.5z"/>""", false)
    val starF by svg("""<path d="m12 2.5 2.94 5.96 6.56.95-4.75 4.63 1.12 6.54L12 17.5l-5.87 3.08 1.12-6.54L2.5 9.41l6.56-.95L12 2.5z"/>""", true)
    val search by svg("""<circle cx="11" cy="11" r="7"/><path d="m20.5 20.5-4.3-4.3"/>""", false)
    val x by svg("""<path d="M18 6 6 18M6 6l12 12"/>""", false)
    val tv by svg("""<rect x="2" y="7" width="20" height="14" rx="2"/><path d="m17 2-5 5-5-5"/>""", false)
    val refresh by svg("""<path d="M21 12a9 9 0 0 1-15.5 6.2L3 16M3 12a9 9 0 0 1 15.5-6.2L21 8"/><path d="M21 3v5h-5M3 21v-5h5"/>""", false)
    val gear by svg("""<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>""", false)
    val logout by svg("""<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"/>""", false)
    val alert by svg("""<circle cx="12" cy="12" r="10"/><path d="M12 8v4M12 16h.01"/>""", false)
    val home by svg("""<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z"/>""", false)
    val guide by svg("""<rect x="3" y="4" width="18" height="17" rx="2"/><path d="M3 9h18M8 2v4M16 2v4M7 13h4M7 17h7M14 13h3"/>""", false)
    val film by svg("""<circle cx="12" cy="12" r="9"/><circle cx="12" cy="7.5" r="1.6"/><circle cx="12" cy="16.5" r="1.6"/><circle cx="7.5" cy="12" r="1.6"/><circle cx="16.5" cy="12" r="1.6"/>""", false)
    val series by svg("""<rect x="3" y="8" width="18" height="13" rx="2"/><path d="m3 8 3.5-5M9.5 8 13 3M16 8l3.5-5M3 8h18"/>""", false)
    val mic by svg("""<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>""", false)
    val clock by svg("""<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>""", false)
    val spark by svg("""<path d="M12 3c.6 3.9 2.1 5.4 6 6-3.9.6-5.4 2.1-6 6-.6-3.9-2.1-5.4-6-6 3.9-.6 5.4-2.1 6-6zM19 15c.3 1.7.9 2.3 2.5 2.5-1.6.3-2.2.9-2.5 2.5-.3-1.6-.9-2.2-2.5-2.5 1.6-.2 2.2-.8 2.5-2.5z"/>""", false)
    val info by svg("""<circle cx="12" cy="12" r="10"/><path d="M12 16v-4M12 8h.01"/>""", false)
    val download by svg("""<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3"/>""", false)
    val eye by svg("""<path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"/><circle cx="12" cy="12" r="3"/>""", false)
    val eyeOff by svg("""<path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19M1 1l22 22"/><path d="M14.12 14.12a3 3 0 1 1-4.24-4.24"/>""", false)
    val chevL by svg("""<path d="m15 18-6-6 6-6"/>""", false)
    val chevR by svg("""<path d="m9 18 6-6-6-6"/>""", false)
    val list by svg("""<path d="M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01"/>""", false)
    val chevD by svg("""<path d="m6 9 6 6 6-6"/>""", false)
    val chevU by svg("""<path d="m6 15 6-6 6 6"/>""", false)
    val trash by svg("""<path d="M3 6h18M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2m3 0v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/>""", false)
    val lock by svg("""<rect x="4.5" y="11" width="15" height="10" rx="2"/><path d="M8 11V7.5a4 4 0 0 1 8 0V11"/>""", false)
    val restart by svg("""<path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/>""", false)
    val arc by svg("""<path d="M3.2 12a8.8 8.8 0 1 0 2.6-6.2L3.2 8.4"/><path d="M3.2 3.4v5h5"/><path d="M12 7.5V12l3.2 2"/>""", false)
    val rec by svg("""<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="4.2" fill="currentColor" stroke="none"/>""", false)
    val grid by svg("""<rect x="3" y="3" width="8" height="8" rx="1.5"/><rect x="13" y="3" width="8" height="8" rx="1.5"/><rect x="3" y="13" width="8" height="8" rx="1.5"/><rect x="13" y="13" width="8" height="8" rx="1.5"/>""", false)
    val cast by svg("""<path d="M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6M2 12a9 9 0 0 1 8 8M2 16a5 5 0 0 1 4 4M2 20h.01"/>""", false)
    val pause by svg("""<path d="M7 5h3.6v14H7zM13.4 5H17v14h-3.6z"/>""", true)
    val moon by svg("""<path d="M20.5 14.5A8.5 8.5 0 1 1 9.5 3.5a6.6 6.6 0 0 0 11 11z"/>""", false)
    val wifiOff by svg("""<path d="m2 2 20 20M8.5 16.5a5 5 0 0 1 7 0M5 12.9a10 10 0 0 1 5.2-2.8M19 12.9a10 10 0 0 0-2.3-1.6M1.4 9a15 15 0 0 1 4.7-2.9M10.7 5.1A15 15 0 0 1 22.6 9M12 20h.01"/>""", false)

    private val ELEMENT = Regex("<(path|rect|circle) ([^>]*)/>")
    private val ATTR = Regex("([a-z-]+)=\"([^\"]*)\"")

    private fun svg(text: String, filled: Boolean): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            for (e in ELEMENT.findAll(text)) {
                val a = ATTR.findAll(e.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
                fun n(k: String) = a[k]?.toFloatOrNull() ?: 0f
                val d = when (e.groupValues[1]) {
                    "path" -> a["d"]
                    "circle" -> n("r").let { r -> "M${n("cx") - r} ${n("cy")}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z" }
                    else -> {
                        val r = n("rx"); val w = n("width") - 2 * r; val h = n("height") - 2 * r
                        "M${n("x") + r} ${n("y")}h${w}a$r $r 0 0 1 $r ${r}v${h}a$r $r 0 0 1 ${-r} ${r}h${-w}a$r $r 0 0 1 ${-r} ${-r}v${-h}a$r $r 0 0 1 $r ${-r}z"
                    }
                }
                val solid = filled || a["fill"] == "currentColor"
                addPath(addPathNodes(d), fill = if (solid) SolidColor(Color.White) else null, stroke = if (solid) null else SolidColor(Color.White),
                    strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()
    }
}
