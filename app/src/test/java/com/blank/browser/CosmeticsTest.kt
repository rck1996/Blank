package com.blank.browser

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CosmeticsTest {
    private fun rules(vararg lines: String) = Cosmetics(lines.asSequence())

    @Test fun genericRulesNeedTheirClassOrIdInThePage() {
        val rules = rules("##.ad-box", "###sponsor", "##.ad-box > .inner", "##div[data-ad]")
        assertEquals(listOf("div[data-ad]"), rules.forHost("news.com"))
        assertEquals(listOf(".ad-box", ".ad-box > .inner"), rules.forTokens("news.com", listOf(".ad-box", ".text")))
        assertEquals(listOf("#sponsor"), rules.forTokens("news.com", listOf("#sponsor")))
        assertTrue(rules.forTokens("news.com", listOf(".ad", ".ad-box-2")).isEmpty())
    }

    @Test fun listsOfSelectorsApplyWhicheverPartMatches() =
        assertEquals(listOf(".a, .b"), rules("##.a, .b").forHost("news.com"))

    @Test fun siteRulesCoverSubdomainsOnly() {
        val rules = rules("news.com,example.org##.promo")
        assertEquals(listOf(".promo"), rules.forHost("m.News.com"))
        assertTrue(rules.forHost("notnews.com").isEmpty())
    }

    @Test fun exclusionsAndExceptionsWin() {
        val rules = rules("~shop.com##.offer", "##.banner", "blog.com#@#.banner", "##.gone", "#@#.gone", "big.com,~mail.big.com##.x")
        assertTrue(rules.forTokens("www.shop.com", listOf(".offer")).isEmpty())
        assertEquals(listOf(".offer"), rules.forTokens("news.com", listOf(".offer")))
        assertTrue(rules.forTokens("blog.com", listOf(".banner")).isEmpty())
        assertTrue(rules.forTokens("news.com", listOf(".gone")).isEmpty())
        assertEquals(listOf(".x"), rules.forHost("big.com"))
        assertTrue(rules.forHost("mail.big.com").isEmpty())
    }

    @Test fun sitesThatBreakAreLeftAlone() {
        val rules = rules("##div[ad]", "a.com##.p", "b.com##.p", "@@||a.com^\$elemhide", "@@||b.com^\$generichide")
        assertTrue(rules.forHost("a.com").isEmpty())
        assertEquals(listOf(".p"), rules.forHost("b.com"))
    }

    @Test fun ignoresWhatIsNotPlainCss() {
        val rules = rules("! note", "[Adblock Plus 2.0]", "||ads.com^", "a.com#?#div:has-text(Ad)", "a.com##+js(x)", "##div{color:red}", "##p:has-text(Ad)", "##")
        assertEquals(0, rules.size)
    }

    @Test fun keepsOnlyHidingRulesOfADownload() {
        assertTrue(Cosmetics.relevant("news.com##.ad"))
        assertTrue(Cosmetics.relevant("news.com#@#.ad"))
        assertTrue(Cosmetics.relevant("@@||a.com^\$generichide"))
        assertFalse(Cosmetics.relevant("@@||a.com^\$script"))
        assertFalse(Cosmetics.relevant("||ads.com^"))
        assertFalse(Cosmetics.relevant("! a ## comment"))
    }

    @Test fun bundledRulesAllParse() {
        val lines = File("src/main/assets/cosmetics.txt").readLines()
        assertEquals(lines.count { "##" in it }, Cosmetics(lines.asSequence()).size)
    }
}
