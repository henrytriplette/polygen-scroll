package it.triplette.polygenscroll.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Ground
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.TextFont
import it.triplette.polygenscroll.model.isOverlay
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.render.StickerDef
import it.triplette.polygenscroll.render.Stickers
import it.triplette.polygenscroll.ui.components.Caption
import it.triplette.polygenscroll.ui.components.Glyph
import it.triplette.polygenscroll.ui.components.Hairline
import it.triplette.polygenscroll.ui.components.IconButton
import it.triplette.polygenscroll.ui.components.Kicker
import it.triplette.polygenscroll.ui.components.PgSlider
import it.triplette.polygenscroll.ui.components.Segmented
import it.triplette.polygenscroll.ui.components.Stepper
import it.triplette.polygenscroll.ui.components.ToolChip
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.components.sansStyle
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes

val SWATCHES: List<Int> = listOf(
    0xFF000000, 0xFF141414, 0xFF3A3A3A, 0xFF7D7D7D, 0xFFCFCFCF, 0xFFFFFFFF,
    0xFFEFE9DD, 0xFFD9CDB4, 0xFFB08D57, 0xFF7A4E2D, 0xFF3C2B3F, 0xFF14131C,
    0xFFFF2B32, 0xFFE8603C, 0xFFF2B33D, 0xFF8FB339, 0xFF2F7D5B, 0xFF1F6F8B,
    0xFF2C4BFF, 0xFF7A4DE8, 0xFFE85D9E, 0xFFF7C6C7, 0xFFBFE3D0, 0xFFBBD4F0,
).map { it.toInt() }

private val GRADIENTS: List<Ground> = listOf(
    Ground(0xFF14131C.toInt(), 0xFF3C2B3F.toInt()),
    Ground(0xFF000000.toInt(), 0xFF3A3A3A.toInt()),
    Ground(0xFFEFE9DD.toInt(), 0xFFD9CDB4.toInt()),
    Ground(0xFFFFFFFF.toInt(), 0xFFCFCFCF.toInt()),
    Ground(0xFFE8603C.toInt(), 0xFFF2B33D.toInt()),
    Ground(0xFFFF2B32.toInt(), 0xFF3C2B3F.toInt()),
    Ground(0xFF1F6F8B.toInt(), 0xFF14131C.toInt()),
    Ground(0xFF2C4BFF.toInt(), 0xFFE85D9E.toInt()),
    Ground(0xFFBFE3D0.toInt(), 0xFFBBD4F0.toInt()),
    Ground(0xFFF7C6C7.toInt(), 0xFFEFE9DD.toInt()),
    Ground(0xFF2F7D5B.toInt(), 0xFFF2B33D.toInt()),
    Ground(0xFF7A4DE8.toInt(), 0xFFE8603C.toInt()),
)

@Composable
private fun SwatchRow(colors: List<Int>, selected: Int?, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        colors.forEach { Swatch(it, it == selected) { onPick(it) } }
    }
}

@Composable
private fun Swatch(color: Int, on: Boolean, onClick: () -> Unit) {
    val c = Pg.colors
    Box(
        Modifier
            .size(36.dp)
            .clip(PgShapes.Small)
            .background(Color(color))
            .border(if (on) 2.dp else 1.dp, if (on) c.accent else c.lineStrong, PgShapes.Small)
            .clickable(role = Role.RadioButton, onClick = onClick),
    )
}

/** Swatches plus hue, saturation and brightness, for any colour the swatches don't have. */
@Composable
fun ColorPicker(color: Int, onLive: (Int) -> Unit, onEnd: () -> Unit, onPick: (Int) -> Unit) {
    val hsv = remember(color) { FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    // Follows outside changes (a swatch, an undo) but not its own rounding during a drag.
    val current = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    if (current != color) {
        hue = hsv[0]
        sat = hsv[1]
        value = hsv[2]
    }
    fun emit() = onLive(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwatchRow(SWATCHES, color, onPick)
        Spacer(Modifier.height(2.dp))
        SliderRow("Hue", hue, 0f..360f, { hue = it; emit() }, onEnd, Brush.horizontalGradient(HUES))
        SliderRow("Sat", sat, 0f..1f, { sat = it; emit() }, onEnd)
        SliderRow("Lum", value, 0f..1f, { value = it; emit() }, onEnd)
    }
}

private val HUES = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onEnd: () -> Unit,
    track: Brush? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Kicker(label, Modifier.width(62.dp))
        PgSlider(value, range, onChange, onEnd, Modifier.weight(1f), track)
    }
}

@Composable
fun StickerSheet(state: EditorState) {
    var group by rememberSaveable { mutableStateOf(Stickers.allGroups.first()) }
    val renderer = remember { SceneRenderer() }
    val c = Pg.colors
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Segmented(Stickers.allGroups.map { it to it }, group, { group = it })
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(68.dp),
            modifier = Modifier.height(190.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(Stickers.inGroup(group), key = { it.id }) { def ->
                StickerTile(def, renderer, c.text) { state.addSticker(def) }
            }
        }
    }
}

@Composable
private fun StickerTile(def: StickerDef, renderer: SceneRenderer, ink: Color, onClick: () -> Unit) {
    val c = Pg.colors
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(PgShapes.Small)
            .background(c.panel2)
            .border(1.dp, c.line, PgShapes.Small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (def.overlay) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(PgShapes.Small)) {
                    drawContext.canvas.nativeCanvas.let {
                        renderer.drawStickerTile(it, def, size.width, size.height, ink.toArgb())
                    }
                }
                Spacer(Modifier.height(3.dp))
                BasicText(def.name, style = monoStyle(c.textDim, 8.sp), maxLines = 1)
            }
        } else {
            Canvas(
                Modifier
                    .fillMaxWidth(if (def.aspect >= 1f) 1f else def.aspect)
                    .aspectRatio(def.aspect),
            ) {
                drawContext.canvas.nativeCanvas.let {
                    renderer.drawStickerTile(it, def, size.width, size.height, ink.toArgb())
                }
            }
        }
    }
}

@Composable
fun GroundSheet(state: EditorState) {
    val ground = state.project.ground
    var mode by rememberSaveable { mutableStateOf(if (ground.color2 == null) "solid" else "gradient") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Segmented(listOf("solid" to "Solid", "gradient" to "Gradient"), mode, {
            mode = it
            if (it == "solid" && ground.color2 != null) state.setGround(Ground(ground.color))
            if (it == "gradient" && ground.color2 == null) state.setGround(GRADIENTS.first())
        })
        if (mode == "solid") {
            ColorPicker(
                ground.color,
                onLive = { state.setGround(Ground(it), live = true) },
                onEnd = { state.endChange() },
                onPick = { state.setGround(Ground(it)) },
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GRADIENTS.forEach { g ->
                    val on = g.color == ground.color && g.color2 == ground.color2
                    Box(
                        Modifier
                            .size(52.dp, 36.dp)
                            .clip(PgShapes.Small)
                            .background(Brush.horizontalGradient(listOf(Color(g.color), Color(g.color2 ?: g.color))))
                            .border(if (on) 2.dp else 1.dp, if (on) Pg.colors.accent else Pg.colors.lineStrong, PgShapes.Small)
                            .clickable(role = Role.RadioButton) { state.setGround(g.copy(angle = ground.angle)) },
                    )
                }
            }
            SliderRow(
                "Angle", ground.angle, 0f..360f,
                { state.setGround(ground.copy(angle = it), live = true) },
                { state.endChange() },
            )
        }
    }
}

@Composable
fun PanelsSheet(state: EditorState, photos: PreviewPhotos) {
    val p = state.project
    val current = state.currentPanel
    val full = p.panels >= MAX_PANELS
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Kicker("Panels")
                Spacer(Modifier.height(4.dp))
                Caption("One per swipe, up to $MAX_PANELS.")
            }
            Stepper(p.panels, 1..MAX_PANELS, state::setPanels)
        }
        PanelStrip(state, photos, current)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                "%02d".format(current + 1),
                Modifier.padding(start = 4.dp, end = 8.dp),
                style = monoStyle(Pg.colors.accent, 13.sp, bold = true),
            )
            ToolChip("← Move", { state.movePanel(current, current - 1) }, enabled = current > 0)
            ToolChip("Move →", { state.movePanel(current, current + 1) }, enabled = current < p.panels - 1)
            ToolChip("Add before", { state.insertPanel(current) }, enabled = !full)
            ToolChip("Add after", { state.insertPanel(current + 1) }, enabled = !full)
            ToolChip("Duplicate", { state.duplicatePanel(current) }, enabled = !full)
            ToolChip("Delete", { state.deletePanel(current) }, danger = true, enabled = p.panels > 1)
        }
        Hairline()
        Column {
            Kicker("Ratio")
            Spacer(Modifier.height(8.dp))
            Segmented(Ratio.entries.map { it to it.label }, p.ratio, state::setRatio)
        }
    }
}

/** Every panel in miniature; tapping one brings it to the middle of the view. */
@Composable
private fun PanelStrip(state: EditorState, photos: PreviewPhotos, current: Int) {
    val c = Pg.colors
    val p = state.project
    val renderer = remember { SceneRenderer() }
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (i in 0 until p.panels) {
            val on = i == current
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(
                    Modifier
                        .height(58.dp)
                        .aspectRatio(PANEL_W / p.height)
                        .clip(PgShapes.Small)
                        .border(if (on) 2.dp else 1.dp, if (on) c.accent else c.line, PgShapes.Small)
                        .clickable(role = Role.Tab) { state.view.showPanel(i, p) },
                ) {
                    photos.version
                    val scale = size.width / PANEL_W
                    drawContext.canvas.nativeCanvas.apply {
                        save()
                        scale(scale, scale)
                        translate(-i * PANEL_W, 0f)
                        clipRect(i * PANEL_W, 0f, (i + 1) * PANEL_W, p.height)
                        val panel = Bounds(i * PANEL_W, 0f, (i + 1) * PANEL_W, p.height)
                        renderer.draw(this, p, photos, RenderMode.EXPORT, outputScale = scale, visible = panel)
                        restore()
                    }
                }
                Spacer(Modifier.height(3.dp))
                BasicText("%02d".format(i + 1), style = monoStyle(if (on) c.accent else c.textMute, 9.sp, bold = on))
            }
        }
    }
}

@Composable
fun LayersSheet(state: EditorState) {
    val c = Pg.colors
    val layers = state.project.items.reversed()
    if (layers.isEmpty()) {
        Caption("Nothing on the canvas yet.")
        return
    }
    LazyColumn(Modifier.heightIn(max = 240.dp)) {
        items(layers, key = { it.id }) { item ->
            val on = item.id == state.selectedId
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (on) c.accentSoft else Color.Transparent)
                    .clickable { state.select(item.id) }
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    layerName(item),
                    Modifier.weight(1f),
                    style = sansStyle(if (item.hidden) c.textGhost else c.text, 13.sp),
                    maxLines = 1,
                )
                IconButton(Glyph.UP, "Forward", { state.bringForward(item.id) }, enabled = item !== layers.first())
                IconButton(Glyph.DOWN, "Backward", { state.sendBackward(item.id) }, enabled = item !== layers.last())
                IconButton(if (item.hidden) Glyph.EYE_OFF else Glyph.EYE, "Visibility", { state.toggleHidden(item.id) })
                IconButton(
                    if (item.locked) Glyph.LOCK else Glyph.UNLOCK, "Lock",
                    { state.toggleLock(item.id) },
                    tint = if (item.locked) c.accent else c.textDim,
                )
            }
            Hairline()
        }
    }
}

private fun layerName(item: Item): String = when (item) {
    is Item.Photo -> if (item.file == null) "Empty frame" else "Photo"
    is Item.Text -> item.text.lineSequence().first().take(28)
    is Item.Sticker -> {
        val name = Stickers.get(item.sticker)?.name ?: "Sticker"
        if (isOverlay(item.sticker)) "$name (overlay)" else name
    }
}

@Composable
fun FontSheet(state: EditorState) {
    val c = Pg.colors
    val text = state.selected as? Item.Text ?: return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextFont.entries.forEach { font ->
            val on = text.font == font
            Column(
                Modifier
                    .height(72.dp)
                    .clip(PgShapes.Small)
                    .background(if (on) c.accentSoft else Color.Transparent)
                    .border(1.dp, if (on) c.accent else c.line, PgShapes.Small)
                    .clickable(role = Role.RadioButton) { state.setFont(font) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText("Aa", style = previewStyle(font, c.text))
                Spacer(Modifier.height(4.dp))
                BasicText(font.label.uppercase(), style = monoStyle(c.textDim, 8.sp), maxLines = 1)
            }
        }
    }
}

/** The very typeface the canvas draws with, so the tile can't disagree with the result. */
private fun previewStyle(font: TextFont, color: Color): TextStyle =
    TextStyle(fontFamily = FontFamily(Fonts.get(font)), fontSize = 24.sp, color = color)

@Composable
fun ItemColorSheet(state: EditorState) {
    val item = state.selected ?: return
    val color = when (item) {
        is Item.Text -> item.color
        is Item.Sticker -> item.color
        is Item.Photo -> item.borderColor
    }
    ColorPicker(
        color,
        onLive = { state.setColor(it, live = true) },
        onEnd = { state.endChange() },
        onPick = { state.setColor(it, live = false) },
    )
}
