package co.camilo.readerldx.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristic
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import java.text.BreakIterator
import java.util.Locale

/** What a quote card says, and the page it takes its look from (override 17 in docs/android-design.md). */
internal class QuoteCard(
    val quote: String,
    val title: String,
    val author: String?,
    val background: Int,
    val ink: Int,
    /** The highlight's color, drawn as the rule beside the quote. */
    val rule: Int,
    val quoteFace: Typeface,
    val titleFace: Typeface,
    /** The book's language: it picks the right shapes for characters that Chinese and Japanese share. */
    val locale: Locale,
)

/** Every size on the card, in pixels of the image: it looks the same whichever phone made it. */
internal object QuoteCardSize {
    const val Width = 1080
    /** A short quote gets a square. */
    const val MinHeight = 1080
    /** Type shrinks to stay within 4:5, the tallest shape feeds show whole. */
    const val ComfortableHeight = 1350
    /** At the smallest type the card grows instead, up to about 450 words. Past this the quote is shortened. */
    const val MaxHeight = 4096
    const val Margin = 96
    const val Rule = 10
    const val RuleGap = 38
    const val AttributionGap = 72
    const val AuthorGap = 10
    const val TextWidth = Width - 2 * Margin - Rule - RuleGap
    /** The last one is still about 15 sp when the image fills a phone's width. */
    val QuoteText = listOf(64, 58, 52, 46, 40)
    const val TitleText = 36
    const val AuthorText = 32
    /** Room for the full titles of old books; anything longer ends in "…". */
    const val TitleLines = 12
    const val AuthorLines = 4
}

/** A card measured and ready to draw. */
internal class QuoteCardLayout(
    private val card: QuoteCard,
    /** The card reads from the right: the rule and the attribution move to that side. */
    val rtl: Boolean,
    val quoteSize: Int,
    val quote: StaticLayout,
    val title: StaticLayout?,
    val author: StaticLayout?,
    /** The quote was too long for one image and ends in "…"; the reader has to be told. */
    val shortened: Boolean,
) {
    private val attribution = attributionHeight(title, author)
    val height = (quote.height + attribution + 2 * QuoteCardSize.Margin).coerceAtLeast(QuoteCardSize.MinHeight)
    /** Centered in what the attribution leaves free. */
    val quoteTop = QuoteCardSize.Margin + (height - 2 * QuoteCardSize.Margin - attribution - quote.height) / 2
    val textLeft = if (rtl) QuoteCardSize.Margin else QuoteCardSize.Margin + QuoteCardSize.Rule + QuoteCardSize.RuleGap
    val ruleLeft = if (rtl) QuoteCardSize.Width - QuoteCardSize.Margin - QuoteCardSize.Rule else QuoteCardSize.Margin

    fun draw(): Bitmap {
        val bitmap = Bitmap.createBitmap(QuoteCardSize.Width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(card.background)
        val radius = QuoteCardSize.Rule / 2f
        canvas.drawRoundRect(
            ruleLeft.toFloat(), quoteTop.toFloat(), (ruleLeft + QuoteCardSize.Rule).toFloat(), (quoteTop + quote.height).toFloat(),
            radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = card.rule },
        )
        canvas.draw(quote, quoteTop)
        var bottom = height - QuoteCardSize.Margin
        author?.let { bottom -= it.height; canvas.draw(it, bottom); bottom -= QuoteCardSize.AuthorGap }
        title?.let { canvas.draw(it, bottom - it.height) }
        return bitmap
    }

    private fun Canvas.draw(text: StaticLayout, top: Int) {
        save()
        translate(textLeft.toFloat(), top.toFloat())
        text.draw(this)
        restore()
    }
}

/**
 * Finds the largest type that keeps the card comfortable, then lets the card grow, and only then shortens the
 * quote, at a word and with a visible "…". Null when there is nothing to quote.
 */
internal fun QuoteCard.layout(): QuoteCardLayout? {
    val text = tidyQuote(quote)
    if (text.isEmpty()) return null
    val rtl = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)
    // Lines with no direction of their own (a number, a row of asterisks) follow the card's.
    val direction = if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR

    fun attribution(text: String?, size: Int, face: Typeface, alpha: Float, lines: Int): StaticLayout? {
        val line = text?.trim()?.ifEmpty { null } ?: return null
        // It stays on the card's side even when it is written in the other direction.
        val sameSide = direction.isRtl(line, 0, line.length) == rtl
        return paragraph(line, size, face, direction, if (sameSide) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE, alpha, lines)
    }
    val titleLayout = attribution(title, QuoteCardSize.TitleText, titleFace, 1f, QuoteCardSize.TitleLines)
    val authorLayout = attribution(author, QuoteCardSize.AuthorText, quoteFace, AuthorAlpha, QuoteCardSize.AuthorLines)
    val chrome = attributionHeight(titleLayout, authorLayout) + 2 * QuoteCardSize.Margin

    fun quote(text: String, size: Int) = paragraph(text, size, quoteFace, direction)
    fun result(size: Int, layout: StaticLayout, shortened: Boolean = false) = QuoteCardLayout(this, rtl, size, layout, titleLayout, authorLayout, shortened)

    val comfortable = QuoteCardSize.QuoteText.map { it to quote(text, it) }.filter { (_, l) -> l.height + chrome <= QuoteCardSize.ComfortableHeight }
    // A long word set too large would be split without a hyphen; smaller type may keep it whole.
    (comfortable.firstOrNull { (_, l) -> !splitsWord(l, locale) } ?: comfortable.firstOrNull())?.let { (size, l) -> return result(size, l) }

    val smallest = QuoteCardSize.QuoteText.last()
    val room = QuoteCardSize.MaxHeight - chrome
    val whole = quote(text, smallest)
    if (whole.height <= room) return result(smallest, whole)
    // Lines end between words (only a word wider than the card is split, never a character). "…" may need a line more.
    val cut = (whole.getLineForVertical(room) downTo 0).firstNotNullOf { line ->
        quote(text.substring(0, whole.getLineEnd(line)).trimEnd() + "…", smallest).takeIf { it.height <= room || line == 0 }
    }
    return result(smallest, cut, shortened = true)
}

/** The quote without outer blanks or more than one blank line in a row. */
internal fun tidyQuote(text: String): String =
    text.replace("\r\n", "\n").replace(BlankLines, "\n\n").trim()

private val BlankLines = Regex("\n[ \t]*\n\\s*\n")
private const val AuthorAlpha = .72f
/** Baseline to baseline, in type sizes. Fonts already set looser than this (Literata) keep their own spacing. */
private const val LineHeight = 1.45f

private fun attributionHeight(title: StaticLayout?, author: StaticLayout?): Int {
    val lines = listOfNotNull(title, author)
    if (lines.isEmpty()) return 0
    return QuoteCardSize.AttributionGap + lines.sumOf { it.height } + QuoteCardSize.AuthorGap * (lines.size - 1)
}

private fun splitsWord(layout: StaticLayout, locale: Locale): Boolean {
    val words = BreakIterator.getLineInstance(locale).apply { setText(layout.text.toString()) }
    return (0 until layout.lineCount - 1).any { !words.isBoundary(layout.getLineEnd(it)) }
}

private fun QuoteCard.paragraph(
    text: String, size: Int, face: Typeface, direction: TextDirectionHeuristic,
    alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, alpha: Float = 1f, maxLines: Int = Int.MAX_VALUE,
): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face
        textSize = size.toFloat()
        color = ink
        this.alpha = (255 * alpha).toInt()
        textLocale = locale
    }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, QuoteCardSize.TextWidth)
        .setAlignment(alignment)
        .setTextDirection(direction)
        .setLineSpacing(0f, (LineHeight * size / paint.fontSpacing).coerceAtLeast(1f))
        // Scripts the font lacks come from taller system fonts; their lines grow instead of colliding.
        .setUseLineSpacingFromFallbacks(true)
        .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .setMaxLines(maxLines)
        .setEllipsize(TextUtils.TruncateAt.END.takeIf { maxLines != Int.MAX_VALUE })
        .build()
}
