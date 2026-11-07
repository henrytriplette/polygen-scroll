package it.triplette.polygenscroll.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.triplette.polygenscroll.R
import it.triplette.polygenscroll.design.Palette
import it.triplette.polygenscroll.design.Palettes
import it.triplette.polygenscroll.data.ThemeMode

/** Compose view of the triplet·design tokens (see design/Tokens.kt). */
@Immutable
class PgColors(p: Palette, val isDark: Boolean) {
    val bg = Color(p.bg)
    val panel = Color(p.panel)
    val panel2 = Color(p.panel2)
    val panel3 = Color(p.panel3)
    val well = Color(p.well)
    val line = Color(p.line)
    val lineStrong = Color(p.lineStrong)
    val text = Color(p.text)
    val textBright = Color(p.textBright)
    val textDim = Color(p.textDim)
    val textMute = Color(p.textMute)
    val textGhost = Color(p.textGhost)
    val accent = Color(p.accent)
    val accentSoft = Color(p.accentSoft)
    val onAccent = Color.White
    val dot = Color(p.dot)
    val hover = Color(p.hover)
}

object PgFonts {
    val Sans = FontFamily(
        Font(R.font.space_grotesk_medium, FontWeight.Medium),
        Font(R.font.space_grotesk_bold, FontWeight.Bold),
    )
    val Mono = FontFamily(
        Font(R.font.space_mono_regular, FontWeight.Normal),
        Font(R.font.space_mono_bold, FontWeight.Bold),
    )
    val Display = FontFamily(Font(R.font.doto_black, FontWeight.Black))
}

object PgShapes {
    val Small = RoundedCornerShape(8.dp)
    val Card = RoundedCornerShape(14.dp)
    val Large = RoundedCornerShape(20.dp)
    val Pill = RoundedCornerShape(999.dp)
}

private val LocalPgColors = staticCompositionLocalOf { PgColors(Palettes.Dark, isDark = true) }

object Pg {
    val colors: PgColors
        @Composable get() = LocalPgColors.current
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

@Composable
fun PgTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    val colors = PgColors(if (dark) Palettes.Dark else Palettes.Light, dark)
    CompositionLocalProvider(LocalPgColors provides colors, content = content)
}
