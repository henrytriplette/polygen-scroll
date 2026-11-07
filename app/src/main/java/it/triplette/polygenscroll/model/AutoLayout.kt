package it.triplette.polygenscroll.model

import kotlin.math.ceil
import kotlin.math.max

/** A rectangle in canvas pixels and the index of the photo that goes in it. */
data class Placed(val index: Int, val x: Float, val y: Float, val w: Float, val h: Float)

data class Flow(val panels: Int, val frames: List<Placed>)

/**
 * The photo-dump layout: every photo, in order, in justified rows that run straight across
 * the seams. The panel count comes from the photos, so a long dump gets a long post.
 */
fun flowPhotos(aspects: List<Float>, ratio: Ratio, gap: Float = 12f, maxPanels: Int = MAX_PANELS): Flow {
    if (aspects.isEmpty()) return Flow(1, emptyList())
    val panelH = ratio.panelH
    val rowCount = when (ratio) {
        Ratio.SQUARE -> 2
        Ratio.PORTRAIT, Ratio.TALL -> 2
        Ratio.STORY -> 3
    }.coerceAtMost(aspects.size)
    val rowH = (panelH - gap * (rowCount + 1)) / rowCount
    val widthNeeded = aspects.sumOf { (it * rowH + gap).toDouble() }.toFloat() / rowCount
    val panels = ceil(widthNeeded / PANEL_W).toInt().coerceIn(1, maxPanels)
    val canvasW = panels * PANEL_W

    // Greedy partition by aspect, leaving at least one photo for each remaining row.
    val target = aspects.sum() / rowCount
    val rows = ArrayList<List<Int>>()
    var row = ArrayList<Int>()
    var sum = 0f
    aspects.forEachIndexed { i, aspect ->
        row += i
        sum += aspect
        val rowsLeft = rowCount - rows.size - 1
        val photosLeft = aspects.size - i - 1
        if (rowsLeft > 0 && (sum >= target || photosLeft == rowsLeft)) {
            rows += row
            row = ArrayList()
            sum = 0f
        }
    }
    if (row.isNotEmpty()) rows += row

    val frames = ArrayList<Placed>()
    rows.forEachIndexed { r, indices ->
        val y = gap + r * (rowH + gap)
        val room = canvasW - gap * (indices.size + 1)
        val aspectSum = indices.sumOf { aspects[it].toDouble() }.toFloat()
        var x = gap
        indices.forEach { i ->
            val w = max(1f, room * aspects[i] / aspectSum)
            frames += Placed(i, x, y, w, rowH)
            x += w + gap
        }
    }
    return Flow(panels, frames)
}

/** How many panels a panorama needs so it fills the height without cropping much sideways. */
fun panoramaPanels(aspect: Float, ratio: Ratio): Int {
    val panelAspect = PANEL_W / ratio.panelH
    return Math.round(aspect / panelAspect).coerceIn(2, MAX_PANELS)
}
