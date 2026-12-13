package co.camilo.readerldx.dictionary

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Entries as real dictionaries store them (Wiktionary content, CC BY-SA 4.0), one per markup style. Each must
 * come out as the same shape: pronunciation, part of speech, numbered senses with their glosses, and a
 * collapsed preview that ends on a meaning.
 */
class DefinitionTest {
    private fun List<DefinitionLine>.shape() = map { listOfNotNull(it.kind.name, it.marker, it.text.text).joinToString(" | ") }

    /** FreeDict (WikDict): grey transcription, a green grammar label, a translation then its English gloss. */
    @Test fun freeDict() {
        val lines = definitionLines(
            """<div>/<font color="gray">kweɪnt</font>/<br>
            <div><font class="grammar" color="green">adjective</font></div><ol><li><div>curioso</div><div>interestingly strange</div></li><li><div>pintoresco</div><div>having old-fashioned charm</div></li></ol></div>""",
            'h',
        )
        assertEquals(
            listOf(
                "Pronunciation | /kweɪnt/",
                "Heading | adjective",
                "Meaning | 1. | curioso",
                "Detail | interestingly strange",
                "Meaning | 2. | pintoresco",
                "Detail | having old-fashioned charm",
            ),
            lines.shape(),
        )
        assertEquals(4, lines.previewSize())
    }

    @Test fun freeDictNestedGlossesStayUnderTheirSense() {
        val lines = definitionLines(
            """<div>/<font color="gray">ɹʌn</font>/<br><div><font class="grammar" color="green">noun</font></div>
            <ol><li><div>carrera</div><ol><li><div>act of running</div></li><li><div>quick pace</div></li></ol></li><li><div>temporada</div></li></ol></div>""",
            'h',
        )
        assertEquals(
            listOf("Pronunciation | /ɹʌn/", "Heading | noun", "Meaning | 1. | carrera", "Detail | act of running, quick pace", "Meaning | 2. | temporada"),
            lines.shape(),
        )
    }

    /** WikDict lists one sense's synonyms as separate items with the shared gloss after the list ("trouble", noun). */
    @Test fun synonymListIsOneSenseWithItsGloss() {
        val noun = definitionLines(
            """<div>/<font color="gray">ˈtɹʌbəl</font>/<br><div><font class="grammar" color="green">noun</font></div><ol><li><div>lío</div></li><li><div>apuro</div></li><li><div>embrollo</div></li></ol><div>distressful or dangerous situation</div></div>""",
            'h',
        )
        assertEquals(
            listOf("Pronunciation | /ˈtɹʌbəl/", "Heading | noun", "Meaning | 1. | lío, apuro, embrollo", "Detail | distressful or dangerous situation"),
            noun.shape(),
        )
        assertEquals(4, noun.previewSize())
        // The verb record nests each sense's synonyms in its item, gloss last.
        val verb = definitionLines(
            """<div>/<font color="gray">ˈtɹʌbəl</font>/<br><div><font class="grammar" color="green">verb</font></div><ol><li><ol><li><div>acuitar</div></li><li><div>dar cajeta</div></li></ol><div>to mentally distress; to cause to be anxious or perplexed</div></li><li><ol><li><div>aproblemar</div></li><li><div>emproblemar</div></li></ol><div>to bother; to annoy</div></li></ol></div>""",
            'h',
        )
        assertEquals(
            listOf(
                "Pronunciation | /ˈtɹʌbəl/", "Heading | verb",
                "Meaning | 1. | acuitar, dar cajeta", "Detail | to mentally distress; to cause to be anxious or perplexed",
                "Meaning | 2. | aproblemar, emproblemar", "Detail | to bother; to annoy",
            ),
            verb.shape(),
        )
        // Both records repeat the pronunciation; together they say it once, before the noun.
        val joined = listOf(noun, verb).joinEntries()
        assertEquals(1, joined.count { it.kind == LineKind.Pronunciation })
        assertEquals(noun.size + verb.size - 1, joined.size)
    }

    @Test fun sectionsRepeatedAcrossRecordsAreShownOnce() {
        val noun = definitionLines("<h4>Sustantivo</h4><dl><dt>1</dt><dd>Problema.</dd></dl><section><h4>Etimología</h4><p>Del inglés medio.</p></section>", 'h')
        val verb = definitionLines("<h4>Verbo</h4><dl><dt>2</dt><dd>Molestar.</dd></dl><section><h4>Etimología</h4><p>Del inglés medio.</p></section>", 'h')
        assertEquals(
            listOf("Heading | Sustantivo", "Meaning | 1. | Problema.", "Heading | Etimología", "Paragraph | Del inglés medio.", "Heading | Verbo", "Meaning | 2. | Molestar."),
            listOf(noun, verb).joinEntries().shape(),
        )
    }

    @Test fun shortDefinitionsAreNotMistakenForSynonyms() {
        val lines = definitionLines("<ol><li>Old-fashioned.</li><li>Strange in an interesting way.</li></ol>", 'h')
        assertEquals(listOf("Meaning | 1. | Old-fashioned.", "Meaning | 2. | Strange in an interesting way."), lines.shape())
    }

    @Test fun longTranscriptionListsKeepTheFirstFew() {
        val lines = definitionLines(
            """<div>/<font color="gray">ˈtɹʌbəl</font>/, /<font color="gray">ˈtɹʊbəl</font>/, /<font color="gray">['t͡ʃɹɜbɫ̩]</font>/, /<font color="gray">ˈt͡ʃɹʌbəl</font>/<br>
            <div><font class="grammar" color="green">noun</font></div><ol><li><div>problema</div></li></ol></div>""",
            'h',
        )
        assertEquals(listOf("Pronunciation | /ˈtɹʌbəl/, /ˈtɹʊbəl/, /['t͡ʃɹɜbɫ̩]/, …", "Heading | noun", "Meaning | 1. | problema"), lines.shape())
    }

    /** Wiktionary through wiktextract: labelled IPA list, a forms line, senses as dt numbers and dd text. */
    @Test fun wiktionaryMediaWikiOutput() {
        val lines = definitionLines(
            """<section class="mw-parser-output" lang="es"><h4><span>Sustantivo propio</span></h4><ul><li><b>pronunciación</b> (<a href="bword://AFI">AFI</a>): <span class="IPA">/bɹʊk/</span>, <span class="IPA"></span></li><li><b>Escocia</b> (<a href="bword://AFI">AFI</a>): <span class="IPA">/bɹʉk/</span></li></ul><p><b>brook</b><span> </span><span>¦</span><span> </span><span>plural: </span>brooks</p><dl><dt>1</dt><dd><a href="bword://arroyo">Arroyo</a>.</dd></dl><dl><dt>2</dt><dd>Mientras que (por otra parte).</dd></dl><section><h4>Etimología</h4><p><span>Compuesto de </span><a href="bword://where"><i>where</i></a>.</p></section></section>""",
            'h',
        )
        assertEquals(
            listOf(
                "Heading | Sustantivo propio",
                "Pronunciation | /bɹʊk/  ·  Escocia: /bɹʉk/",
                "Forms | brook · plural: brooks",
                "Meaning | 1. | Arroyo.",
                "Meaning | 2. | Mientras que (por otra parte).",
                "Heading | Etimología",
                "Paragraph | Compuesto de where.",
            ),
            lines.shape(),
        )
        assertEquals(4, lines.previewSize())
    }

    /** Wiktionary puts a sense's field after its number ("1 Matemáticas") and pads forms with en spaces. */
    @Test fun wiktionaryFieldLabelLeadsItsSense() {
        val lines = definitionLines(
            "<h4><span>Sustantivo</span></h4><p><b>transform</b><span> </span><span>¦</span><span> </span><span>plural: </span>transforms</p>" +
                "<dl><dt>1 <span>Matemáticas</span></dt><dd>Una operación que convierte una función en otra.</dd></dl>",
            'h',
        )
        assertEquals(
            listOf("Heading | Sustantivo", "Forms | transform · plural: transforms", "Meaning | 1. | Matemáticas. Una operación que convierte una función en otra."),
            lines.shape(),
        )
        assertEquals(1, lines.last().text.spanStyles.size)
        assertEquals(3, lines.previewSize())
    }

    /** reader.dict: bracketed IPA, bold part of speech, ordered senses. */
    @Test fun readerDict() {
        val lines = definitionLines("""[ˈkwe͡ɪnt]<p><b>Adjective</b></p><ol><li>Strange in an interesting way.</li><li>Old-fashioned.</li></ol>""", 'h')
        assertEquals(
            listOf("Pronunciation | [ˈkwe͡ɪnt]", "Heading | Adjective", "Meaning | 1. | Strange in an interesting way.", "Meaning | 2. | Old-fashioned."),
            lines.shape(),
        )
        assertEquals(3, lines.previewSize())
    }

    @Test fun plainTextEntriesAreSplitIntoSenses() {
        val lines = definitionLines("/kweɪnt/\nadj.\n1. curioso\nraro\n2) pintoresco", 'm')
        assertEquals(
            listOf("Pronunciation | /kweɪnt/", "Heading | adj.", "Meaning | 1. | curioso", "Detail | raro", "Meaning | 2. | pintoresco"),
            lines.shape(),
        )
        assertEquals(4, lines.previewSize())
    }

    /** Older FreeDict dictionaries give each sense one wrapped translation and no gloss: those stay separate senses. */
    @Test fun olderFreeDictKeepsDistinctSenses() {
        val lines = definitionLines(
            """<div>/<font color="gray">rʌn</font>/<br><ol><li><div>corrida</div></li><li><div>execução</div></li><li><ol><li><div>importunar</div></li><li><div>incomodar</div></li></ol></li></ol></div>""",
            'h',
        )
        assertEquals(
            listOf("Pronunciation | /rʌn/", "Meaning | 1. | corrida", "Meaning | 2. | execução", "Meaning | 3. | importunar, incomodar"),
            lines.shape(),
        )
    }

    /** FreeDict's German–English (Ding): grammar tags as the label, the translation in a lang block, related words as links. */
    @Test fun dingTranslationsAndRelatedWords() {
        val lines = definitionLines(
            """<div><font color="green">male, noun, sg</font><br>Gewässerkunde<div lang="en">whirlpool</div><div>
            <a href="#Wasserwirbel.1">Wasserwirbel</a>
            <a href="#Wirbel.9">Wirbel</a>
            </div></div>""",
            'h',
        )
        assertEquals(
            listOf("Heading | male, noun, sg", "Paragraph | Gewässerkunde", "Meaning | whirlpool", "Detail | → | Wasserwirbel, Wirbel"),
            lines.shape(),
        )
        assertEquals(3, lines.previewSize())
        val verb = definitionLines("""<div><font color="green">verb, intr</font><br><ol><li><div lang="en">be ongoing</div></li><li><div lang="en">be under way</div></li></ol></div>""", 'h')
        assertEquals(listOf("Heading | verb, intr", "Meaning | 1. | be ongoing", "Meaning | 2. | be under way"), verb.shape())
    }

    /** Vuizur's Wiktionary build: the part of speech is a bare italic label between line breaks. */
    @Test fun italicPartOfSpeechLabels() {
        val lines = definitionLines("""<i>adj</i><br><ol><li>good</li><li>fine</li></ol><br><i>intj</i><br><ol><li>okay; fine</li></ol>""", 'h')
        assertEquals(
            listOf("Heading | adj", "Meaning | 1. | good", "Meaning | 2. | fine", "Heading | intj", "Meaning | 1. | okay; fine"),
            lines.shape(),
        )
    }

    /** English Wiktionary (xxyzz): syllables sit in the IPA list, and the headword line carries the forms. */
    @Test fun englishWiktionaryPronunciationListAndHeadwordLine() {
        val lines = definitionLines(
            """<section class="mw-parser-output" lang="en"><h4>Noun</h4><ul><li>IPA:<span> </span><span class="IPA nowrap">/ˈkasa/</span> <span class="IPA nowrap">[ˈka.sa]</span></li><li>Syllabification: <span lang="es">ca‧sa</span></li></ul><p><span class="headword-line"><strong>casa</strong> <i>f</i> (<i>plural</i> <b>casas</b>)</span></p><ol><li>house</li></ol></section>""",
            'h',
        )
        assertEquals(
            listOf("Heading | Noun", "Pronunciation | IPA: /ˈkasa/ [ˈka.sa]  ·  Syllabification: ca‧sa", "Forms | casa f (plural casas)", "Meaning | 1. | house"),
            lines.shape(),
        )
        assertEquals(4, lines.previewSize())
    }

    /** GCIDE (Webster's 1913 via dict.org): hard-wrapped lines, edition tags, braces around cross-references. */
    @Test fun gcideParagraphsAreReflowed() {
        val raw = """Wine \Wine\, n. [OE. win, AS. win, fr. L. vinum (cf. Icel.
   v[=i]n; all from the Latin); akin to Gr. o'i^nos, and E.
   withy. Cf. {Vine}, {Vineyard}.]
   [1913 Webster]
   1. The expressed juice of grapes, esp. when fermented; a
      beverage or liquor prepared from grapes by squeezing out
      their juice.
      [1913 Webster]

         Wine is a mocker, strong drink is raging. --Prov.
         xx. 1.
         [1913 Webster]
"""
        val lines = definitionLines(raw, 'm')
        assertEquals(
            listOf(
                "Paragraph | Wine \\Wine\\, n. [OE. win, AS. win, fr. L. vinum (cf. Icel. v[=i]n; all from the Latin); akin to Gr. o'i^nos, and E. withy. Cf. Vine, Vineyard.]",
                "Meaning | 1. | The expressed juice of grapes, esp. when fermented; a beverage or liquor prepared from grapes by squeezing out their juice.",
                "Detail | Wine is a mocker, strong drink is raging. --Prov. xx. 1.",
            ),
            lines.shape(),
        )
    }

    @Test fun gcideSingleSensePreviewsItsDefinition() {
        val lines = definitionLines("Circumscribable \\Cir`cum*scrib\"a*ble\\, a.\n   Capable of being circumscribed.\n   [1913 Webster]\n", 'm')
        assertEquals(listOf("Forms | Circumscribable \\Cir`cum*scrib\"a*ble\\, a.", "Paragraph | Capable of being circumscribed."), lines.shape())
        assertEquals(2, lines.previewSize())
    }

    /** WordNet via dict.org: the headword line, then "n 1:" and "2:" senses, wrapped. */
    @Test fun wordNetSensesAndPartsOfSpeech() {
        val raw = """house
     v 1: contain or cover; "This box houses the gears"
     2: provide housing for; "The immigrants were housed in a new
        development outside the town" [syn: {put up}, {domiciliate}]
house
     n 1: a dwelling that serves as living quarters for one or more
          families"""
        assertEquals(
            listOf(
                "Heading | verb",
                "Meaning | 1. | contain or cover; \"This box houses the gears\"",
                "Meaning | 2. | provide housing for; \"The immigrants were housed in a new development outside the town\" [syn: put up, domiciliate]",
                "Heading | noun",
                "Meaning | 1. | a dwelling that serves as living quarters for one or more families",
            ),
            definitionLines(raw, 'm').shape(),
        )
    }

    @Test fun previewNeverEndsOnAPronunciation() {
        val lines = definitionLines("<p>/a/</p><p>/b/</p>", 'h')
        assertEquals(listOf("Pronunciation | /a/  ·  /b/"), lines.shape())
        assertEquals(1, lines.previewSize())
        assertEquals(1, definitionLines("Just a sentence with no structure.", 'm').previewSize())
    }

    @Test fun bracketedLabelsAfterTheFirstSenseStayText() {
        val lines = definitionLines("<ol><li>One</li></ol><p>[archaic] old use</p>", 'h')
        assertEquals("Paragraph | [archaic] old use", lines.shape().last())
    }
}
