package it.triplette.polygenscroll.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import it.triplette.polygenscroll.data.Cutout
import it.triplette.polygenscroll.data.Imported
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.FrameShape
import it.triplette.polygenscroll.model.Ground
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.model.coverRect
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.Motion
import it.triplette.polygenscroll.model.Soundtrack
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.TextAlign
import it.triplette.polygenscroll.model.TextFont
import it.triplette.polygenscroll.model.cropped
import it.triplette.polygenscroll.model.deletePanel
import it.triplette.polygenscroll.model.duplicatePanel
import it.triplette.polygenscroll.model.fitIntoPanel
import it.triplette.polygenscroll.model.insertPanel
import it.triplette.polygenscroll.model.isOverlay
import it.triplette.polygenscroll.model.luminance
import it.triplette.polygenscroll.model.movePanel
import it.triplette.polygenscroll.model.panelOf
import it.triplette.polygenscroll.model.snapAngle
import it.triplette.polygenscroll.model.snapBox
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.render.StickerDef
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/** Pan and zoom over the canvas: screen = canvas * scale + (x, y). */
@Stable
class Viewport {
    var scale by mutableFloatStateOf(0.2f)
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    var size by mutableStateOf(IntSize.Zero)
        private set

    /** True until the user zooms: while set, the canvas keeps fitting the available height. */
    private var autoFit = true
    private var padTop = 0f
    private var padSide = 0f

    fun toCanvas(p: Offset) = Offset((p.x - x) / scale, (p.y - y) / scale)
    fun toScreen(cx: Float, cy: Float) = Offset(cx * scale + x, cy * scale + y)

    fun configure(padTop: Float, padSide: Float) {
        this.padTop = padTop
        this.padSide = padSide
    }

    /** Called on layout: the viewport shrinks when a sheet opens and grows when it closes. */
    fun resize(next: IntSize, project: Project) {
        if (next == size || next.width == 0 || next.height == 0) return
        val first = size == IntSize.Zero
        val anchor = if (first) Offset(PANEL_W / 2, project.height / 2)
        else toCanvas(Offset(size.width / 2f, size.height / 2f))
        size = next
        if (autoFit) scale = fitScale(project)
        if (first) {
            x = padSide
            y = (next.height + padTop - project.height * scale) / 2
        } else {
            x = next.width / 2f - anchor.x * scale
            y = next.height / 2f - anchor.y * scale
        }
        clamp(project)
    }

    private fun fitScale(project: Project): Float {
        val h = (size.height - padTop - padSide) / project.height
        val w = (size.width - padSide * 2) / PANEL_W
        return min(h, w).coerceAtLeast(0.01f)
    }

    fun fitHeight(project: Project) {
        autoFit = true
        val centre = currentPanel(project)
        scale = fitScale(project)
        x = size.width / 2f - (centre + 0.5f) * PANEL_W * scale
        y = (size.height + padTop - project.height * scale) / 2
        clamp(project)
    }

    /** The whole post on screen at once. */
    fun fitAll(project: Project) {
        autoFit = false
        scale = min(
            (size.width - padSide * 2) / project.width,
            (size.height - padTop - padSide) / project.height,
        ).coerceAtLeast(0.01f)
        x = (size.width - project.width * scale) / 2
        y = (size.height + padTop - project.height * scale) / 2
    }

    val showingAll: Boolean get() = !autoFit

    fun zoomAround(centroid: Offset, factor: Float, project: Project) {
        autoFit = false
        val min = min(fitScale(project) * 0.3f, (size.width - padSide * 2) / project.width)
        val next = (scale * factor).coerceIn(min, 3f)
        val anchor = toCanvas(centroid)
        scale = next
        x = centroid.x - anchor.x * next
        y = centroid.y - anchor.y * next
        clamp(project)
    }

    fun pan(dx: Float, dy: Float, project: Project) {
        x += dx
        y += dy
        clamp(project)
    }

    /** Keeps at least a third of the viewport over the canvas, so it can't be lost. */
    fun clamp(project: Project) {
        val w = project.width * scale
        val h = project.height * scale
        val keepX = size.width / 3f
        val keepY = size.height / 3f
        x = x.coerceIn(min(keepX - w, padSide), max(size.width - keepX, padSide))
        y = y.coerceIn(min(keepY - h, 0f), max(size.height - keepY, 0f))
    }

    fun currentPanel(project: Project): Int =
        (((size.width / 2f - x) / scale) / PANEL_W).toInt().coerceIn(0, project.panels - 1)

    fun showPanel(panel: Int, project: Project) {
        x = size.width / 2f - (panel + 0.5f) * PANEL_W * scale
        clamp(project)
    }

    /** The part of the canvas on screen. */
    fun visible(): Bounds = Bounds(-x / scale, -y / scale, (size.width - x) / scale, (size.height - y) / scale)
}

enum class EditorSheet { STICKERS, GROUND, PANELS, LAYERS, FONT, COLOR, OPACITY, CORNERS, BORDER, SPACING, TRIM, LOOK, SHAPE, MOTION, SOUND }

/** What a corner, edge or rotate knob does. */
enum class Handle { NW, NE, SW, SE, N, S, E, W, ROTATE }

data class Guides(val xs: List<Float> = emptyList(), val ys: List<Float> = emptyList())

/**
 * Everything the editor screen acts on. The project is immutable, so a history entry is just
 * the previous value: gestures update it live and push one entry when the finger lifts.
 */
@Stable
class EditorState(
    initial: Project,
    private val onChanged: (Project) -> Unit,
) {
    var project by mutableStateOf(initial)
        private set
    var selectedId by mutableStateOf<String?>(null)
    var cropping by mutableStateOf(false)
    var sheet by mutableStateOf<EditorSheet?>(null)
    var guides by mutableStateOf(Guides())
    var editingText by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var busy by mutableStateOf<String?>(null)

    /** Clips move in the editor while set; otherwise they show their stills. */
    var playing by mutableStateOf(false)

    val view = Viewport()
    private val renderer = SceneRenderer()

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    var historyVersion by mutableIntStateOf(0)
        private set
    val canUndo: Boolean get() { historyVersion; return undoStack.isNotEmpty() }
    val canRedo: Boolean get() { historyVersion; return redoStack.isNotEmpty() }

    private var gestureBase: Project? = null

    val selected: Item? get() = project.item(selectedId)

    // --- history ------------------------------------------------------------------------------

    private fun pushHistory(previous: Project) {
        undoStack.addLast(previous)
        while (undoStack.size > HISTORY_LIMIT) undoStack.removeFirst()
        redoStack.clear()
        historyVersion++
    }

    fun commit(next: Project) {
        if (next == project) return
        pushHistory(project)
        project = next
        onChanged(next)
    }

    fun beginChange() {
        if (gestureBase == null) gestureBase = project
    }

    /** Live update during a gesture; nothing goes to history until [endChange]. */
    fun live(next: Project) {
        beginChange()
        project = next
    }

    fun endChange() {
        val base = gestureBase ?: return
        gestureBase = null
        if (base != project) {
            pushHistory(base)
            onChanged(project)
        }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(project)
        project = previous
        historyVersion++
        onChanged(project)
        cropping = false
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(project)
        project = next
        historyVersion++
        onChanged(project)
        cropping = false
    }

    // --- selection ----------------------------------------------------------------------------

    fun hit(x: Float, y: Float, slop: Float): Item? = project.items.lastOrNull { item ->
        !item.hidden && !item.locked && !(item is Item.Sticker && isOverlay(item.sticker)) && item.box.contains(x, y, slop)
    }

    fun select(id: String?) {
        if (id != selectedId) {
            selectedId = id
            sheet = if (sheet == EditorSheet.LAYERS) EditorSheet.LAYERS else null
        }
        if (id == null) cropping = false
    }

    private fun updateSelected(commit: Boolean = true, change: (Item) -> Item) {
        val item = selected ?: return
        val next = project.replace(change(item))
        if (commit) commit(next) else live(next)
    }

    // --- gestures on the selected item --------------------------------------------------------

    /** Dragging: `raw` is the unsnapped centre, kept by the gesture so snapping never sticks. */
    fun moveSelected(rawCx: Float, rawCy: Float, snapThreshold: Float) {
        val item = selected ?: return
        val snap = snapBox(item.box.copy(cx = rawCx, cy = rawCy), project, item.id, snapThreshold)
        guides = Guides(snap.xs, snap.ys)
        live(project.replace(item.with(item.box.copy(cx = snap.cx, cy = snap.cy))))
    }

    fun pinchSelected(dx: Float, dy: Float, zoom: Float, rotation: Float) {
        val item = selected ?: return
        val f = zoom.coerceIn(0.5f, 2f)
        val scaled = clampScale(item, f)
        val b = scaled.box
        live(project.replace(scaled.with(b.copy(cx = b.cx + dx, cy = b.cy + dy, rot = b.rot + rotation))))
    }

    private fun clampScale(item: Item, f: Float): Item {
        val small = min(item.box.w, item.box.h) * f
        val large = max(item.box.w, item.box.h) * f
        if (small < MIN_SIZE && f < 1f) return item
        if (large > MAX_SIZE && f > 1f) return item
        return item.scaled(f)
    }

    /** Corner, edge or rotate-knob drag: always measured from where the gesture started. */
    fun dragHandle(start: Item, handle: Handle, startPoint: Offset, point: Offset) {
        val b = start.box
        val next: Item = when (handle) {
            Handle.ROTATE -> {
                val startAngle = Math.toDegrees(kotlin.math.atan2((startPoint.y - b.cy).toDouble(), (startPoint.x - b.cx).toDouble())).toFloat()
                val angle = Math.toDegrees(kotlin.math.atan2((point.y - b.cy).toDouble(), (point.x - b.cx).toDouble())).toFloat()
                start.with(b.copy(rot = snapAngle(b.rot + angle - startAngle)))
            }
            Handle.NW, Handle.NE, Handle.SW, Handle.SE -> {
                val d0 = (startPoint - Offset(b.cx, b.cy)).getDistance().coerceAtLeast(1f)
                val d1 = (point - Offset(b.cx, b.cy)).getDistance()
                val f = (d1 / d0).coerceAtLeast(MIN_SIZE / min(b.w, b.h))
                    .coerceAtMost(MAX_SIZE / max(b.w, b.h))
                start.scaled(f)
            }
            else -> {
                val d = b.rotateToLocal(point.x - startPoint.x, point.y - startPoint.y)
                val w = when (handle) {
                    Handle.E -> b.w + d.x
                    Handle.W -> b.w - d.x
                    else -> b.w
                }.coerceIn(MIN_SIZE, MAX_SIZE)
                val h = when (handle) {
                    Handle.S -> b.h + d.y
                    Handle.N -> b.h - d.y
                    else -> b.h
                }.coerceIn(MIN_SIZE, MAX_SIZE)
                // The opposite edge stays put, so the centre moves by half the growth.
                val lx = when (handle) { Handle.E -> (w - b.w) / 2; Handle.W -> -(w - b.w) / 2; else -> 0f }
                val ly = when (handle) { Handle.S -> (h - b.h) / 2; Handle.N -> -(h - b.h) / 2; else -> 0f }
                val shift = b.rotateToCanvas(lx, ly)
                start.with(b.copy(cx = b.cx + shift.x, cy = b.cy + shift.y, w = w, h = h))
            }
        }
        live(project.replace(remeasure(next)))
    }

    fun cropSelected(dx: Float, dy: Float, zoom: Float) {
        val item = selected as? Item.Photo ?: return
        live(project.replace(item.cropped(dx, dy, zoom)))
    }

    fun resetCrop() = updateSelected { (it as? Item.Photo)?.copy(zoom = 1f, panX = 0f, panY = 0f) ?: it }

    private fun remeasure(item: Item): Item =
        if (item is Item.Text) item.copy(box = item.box.copy(h = renderer.measureHeight(item))) else item

    // --- adding -------------------------------------------------------------------------------

    private fun newId() = UUID.randomUUID().toString().take(8)

    /** Ink that shows on the current ground, for new text and stickers. */
    private val ink: Int
        get() = if (luminance(project.ground.color) < 0.5f) 0xFFFFFFFF.toInt() else 0xFF0A0A0A.toInt()

    /** New photos land one per panel from the current one, so a batch doesn't pile up. */
    fun addPhotos(photos: List<Imported>) {
        if (photos.isEmpty()) return
        val start = view.currentPanel(project)
        val added = photos.mapIndexed { i, photo ->
            val aspect = photo.w / photo.h.toFloat().coerceAtLeast(1f)
            val (w, h) = fitIntoPanel(aspect, project.ratio)
            val panel = (start + i) % project.panels
            Item.Photo(
                newId(), Box((panel + 0.5f) * PANEL_W, project.height / 2, w, h),
                file = photo.file, pw = photo.w, ph = photo.h, video = photo.video, videoMs = photo.videoMs,
            )
        }
        commit(project.copy(items = project.items + added))
        // A batch leaves nothing selected, so the next swipe pans instead of dragging one photo.
        selectedId = added.singleOrNull()?.id
    }

    fun addFrame() {
        val panel = view.currentPanel(project)
        val (w, h) = fitIntoPanel(1f, project.ratio, 0.6f)
        val frame = Item.Photo(newId(), Box((panel + 0.5f) * PANEL_W, project.height / 2, w, h))
        commit(project.copy(items = project.items + frame))
        selectedId = frame.id
    }

    /** Fills empty frames in layering order; extra photos are placed freely so none is lost. */
    fun fillFrames(photos: List<Imported>) {
        val empty = project.emptyFrames.toMutableList()
        val extras = ArrayList<Imported>()
        var next = project
        photos.forEach { photo ->
            val frame = empty.removeFirstOrNull()
            if (frame == null) extras += photo
            else next = next.replace(frame.filledWith(photo))
        }
        commit(next)
        if (extras.isNotEmpty()) addPhotos(extras)
    }

    fun setPhoto(frameId: String, photo: Imported) {
        val frame = project.item(frameId) as? Item.Photo ?: return
        commit(project.replace(frame.filledWith(photo)))
    }

    private fun Item.Photo.filledWith(photo: Imported) = copy(
        file = photo.file, pw = photo.w, ph = photo.h, video = photo.video, videoMs = photo.videoMs,
        trimStart = 0, trimEnd = 0, zoom = 1f, panX = 0f, panY = 0f,
    )

    // --- clips --------------------------------------------------------------------------------

    /** Live while a trim handle moves; `end` at the clip's length means "to the end". */
    fun setTrimLive(start: Int, end: Int) = updateSelected(commit = false) { item ->
        val clip = item as? Item.Photo ?: return@updateSelected item
        if (clip.video == null) return@updateSelected item
        clip.copy(trimStart = start.coerceIn(0, clip.videoMs), trimEnd = if (end >= clip.videoMs) 0 else end)
    }

    /**
     * Swaps a clip's still for its frame at the new start. No history step of its own: the trim
     * already made one, so undo takes the old trim and the old still back together.
     */
    fun setPoster(id: String, video: String, trimStart: Int, file: String) {
        val item = project.item(id) as? Item.Photo ?: return
        if (item.video != video || item.trimStart != trimStart || gestureBase != null) return
        project = project.replace(item.copy(file = file))
        onChanged(project)
    }

    // --- look and shape -----------------------------------------------------------------------

    fun setLook(look: Look, live: Boolean = false) {
        val next = project.copy(look = look)
        if (live) live(next) else commit(next)
    }

    fun setShape(shape: FrameShape) = updateSelected { (it as? Item.Photo)?.copy(shape = shape) ?: it }

    // --- motion and sound ---------------------------------------------------------------------

    fun setMotion(motion: Motion) = updateSelected { (it as? Item.Photo)?.copy(motion = motion) ?: it }

    fun setMotionMs(ms: Int) = commit(project.copy(motionMs = ms))

    fun toggleMuted() = updateSelected { (it as? Item.Photo)?.copy(muted = !it.muted) ?: it }

    fun setSoundtrack(soundtrack: Soundtrack?, live: Boolean = false) {
        val next = project.copy(soundtrack = soundtrack)
        if (live) live(next) else commit(next)
    }

    /**
     * Puts a cut-out exactly over the subject it came from, one layer above its photo, so it
     * starts where the eye already sees it and can be pulled out of the frame from there.
     */
    fun addCutout(source: Item.Photo, cut: Cutout) {
        val cover = source.coverRect()
        val cw = cover.right - cover.left
        val ch = cover.bottom - cover.top
        val lx = cover.left + (cut.left + cut.right) / 2 / source.pw * cw
        val ly = cover.top + (cut.top + cut.bottom) / 2 / source.ph * ch
        val at = source.box.toCanvas(lx, ly)
        val w = (cut.right - cut.left) / source.pw * cw
        val h = (cut.bottom - cut.top) / source.ph * ch
        val item = Item.Photo(
            newId(), Box(at.x, at.y, w.coerceAtLeast(MIN_SIZE), h.coerceAtLeast(MIN_SIZE), source.box.rot),
            file = cut.file, pw = cut.w, ph = cut.h, cutout = true,
        )
        val items = project.items.toMutableList()
        val i = items.indexOfFirst { it.id == source.id }
        items.add(if (i < 0) items.size else i + 1, item)
        commit(project.copy(items = items))
        selectedId = item.id
        sheet = null
    }

    fun addText(text: String) {
        val panel = view.currentPanel(project)
        val item = remeasure(
            Item.Text(newId(), Box((panel + 0.5f) * PANEL_W, project.height / 2, PANEL_W * 0.8f, 120f), text, color = ink),
        )
        commit(project.copy(items = project.items + item))
        selectedId = item.id
    }

    fun setText(id: String, text: String) {
        val item = project.item(id) as? Item.Text ?: return
        if (text.isBlank()) {
            selectedId = null
            commit(project.copy(items = project.items.filterNot { it.id == id }))
        } else {
            commit(project.replace(remeasure(item.copy(text = text))))
        }
    }

    fun addSticker(def: StickerDef) {
        val item = if (def.overlay) {
            Item.Sticker(newId(), Box(project.width / 2, project.height / 2, project.width, project.height), def.id, 0xFFFFFFFF.toInt(), locked = true)
        } else {
            val panel = view.currentPanel(project)
            val w = PANEL_W * if (def.aspect > 2.5f) 0.6f else 0.3f
            Item.Sticker(newId(), Box((panel + 0.5f) * PANEL_W, project.height / 2, w, w / def.aspect), def.id, ink)
        }
        commit(project.copy(items = project.items + item))
        selectedId = item.id
    }

    // --- item actions -------------------------------------------------------------------------

    fun duplicateSelected() {
        val item = selected ?: return
        val b = item.box
        val copy = item.with(id = newId(), box = b.copy(cx = b.cx + 48f, cy = b.cy + 48f), locked = false)
        commit(project.copy(items = project.items + copy))
        selectedId = copy.id
    }

    fun deleteSelected() {
        val id = selectedId ?: return
        selectedId = null
        cropping = false
        sheet = null
        commit(project.copy(items = project.items.filterNot { it.id == id }))
    }

    fun bringForward(id: String = selectedId ?: "") = reorder(id, 1)
    fun sendBackward(id: String = selectedId ?: "") = reorder(id, -1)

    private fun reorder(id: String, by: Int) {
        val items = project.items.toMutableList()
        val i = items.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in items.indices) return
        items.add(j, items.removeAt(i))
        commit(project.copy(items = items))
    }

    fun toggleLock(id: String) {
        val item = project.item(id) ?: return
        commit(project.replace(item.with(locked = !item.locked)))
    }

    fun toggleHidden(id: String) {
        val item = project.item(id) ?: return
        commit(project.replace(item.with(hidden = !item.hidden)))
    }

    fun setOpacityLive(v: Float) = updateSelected(commit = false) { it.with(opacity = v) }
    fun setRadiusLive(v: Float) = updateSelected(commit = false) { (it as? Item.Photo)?.copy(radius = v) ?: it }
    fun setBorderLive(v: Float) = updateSelected(commit = false) { (it as? Item.Photo)?.copy(border = v) ?: it }
    fun setTrackingLive(v: Float) = updateSelected(commit = false) { remeasure((it as? Item.Text)?.copy(tracking = v) ?: it) }

    fun toggleShadow() = updateSelected { (it as? Item.Photo)?.copy(shadow = !it.shadow) ?: it }
    fun setFont(font: TextFont) = updateSelected { remeasure((it as? Item.Text)?.copy(font = font) ?: it) }
    fun cycleAlign() = updateSelected {
        (it as? Item.Text)?.copy(align = TextAlign.entries[(it.align.ordinal + 1) % TextAlign.entries.size]) ?: it
    }

    fun toggleLabel() = updateSelected { item ->
        val text = item as? Item.Text ?: return@updateSelected item
        if (text.background != null) text.copy(background = null)
        else text.copy(background = if (luminance(text.color) < 0.5f) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
    }

    fun setColor(color: Int, live: Boolean) = updateSelected(commit = !live) { item ->
        when (item) {
            is Item.Text -> remeasure(item.copy(color = color))
            is Item.Sticker -> item.copy(color = color)
            is Item.Photo -> item.copy(borderColor = color)
        }
    }

    // --- canvas -------------------------------------------------------------------------------

    fun setGround(ground: Ground, live: Boolean = false) {
        val next = project.copy(ground = ground)
        if (live) live(next) else commit(next)
    }

    fun setPanels(panels: Int) {
        commit(project.withPanels(panels.coerceIn(1, MAX_PANELS)))
        view.clamp(project)
    }

    // --- panels -------------------------------------------------------------------------------

    /** The panel the panel tools act on: whichever is centred in the view. */
    val currentPanel: Int get() = view.currentPanel(project)

    fun insertPanel(at: Int) {
        if (project.panels >= MAX_PANELS) return
        commit(project.insertPanel(at))
        view.showPanel(at.coerceIn(0, project.panels - 1), project)
    }

    fun duplicatePanel(index: Int) {
        if (project.panels >= MAX_PANELS) return
        commit(project.duplicatePanel(index, ::newId))
        view.showPanel(index + 1, project)
    }

    fun deletePanel(index: Int) {
        if (project.panels <= 1) return
        if (selected?.let { project.panelOf(it) == index } == true) selectedId = null
        commit(project.deletePanel(index))
        view.showPanel(index.coerceAtMost(project.panels - 1), project)
    }

    fun movePanel(from: Int, to: Int) {
        if (to !in 0 until project.panels) return
        commit(project.movePanel(from, to))
        view.showPanel(to, project)
    }

    // --- swapping photos -----------------------------------------------------------------------

    /** The photo being carried to another frame by a long press, and where the finger is. */
    var swapFrom by mutableStateOf<String?>(null)
        private set
    var swapTo by mutableStateOf<String?>(null)
        private set
    var swapAt by mutableStateOf(Offset.Zero)
        private set

    /** The topmost frame at a point, photo or empty, whatever lies above it. */
    fun frameAt(x: Float, y: Float, except: String? = null): Item.Photo? =
        project.items.lastOrNull { it is Item.Photo && !it.cutout && !it.hidden && it.id != except && it.box.contains(x, y, 0f) } as? Item.Photo

    fun beginSwap(id: String, screen: Offset) {
        swapFrom = id
        swapTo = null
        swapAt = screen
        cropping = false
    }

    fun hoverSwap(screen: Offset) {
        val from = swapFrom ?: return
        swapAt = screen
        val p = view.toCanvas(screen)
        swapTo = frameAt(p.x, p.y, except = from)?.id
    }

    fun endSwap() {
        val from = swapFrom
        val to = swapTo
        swapFrom = null
        swapTo = null
        if (from != null && to != null) swapPhotos(from, to)
    }

    /** Frames stay where they are and trade contents; dropping on an empty frame moves the photo. */
    fun swapPhotos(fromId: String, toId: String) {
        val a = project.item(fromId) as? Item.Photo ?: return
        val b = project.item(toId) as? Item.Photo ?: return
        if (a.id == b.id || a.cutout || b.cutout) return
        commit(project.replace(a.withContentOf(b)).replace(b.withContentOf(a)))
        selectedId = b.id
    }

    fun setRatio(ratio: Ratio) {
        commit(project.withRatio(ratio))
        view.fitHeight(project)
    }

    fun rename(name: String) {
        if (name.isNotBlank()) commit(project.copy(name = name.trim()))
    }

    companion object {
        private const val HISTORY_LIMIT = 200
        const val MIN_SIZE = 48f
        const val MAX_SIZE = 40000f
    }
}
