package it.triplette.polygenscroll.ui.editor

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import it.triplette.polygenscroll.data.ClipPlayer
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.model.TextFont

/** Finger distance within which a handle is grabbed: generous, since they are small targets. */
private val HANDLE_REACH = 26.dp
private val ROTATE_KNOB_GAP = 34.dp

/** Below this on-screen length an edge handle would sit on top of the corners, so it's left out. */
private val EDGE_HANDLE_MIN_SIDE = 30.dp

@Composable
fun EditorCanvas(
    state: EditorState,
    photos: PreviewPhotos,
    onTapEmptyFrame: (Item.Photo) -> Unit,
    onEditText: (Item.Text) -> Unit,
    modifier: Modifier = Modifier,
    player: ClipPlayer? = null,
) {
    val c = Pg.colors
    val renderer = remember { SceneRenderer() }
    val source = remember(photos, player) { player?.over(photos) ?: photos }
    val density = LocalDensity.current
    val tapEmpty by rememberUpdatedState(onTapEmptyFrame)
    val editText by rememberUpdatedState(onEditText)
    val haptics = LocalHapticFeedback.current
    val indexPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.get(TextFont.MONO_BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    with(density) { state.view.configure(padTop = 28.dp.toPx(), padSide = 14.dp.toPx()) }

    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { state.view.resize(it, state.project) }
            .pointerInput(state) {
                editorGestures(
                    state,
                    onTapEmpty = { tapEmpty(it) },
                    onEditText = { editText(it) },
                    onCarry = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                )
            },
    ) {
        photos.version // A decode finishing must trigger a redraw.
        player?.version // So must a playing clip's next frame.
        val project = state.project
        val v = state.view
        val panelPx = PANEL_W * v.scale
        val canvasRect = Rect(v.x, v.y, v.x + project.width * v.scale, v.y + project.height * v.scale)

        drawContext.canvas.nativeCanvas.apply {
            save()
            clipRect(canvasRect.left, canvasRect.top, canvasRect.right, canvasRect.bottom)
            translate(v.x, v.y)
            scale(v.scale, v.scale)
            val inView = Bounds((0f - v.x) / v.scale, (0f - v.y) / v.scale, (size.width - v.x) / v.scale, (size.height - v.y) / v.scale)
            renderer.draw(this, player?.shown(project) ?: project, source, RenderMode.EDIT, outputScale = v.scale, visible = inView)
            restore()

            // Panel numbers above the canvas, so the current swipe is always known.
            indexPaint.textSize = 10.dp.toPx()
            indexPaint.color = c.textMute.toArgb()
            for (i in 0 until project.panels) {
                drawText(
                    "%02d".format(i + 1),
                    v.x + (i + 0.5f) * panelPx,
                    v.y - 8.dp.toPx(),
                    indexPaint,
                )
            }
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        for (i in 1 until project.panels) {
            val sx = v.x + i * panelPx
            drawLine(Color.Black.copy(alpha = 0.5f), Offset(sx, canvasRect.top), Offset(sx, canvasRect.bottom), 2.dp.toPx())
            drawLine(c.accent, Offset(sx, canvasRect.top), Offset(sx, canvasRect.bottom), 1.dp.toPx(), pathEffect = dash)
        }
        drawRect(c.lineStrong, canvasRect.topLeft, canvasRect.size, style = Stroke(1.dp.toPx()))

        state.guides.xs.forEach { gx ->
            val sx = v.x + gx * v.scale
            drawLine(c.accent, Offset(sx, 0f), Offset(sx, size.height), 1.5.dp.toPx())
        }
        state.guides.ys.forEach { gy ->
            val sy = v.y + gy * v.scale
            drawLine(c.accent, Offset(0f, sy), Offset(size.width, sy), 1.5.dp.toPx())
        }

        val carried = state.swapFrom?.let { state.project.item(it) as? Item.Photo }
        if (carried != null) {
            drawCarry(carried, state, photos, renderer, c.accent)
        } else {
            state.selected?.let { drawSelection(it, state, c.accent, c.bg) }
        }
    }
}

/** The frame a carried photo came from, the frame it would land in, and the photo itself under the finger. */
private fun DrawScope.drawCarry(photo: Item.Photo, state: EditorState, photos: PreviewPhotos, renderer: SceneRenderer, accent: Color) {
    val v = state.view
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
    fun outline(item: Item, fill: Boolean, dashed: Boolean) {
        val b = item.box
        val centre = v.toScreen(b.cx, b.cy)
        val w = b.w * v.scale
        val h = b.h * v.scale
        withTransform({
            translate(centre.x, centre.y)
            rotate(b.rot, Offset.Zero)
        }) {
            val size = androidx.compose.ui.geometry.Size(w, h)
            if (fill) drawRect(accent.copy(alpha = 0.28f), Offset(-w / 2, -h / 2), size)
            drawRect(accent, Offset(-w / 2, -h / 2), size, style = Stroke(2.dp.toPx(), pathEffect = if (dashed) dash else null))
        }
    }
    outline(photo, fill = false, dashed = true)
    state.swapTo?.let { id -> state.project.item(id)?.let { outline(it, fill = true, dashed = false) } }

    // The photo itself rides under the finger at a fixed size, lifted above the finger so it stays visible.
    val longest = 96.dp.toPx()
    val aspect = photo.box.w / photo.box.h
    val gw = if (aspect >= 1f) longest else longest * aspect
    val gh = if (aspect >= 1f) longest / aspect else longest
    val at = state.swapAt - Offset(0f, gh / 2 + 24.dp.toPx())
    val ghost = photo.copy(
        box = photo.box.copy(cx = gw / 2, cy = gh / 2, w = gw, h = gh, rot = 0f),
        border = 0f, chin = 0f, shadow = false, radius = 6.dp.toPx(), opacity = 0.9f,
    )
    drawContext.canvas.nativeCanvas.apply {
        save()
        translate(at.x - gw / 2, at.y - gh / 2)
        renderer.drawItem(this, ghost, photos, RenderMode.EDIT, outputScale = 1f)
        restore()
    }
    drawRect(accent, at - Offset(gw / 2, gh / 2), androidx.compose.ui.geometry.Size(gw, gh), style = Stroke(1.5.dp.toPx()))
}

private fun DrawScope.drawSelection(item: Item, state: EditorState, accent: Color, knob: Color) {
    val v = state.view
    val b = item.box
    val centre = v.toScreen(b.cx, b.cy)
    val w = b.w * v.scale
    val h = b.h * v.scale
    withTransform({
        translate(centre.x, centre.y)
        rotate(b.rot, Offset.Zero)
    }) {
        val line = if (state.cropping) 2.dp.toPx() else 1.5.dp.toPx()
        drawRect(Color.Black.copy(alpha = 0.35f), Offset(-w / 2 - 1, -h / 2 - 1), androidx.compose.ui.geometry.Size(w + 2, h + 2), style = Stroke(line + 2))
        drawRect(accent, Offset(-w / 2, -h / 2), androidx.compose.ui.geometry.Size(w, h), style = Stroke(line))
        if (item.locked) return@withTransform
        if (state.cropping) {
            // Rule of thirds while recropping.
            for (i in 1..2) {
                val tx = -w / 2 + w * i / 3
                val ty = -h / 2 + h * i / 3
                drawLine(accent.copy(alpha = 0.6f), Offset(tx, -h / 2), Offset(tx, h / 2), 1.dp.toPx())
                drawLine(accent.copy(alpha = 0.6f), Offset(-w / 2, ty), Offset(w / 2, ty), 1.dp.toPx())
            }
            return@withTransform
        }
        val s = 5.dp.toPx()
        fun square(x: Float, y: Float) {
            drawRect(knob, Offset(x - s, y - s), androidx.compose.ui.geometry.Size(s * 2, s * 2))
            drawRect(accent, Offset(x - s, y - s), androidx.compose.ui.geometry.Size(s * 2, s * 2), style = Stroke(1.5.dp.toPx()))
        }
        square(-w / 2, -h / 2)
        square(w / 2, -h / 2)
        square(-w / 2, h / 2)
        square(w / 2, h / 2)
        val minSide = EDGE_HANDLE_MIN_SIDE.toPx()
        if (h >= minSide) {
            square(-w / 2, 0f)
            square(w / 2, 0f)
        }
        if (item !is Item.Text && w >= minSide) {
            square(0f, -h / 2)
            square(0f, h / 2)
        }
        val knobY = -h / 2 - ROTATE_KNOB_GAP.toPx()
        drawLine(accent, Offset(0f, -h / 2), Offset(0f, knobY), 1.dp.toPx())
        drawCircle(accent, 8.dp.toPx(), Offset(0f, knobY))
    }
}

private enum class Touch { PAN, MOVE, HANDLE, CROP }

/**
 * One finger: drag the selected item, drag a handle, or pan the canvas. Dragging never moves an
 * unselected item, so swiping along a dense layout can't knock anything out of place.
 * Two fingers: transform the selected item if the gesture began on it, otherwise zoom the view.
 */
private suspend fun PointerInputScope.editorGestures(
    state: EditorState,
    onTapEmpty: (Item.Photo) -> Unit,
    onEditText: (Item.Text) -> Unit,
    onCarry: () -> Unit,
) {
    var lastTapAt = 0L
    var lastTapId: String? = null
    val reach = HANDLE_REACH.toPx()
    val knobGap = ROTATE_KNOB_GAP.toPx()
    val edgeMin = EDGE_HANDLE_MIN_SIDE.toPx()
    val snapPx = 7.dp.toPx()
    val slop = viewConfiguration.touchSlop

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val view = state.view
        val selected = state.selected
        val startCanvas = view.toCanvas(down.position)
        val handle = if (selected != null && !selected.locked && !state.cropping) {
            handleAt(selected, down.position, view, reach, knobGap, edgeMin)
        } else null
        val touch = when {
            state.cropping && selected is Item.Photo -> Touch.CROP
            handle != null -> Touch.HANDLE
            selected != null && !selected.locked && selected.box.contains(startCanvas.x, startCanvas.y) -> Touch.MOVE
            else -> Touch.PAN
        }
        var moved = false
        var total = Offset.Zero
        var twoFinger = false
        var pinchItem = false
        var rawCx = selected?.box?.cx ?: 0f
        var rawCy = selected?.box?.cy ?: 0f

        // Holding still on a photo picks it up, to drop onto another frame.
        val carry = if (touch == Touch.PAN || touch == Touch.MOVE) {
            (state.hit(startCanvas.x, startCanvas.y, 0f) as? Item.Photo)?.takeIf { it.file != null && !it.cutout }
        } else null
        var hold = HOLD_MOVED
        if (carry != null) {
            hold = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var outcome = HOLD_MOVED
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        outcome = HOLD_UP
                        break
                    }
                    if (pressed.size > 1) break
                    if ((pressed[0].position - down.position).getDistance() > slop) {
                        // Catch up on the movement the wait held back.
                        val delta = pressed[0].position - down.position
                        total = delta
                        moved = true
                        when (touch) {
                            Touch.PAN -> view.pan(delta.x, delta.y, state.project)
                            else -> {
                                rawCx += delta.x / view.scale
                                rawCy += delta.y / view.scale
                                state.moveSelected(rawCx, rawCy, snapPx / view.scale)
                            }
                        }
                        pressed[0].consume()
                        break
                    }
                }
                outcome
            } ?: HOLD_CARRY
        }
        if (hold == HOLD_CARRY && carry != null) {
            carryPhoto(state, carry, down.position, onCarry)
            return@awaitEachGesture
        }

        if (hold != HOLD_UP) do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                if (!twoFinger) {
                    twoFinger = true
                    moved = true
                    state.guides = Guides()
                    pinchItem = touch == Touch.MOVE || touch == Touch.CROP
                }
                val zoom = event.calculateZoom()
                val pan = event.calculatePan()
                val scale = view.scale
                when {
                    touch == Touch.CROP -> state.cropSelected(pan.x / scale, pan.y / scale, zoom)
                    pinchItem -> state.pinchSelected(pan.x / scale, pan.y / scale, zoom, event.calculateRotation())
                    else -> {
                        view.zoomAround(event.calculateCentroid(), zoom, state.project)
                        view.pan(pan.x, pan.y, state.project)
                    }
                }
            } else if (pressed.size == 1 && !twoFinger) {
                val change = pressed[0]
                val delta = change.position - change.previousPosition
                total += delta
                if (!moved && total.getDistance() > slop) moved = true
                if (moved) {
                    val scale = view.scale
                    when (touch) {
                        Touch.PAN -> view.pan(delta.x, delta.y, state.project)
                        Touch.MOVE -> {
                            rawCx += delta.x / scale
                            rawCy += delta.y / scale
                            state.moveSelected(rawCx, rawCy, snapPx / scale)
                        }
                        Touch.HANDLE -> if (selected != null && handle != null) {
                            state.dragHandle(selected, handle, startCanvas, view.toCanvas(change.position))
                        }
                        Touch.CROP -> state.cropSelected(delta.x / scale, delta.y / scale, 1f)
                    }
                }
            }
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        } while (event.changes.any { it.pressed })

        state.guides = Guides()
        state.endChange()

        if (!moved) {
            // The touch's own timestamp, so a busy UI thread can't stretch a double tap apart.
            val now = down.uptimeMillis
            val hit = state.hit(startCanvas.x, startCanvas.y, 0f)
            val isDouble = hit != null && hit.id == lastTapId && now - lastTapAt < DOUBLE_TAP_MS
            lastTapAt = now
            lastTapId = hit?.id
            when {
                state.cropping -> state.cropping = false
                isDouble && hit is Item.Text -> onEditText(hit)
                isDouble && hit is Item.Photo && hit.file != null -> state.cropping = true
                hit is Item.Photo && hit.file == null -> {
                    state.select(hit.id)
                    onTapEmpty(hit)
                }
                hit != null -> state.select(hit.id)
                else -> state.select(null)
            }
        }
    }
}

private const val DOUBLE_TAP_MS = 320L

private const val HOLD_UP = 0
private const val HOLD_MOVED = 1
private const val HOLD_CARRY = 2

/** Within this of the left or right edge, a carried photo scrolls the canvas along. */
private val CARRY_EDGE = 44.dp
private val CARRY_SPEED = 14.dp

/**
 * Carries a photo under the finger until it lifts. Dropping it on another frame swaps the two;
 * anywhere else puts it back. Holding near an edge scrolls, so any panel can be reached.
 */
private suspend fun AwaitPointerEventScope.carryPhoto(
    state: EditorState,
    photo: Item.Photo,
    start: Offset,
    onCarry: () -> Unit,
) {
    val edge = CARRY_EDGE.toPx()
    val speed = CARRY_SPEED.toPx()
    var at = start
    state.beginSwap(photo.id, start)
    onCarry()
    while (true) {
        // A short timeout keeps the edge scroll going while the finger rests there.
        val event = withTimeoutOrNull(16) { awaitPointerEvent() }
        if (event != null) {
            val finger = event.changes.firstOrNull { it.pressed } ?: break
            at = finger.position
            event.changes.forEach { it.consume() }
        }
        val width = size.width
        val push = when {
            at.x < edge -> speed * (1f - at.x / edge)
            at.x > width - edge -> -speed * (1f - (width - at.x) / edge)
            else -> 0f
        }
        if (push != 0f) state.view.pan(push, 0f, state.project)
        state.hoverSwap(at)
    }
    state.endSwap()
}

/** The closest handle within reach, so neighbours on a small item can't shadow each other. */
private fun handleAt(item: Item, screen: Offset, view: Viewport, reach: Float, knobGap: Float, edgeMin: Float): Handle? {
    val b = item.box
    val p = view.toCanvas(screen)
    val l = b.toLocal(p.x, p.y)
    val w = b.w / 2
    val h = b.h / 2
    val candidates = buildList {
        add(Handle.ROTATE to Offset(0f, -h - knobGap / view.scale))
        add(Handle.NW to Offset(-w, -h))
        add(Handle.NE to Offset(w, -h))
        add(Handle.SW to Offset(-w, h))
        add(Handle.SE to Offset(w, h))
        if (b.h * view.scale >= edgeMin) {
            add(Handle.E to Offset(w, 0f))
            add(Handle.W to Offset(-w, 0f))
        }
        if (item !is Item.Text && b.w * view.scale >= edgeMin) {
            add(Handle.N to Offset(0f, -h))
            add(Handle.S to Offset(0f, h))
        }
    }
    val touch = Offset(l.x, l.y)
    val (handle, position) = candidates.minBy { (it.second - touch).getDistanceSquared() }
    return handle.takeIf { (position - touch).getDistance() * view.scale < reach }
}
