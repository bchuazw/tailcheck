package com.tailcheck

import com.tailcheck.data.Reason
import com.tailcheck.data.TokenReport
import com.tailcheck.data.Verdict
import com.tailcheck.data.isYoungLowRisk
import com.tailcheck.ui.Glossary
import com.tailcheck.ui.whatThisMeans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaryTest {
    /** Every reason code backend/src/verdict.ts (and routes/token.ts for DATA_PARTIAL) can emit. */
    private val backendCodes = listOf(
        "DATA_PARTIAL", "DEFAULT_FROZEN", "DEV_HOLDING", "EXIT_PRICE_IMPACT", "FEW_HOLDERS", "FREEZE_AUTHORITY",
        "FREEZE_REVOKED", "GT_SCORE_HIGH", "GT_SCORE_LOW", "HOLDERS_FALLING", "HOLDERS_GROWING", "HOLDERS_SPREAD",
        "HONEYPOT", "HONEYPOT_NO", "IMPOSTOR", "LAUNCHPAD_EARLY", "LIQUIDITY_DEEP", "LIQUIDITY_LOW",
        "LIQUIDITY_THIN_VS_FDV", "LIQUIDITY_VERY_LOW", "LISTED", "LOW_ACTIVITY", "MANY_HOLDERS", "MATURE_MARKET",
        "METADATA_MUTABLE", "MINT_AUTHORITY", "MINT_REVOKED", "NEW_MARKET", "NON_TRANSFERABLE", "NO_EXIT_ROUTE",
        "NO_MARKET", "PERMANENT_DELEGATE", "PRICE_CRASH", "PUMPED", "SELL_PRESSURE", "TOP10_CONCENTRATED",
        "TRANSFER_FEE", "TRANSFER_HOOK",
    )

    @Test fun everyBackendCodeHasAnExistingTerm() {
        backendCodes.forEach { code ->
            val key = Glossary.forReason(code)
            assertNotNull("no glossary term for $code", key)
            assertNotNull("term '$key' for $code doesn't exist", Glossary.get(key!!))
        }
    }

    @Test fun specificMappings() {
        assertEquals("liquidity", Glossary.forReason("LIQUIDITY_VERY_LOW"))
        assertEquals("marketcap", Glossary.forReason("LIQUIDITY_THIN_VS_FDV"))
        assertEquals("mint", Glossary.forReason("MINT_AUTHORITY"))
        assertEquals("freeze", Glossary.forReason("DEFAULT_FROZEN"))
        assertEquals("holders", Glossary.forReason("TOP10_CONCENTRATED"))
        assertEquals("holders", Glossary.forReason("FEW_HOLDERS"))
        assertEquals("creator", Glossary.forReason("DEV_HOLDING"))
        assertEquals("copycat", Glossary.forReason("IMPOSTOR"))
        assertEquals("exit", Glossary.forReason("NO_EXIT_ROUTE"))
        assertEquals("impact", Glossary.forReason("EXIT_PRICE_IMPACT"))
        assertEquals("extensions", Glossary.forReason("PERMANENT_DELEGATE"))
        assertEquals("extensions", Glossary.forReason("TRANSFER_FEE"))
        assertEquals("pump", Glossary.forReason("PUMPED"))
        assertEquals("rug", Glossary.forReason("PRICE_CRASH"))
        assertEquals("trustscore", Glossary.forReason("GT_SCORE_LOW"))
        assertEquals("listed", Glossary.forReason("LISTED"))
        assertEquals("age", Glossary.forReason("NEW_MARKET"))
        assertEquals("launchpad", Glossary.forReason("LAUNCHPAD_EARLY"))
        assertEquals("missing", Glossary.forReason("DATA_PARTIAL"))
        assertNull(Glossary.forReason("SOMETHING_NEW"))
        assertNull(Glossary.forReason(""))
    }

    @Test fun termsAreUniqueAndShort() {
        assertEquals(Glossary.terms.size, Glossary.terms.map { it.key }.toSet().size)
        Glossary.terms.forEach {
            assertTrue("${it.key} has no title", it.title.isNotBlank())
            assertTrue("${it.key} is too long for a bottom sheet", it.body.length in 20..400)
            assertFalse("${it.key} reads like advice", it.body.contains("you should buy", ignoreCase = true))
        }
    }

    @Test fun whatThisMeansByLevel() {
        assertEquals("Most people should stay away. If you already hold it, it may be hard to sell later.", whatThisMeans("high"))
        assertEquals("Be careful: read the warnings above and only risk money you can afford to lose.", whatThisMeans("caution"))
        assertEquals("No red flags yet, but new tokens are still risky. Only use money you can afford to lose.", whatThisMeans("low", young = true))
        assertEquals("No red flags found. Prices can still go down — this checks for traps, not future price.", whatThisMeans("low", young = false))
        assertEquals("Not enough data to judge. If you can't check it, don't rush.", whatThisMeans("unknown"))
        assertEquals(whatThisMeans("unknown"), whatThisMeans(null))
        // "young" only changes the low-risk sentence.
        assertEquals(whatThisMeans("high"), whatThisMeans("high", young = true))
    }

    @Test fun whatThisMeansFollowsYoungLowRisk() {
        val young = TokenReport(mint = "m", verdict = Verdict(level = "low"))
        assertTrue(young.isYoungLowRisk())
        assertTrue(whatThisMeans(young.verdict.level, young.isYoungLowRisk()).startsWith("No red flags yet"))
        val established = TokenReport(
            mint = "m", coingeckoCoinId = "bonk",
            verdict = Verdict(level = "low", reasons = listOf(Reason(code = "MATURE_MARKET", severity = "good"))),
        )
        assertFalse(established.isYoungLowRisk())
        assertTrue(whatThisMeans(established.verdict.level, established.isYoungLowRisk()).startsWith("No red flags found"))
    }
}
