package co.camilo.readerldx.reader

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.core.app.ApplicationProvider
import co.camilo.readerldx.book.HighlightColor
import co.camilo.readerldx.render.ReaderFont
import co.camilo.readerldx.render.ReaderFonts
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lays out and draws real cards with Android's own text engine. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class QuoteCardTest {
    private val short = "It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife."
    private val hebrew = "בראשית ברא אלהים את השמים ואת הארץ"
    private val arabic = "كان يا ما كان في قديم الزمان ملك عادل يحكم بلادا بعيدة"
    private val chinese = "道可道，非常道。名可名，非常名。无名天地之始；有名万物之母。"

    private fun words(count: Int) = (1..count).joinToString(" ") { "word$it" }

    private fun card(
        quote: String, title: String = "Pride and Prejudice", author: String? = "Jane Austen", theme: ReaderTheme = ReaderTheme.Sepia,
        color: HighlightColor = HighlightColor.Yellow, font: ReaderFont = ReaderFont.Literata, locale: Locale = Locale.ENGLISH,
    ): QuoteCard {
        return card(quoteLines(quote), title, author, theme, color, font, locale)
    }

    private fun card(
        quote: List<QuoteLine>, title: String = "Tao Te Ching", author: String? = "Lao-tse", theme: ReaderTheme = ReaderTheme.Green,
        color: HighlightColor = HighlightColor.Yellow, font: ReaderFont = ReaderFont.Literata, locale: Locale = Locale.ENGLISH,
    ): QuoteCard {
        val fonts = createFontFamilyResolver(ApplicationProvider.getApplicationContext<Context>())
        fun face(weight: FontWeight) = fonts.resolve(ReaderFonts.family(font), weight).value as Typeface
        return QuoteCard(quote, title, author, theme.background.toArgb(), theme.text.toArgb(), theme.swatch(color).toArgb(), face(FontWeight.Normal), face(FontWeight.SemiBold), locale)
    }

    private fun lay(quote: String, title: String = "Pride and Prejudice", author: String? = "Jane Austen", locale: Locale = Locale.ENGLISH) =
        card(quote, title, author, locale = locale).layout()!!

    private val StaticLayout.string get() = text.toString()

    /** Set QUOTE_CARD_SAMPLES to a folder to keep the drawn cards. */
    private fun draw(name: String, card: QuoteCard): Bitmap = card.layout()!!.draw().also { bitmap ->
        System.getenv("QUOTE_CARD_SAMPLES")?.let { File(it).mkdirs(); File(it, "$name.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } }
    }

    @Test fun `a short quote is a square in the largest type`() {
        val l = lay(short)
        assertEquals(QuoteCardSize.MinHeight, l.height)
        assertEquals(QuoteCardSize.QuoteText.first(), l.quoteSize)
        assertFalse(l.shortened)
        assertEquals(short, l.quote.string)
    }

    @Test fun `a longer quote shrinks its type before the card grows past four by five`() {
        val l = lay(words(75))
        assertTrue(l.quoteSize < QuoteCardSize.QuoteText.first())
        assertTrue(l.height in QuoteCardSize.MinHeight..QuoteCardSize.ComfortableHeight)
        assertEquals(words(75), l.quote.string)
    }

    @Test fun `a long quote grows the card and keeps every word`() {
        val l = lay(words(250))
        assertEquals(QuoteCardSize.QuoteText.last(), l.quoteSize)
        assertTrue(l.height in QuoteCardSize.ComfortableHeight + 1..QuoteCardSize.MaxHeight)
        assertFalse(l.shortened)
        assertEquals(words(250), l.quote.string)
    }

    @Test fun `a quote past the limit ends at a word with an ellipsis and says so`() {
        val text = words(3000)
        val l = lay(text)
        assertTrue(l.shortened)
        assertTrue(l.height <= QuoteCardSize.MaxHeight)
        assertTrue(l.quote.string.endsWith("…"))
        val kept = l.quote.string.removeSuffix("…")
        assertTrue(text.startsWith("$kept "))
        // It uses the room there is: at least 250 words fit without shortening.
        assertTrue(kept.length > words(250).length)
    }

    @Test fun `shortening never splits a character`() {
        val family = "👨‍👩‍👧‍👦"
        val l = lay(family.repeat(3000))
        assertTrue(l.shortened)
        assertEquals("", l.quote.string.removeSuffix("…").replace(family, ""))
    }

    @Test fun `every line stays inside the card`() {
        for (text in listOf(short, words(250), "https://example.com/" + "a".repeat(400), arabic.repeat(5), chinese.repeat(5))) {
            val l = lay(text)
            for (i in 0 until l.quote.lineCount) assertTrue(l.quote.getLineMax(i) <= QuoteCardSize.TextWidth + 1)
            assertEquals(text, l.quote.string)
        }
    }

    @Test fun `type shrinks to keep a long word whole`() {
        val l = lay("Die Donaudampfschifffahrtsgesellschaft", locale = Locale.GERMAN)
        assertTrue(l.quoteSize < QuoteCardSize.QuoteText.first())
        assertEquals(2, l.quote.lineCount)
    }

    @Test fun `a missing or blank author leaves only the title`() {
        for (author in listOf(null, "", "  ")) {
            val l = lay(short, author = author)
            assertNull(l.author)
            assertEquals("Pride and Prejudice", l.title!!.string)
        }
    }

    @Test fun `a book with neither title nor author still makes a card`() {
        val l = lay(short, title = " ", author = null)
        assertNull(l.title)
        assertEquals((QuoteCardSize.MinHeight - l.quote.height) / 2, l.quoteTop)
    }

    @Test fun `a long title wraps in full`() {
        val title = "The Life and Strange Surprizing Adventures of Robinson Crusoe, of York, Mariner: Who Lived Eight and Twenty Years, All Alone in an Un-Inhabited Island on the Coast of America"
        val l = lay(words(75), title = title)
        assertTrue(l.title!!.lineCount > 1)
        assertEquals(0, l.title.getEllipsisCount(l.title.lineCount - 1))
        assertTrue(l.quoteTop + l.quote.height + QuoteCardSize.AttributionGap <= l.height - QuoteCardSize.Margin - l.title.height)
    }

    @Test fun `an endless title ends visibly and leaves room for the quote`() {
        val l = lay(short, title = words(2000))
        assertEquals(QuoteCardSize.TitleLines, l.title!!.lineCount)
        assertTrue(l.title.getEllipsisCount(l.title.lineCount - 1) > 0)
        assertEquals(short, l.quote.string)
    }

    @Test fun `right-to-left quotes mirror the card`() {
        for (text in listOf(hebrew, arabic, "123 — $hebrew")) {
            val l = lay(text, title = "Jane Eyre", author = arabic)
            assertTrue(l.rtl)
            assertTrue(l.ruleLeft > l.textLeft + QuoteCardSize.TextWidth)
            assertEquals(QuoteCardSize.TextWidth.toFloat(), l.quote.getLineRight(0), 1f)
            // The Latin title and the Arabic author line up on the same side as the quote.
            assertEquals(QuoteCardSize.TextWidth.toFloat(), l.title!!.getLineRight(0), 1f)
            assertEquals(QuoteCardSize.TextWidth.toFloat(), l.author!!.getLineRight(0), 1f)
        }
    }

    @Test fun `a right-to-left title follows a left-to-right quote`() {
        val l = lay(short, title = hebrew)
        assertFalse(l.rtl)
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.title!!.getParagraphDirection(0))
        assertEquals(0f, l.title.getLineLeft(0), 1f)
    }

    @Test fun `text without spaces wraps`() {
        val l = lay(chinese.repeat(3), title = "道德经", author = "老子", locale = Locale.CHINESE)
        assertTrue(l.quote.lineCount > 1)
        assertEquals(QuoteCardSize.QuoteText.first(), lay(chinese, locale = Locale.CHINESE).quoteSize)
    }

    @Test fun `verse and paragraphs keep their breaks`() {
        assertEquals("one\ntwo\n\nthree", quoteLines("\n one\ntwo\r\n\r\n \n\nthree \n").asText())
        assertNull(card(" \n ").layout())
    }

    private val verse = "The softest thing in the world overcomes the hardest thing in the world, and what has no substance enters where there is no crevice."

    /** How far in each line's first character is. ([StaticLayout.getLineLeft] leaves the paragraph's margin out.) */
    private fun StaticLayout.insets() = (0 until lineCount).map {
        val x = getPrimaryHorizontal(getLineStart(it))
        if (getParagraphDirection(it) == Layout.DIR_RIGHT_TO_LEFT) QuoteCardSize.TextWidth - x else x
    }

    @Test fun `verses follow each other and the rest of a wrapped one moves in`() {
        for (text in listOf(verse, arabic.repeat(3))) {
            val l = card(List(3) { QuoteLine(text, indent = LineIndent.Rest) }).layout()!!
            assertEquals(List(3) { text }.joinToString("\n"), l.quote.string)
            for (i in 0 until l.quote.lineCount) {
                val starts = i == 0 || l.quote.text[l.quote.getLineStart(i) - 1] == '\n'
                assertEquals("line $i of $text", if (starts) 0f else 1.5f * l.quoteSize, l.quote.insets()[i], 2f)
            }
            assertTrue(l.quote.lineCount > 3)
        }
    }

    @Test fun `prose paragraphs without a gap move their first line in`() {
        val l = card(listOf(QuoteLine(verse), QuoteLine(verse, indent = LineIndent.First))).layout()!!
        val second = l.quote.getLineForOffset(verse.length + 1)
        assertEquals(1.5f * l.quoteSize, l.quote.insets()[second], 2f)
        l.quote.insets().filterIndexed { i, _ -> i != second }.forEach { assertEquals(0f, it, 2f) }
    }

    @Test fun `a shortened poem keeps its indents and its words`() {
        val lines = List(400) { QuoteLine("$it $verse", indent = LineIndent.Rest) }
        val l = card(lines).layout()!!
        assertTrue(l.shortened)
        assertTrue(l.height <= QuoteCardSize.MaxHeight)
        assertTrue(lines.asText().startsWith(l.quote.string.removeSuffix("…")))
        for (i in 0 until l.quote.lineCount) assertTrue(l.quote.getLineMax(i) <= QuoteCardSize.TextWidth + 1)
    }

    @Test fun `verse, stanzas and prose draw`() {
        val short = "Whoever knows does not speak."
        draw("verse", card(listOf(short, verse, short, verse).map { QuoteLine(it, indent = LineIndent.Rest) }))
        draw("stanzas", card(listOf(short, verse, short, short).mapIndexed { i, it -> QuoteLine(it, gapBefore = i == 2, indent = LineIndent.Rest) }))
        draw("prose", card(List(3) { QuoteLine(verse, indent = if (it > 0) LineIndent.First else LineIndent.None) }))
    }

    @Test fun `the card is drawn in the page's colors`() {
        for (theme in ReaderTheme.entries) {
            val card = card(short, theme = theme, color = HighlightColor.Blue)
            val l = card.layout()!!
            val bitmap = draw("theme-${theme.name.lowercase()}", card)
            assertEquals(QuoteCardSize.Width, bitmap.width)
            assertEquals(l.height, bitmap.height)
            assertEquals(card.background, bitmap.getPixel(4, 4))
            assertEquals(card.rule, bitmap.getPixel(l.ruleLeft + QuoteCardSize.Rule / 2, l.quoteTop + l.quote.height / 2))
            // Ink reaches the title, above the bottom margin.
            val titleRow = l.height - QuoteCardSize.Margin - l.author!!.height - QuoteCardSize.AuthorGap - l.title!!.height / 2
            assertTrue((l.textLeft until l.textLeft + 300).any { bitmap.getPixel(it, titleRow) != card.background })
        }
    }

    @Test fun `every font and script draws`() {
        for (font in ReaderFont.entries) draw("font-${font.name.lowercase()}", card(short, font = font))
        val rtl = draw("rtl", card(arabic, "ألف ليلة وليلة", null, ReaderTheme.Gray, HighlightColor.Pink, locale = Locale.forLanguageTag("ar")))
        assertNotEquals(ReaderTheme.Gray.background.toArgb(), rtl.getPixel(QuoteCardSize.Width - QuoteCardSize.Margin - 5, rtl.height / 2 - 60))
        draw("cjk", card(chinese, "道德经", "老子", ReaderTheme.Green, locale = Locale.CHINESE))
        draw("long", card(List(9) { short }.joinToString(" ")))
        draw("shortened", card(words(3000)))
    }
}
