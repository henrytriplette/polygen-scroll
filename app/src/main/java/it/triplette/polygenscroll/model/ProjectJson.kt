package it.triplette.polygenscroll.model

import org.json.JSONArray
import org.json.JSONObject

/** Plain JSON on disk: one file per project, and unknown values fall back rather than fail. */
object ProjectJson {
    private const val VERSION = 1

    fun encode(p: Project): String = JSONObject().apply {
        put("version", VERSION)
        put("id", p.id)
        put("name", p.name)
        put("ratio", p.ratio.name)
        put("panels", p.panels)
        put("updatedAt", p.updatedAt)
        put("ground", JSONObject().apply {
            put("color", p.ground.color)
            p.ground.color2?.let { put("color2", it) }
            put("angle", p.ground.angle.toDouble())
        })
        if (!p.look.isNone) put("look", encodeLook(p.look))
        if (p.motionMs != DEFAULT_MOTION_MS) put("motionMs", p.motionMs)
        p.soundtrack?.let { s ->
            put("soundtrack", JSONObject().apply {
                put("file", s.file)
                put("name", s.name)
                put("durationMs", s.durationMs)
                put("startMs", s.startMs)
                put("volume", s.volume.toDouble())
                put("everyPanel", s.everyPanel)
            })
        }
        put("items", JSONArray().apply { p.items.forEach { put(encodeItem(it)) } })
    }.toString()

    fun decode(json: String): Project {
        val o = JSONObject(json)
        val g = o.getJSONObject("ground")
        val items = o.getJSONArray("items")
        return Project(
            id = o.getString("id"),
            name = o.getString("name"),
            ratio = enumOr(o.optString("ratio"), Ratio.PORTRAIT),
            panels = o.optInt("panels", 3).coerceIn(1, MAX_PANELS),
            updatedAt = o.optLong("updatedAt"),
            ground = Ground(
                color = g.getInt("color"),
                color2 = if (g.has("color2")) g.getInt("color2") else null,
                angle = g.optDouble("angle", 0.0).toFloat(),
            ),
            look = o.optJSONObject("look")?.let(::decodeLook) ?: Look.NONE,
            items = (0 until items.length()).map { decodeItem(items.getJSONObject(it)) },
            motionMs = o.optInt("motionMs", DEFAULT_MOTION_MS).coerceIn(1_000, MAX_VIDEO_MS),
            soundtrack = o.optJSONObject("soundtrack")?.let { s ->
                val duration = s.optInt("durationMs").coerceAtLeast(0)
                Soundtrack(
                    file = s.getString("file"),
                    name = s.optString("name"),
                    durationMs = duration,
                    startMs = s.optInt("startMs").coerceIn(0, duration),
                    volume = s.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f),
                    everyPanel = s.optBoolean("everyPanel", true),
                )
            },
        )
    }

    private fun encodeItem(item: Item): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("cx", item.box.cx.toDouble())
        put("cy", item.box.cy.toDouble())
        put("w", item.box.w.toDouble())
        put("h", item.box.h.toDouble())
        put("rot", item.box.rot.toDouble())
        put("opacity", item.opacity.toDouble())
        put("locked", item.locked)
        put("hidden", item.hidden)
        when (item) {
            is Item.Photo -> {
                put("type", "photo")
                item.file?.let { put("file", it) }
                put("pw", item.pw)
                put("ph", item.ph)
                item.video?.let {
                    put("video", it)
                    put("videoMs", item.videoMs)
                    if (item.trimStart > 0) put("trimStart", item.trimStart)
                    if (item.trimEnd > 0) put("trimEnd", item.trimEnd)
                    if (item.muted) put("muted", true)
                }
                if (item.shape != FrameShape.RECT) put("shape", item.shape.name)
                if (item.cutout) put("cutout", true)
                if (item.motion != Motion.NONE) put("motion", item.motion.name)
                put("zoom", item.zoom.toDouble())
                put("panX", item.panX.toDouble())
                put("panY", item.panY.toDouble())
                put("radius", item.radius.toDouble())
                put("border", item.border.toDouble())
                put("chin", item.chin.toDouble())
                put("borderColor", item.borderColor)
                put("shadow", item.shadow)
            }
            is Item.Text -> {
                put("type", "text")
                put("text", item.text)
                put("font", item.font.name)
                put("size", item.size.toDouble())
                put("color", item.color)
                put("align", item.align.name)
                put("tracking", item.tracking.toDouble())
                item.background?.let { put("background", it) }
            }
            is Item.Sticker -> {
                put("type", "sticker")
                put("sticker", item.sticker)
                put("color", item.color)
            }
        }
    }

    private fun decodeItem(o: JSONObject): Item {
        val id = o.getString("id")
        val box = Box(o.float("cx"), o.float("cy"), o.float("w"), o.float("h"), o.float("rot"))
        val opacity = o.optDouble("opacity", 1.0).toFloat()
        val locked = o.optBoolean("locked")
        val hidden = o.optBoolean("hidden")
        return when (o.getString("type")) {
            "photo" -> Item.Photo(
                id, box,
                file = if (o.has("file")) o.getString("file") else null,
                pw = o.optInt("pw"),
                ph = o.optInt("ph"),
                video = if (o.has("video")) o.getString("video") else null,
                videoMs = o.optInt("videoMs"),
                trimStart = o.optInt("trimStart"),
                trimEnd = o.optInt("trimEnd"),
                zoom = o.optDouble("zoom", 1.0).toFloat(),
                panX = o.float("panX"),
                panY = o.float("panY"),
                radius = o.float("radius"),
                border = o.float("border"),
                chin = o.float("chin"),
                borderColor = o.optInt("borderColor", 0xFFFFFFFF.toInt()),
                shadow = o.optBoolean("shadow"),
                shape = enumOr(o.optString("shape"), FrameShape.RECT),
                cutout = o.optBoolean("cutout"),
                motion = enumOr(o.optString("motion"), Motion.NONE),
                muted = o.optBoolean("muted"),
                opacity = opacity, locked = locked, hidden = hidden,
            )
            "text" -> Item.Text(
                id, box,
                text = o.getString("text"),
                font = enumOr(o.optString("font"), TextFont.GROTESK_BOLD),
                size = o.optDouble("size", 96.0).toFloat(),
                color = o.optInt("color", 0xFFFFFFFF.toInt()),
                align = enumOr(o.optString("align"), TextAlign.CENTER),
                tracking = o.float("tracking"),
                background = if (o.has("background")) o.getInt("background") else null,
                opacity = opacity, locked = locked, hidden = hidden,
            )
            else -> Item.Sticker(
                id, box,
                sticker = o.getString("sticker"),
                color = o.optInt("color", 0xFFFFFFFF.toInt()),
                opacity = opacity, locked = locked, hidden = hidden,
            )
        }
    }

    private fun encodeLook(l: Look) = JSONObject().apply {
        put("name", l.name)
        put("exposure", l.exposure.toDouble())
        put("contrast", l.contrast.toDouble())
        put("saturation", l.saturation.toDouble())
        put("warmth", l.warmth.toDouble())
        put("fade", l.fade.toDouble())
        put("vignette", l.vignette.toDouble())
        if (l.tone != 0) {
            put("tone", l.tone)
            put("toneAmount", l.toneAmount.toDouble())
        }
        if (l.grain > 0f) put("grain", l.grain.toDouble())
        if (l.leak > 0f) put("leak", l.leak.toDouble())
    }

    private fun decodeLook(o: JSONObject) = Look(
        name = o.optString("name"),
        exposure = o.float("exposure").coerceIn(-1f, 1f),
        contrast = o.float("contrast").coerceIn(-1f, 1f),
        saturation = o.float("saturation").coerceIn(-1f, 1f),
        warmth = o.float("warmth").coerceIn(-1f, 1f),
        fade = o.float("fade").coerceIn(0f, 1f),
        vignette = o.float("vignette").coerceIn(0f, 1f),
        tone = o.optInt("tone"),
        toneAmount = o.float("toneAmount").coerceIn(0f, 1f),
        grain = o.float("grain").coerceIn(0f, 1f),
        leak = o.float("leak").coerceIn(0f, 1f),
    )

    private fun JSONObject.float(key: String): Float = optDouble(key, 0.0).toFloat()

    private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
