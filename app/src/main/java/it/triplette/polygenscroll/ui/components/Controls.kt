package it.triplette.polygenscroll.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes

enum class Glyph { BACK, UNDO, REDO, CLOSE, CHECK, MORE, PLUS, MINUS, UP, DOWN, EYE, EYE_OFF, LOCK, UNLOCK }

/** Hairline-weight icons, drawn so they match the type at any density. */
@Composable
fun GlyphIcon(glyph: Glyph, modifier: Modifier = Modifier, tint: Color = Pg.colors.text, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        fun poly(vararg f: Float, close: Boolean = false) {
            val p = Path()
            p.moveTo(f[0] * w, f[1] * h)
            var i = 2
            while (i < f.size) {
                p.lineTo(f[i] * w, f[i + 1] * h)
                i += 2
            }
            if (close) p.close()
            drawPath(p, tint, style = style)
        }
        when (glyph) {
            Glyph.BACK -> {
                poly(0.15f, 0.5f, 0.9f, 0.5f)
                poly(0.5f, 0.12f, 0.12f, 0.5f, 0.5f, 0.88f)
            }
            Glyph.UNDO -> {
                val p = Path().apply {
                    moveTo(0.2f * w, 0.42f * h)
                    lineTo(0.62f * w, 0.42f * h)
                    cubicTo(1.02f * w, 0.42f * h, 1.02f * w, 0.88f * h, 0.62f * w, 0.88f * h)
                    lineTo(0.35f * w, 0.88f * h)
                }
                drawPath(p, tint, style = style)
                poly(0.44f, 0.14f, 0.16f, 0.42f, 0.44f, 0.7f)
            }
            Glyph.REDO -> {
                val p = Path().apply {
                    moveTo(0.8f * w, 0.42f * h)
                    lineTo(0.38f * w, 0.42f * h)
                    cubicTo(-0.02f * w, 0.42f * h, -0.02f * w, 0.88f * h, 0.38f * w, 0.88f * h)
                    lineTo(0.65f * w, 0.88f * h)
                }
                drawPath(p, tint, style = style)
                poly(0.56f, 0.14f, 0.84f, 0.42f, 0.56f, 0.7f)
            }
            Glyph.CLOSE -> {
                poly(0.15f, 0.15f, 0.85f, 0.85f)
                poly(0.85f, 0.15f, 0.15f, 0.85f)
            }
            Glyph.CHECK -> poly(0.12f, 0.55f, 0.4f, 0.82f, 0.9f, 0.2f)
            Glyph.MORE -> {
                val r = 1.6.dp.toPx()
                drawCircle(tint, r, Offset(0.15f * w, h / 2))
                drawCircle(tint, r, Offset(0.5f * w, h / 2))
                drawCircle(tint, r, Offset(0.85f * w, h / 2))
            }
            Glyph.PLUS -> {
                poly(0.5f, 0.12f, 0.5f, 0.88f)
                poly(0.12f, 0.5f, 0.88f, 0.5f)
            }
            Glyph.MINUS -> poly(0.12f, 0.5f, 0.88f, 0.5f)
            Glyph.UP -> poly(0.14f, 0.68f, 0.5f, 0.3f, 0.86f, 0.68f)
            Glyph.DOWN -> poly(0.14f, 0.32f, 0.5f, 0.7f, 0.86f, 0.32f)
            Glyph.EYE, Glyph.EYE_OFF -> {
                val p = Path().apply {
                    moveTo(0.06f * w, 0.5f * h)
                    quadraticTo(0.5f * w, 0.02f * h, 0.94f * w, 0.5f * h)
                    quadraticTo(0.5f * w, 0.98f * h, 0.06f * w, 0.5f * h)
                    close()
                }
                drawPath(p, tint, style = style)
                drawCircle(tint, 0.12f * w, Offset(w / 2, h / 2))
                if (glyph == Glyph.EYE_OFF) poly(0.12f, 0.88f, 0.88f, 0.12f)
            }
            Glyph.LOCK, Glyph.UNLOCK -> {
                poly(0.2f, 0.48f, 0.8f, 0.48f, 0.8f, 0.9f, 0.2f, 0.9f, close = true)
                val p = Path().apply {
                    if (glyph == Glyph.LOCK) {
                        moveTo(0.32f * w, 0.48f * h)
                    } else {
                        moveTo(0.32f * w, 0.32f * h)
                    }
                    lineTo(0.32f * w, 0.28f * h)
                    cubicTo(0.32f * w, 0.02f * h, 0.68f * w, 0.02f * h, 0.68f * w, 0.28f * h)
                    lineTo(0.68f * w, 0.48f * h)
                }
                drawPath(p, tint, style = style)
            }
        }
    }
}

@Composable
fun IconButton(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Pg.colors.text,
) {
    val c = Pg.colors
    Box(
        modifier
            .size(40.dp)
            .clip(PgShapes.Small)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, tint = if (enabled) tint else c.textGhost)
    }
}

/** One tool in the editor's bar: a tracked mono word; the active one gets the red underline. */
@Composable
fun ToolChip(text: String, onClick: () -> Unit, active: Boolean = false, danger: Boolean = false, enabled: Boolean = true) {
    val c = Pg.colors
    val ink = when {
        !enabled -> c.textGhost
        danger -> c.accent
        active -> c.text
        else -> c.textDim
    }
    Column(
        Modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        BasicText(text.uppercase(), style = monoStyle(ink, 11.sp, bold = true, tracking = 0.12.em), maxLines = 1)
        Spacer(Modifier.height(13.dp))
        Box(Modifier.width(26.dp).height(2.dp).background(if (active) c.accent else Color.Transparent))
    }
}

@Composable
fun PgSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    track: Brush? = null,
) {
    val c = Pg.colors
    val currentChange by rememberUpdatedState(onChange)
    val currentEnd by rememberUpdatedState(onEnd)
    val span = range.endInclusive - range.start
    val fraction = if (span > 0f) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
    Canvas(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(range) {
                fun set(x: Float) {
                    val f = ((x - 10.dp.toPx()) / (size.width - 20.dp.toPx())).coerceIn(0f, 1f)
                    currentChange(range.start + span * f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    set(down.position.x)
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (change.pressed) {
                            set(change.position.x)
                            if (change.positionChange() != Offset.Zero) change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    currentEnd()
                }
            },
    ) {
        val inset = 10.dp.toPx()
        val y = size.height / 2
        val x = inset + (size.width - inset * 2) * fraction
        if (track != null) {
            drawLine(track, Offset(inset, y), Offset(size.width - inset, y), 6.dp.toPx(), StrokeCap.Round)
        } else {
            drawLine(c.lineStrong, Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
            drawLine(c.accent, Offset(inset, y), Offset(x, y), 2.dp.toPx())
        }
        drawCircle(c.bg, 9.dp.toPx(), Offset(x, y))
        drawCircle(c.accent, 7.dp.toPx(), Offset(x, y))
    }
}

/** Minus, Doto value, plus. */
@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Pg.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.border(1.dp, c.lineStrong, PgShapes.Small)) {
            IconButton(Glyph.MINUS, "Fewer", { onChange(value - 1) }, enabled = value > range.first)
        }
        BasicText(
            "%02d".format(value),
            Modifier.padding(horizontal = 16.dp),
            style = displayStyle(c.text, 30.sp),
        )
        Box(Modifier.border(1.dp, c.lineStrong, PgShapes.Small)) {
            IconButton(Glyph.PLUS, "More", { onChange(value + 1) }, enabled = value < range.last)
        }
    }
}

/** A full-screen layer above the current screen; swallows touches and the back gesture. */
@Composable
fun Layer(onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = Pg.colors
    BackHandler(onBack = onBack)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .clickable(interaction, indication = null) {},
        content = content,
    )
}

/** A dialog in the house style: dimmed backdrop, flat panel, keyboard-aware. */
@Composable
fun PgDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Pg.colors
    BackHandler(onBack = onDismiss)
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(interaction, indication = null, onClick = onDismiss)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars).union(WindowInsets.ime))
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Panel(Modifier.fillMaxWidth().clickable(interaction, indication = null) {}) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
    }
}
