package co.camilo.readerldx.render

import org.json.JSONObject

enum class LineSpacing(val multiplier: Float) { Compact(1.3f), Normal(1.5f), Loose(1.75f) }

enum class PageMargins(val dp: Int) { Narrow(16), Normal(28), Wide(44) }

/** What the reader chose in the Aa panel that affects layout; any change re-paginates. */
data class ReaderStyle(
    val font: ReaderFont = ReaderFont.Literata,
    val fontSize: Float = 19f,
    val lineSpacing: LineSpacing = LineSpacing.Normal,
    val margins: PageMargins = PageMargins.Normal,
    val justify: Boolean = true,
    val hyphenate: Boolean = true,
) {
    /** Changes whenever the layout of any page could change, including renderer updates. */
    val key get() = "v$RendererVersion/$font/$fontSize/$lineSpacing/$margins/$justify/$hyphenate"

    fun toJson(): JSONObject = JSONObject()
        .put("font", font.name).put("fontSize", fontSize.toDouble()).put("lineSpacing", lineSpacing.name)
        .put("margins", margins.name).put("justify", justify).put("hyphenate", hyphenate)

    companion object {
        /** Bump when pagination output changes so cached layouts are discarded. */
        const val RendererVersion = 30

        val FontSizes = listOf(13f, 14f, 15f, 16f, 17f, 18f, 19f, 20f, 22f, 24f, 26f, 28f, 32f, 36f)

        fun fromJson(o: JSONObject?): ReaderStyle {
            val d = ReaderStyle()
            if (o == null) return d
            return ReaderStyle(
                font = runCatching { ReaderFont.valueOf(o.getString("font")) }.getOrDefault(d.font),
                fontSize = o.optDouble("fontSize", d.fontSize.toDouble()).toFloat(),
                lineSpacing = runCatching { LineSpacing.valueOf(o.getString("lineSpacing")) }.getOrDefault(d.lineSpacing),
                margins = runCatching { PageMargins.valueOf(o.getString("margins")) }.getOrDefault(d.margins),
                justify = o.optBoolean("justify", d.justify),
                hyphenate = o.optBoolean("hyphenate", d.hyphenate),
            )
        }
    }
}
