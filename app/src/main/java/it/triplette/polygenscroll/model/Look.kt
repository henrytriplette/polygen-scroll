package it.triplette.polygenscroll.model

import kotlin.math.pow

/**
 * A grade applied to every photo and clip in a post. Each control is 0 when off, so a look is
 * plain numbers that survive JSON and compare cleanly. The colour part folds into one 4×5 colour
 * matrix, which the GPU applies as it draws, so a look costs nothing per pixel on the CPU.
 */
data class Look(
    /** The preset this came from, for the sheet to show; empty once anything is tuned by hand. */
    val name: String = "",
    /** Stops, -1..1. */
    val exposure: Float = 0f,
    /** -1..1 around mid grey. */
    val contrast: Float = 0f,
    /** -1 (mono) .. 1. */
    val saturation: Float = 0f,
    /** -1 (cool) .. 1 (warm). */
    val warmth: Float = 0f,
    /** 0..1: lifts the blacks, like a print that has seen some sun. */
    val fade: Float = 0f,
    /** 0..1: darkens each frame towards its edges. */
    val vignette: Float = 0f,
    /** A colour the picture's brightness is toned towards, for sepia or selenium; 0 for none. */
    val tone: Int = 0,
    val toneAmount: Float = 0f,
    /** 0..1: film grain laid over each frame. */
    val grain: Float = 0f,
    /** 0..1: a warm glow bleeding in from one edge of each frame, as from a camera back opened too soon. */
    val leak: Float = 0f,
) {
    val isNone: Boolean get() = copy(name = "") == NONE

    /** Whether the colour matrix does anything; the rest is drawn over each frame. */
    val hasColour: Boolean get() = copy(name = "", vignette = 0f, grain = 0f, leak = 0f) != NONE

    /** Row-major 4×5, as android.graphics.ColorMatrix takes it: offsets are in 0..255. */
    fun matrix(): FloatArray {
        var m = IDENTITY
        val k = 2f.pow(exposure)
        m = scale(k, k, k) * m
        if (warmth != 0f) m = scale(1f + WARM * warmth, 1f, 1f - WARM * warmth) * m
        if (saturation != 0f) m = saturate(1f + saturation) * m
        if (tone != 0 && toneAmount > 0f) m = toned(tone, toneAmount) * m
        if (contrast != 0f) {
            val f = 1f + contrast
            m = Affine(scale(f, f, f).m.copyOf().also { a -> for (r in 0..2) a[r * 5 + 4] = 128f * (1f - f) }) * m
        }
        if (fade > 0f) {
            val q = FADE * fade
            m = Affine(scale(1f - q, 1f - q, 1f - q).m.copyOf().also { a -> for (r in 0..2) a[r * 5 + 4] = 255f * q }) * m
        }
        return m.m
    }

    companion object {
        val NONE = Look()

        private const val WARM = 0.12f
        private const val FADE = 0.2f

        /**
         * Looks in the spirit of the classic German rangefinder renderings: deep but open
         * shadows, restrained colour and a soft vignette, plus the darkroom monochromes. The
         * film-like ones carry grain; Expired adds a light leak.
         */
        val PRESETS: List<Look> = listOf(
            Look("Classic", contrast = 0.16f, saturation = -0.1f, warmth = 0.06f, vignette = 0.45f),
            Look("Vivid", exposure = 0.04f, contrast = 0.14f, saturation = 0.28f, vignette = 0.2f),
            Look("Natural", contrast = 0.06f, saturation = -0.02f, vignette = 0.2f),
            Look("Chrome", contrast = 0.22f, saturation = -0.32f, warmth = -0.06f, fade = 0.12f, vignette = 0.3f, grain = 0.2f),
            Look("Faded", exposure = 0.05f, contrast = -0.08f, saturation = -0.2f, warmth = 0.12f, fade = 0.4f, vignette = 0.15f, grain = 0.25f),
            Look("Expired", exposure = 0.06f, contrast = -0.04f, saturation = -0.15f, warmth = 0.18f, fade = 0.3f, vignette = 0.25f, grain = 0.35f, leak = 0.55f),
            Look("Teal", contrast = 0.12f, saturation = -0.12f, warmth = -0.25f, fade = 0.08f, vignette = 0.3f),
            Look("Mono", contrast = 0.12f, saturation = -1f, vignette = 0.35f, grain = 0.2f),
            Look("Mono HC", exposure = -0.06f, contrast = 0.45f, saturation = -1f, vignette = 0.5f, grain = 0.4f),
            Look("Selenium", contrast = 0.24f, saturation = -1f, tone = 0xFF9A8FA8.toInt(), toneAmount = 0.55f, vignette = 0.35f, grain = 0.25f),
            Look("Sepia", contrast = 0.06f, saturation = -1f, fade = 0.12f, tone = 0xFFB89468.toInt(), toneAmount = 0.8f, vignette = 0.3f, grain = 0.3f),
            Look("Blue", contrast = 0.1f, saturation = -1f, tone = 0xFF6F8FB8.toInt(), toneAmount = 0.7f, vignette = 0.3f),
        )
    }
}

/** A 4×5 colour matrix used as an affine map of (r, g, b, a). */
private class Affine(val m: FloatArray) {
    /** `this` applied after `other`. */
    operator fun times(other: Affine): Affine {
        val a = m
        val b = other.m
        val out = FloatArray(20)
        for (r in 0..3) {
            for (c in 0..3) {
                var s = 0f
                for (k in 0..3) s += a[r * 5 + k] * b[k * 5 + c]
                out[r * 5 + c] = s
            }
            var o = a[r * 5 + 4]
            for (k in 0..3) o += a[r * 5 + k] * b[k * 5 + 4]
            out[r * 5 + 4] = o
        }
        return Affine(out)
    }
}

private val IDENTITY = scale(1f, 1f, 1f)

private fun scale(r: Float, g: Float, b: Float) = Affine(
    floatArrayOf(
        r, 0f, 0f, 0f, 0f,
        0f, g, 0f, 0f, 0f,
        0f, 0f, b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

/** Mixes each channel with Rec. 709 luma, as phone cameras record: 0 is grey, 1 unchanged, above 1 richer. */
private fun saturate(s: Float): Affine {
    val i = 1f - s
    val r = 0.2126f * i
    val g = 0.7152f * i
    val b = 0.0722f * i
    return Affine(
        floatArrayOf(
            r + s, g, b, 0f, 0f,
            r, g + s, b, 0f, 0f,
            r, g, b + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/** Blends towards luma painted in `tone`, normalised so the tone keeps the picture's brightness. */
private fun toned(tone: Int, amount: Float): Affine {
    val tr = (tone shr 16 and 0xFF) / 255f
    val tg = (tone shr 8 and 0xFF) / 255f
    val tb = (tone and 0xFF) / 255f
    val lum = (0.2126f * tr + 0.7152f * tg + 0.0722f * tb).coerceAtLeast(0.01f)
    val t = floatArrayOf(tr / lum, tg / lum, tb / lum)
    val l = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
    val out = FloatArray(20)
    for (r in 0..2) {
        for (c in 0..2) {
            val id = if (r == c) 1f else 0f
            out[r * 5 + c] = id * (1f - amount) + t[r] * l[c] * amount
        }
    }
    out[18] = 1f
    return Affine(out)
}
