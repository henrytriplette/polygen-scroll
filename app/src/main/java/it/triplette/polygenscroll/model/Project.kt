package it.triplette.polygenscroll.model

/**
 * The document. Everything lives on one continuous canvas in export pixels: each panel is
 * [PANEL_W] wide and `ratio.panelH` tall, so a post is `panels * PANEL_W` across and the
 * seams between swipes are just multiples of [PANEL_W].
 */
const val PANEL_W = 1080f

/** Instagram's carousel limit. */
const val MAX_PANELS = 20

enum class Ratio(val label: String, val w: Int, val h: Int) {
    PORTRAIT("4:5", 4, 5),
    TALL("3:4", 3, 4),
    SQUARE("1:1", 1, 1),
    STORY("9:16", 9, 16);

    val panelH: Float get() = PANEL_W * h / w
}

enum class TextFont(val label: String) {
    GROTESK("Grotesk"),
    GROTESK_BOLD("Grotesk Bold"),
    MONO("Mono"),
    MONO_BOLD("Mono Bold"),
    DOTO("Doto"),
    SERIF("Serif"),
    SERIF_ITALIC("Serif Italic"),
    // The rest are the phone's own typefaces, so they cost nothing to ship.
    SERIF_BOLD("Serif Bold"),
    THIN("Thin"),
    LIGHT("Light"),
    BLACK("Black"),
    CONDENSED("Condensed"),
    CONDENSED_BOLD("Condensed Bold"),
    SMALL_CAPS("Small Caps"),
    TYPEWRITER("Typewriter"),
    SCRIPT("Script"),
    CASUAL("Casual"),
}

enum class TextAlign { START, CENTER, END }

/**
 * The outline a frame cuts its photo to. `edged` shapes only change the outer edge: with a mat,
 * the photo inside stays a plain rectangle, like a stamp or a torn print.
 */
enum class FrameShape(val label: String, val edged: Boolean = false) {
    RECT("Square"),
    OVAL("Oval"),
    ARCH("Arch"),
    PILL("Pill"),
    HEXAGON("Hexagon"),
    DIAMOND("Diamond"),
    HEART("Heart"),
    STAR("Star"),
    FLOWER("Flower"),
    STAMP("Stamp", edged = true),
    TORN("Torn", edged = true),
}

/** Solid, or a two-stop linear gradient spanning the whole canvas. `angle` 0 runs left to right. */
data class Ground(val color: Int, val color2: Int? = null, val angle: Float = 0f)

sealed class Item {
    abstract val id: String
    abstract val box: Box
    abstract val opacity: Float
    abstract val locked: Boolean
    abstract val hidden: Boolean

    /**
     * A frame. `file == null` is an empty slot waiting for a photo. A video frame keeps its clip
     * in `video` and a still of its first frame in `file`, so everything that draws stills works
     * on it unchanged and only video export reads the clip.
     */
    data class Photo(
        override val id: String,
        override val box: Box,
        val file: String? = null,
        val pw: Int = 0,
        val ph: Int = 0,
        val video: String? = null,
        val videoMs: Int = 0,
        /** The part of the clip that plays, in ms. `trimEnd` 0 runs to the end. */
        val trimStart: Int = 0,
        val trimEnd: Int = 0,
        /** On top of the cover fit; 1 fills the frame exactly. */
        val zoom: Float = 1f,
        /** -1..1 across the part of the photo the frame crops away. */
        val panX: Float = 0f,
        val panY: Float = 0f,
        val radius: Float = 0f,
        /** Mat inside the box; `chin` adds to the bottom edge for an instant-photo look. */
        val border: Float = 0f,
        val chin: Float = 0f,
        val borderColor: Int = 0xFFFFFFFF.toInt(),
        val shadow: Boolean = false,
        val shape: FrameShape = FrameShape.RECT,
        /** A subject lifted out of a photo: a transparent PNG whose shadow follows its outline. */
        val cutout: Boolean = false,
        /** A slow move across the photo, which makes its panel export as a video. */
        val motion: Motion = Motion.NONE,
        /** A clip's own sound left out of the export. */
        val muted: Boolean = false,
        override val opacity: Float = 1f,
        override val locked: Boolean = false,
        override val hidden: Boolean = false,
    ) : Item() {
        val clipEndMs: Int get() = if (trimEnd > 0) trimEnd.coerceAtMost(videoMs) else videoMs

        /** How long the clip plays once trimmed; at least a millisecond so loops can't divide by zero. */
        val clipLengthMs: Int get() = (clipEndMs - trimStart).coerceAtLeast(1)

        /** Carries a photo or clip, with its trim, into another frame, leaving the frame's own styling. */
        fun withContentOf(other: Photo): Photo = copy(
            file = other.file, pw = other.pw, ph = other.ph,
            video = other.video, videoMs = other.videoMs, trimStart = other.trimStart, trimEnd = other.trimEnd,
            muted = other.muted, zoom = 1f, panX = 0f, panY = 0f,
        )
    }

    data class Text(
        override val id: String,
        override val box: Box,
        val text: String,
        val font: TextFont = TextFont.GROTESK_BOLD,
        val size: Float = 96f,
        val color: Int = 0xFFFFFFFF.toInt(),
        val align: TextAlign = TextAlign.CENTER,
        val tracking: Float = 0f,
        /** Fill behind the text, for a label look. */
        val background: Int? = null,
        override val opacity: Float = 1f,
        override val locked: Boolean = false,
        override val hidden: Boolean = false,
    ) : Item()

    data class Sticker(
        override val id: String,
        override val box: Box,
        val sticker: String,
        val color: Int = 0xFFFFFFFF.toInt(),
        override val opacity: Float = 1f,
        override val locked: Boolean = false,
        override val hidden: Boolean = false,
    ) : Item()

    fun with(
        box: Box = this.box,
        opacity: Float = this.opacity,
        locked: Boolean = this.locked,
        hidden: Boolean = this.hidden,
        id: String = this.id,
    ): Item = when (this) {
        is Photo -> copy(id = id, box = box, opacity = opacity, locked = locked, hidden = hidden)
        is Text -> copy(id = id, box = box, opacity = opacity, locked = locked, hidden = hidden)
        is Sticker -> copy(id = id, box = box, opacity = opacity, locked = locked, hidden = hidden)
    }

    /** Uniform scale about the centre, carrying the sizes that live outside the box. */
    fun scaled(f: Float): Item {
        val b = box.copy(w = box.w * f, h = box.h * f)
        return when (this) {
            is Photo -> copy(box = b, radius = radius * f, border = border * f, chin = chin * f)
            is Text -> copy(box = b, size = size * f)
            is Sticker -> copy(box = b)
        }
    }
}

data class Project(
    val id: String,
    val name: String,
    val ratio: Ratio = Ratio.PORTRAIT,
    val panels: Int = 3,
    val ground: Ground = Ground(0xFF000000.toInt()),
    /** One grade over every photo and clip, so a post reads as one set. */
    val look: Look = Look.NONE,
    val items: List<Item> = emptyList(),
    val updatedAt: Long = 0L,
    /** How long a move takes, and how long a panel with no clip runs when it exports as video. */
    val motionMs: Int = DEFAULT_MOTION_MS,
    val soundtrack: Soundtrack? = null,
) {
    val panelH: Float get() = ratio.panelH
    val width: Float get() = PANEL_W * panels
    val height: Float get() = panelH

    fun item(id: String?): Item? = items.firstOrNull { it.id == id }
    fun replace(item: Item): Project = copy(items = items.map { if (it.id == item.id) item else it })

    val emptyFrames: List<Item.Photo>
        get() = items.filterIsInstance<Item.Photo>().filter { it.file == null && !it.hidden }

    /** Every file in the project's photo folder that is still in use, clips and music included. */
    val photoFiles: Set<String>
        get() = items.filterIsInstance<Item.Photo>().flatMap { listOfNotNull(it.file, it.video) }.toSet() +
            listOfNotNull(soundtrack?.file)

    val hasVideo: Boolean get() = items.any { it is Item.Photo && it.video != null && !it.hidden }

    /**
     * Changes the shape of the canvas. Frames stretch with the height because their crop
     * re-covers; text and stickers keep their size and just move, so nothing distorts.
     */
    fun withRatio(next: Ratio): Project {
        if (next == ratio) return this
        val f = next.panelH / panelH
        return copy(
            ratio = next,
            items = items.map { item ->
                val b = item.box
                when (item) {
                    is Item.Photo -> item.with(b.copy(cy = b.cy * f, h = b.h * f))
                    else -> item.with(b.copy(cy = b.cy * f))
                }
            },
        ).fitOverlays()
    }

    fun withPanels(next: Int): Project =
        copy(panels = next.coerceIn(1, MAX_PANELS)).fitOverlays()

    /** Overlays always cover the whole canvas, however its shape changes. */
    fun fitOverlays(): Project = copy(
        items = items.map { item ->
            if (item is Item.Sticker && isOverlay(item.sticker)) {
                item.with(Box(width / 2, height / 2, width, height))
            } else item
        },
    )
}

/** Overlay stickers are recognised by id so the model stays free of the Android draw code. */
const val OVERLAY_PREFIX = "overlay_"

fun isOverlay(stickerId: String): Boolean = stickerId.startsWith(OVERLAY_PREFIX)

/** Perceived luminance, 0..1, for choosing ink and placeholder tones against a ground. */
fun luminance(argb: Int): Float {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return 0.299f * r + 0.587f * g + 0.114f * b
}
