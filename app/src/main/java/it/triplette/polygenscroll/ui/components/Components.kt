package it.triplette.polygenscroll.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgFonts
import it.triplette.polygenscroll.ui.theme.PgShapes

// --- type --------------------------------------------------------------------------------

fun monoStyle(color: Color, size: TextUnit = 11.sp, bold: Boolean = false, tracking: TextUnit = 0.em) = TextStyle(
    fontFamily = PgFonts.Mono,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontSize = size,
    letterSpacing = tracking,
    color = color,
)

fun sansStyle(color: Color, size: TextUnit = 15.sp, bold: Boolean = false) = TextStyle(
    fontFamily = PgFonts.Sans,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
    fontSize = size,
    color = color,
)

fun displayStyle(color: Color, size: TextUnit) = TextStyle(
    fontFamily = PgFonts.Display,
    fontWeight = FontWeight.Black,
    fontSize = size,
    color = color,
)

/** Uppercase tracked mono: the label voice. */
@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = Pg.colors.textMute, size: TextUnit = 10.sp) {
    BasicText(text.uppercase(), modifier, style = monoStyle(color, size, bold = true, tracking = 0.18.em))
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Pg.colors.textDim) {
    BasicText(text, modifier, style = monoStyle(color, 12.sp).copy(lineHeight = 18.sp))
}

// --- backdrop ----------------------------------------------------------------------------

/** The faint 22dp dot grid that shows through the gaps between surfaces. */
fun Modifier.dotGrid(color: Color, spacing: Dp = 22.dp, radius: Dp = 1.dp) = drawBehind {
    val step = spacing.toPx()
    val r = radius.toPx()
    var y = step / 2
    while (y < size.height) {
        var x = step / 2
        while (x < size.width) {
            drawCircle(color, r, Offset(x, y))
            x += step
        }
        y += step
    }
}

/** Four corner brackets framing a screen or card. */
fun Modifier.brackets(color: Color, inset: Dp = 10.dp, length: Dp = 14.dp, stroke: Dp = 1.5.dp) = drawWithContent {
    drawContent()
    val i = inset.toPx()
    val l = length.toPx()
    val s = stroke.toPx()
    val w = size.width
    val h = size.height
    fun corner(x: Float, y: Float, dx: Float, dy: Float) {
        drawLine(color, Offset(x, y), Offset(x + dx * l, y), s, StrokeCap.Square)
        drawLine(color, Offset(x, y), Offset(x, y + dy * l), s, StrokeCap.Square)
    }
    corner(i, i, 1f, 1f)
    corner(w - i, i, -1f, 1f)
    corner(i, h - i, 1f, -1f)
    corner(w - i, h - i, -1f, -1f)
}

// --- marks -------------------------------------------------------------------------------

/** Red square + display-face word; the separator dot is the one place colour enters the word. */
@Composable
fun Wordmark(left: String, right: String, modifier: Modifier = Modifier, tag: String? = null, size: TextUnit = 22.sp) {
    val c = Pg.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(c.accent))
        Spacer(Modifier.width(10.dp))
        BasicText(
            buildAnnotatedString {
                append(left)
                withStyle(SpanStyle(color = c.accent)) { append("·") }
                append(right)
            },
            style = TextStyle(fontFamily = PgFonts.Display, fontWeight = FontWeight.Black, fontSize = size, color = c.text),
        )
        if (tag != null) {
            Spacer(Modifier.width(10.dp))
            Tag(tag)
        }
    }
}

@Composable
fun Tag(text: String, accent: Boolean = true) {
    val c = Pg.colors
    val tone = if (accent) c.accent else c.textDim
    BasicText(
        text.uppercase(),
        Modifier.border(1.dp, tone, PgShapes.Small).padding(horizontal = 6.dp, vertical = 2.dp),
        style = monoStyle(tone, 9.sp, bold = true, tracking = 0.14.em),
    )
}

/** `// 01 · TITLE   note` section header. */
@Composable
fun SectionHeader(index: String, title: String, modifier: Modifier = Modifier, note: String? = null) {
    val c = Pg.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = c.accent)) { append("// ") }
                append("$index · ${title.uppercase()}")
            },
            style = monoStyle(c.text, 11.sp, bold = true, tracking = 0.18.em),
        )
        if (note != null) {
            Spacer(Modifier.width(12.dp))
            BasicText(note.uppercase(), style = monoStyle(c.textMute, 9.sp, tracking = 0.14.em), maxLines = 1)
        }
    }
}

/** Hairline with the short red overhang. */
@Composable
fun AccentRule(modifier: Modifier = Modifier) {
    val c = Pg.colors
    Box(modifier.fillMaxWidth().height(2.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).align(Alignment.CenterStart).background(c.lineStrong))
        Box(Modifier.width(36.dp).height(2.dp).background(c.accent))
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Pg.colors.line))
}

// --- surfaces ----------------------------------------------------------------------------

/** Flat panel defined by its hairline, corner brackets inside. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Pg.colors
    Box(
        modifier
            .clip(PgShapes.Card)
            .background(c.panel)
            .border(1.dp, c.line, PgShapes.Card)
            .brackets(c.lineStrong),
    ) { content() }
}

// --- controls ----------------------------------------------------------------------------

/** Pill, mono, outline-first. `primary` owns the red. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    key: String? = null,
    enabled: Boolean = true,
) {
    val c = Pg.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fill = when {
        !enabled -> Color.Transparent
        primary -> if (pressed) c.accent.copy(alpha = 0.85f) else c.accent
        pressed -> c.hover
        else -> Color.Transparent
    }
    val border = when {
        !enabled -> c.line
        primary -> c.accent
        else -> c.lineStrong
    }
    val ink = when {
        !enabled -> c.textGhost
        primary -> c.onAccent
        else -> c.text
    }
    Row(
        modifier
            .clip(PgShapes.Pill)
            .background(fill)
            .border(1.dp, border, PgShapes.Pill)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (key != null) {
            BasicText(
                key.uppercase(),
                Modifier
                    .border(1.dp, if (primary) c.onAccent.copy(alpha = 0.65f) else c.lineStrong, RoundedKey)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                style = monoStyle(if (primary) c.onAccent else c.textDim, 9.sp, bold = true),
            )
            Spacer(Modifier.width(8.dp))
        }
        BasicText(text.uppercase(), style = monoStyle(ink, 11.sp, bold = true, tracking = 0.14.em))
    }
}

private val RoundedKey = RoundedCornerShape(3.dp)

/** Choice segments: the selected one gets the red outline and the soft red wash. */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pg.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            BasicText(
                label.uppercase(),
                Modifier
                    .clip(PgShapes.Small)
                    .background(if (on) c.accentSoft else Color.Transparent)
                    .border(1.dp, if (on) c.accent else c.line, PgShapes.Small)
                    .clickable(role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                style = monoStyle(if (on) c.text else c.textDim, 10.sp, bold = true, tracking = 0.12.em),
            )
        }
    }
}

/** Data row: title + mono caption on the left, control on the right, hairline below. */
@Composable
fun SettingRow(
    title: String,
    caption: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit,
) {
    val c = Pg.colors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                BasicText(title, style = sansStyle(c.text, 14.sp))
                Spacer(Modifier.height(3.dp))
                Kicker(caption, size = 9.sp)
            }
            trailing()
        }
        Hairline()
    }
}
