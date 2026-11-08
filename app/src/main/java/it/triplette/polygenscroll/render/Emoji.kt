package it.triplette.polygenscroll.render

import android.graphics.Paint
import kotlin.math.min

/**
 * Emoji stickers, drawn from the phone's own emoji font, so hundreds of them cost nothing to ship.
 * They keep their own colours. Since Android 13 the system emoji are vector, so they stay sharp
 * at export size; older phones scale up a bitmap and soften a little when an emoji is very large.
 */
object Emoji {
    const val PREFIX = "emoji_"

    private val sets: List<Pair<String, String>> = listOf(
        "Faces" to "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 😉 😊 😇 🥰 😍 🤩 😘 😋 😛 😜 🤪 😝 🤗 🤭 🤫 🤔 🫡 🤐 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 😴 😷 🥵 🥶 🥴 😵 🤯 🤠 🥳 🥸 😎 🤓 🧐 😕 😟 🙁 😮 😲 😳 🥺 🥹 😢 😭 😱 😤 😡 🤬 😈 💀 👻 👽 🤖 💩",
        "Love" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 🩷 🩵 💔 ❤️‍🔥 💕 💞 💓 💗 💖 💘 💝 💌 💋 👋 👌 🤌 ✌️ 🤞 🫶 🤟 🤘 👍 👎 👏 🙌 🙏 💪 👀 💅",
        "Nature" to "🌸 🌷 🌹 🌺 🌻 🌼 💐 🍀 🌿 🌱 🌵 🌴 🍁 🍂 🍃 🌾 🍄 🌙 🌞 ⭐ 🌟 ✨ ⚡ 🔥 🌈 ☀️ ⛅ ☁️ 🌧️ ❄️ 🌊 💧 🐶 🐱 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐸 🐵 🐧 🐦 🦋 🐝 🐞 🐢 🐙 🐬 🐳",
        "Food" to "🍎 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍒 🍑 🥭 🍍 🥥 🥑 🍅 🥐 🥖 🥨 🧀 🍳 🥞 🍔 🍟 🍕 🌮 🍣 🍜 🍝 🍦 🍩 🍪 🎂 🍰 🧁 🍫 🍬 🍭 ☕ 🍵 🧋 🍷 🍸 🍹 🍺 🥂 🍾",
        "Things" to "📷 📸 🎞️ 🎥 📼 💿 🎧 🎵 🎶 🎸 🎹 🎤 🎨 🖌️ ✏️ 📌 📍 📎 ✂️ 📝 📚 📖 💡 🔑 🎁 🎈 🎉 🎊 🪩 🏆 🥇 ⚽ 🏀 🎾 🛹 🚲 🚗 ✈️ 🚀 ⛵ 🏝️ 🏔️ 🗽 🗼 🎡 🏠 🕶️ 👟 👗 👜 💍 💎 ⏰ 📅 🗺️",
        "Symbols" to "✅ ❌ ❗ ❓ ‼️ ⁉️ 💯 🆕 🆒 🆗 🔝 🔜 ➡️ ⬅️ ⬆️ ⬇️ ↗️ 🔄 ▶️ ⏸️ ⏩ 🔁 ➕ ➖ ✖️ ♾️ 💲 ©️ ®️ ™️ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟥 🟦 🔶 🔷 💬 💭 🗯️ 📢 🔔 🏁 🚩 🎯 ☮️ ☯️ ♻️ ⚠️ 🚫",
    )

    val groups: List<String> = sets.map { it.first }

    private val defs: Map<String, StickerDef> = sets.flatMap { (group, list) ->
        list.split(' ').filter { it.isNotBlank() }.map { def(it, group) }
    }.associateBy { it.id }

    val all: List<StickerDef> = defs.values.toList()

    fun get(id: String): StickerDef? = defs[id]

    private fun idFor(emoji: String): String =
        PREFIX + emoji.codePoints().toArray().joinToString("-") { Integer.toHexString(it) }

    private fun def(emoji: String, group: String) = StickerDef(idFor(emoji), emoji, group, 1f, tintable = false) {
        draw(emoji)
    }

    /** Fits the glyph's advance and line height to the box, centred both ways. */
    private fun StickerCtx.draw(emoji: String) {
        p.reset()
        p.isAntiAlias = true
        p.isFilterBitmap = true
        p.textAlign = Paint.Align.LEFT
        p.color = 0xFF000000.toInt()
        p.textSize = PROBE
        val advance = p.measureText(emoji).coerceAtLeast(1f)
        val fm = p.fontMetrics
        val lineH = (fm.descent - fm.ascent).coerceAtLeast(1f)
        val size = PROBE * min(w / advance, h / lineH)
        p.textSize = size
        val m = p.fontMetrics
        val x = (w - p.measureText(emoji)) / 2
        val y = h / 2 - (m.ascent + m.descent) / 2
        c.drawText(emoji, x, y, p)
    }

    private const val PROBE = 100f
}
