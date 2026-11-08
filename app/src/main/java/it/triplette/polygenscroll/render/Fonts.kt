package it.triplette.polygenscroll.render

import android.content.Context
import android.graphics.Typeface
import it.triplette.polygenscroll.R
import it.triplette.polygenscroll.model.TextFont
import java.util.concurrent.ConcurrentHashMap

/** Typefaces for canvas text. Bundled faces are read once; renderers share them across threads. */
object Fonts {
    private lateinit var app: Context
    private val cache = ConcurrentHashMap<TextFont, Typeface>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun get(font: TextFont): Typeface = cache.getOrPut(font) {
        when (font) {
            TextFont.GROTESK -> app.resources.getFont(R.font.space_grotesk_medium)
            TextFont.GROTESK_BOLD -> app.resources.getFont(R.font.space_grotesk_bold)
            TextFont.MONO -> app.resources.getFont(R.font.space_mono_regular)
            TextFont.MONO_BOLD -> app.resources.getFont(R.font.space_mono_bold)
            TextFont.DOTO -> app.resources.getFont(R.font.doto_black)
            TextFont.SERIF -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            TextFont.SERIF_ITALIC -> Typeface.create(Typeface.SERIF, Typeface.ITALIC)
            TextFont.SERIF_BOLD -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            TextFont.THIN -> system("sans-serif-thin")
            TextFont.LIGHT -> system("sans-serif-light")
            TextFont.BLACK -> system("sans-serif-black")
            TextFont.CONDENSED -> system("sans-serif-condensed")
            TextFont.CONDENSED_BOLD -> system("sans-serif-condensed", Typeface.BOLD)
            TextFont.SMALL_CAPS -> system("sans-serif-smallcaps")
            TextFont.TYPEWRITER -> system("serif-monospace")
            TextFont.SCRIPT -> system("cursive")
            TextFont.CASUAL -> system("casual")
        }
    }

    /**
     * A family from the system font config. Every Android build since 5.0 maps these names, but a
     * maker may point them at its own faces, so the look can differ a little between phones.
     */
    private fun system(family: String, style: Int = Typeface.NORMAL): Typeface = Typeface.create(family, style)
}
