package it.triplette.polygenscroll.data

import android.content.Context
import it.triplette.polygenscroll.model.Ratio

enum class ThemeMode { SYSTEM, DARK, LIGHT }

enum class ExportFormat(val label: String, val ext: String, val mime: String) {
    JPEG("JPG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
}

/** Plain SharedPreferences; there are only a handful of values and all have safe defaults. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = enumOr(prefs.getString("theme", null), ThemeMode.DARK)
        set(value) = prefs.edit().putString("theme", value.name).apply()

    var ratio: Ratio
        get() = enumOr(prefs.getString("ratio", null), Ratio.PORTRAIT)
        set(value) = prefs.edit().putString("ratio", value.name).apply()

    var exportFormat: ExportFormat
        get() = enumOr(prefs.getString("exportFormat", null), ExportFormat.JPEG)
        set(value) = prefs.edit().putString("exportFormat", value.name).apply()

    /** Output width of one panel. */
    var exportWidth: Int
        get() = prefs.getInt("exportWidth", 1080)
        set(value) = prefs.edit().putInt("exportWidth", value).apply()

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
