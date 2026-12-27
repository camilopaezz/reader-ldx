package co.camilo.readerldx.render

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CssTest {
    @Test fun skipsStatementAtRulesWithoutSwallowingTheNextRule() {
        val rules = Css.parse("@charset \"utf-8\";\n@namespace epub \"http://www.idpf.org/2007/ops\";\nbody{ margin: 0 }\nh2{ text-align: center }")
        assertEquals(listOf("body", "h2"), rules.map { it.selector })
    }

    @Test fun skipsFontFaceAndKeepsMediaRules() {
        val rules = Css.parse("@font-face{ font-family: x; src: url(a.ttf) } @media screen { p { text-indent: 1em } } @media print { p { color: red } }")
        assertEquals(listOf("p"), rules.map { it.selector })
        assertEquals("1em", rules.single().declarations["text-indent"])
    }

    @Test fun splitsSelectorListsAndStripsComments() {
        val rules = Css.parse("/* c */ h1,\nh2 , h3{ font-variant: small-caps; } ")
        assertEquals(listOf("h1", "h2", "h3"), rules.map { it.selector })
    }

    @Test fun lengthsConvertToEms() {
        assertEquals(1.5f, Css.lengthEm("1.5em")!!, 0.001f)
        assertEquals(.5f, Css.lengthEm("50%")!!, 0.001f)
        assertEquals(1f, Css.lengthEm("16px")!!, 0.001f)
        assertEquals(0f, Css.lengthEm("0")!!, 0.001f)
        assertEquals(-.5f, Css.lengthEm("-.5em")!!, 0.001f)
        assertNull(Css.lengthEm("auto"))
        assertNull(Css.lengthEm("calc(1em + 2px)"))
        assertNull(Css.lengthEm("2vw"))
        assertNull(Css.lengthEm("3"))
        assertNull(Css.lengthEm(""))
    }

    @Test fun marginShorthand() {
        val props = mapOf("margin" to "1em 2em 3em")
        assertEquals(1f, Css.marginSide(props, 0)!!, 0.001f)
        assertEquals(3f, Css.marginSide(props, 2)!!, 0.001f)
        assertEquals(2f, Css.marginSide(props, 3)!!, 0.001f)
    }

    @Test fun everyKindOfSelectorFindsItsElements() {
        val doc = Jsoup.parse("""<div id="top" class="Chapter one"><p class="first">a</p><p>b</p><section><p class="x-y first">c</p></section></div>""")
        fun matched(selector: String) = Css.compute(doc, Css.parse("$selector { margin: 1em }")).keys.map { it.ownText() + it.normalName() }.sorted()
        assertEquals(listOf("ap", "bp", "cp"), matched("p"))
        assertEquals(listOf("ap", "cp"), matched("p.first"))
        assertEquals(listOf("cp"), matched("div.chapter section > .first"))
        assertEquals(listOf("cp"), matched(".first.x-y"))
        assertEquals(listOf("div"), matched("#top"))
        assertEquals(listOf("div"), matched("div#top.one"))
        assertEquals(listOf("bp"), matched("p.first + p"))
        assertEquals(listOf("bp"), matched("p:not(.first)"))
        assertEquals(listOf("ap", "cp"), matched("[class~=first]"))
        assertEquals(listOf("cp"), matched("section *"))
        assertEquals(emptyList<String>(), matched(".missing"))
    }

    @Test fun fontScaleIsClamped() {
        assertEquals(2.5f, Css.fontScale("400%")!!, 0.001f)
        assertTrue(Css.fontScale("smaller")!! < 1f)
    }
}
