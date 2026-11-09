package it.triplette.polygenscroll.ui.editor

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.data.filmstrip
import it.triplette.polygenscroll.model.FrameShape
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.render.Film
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.ui.components.Caption
import it.triplette.polygenscroll.ui.components.Kicker
import it.triplette.polygenscroll.ui.components.Segmented
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

// --- trim ---------------------------------------------------------------------------------------

private const val STRIP_FRAMES = 8
private const val MIN_TRIM_MS = 500

/** Which part of a clip plays: a filmstrip with a handle at each end, or drag the middle to slide it. */
@Composable
fun TrimSheet(state: EditorState, resolve: (String) -> File, onTrimmed: (Item.Photo) -> Unit) {
    val c = Pg.colors
    val clip = state.selected as? Item.Photo ?: return
    val video = clip.video ?: return
    val strip by produceState<List<ImageBitmap>>(emptyList(), video) {
        value = withContext(Dispatchers.IO) {
            runCatching { filmstrip(resolve(video), clip.videoMs, STRIP_FRAMES, 96).map { it.asImageBitmap() } }.getOrDefault(emptyList())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Trim", Modifier.weight(1f))
            BasicText(
                "%s – %s · %s".format(seconds(clip.trimStart), seconds(clip.clipEndMs), seconds(clip.clipLengthMs)),
                style = monoStyle(c.text, 11.sp, bold = true),
            )
        }
        TrimBar(
            durationMs = clip.videoMs,
            start = clip.trimStart,
            end = clip.clipEndMs,
            strip = strip,
            onChange = state::setTrimLive,
            onEnd = {
                state.endChange()
                (state.selected as? Item.Photo)?.let(onTrimmed)
            },
        )
        Caption("Of %s. A panel runs as long as its longest clip, up to a minute; shorter ones loop.".format(seconds(clip.videoMs)))
    }
}

private fun seconds(ms: Int) = "%.1f s".format(ms / 1000f)

@Composable
private fun TrimBar(
    durationMs: Int,
    start: Int,
    end: Int,
    strip: List<ImageBitmap>,
    onChange: (Int, Int) -> Unit,
    onEnd: () -> Unit,
) {
    val c = Pg.colors
    val current by rememberUpdatedState(start to end)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onEnd)
    val shortest = minOf(MIN_TRIM_MS, durationMs)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            // The handles rest near the screen edges, where a drag would otherwise mean Back.
            .systemGestureExclusion()
            .pointerInput(durationMs) {
                val inset = 12.dp.toPx()
                val grab = 28.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val span = (size.width - inset * 2).coerceAtLeast(1f)
                    val msPerPx = durationMs / span
                    val (s0, e0) = current
                    val sx = inset + s0 / msPerPx
                    val ex = inset + e0 / msPerPx
                    val x = down.position.x
                    // Nearest handle within reach; inside the range otherwise slides the whole range.
                    val target = when {
                        abs(x - sx) <= grab && abs(x - sx) <= abs(x - ex) -> 0
                        abs(x - ex) <= grab -> 1
                        x in sx..ex -> 2
                        else -> -1
                    }
                    if (target < 0) return@awaitEachGesture
                    var moved = false
                    do {
                        val event = awaitPointerEvent()
                        val p = event.changes.firstOrNull() ?: break
                        if (!p.pressed) break
                        val dms = ((p.position.x - x) * msPerPx).roundToInt()
                        when (target) {
                            0 -> change((s0 + dms).coerceIn(0, e0 - shortest), e0)
                            1 -> change(s0, (e0 + dms).coerceIn(s0 + shortest, durationMs))
                            else -> {
                                val len = e0 - s0
                                val s = (s0 + dms).coerceIn(0, durationMs - len)
                                change(s, s + len)
                            }
                        }
                        moved = true
                        if (p.positionChange() != Offset.Zero) p.consume()
                    } while (true)
                    if (moved) finish()
                }
            },
    ) {
        val inset = 12.dp.toPx()
        val w = size.width - inset * 2
        val h = size.height
        val top = 6.dp.toPx()
        val bh = h - top * 2
        // The filmstrip, each frame cropped to fill its cell.
        if (strip.isNotEmpty()) {
            val cell = w / strip.size
            strip.forEachIndexed { i, img ->
                val aspect = img.width / img.height.toFloat()
                val cellAspect = cell / bh
                val srcW = if (aspect > cellAspect) (img.height * cellAspect).toInt() else img.width
                val srcH = if (aspect > cellAspect) img.height else (img.width / cellAspect).toInt()
                drawImage(
                    img,
                    srcOffset = IntOffset((img.width - srcW) / 2, (img.height - srcH) / 2),
                    srcSize = IntSize(srcW.coerceAtLeast(1), srcH.coerceAtLeast(1)),
                    dstOffset = IntOffset((inset + cell * i).roundToInt(), top.roundToInt()),
                    dstSize = IntSize(cell.roundToInt() + 1, bh.roundToInt()),
                )
            }
        } else {
            drawRect(c.panel2, Offset(inset, top), Size(w, bh))
        }
        val sx = inset + w * start / durationMs.coerceAtLeast(1)
        val ex = inset + w * end / durationMs.coerceAtLeast(1)
        val shade = Color.Black.copy(alpha = 0.62f)
        drawRect(shade, Offset(inset, top), Size(sx - inset, bh))
        drawRect(shade, Offset(ex, top), Size(inset + w - ex, bh))
        drawRect(c.accent, Offset(sx, top), Size(ex - sx, bh), style = Stroke(2.dp.toPx()))
        val hw = 8.dp.toPx()
        drawRect(c.accent, Offset(sx - hw, top), Size(hw, bh))
        drawRect(c.accent, Offset(ex, top), Size(hw, bh))
        val grip = Color.White
        drawLine(grip, Offset(sx - hw / 2, h / 2 - 8.dp.toPx()), Offset(sx - hw / 2, h / 2 + 8.dp.toPx()), 1.5.dp.toPx())
        drawLine(grip, Offset(ex + hw / 2, h / 2 - 8.dp.toPx()), Offset(ex + hw / 2, h / 2 + 8.dp.toPx()), 1.5.dp.toPx())
    }
}

// --- look ---------------------------------------------------------------------------------------

/** Presets as tiles of the post's own first photo, then the controls under them. */
@Composable
fun LookSheet(state: EditorState, photos: PreviewPhotos) {
    var tab by rememberSaveable { mutableStateOf("presets") }
    val look = state.project.look
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Segmented(listOf("presets" to "Presets", "adjust" to "Adjust"), tab, { tab = it })
            Spacer(Modifier.weight(1f))
            BasicText(
                (look.name.ifEmpty { if (look.isNone) "None" else "Custom" }).uppercase(),
                style = monoStyle(Pg.colors.accent, 11.sp, bold = true),
            )
        }
        if (tab == "presets") LookPresets(state, photos) else LookControls(state)
    }
}

@Composable
private fun LookPresets(state: EditorState, photos: PreviewPhotos) {
    val sample = state.project.items.firstOrNull { it is Item.Photo && it.file != null && !it.hidden } as? Item.Photo
    val current = state.project.look
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf(Look.NONE) + Look.PRESETS).forEach { preset ->
            val on = if (preset.isNone) current.isNone else current.name == preset.name
            LookTile(preset, sample, photos, on) { state.setLook(preset) }
        }
    }
    Caption("Applies to every photo and clip in the post, in the editor and the export.")
}

@Composable
private fun LookTile(look: Look, sample: Item.Photo?, photos: PreviewPhotos, on: Boolean, onClick: () -> Unit) {
    val c = Pg.colors
    val paint = remember(look) {
        Paint(Paint.FILTER_BITMAP_FLAG).apply { if (look.hasColour) colorFilter = ColorMatrixColorFilter(look.matrix()) }
    }
    val overlayPaint = remember { Paint() }
    val overlayMatrix = remember { Matrix() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(62.dp)
                .clip(PgShapes.Small)
                .border(if (on) 2.dp else 1.dp, if (on) c.accent else c.line, PgShapes.Small)
                .clickable(role = Role.RadioButton, onClick = onClick),
        ) {
            photos.version
            val side = size.minDimension
            val bitmap: Bitmap? = sample?.file?.let { photos.get(it, side.toInt(), side.toInt()) }
            if (bitmap == null) {
                drawRect(c.panel2)
            } else {
                // Centre-cropped to the square tile.
                val s = side / minOf(bitmap.width, bitmap.height)
                val dw = bitmap.width * s
                val dh = bitmap.height * s
                val canvas = drawContext.canvas.nativeCanvas
                canvas.drawBitmap(
                    bitmap, null,
                    RectF((size.width - dw) / 2, (size.height - dh) / 2, (size.width + dw) / 2, (size.height + dh) / 2),
                    paint,
                )
                // Vignette, leak and grain as the frame itself gets them, over the visible square.
                val tile = RectF(0f, 0f, size.width, size.height)
                Film.overlays(look, tile, 255, 1f, sample?.id.hashCode(), overlayPaint, overlayMatrix) { canvas.drawRect(tile, it) }
            }
        }
        Spacer(Modifier.height(3.dp))
        BasicText(
            (if (look.isNone) "None" else look.name).uppercase(),
            style = monoStyle(if (on) c.accent else c.textDim, 8.sp, bold = on),
            maxLines = 1,
        )
    }
}

@Composable
private fun LookControls(state: EditorState) {
    val look = state.project.look
    fun set(next: Look) = state.setLook(next.copy(name = ""), live = true)
    Column(Modifier.heightIn(max = 230.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SliderRow("Expose", look.exposure, -1f..1f, { set(look.copy(exposure = it)) }, state::endChange)
        SliderRow("Contrast", look.contrast, -1f..1f, { set(look.copy(contrast = it)) }, state::endChange)
        SliderRow("Colour", look.saturation, -1f..1f, { set(look.copy(saturation = it)) }, state::endChange)
        SliderRow("Warmth", look.warmth, -1f..1f, { set(look.copy(warmth = it)) }, state::endChange)
        SliderRow("Fade", look.fade, 0f..1f, { set(look.copy(fade = it)) }, state::endChange)
        SliderRow("Vignette", look.vignette, 0f..1f, { set(look.copy(vignette = it)) }, state::endChange)
        SliderRow("Grain", look.grain, 0f..1f, { set(look.copy(grain = it)) }, state::endChange)
        SliderRow("Leak", look.leak, 0f..1f, { set(look.copy(leak = it)) }, state::endChange)
        if (look.tone != 0) {
            SliderRow("Tone", look.toneAmount, 0f..1f, { set(look.copy(toneAmount = it)) }, state::endChange)
        }
    }
}

// --- shape --------------------------------------------------------------------------------------

@Composable
fun ShapeSheet(state: EditorState) {
    val c = Pg.colors
    val photo = state.selected as? Item.Photo ?: return
    val renderer = remember { SceneRenderer() }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FrameShape.entries.forEach { shape ->
                val on = photo.shape == shape
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(
                        Modifier
                            .size(52.dp)
                            .clip(PgShapes.Small)
                            .background(if (on) c.accentSoft else Color.Transparent)
                            .border(1.dp, if (on) c.accent else c.line, PgShapes.Small)
                            .clickable(role = Role.RadioButton) { state.setShape(shape) }
                            .padding(9.dp),
                    ) {
                        paint.color = (if (on) c.accent else c.textDim).toArgb()
                        val r = RectF(0f, 0f, size.width, size.height)
                        drawContext.canvas.nativeCanvas.drawPath(renderer.shapePath(shape, r), paint)
                    }
                    Spacer(Modifier.height(3.dp))
                    BasicText(shape.label.uppercase(), style = monoStyle(if (on) c.accent else c.textDim, 8.sp, bold = on), maxLines = 1)
                }
            }
        }
        Caption(if (photo.shape.edged) "With a mat, the photo inside stays square-cornered, like a print." else "Mats and shadows follow the shape.")
    }
}
