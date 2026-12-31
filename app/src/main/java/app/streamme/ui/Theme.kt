package app.streamme.ui

import app.streamme.Stage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.streamme.AppModel
import app.streamme.core.asMap
import app.streamme.core.str

class Palette(
    val base: String, val bg: Color, val bg2: Color, val side: Color, val surface: Color, val surface2: Color, val line: Color, val text: Color, val muted: Color, val dim: Color,
    val accent: Color, val onAccent: Color,
) {
    val light get() = base == "light"
    /** a light veil on a dark theme, a dark one on the light theme */
    val veil: Color = if (base == "light") Color.Black else Color.White
    val gold = Color(0xFFF7C948); val live = Color(0xFFFF4757); val ok = if (base == "light") Color(0xFF12935F) else Color(0xFF3DDC97)
}

val ACCENTS = listOf("pink" to 0xFFEF2D56, "red" to 0xFFE5383B, "orange" to 0xFFF2711C, "gold" to 0xFFE8A90C, "green" to 0xFF22A865, "teal" to 0xFF0FA3A3, "blue" to 0xFF3B7CF6, "purple" to 0xFF8B5CF6)

private fun contrast(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f) }

fun palette(base: String, accent: String): Palette {
    val bg = when (base) { "light" -> Color(0xFFF3F3F6); "black" -> Color.Black; else -> Color(0xFF0A0A0D) }
    var a = Color(ACCENTS.firstOrNull { it.first == accent }?.second ?: ACCENTS[0].second)
    // nudged until it stands out from the background
    var i = 0; while (i++ < 12 && contrast(a, bg) < 3f) a = lerp(a, if (base == "light") Color.Black else Color.White, .12f)
    val ink = if (contrast(a, Color.White) >= 3f) Color.White else Color(0xFF111114)
    return if (base == "light") Palette(base, bg, Color(0xFFE8E8EE), Color(0xFFE6E6EC), Color.White, Color(0xFFECECF2), Color(0xFFD8D8E1), Color(0xFF15151C), Color(0xFF565665), Color(0xFF7A7A88), a, ink)
    else Palette(base, bg, if (base == "black") Color(0xFF0B0B0E) else Color(0xFF111116), if (base == "black") Color.Black else Color(0xFF08080B), Color(0xFF18181F), Color(0xFF22222B), Color(0xFF2A2A35), Color(0xFFECECF1), Color(0xFF9B9BAB), Color(0xFF7A7A8A), a, ink)
}

/** The theme you chose: each profile keeps its own. */
fun themeOf(app: AppModel): Pair<String, String> {
    app.changes; if (!app.has("themes")) return "dark" to "pink"
    val own = if (app.stage == Stage.READY) app.saved.ownValue("theme").asMap() else emptyMap<Any, Any>()
    val t = own.ifEmpty { app.store["theme"].asMap() }
    return t.str("base").ifEmpty { "dark" } to t.str("accent").ifEmpty { "pink" }
}
/** the same colour for the player's buttons */
fun accentFor(app: AppModel): Map<String, Any?> {
    val (base, accent) = themeOf(app); val p = palette(base, accent)
    fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
    return mapOf("c" to hex(p.accent), "ink" to hex(p.onAccent), "def" to if (accent == "pink") 1 else 0)
}

val LocalApp = staticCompositionLocalOf<AppModel> { error("No app") }
val LocalPalette = staticCompositionLocalOf { palette("dark", "pink") }
/** a TV, or anything else used with a remote */
val LocalTv = staticCompositionLocalOf { false }
/** a narrow screen: a phone held upright */
val LocalPhone = staticCompositionLocalOf { false }

@Composable
fun AppTheme(app: AppModel, phone: Boolean = LocalPhone.current, content: @Composable () -> Unit) {
    val (base, accent) = themeOf(app); val p = androidx.compose.runtime.remember(base, accent) { palette(base, accent) }
    val scale = when (app.pref("uiScale", "m")) { "s" -> .9f; "l" -> 1.15f; "xl" -> 1.3f; else -> 1f }
    val d = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics.density
    val font = LocalDensity.current.fontScale
    CompositionLocalProvider(LocalApp provides app, LocalPalette provides p, LocalTv provides app.tv, LocalPhone provides phone, LocalDensity provides Density(d * scale, font)) {
        val scheme = if (p.light) lightColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text) else darkColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text)
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
