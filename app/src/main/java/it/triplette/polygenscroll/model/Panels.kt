package it.triplette.polygenscroll.model

import kotlin.math.floor

/*
 * Panel operations. An item belongs to the panel its centre is in, so it moves with that panel;
 * anything crossing a seam travels with the side most of it sits on. Overlays always cover the
 * whole canvas and are refitted instead of moved.
 */

/** Which panel an item belongs to, clamped so items dragged off the edge still belong somewhere. */
fun Project.panelOf(item: Item): Int =
    floor(item.box.cx / PANEL_W).toInt().coerceIn(0, panels - 1)

private fun Item.isCanvasOverlay() = this is Item.Sticker && isOverlay(sticker)

private fun Item.shifted(dx: Float): Item = if (dx == 0f) this else with(box.copy(cx = box.cx + dx))

/** A blank panel at index `at` (0 = before the first, `panels` = after the last). */
fun Project.insertPanel(at: Int): Project {
    if (panels >= MAX_PANELS) return this
    val seam = at.coerceIn(0, panels) * PANEL_W
    return copy(
        panels = panels + 1,
        items = items.map { if (!it.isCanvasOverlay() && it.box.cx >= seam) it.shifted(PANEL_W) else it },
    ).fitOverlays()
}

/**
 * Removes a panel and closes the gap. Items wholly inside it go with it; anything reaching into
 * the neighbours collapses onto the seam with the rest, so a wide photo across it survives.
 */
fun Project.deletePanel(index: Int): Project {
    if (panels <= 1 || index !in 0 until panels) return this
    val left = index * PANEL_W
    val right = left + PANEL_W
    val kept = items.mapNotNull { item ->
        if (item.isCanvasOverlay()) return@mapNotNull item
        val b = item.box.bounds()
        if (b.left >= left - EDGE_SLOP && b.right <= right + EDGE_SLOP) return@mapNotNull null
        item.shifted(-(item.box.cx - left).coerceIn(0f, PANEL_W))
    }
    return copy(panels = panels - 1, items = kept).fitOverlays()
}

/** Moves panel `from` to position `to`, taking its items with it. */
fun Project.movePanel(from: Int, to: Int): Project {
    if (from !in 0 until panels || to !in 0 until panels || from == to) return this
    val order = (0 until panels).toMutableList()
    order.add(to, order.removeAt(from))
    val newIndex = IntArray(panels).also { map -> order.forEachIndexed { i, old -> map[old] = i } }
    return copy(
        items = items.map { item ->
            if (item.isCanvasOverlay()) item
            else {
                val p = panelOf(item)
                item.shifted((newIndex[p] - p) * PANEL_W)
            }
        },
    )
}

/** A copy of a panel and its items, placed right after it. */
fun Project.duplicatePanel(index: Int, newId: () -> String): Project {
    if (panels >= MAX_PANELS || index !in 0 until panels) return this
    val copies = items
        .filter { !it.isCanvasOverlay() && panelOf(it) == index }
        .map { it.with(id = newId(), box = it.box.copy(cx = it.box.cx + PANEL_W)) }
    val opened = insertPanel(index + 1)
    // Copies go on top in their original order, so the new panel stacks the same way.
    return opened.copy(items = opened.items + copies)
}

private const val EDGE_SLOP = 1f
