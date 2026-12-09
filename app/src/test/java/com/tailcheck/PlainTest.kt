package com.tailcheck

import com.tailcheck.data.ExitQuote
import com.tailcheck.data.Impostor
import com.tailcheck.data.PoolInfo
import com.tailcheck.data.SearchResult
import com.tailcheck.data.TokenReport
import com.tailcheck.data.tradingHours
import com.tailcheck.ui.Assessment
import com.tailcheck.ui.ageAssessment
import com.tailcheck.ui.differentFrom
import com.tailcheck.ui.exitFigure
import com.tailcheck.ui.exitRouteText
import com.tailcheck.ui.holdersAssessment
import com.tailcheck.ui.listedChipText
import com.tailcheck.ui.liquidityAssessment
import com.tailcheck.ui.plainWords
import com.tailcheck.ui.riskScale
import com.tailcheck.ui.riskScaleLine
import com.tailcheck.ui.top10Assessment
import com.tailcheck.ui.tradeBlockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plain-language readings for newcomers: the risk scale, stat assessments, the exit figure. */
class PlainTest {
    @Test fun riskScaleBands() {
        assertEquals("low", riskScale(0))
        assertEquals("low", riskScale(24))
        assertEquals("medium", riskScale(25))
        assertEquals("medium", riskScale(59))
        assertEquals("high", riskScale(60))
        assertEquals("high", riskScale(100))
        assertEquals("Risk: medium (score 40/100)", riskScaleLine(40))
        // The verdict level wins: one red flag with good signs is "Caution", never "Risk: low".
        assertEquals("Risk: medium (score 20/100)", riskScaleLine(20, "caution"))
        assertEquals("Risk: high (score 55/100)", riskScaleLine(55, "high"))
        assertEquals("Risk: low (score 0/100)", riskScaleLine(0, "low"))
    }

    @Test fun top10() {
        assertEquals(Assessment("Spread out — good", "low"), top10Assessment(29.9))
        assertEquals(Assessment("Fairly concentrated", "caution"), top10Assessment(30.0))
        assertEquals(Assessment("Fairly concentrated", "caution"), top10Assessment(50.0))
        assertEquals(Assessment("A few wallets hold most of it", "high"), top10Assessment(50.1))
        assertEquals(
            Assessment("A few wallets hold most of it — common for big coins: exchanges and treasuries", "caution"),
            top10Assessment(72.0, listed = true),
        )
        assertNull(top10Assessment(null))
    }

    @Test fun liquidity() {
        assertEquals("Almost nothing to sell into", liquidityAssessment(4_999.0)?.text)
        assertEquals("high", liquidityAssessment(0.0)?.level)
        assertEquals(Assessment("Thin — selling can move the price", "caution"), liquidityAssessment(5_000.0))
        assertNull(liquidityAssessment(50_000.0))
        assertNull(liquidityAssessment(999_999.0))
        assertEquals(Assessment("Deep — easy to trade", "low"), liquidityAssessment(1_000_000.0))
        assertNull(liquidityAssessment(null))
    }

    @Test fun holders() {
        assertEquals(Assessment("Very few holders", "caution"), holdersAssessment(99))
        assertNull(holdersAssessment(100))
        assertNull(holdersAssessment(9_999))
        assertEquals(Assessment("Widely held", "low"), holdersAssessment(10_000))
        assertNull(holdersAssessment(null))
    }

    @Test fun age() {
        assertEquals(Assessment("Brand new", "high"), ageAssessment(5.0))
        assertEquals(Assessment("Young", "caution"), ageAssessment(24.0))
        assertEquals(Assessment("Young", "caution"), ageAssessment(24.0 * 29))
        assertNull(ageAssessment(24.0 * 30))
        assertNull(ageAssessment(24.0 * 179))
        assertEquals(Assessment("Long history", "low"), ageAssessment(24.0 * 180))
        assertNull(ageAssessment(null))
    }

    @Test fun tradingForUsesOldestPool() {
        assertEquals(5000.0, TokenReport(mint = "m", marketAgeHours = 5000.0, pool = PoolInfo(ageHours = 12.0)).tradingHours()!!, 0.0)
        assertEquals(12.0, TokenReport(mint = "m", pool = PoolInfo(ageHours = 12.0)).tradingHours()!!, 0.0)
        assertNull(TokenReport(mint = "m").tradingHours())
    }

    @Test fun exitFigureUsesTheLargerLoss() {
        val q = ExitQuote(inUsd = 100.0, outUsd = 99.8, priceImpactPct = 0.7, effectiveLossPct = 0.18, routeFound = true)
        assertEquals("Sell \$100 → get back about \$99.30 (about 0.7% less)", exitFigure("\$100", q))
        val lossy = ExitQuote(inUsd = 100.0, outUsd = 54.0, priceImpactPct = 12.0, effectiveLossPct = 46.2)
        assertEquals("Sell \$100 → get back about \$53.80 (about 46% less)", exitFigure("\$100", lossy))
        assertEquals("Sell \$100 → get back about \$99.99 (almost nothing lost)", exitFigure("\$100", ExitQuote(inUsd = 100.0, priceImpactPct = 0.0, effectiveLossPct = 0.01)))
        // No loss figures: what the quote pays out decides.
        assertEquals("Sell \$100 → get back about \$97.00 (about 3.0% less)", exitFigure("\$100", ExitQuote(outUsd = 97.0), defaultUsd = 100.0))
        assertEquals("Sell your 1,200 \$BONK → get back about \$24.75 (about 1.0% less)",
            exitFigure("your 1,200 \$BONK", ExitQuote(inUsd = 25.0, effectiveLossPct = 1.0)))
        // Nothing to size the sale or the loss with.
        assertNull(exitFigure("\$100", ExitQuote(effectiveLossPct = 1.0)))
        assertNull(exitFigure("\$100", ExitQuote(inUsd = 100.0)))
    }

    @Test fun exitRouteInPlainWords() {
        assertEquals("via a Solana trading pool (Scorch)", exitRouteText(ExitQuote(routeLabel = "Scorch", routeLabels = listOf("Scorch"))))
        assertEquals("via Solana trading pools (Orca, Raydium)", exitRouteText(ExitQuote(routeLabels = listOf("Orca", "Raydium"))))
        assertNull(exitRouteText(ExitQuote()))
    }

    @Test fun tradeHiddenForCopycatsAndNoExit() {
        val copycat = TokenReport(mint = "m", impostorOf = Impostor(mint = "real"))
        assertEquals("Trading hidden: this is a copycat", tradeBlockReason(copycat))
        val stuck = TokenReport(mint = "m", marketAgeHours = 30.0, exit = ExitQuote(routeFound = false))
        assertEquals("Trading hidden: there's no way to sell", tradeBlockReason(stuck))
        // Jupiter picks up brand-new tokens within minutes: no route in the first hour isn't conclusive.
        assertNull(tradeBlockReason(TokenReport(mint = "m", marketAgeHours = 0.5, exit = ExitQuote(routeFound = false))))
        assertNull(tradeBlockReason(TokenReport(mint = "m", exit = ExitQuote(routeFound = true))))
        assertNull(tradeBlockReason(TokenReport(mint = "m")))
    }

    @Test fun listedAndSimilarNames() {
        assertEquals("✓ The real \$BONK · listed on CoinGecko", listedChipText("BONK"))
        val bonk = SearchResult(mint = "a", symbol = "BONK", name = "Bonk", listed = true)
        val bonk2 = SearchResult(mint = "b", symbol = "BONK2.0", name = "Bonk 2.0", listed = true)
        val byName = SearchResult(mint = "c", symbol = "BB", name = "Baby Bonk", listed = true)
        val unrelated = SearchResult(mint = "d", symbol = "WIF", name = "dogwifhat", listed = true)
        val copycat = SearchResult(mint = "e", symbol = "Bonk", listed = false, copycat = true)
        val all = listOf(bonk, bonk2, byName, unrelated, copycat)
        assertEquals("BONK", differentFrom(bonk2, all))
        assertEquals("BONK", differentFrom(byName, all))
        assertNull(differentFrom(bonk, all))
        assertNull(differentFrom(unrelated, all))
        assertNull(differentFrom(copycat, all))
    }

    @Test fun noTickerJargon() {
        assertEquals("This one is a separate token that copies its name.", plainWords("This one is a separate token that copies its ticker."))
        assertEquals("Name and logo", plainWords("Ticker and logo"))
        assertEquals("stickers", plainWords("stickers"))
    }
}
