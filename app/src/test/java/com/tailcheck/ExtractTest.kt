package com.tailcheck

import com.tailcheck.data.AlertEvent
import com.tailcheck.data.Extract
import com.tailcheck.data.WatchItem
import com.tailcheck.data.WatchToken
import com.tailcheck.work.AlertWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractTest {
    private val bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
    private val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    @Test fun bareAddress() = assertEquals(bonk, Extract.mint("  $bonk \n"))
    @Test fun pumpFun() = assertEquals(bonk, Extract.mint("https://pump.fun/coin/$bonk"))
    @Test fun dexScreener() = assertEquals(bonk, Extract.mint("https://dexscreener.com/solana/$bonk"))
    @Test fun birdeye() = assertEquals(bonk, Extract.mint("https://birdeye.so/token/$bonk?chain=solana"))
    @Test fun solscan() = assertEquals(bonk, Extract.mint("https://solscan.io/token/$bonk#holders"))
    @Test fun jupiterSwap() = assertEquals(bonk, Extract.mint("https://jup.ag/swap/SOL-$bonk"))
    @Test fun jupiterParam() = assertEquals(bonk, Extract.mint("https://jup.ag/?sell=So11111111111111111111111111111111111111112&buy=$bonk"))
    @Test fun solanaPayUsesSplToken() =
        assertEquals(usdc, Extract.mint("solana:9Wz2nEpWkGkkY9Lx3wXbMBhKpz1iUbTqC6GfvP4SQfDD?amount=1&spl-token=$usdc&label=Shop"))
    @Test fun sharedTweet() = assertEquals(bonk, Extract.mint("Aping this one 🚀 CA: $bonk  #solana"))
    @Test fun nothing() = assertNull(Extract.mint("hello world, no address here"))
    @Test fun empty() = assertNull(Extract.mint(""))
    @Test fun shortForm() = assertEquals("DezX…B263", Extract.short(bonk))
}

class AlertRulesTest {
    private fun item() = WatchItem(
        mint = "m", symbol = "TEST", basePrice = 1.0, baseLiquidity = 100_000.0,
        lastLevel = "low", lastMintAuthority = false, lastFreezeAuthority = false,
    )

    @Test fun quietMarketNoAlert() {
        val ev = mutableListOf<AlertEvent>()
        val out = AlertWorker.evaluate(item(), WatchToken(priceUsd = 1.05, liquidityUsd = 98_000.0, level = "low", mintAuthority = false, freezeAuthority = false), ev)
        assertTrue(ev.isEmpty())
        assertEquals(1.05, out.lastPrice!!, 1e-9)
        assertEquals(1.0, out.basePrice!!, 1e-9)
    }

    @Test fun priceMoveAlertsOnceAndRebases() {
        val ev = mutableListOf<AlertEvent>()
        val out = AlertWorker.evaluate(item(), WatchToken(priceUsd = 1.3, liquidityUsd = 100_000.0, level = "low"), ev)
        assertEquals(1, ev.size)
        assertTrue(ev[0].title.contains("up 30%"))
        assertEquals(1.3, out.basePrice!!, 1e-9)
        val ev2 = mutableListOf<AlertEvent>()
        AlertWorker.evaluate(out, WatchToken(priceUsd = 1.35, liquidityUsd = 100_000.0, level = "low"), ev2)
        assertTrue(ev2.isEmpty())
    }

    @Test fun liquidityPull() {
        val ev = mutableListOf<AlertEvent>()
        AlertWorker.evaluate(item(), WatchToken(priceUsd = 1.0, liquidityUsd = 40_000.0, level = "low"), ev)
        assertTrue(ev.any { it.title.contains("liquidity fell 60%") })
    }

    @Test fun mintingBackOnAndRiskUp() {
        val ev = mutableListOf<AlertEvent>()
        AlertWorker.evaluate(item(), WatchToken(priceUsd = 1.0, liquidityUsd = 100_000.0, level = "high", mintAuthority = true, freezeAuthority = false), ev)
        assertTrue(ev.any { it.title.contains("printing new tokens") })
        assertTrue(ev.any { it.title.contains("risk went up") })
    }

    @Test fun liteToFullLevelChangeDoesNotAlert() {
        val ev = mutableListOf<AlertEvent>()
        val out = AlertWorker.evaluate(item().copy(lastLevelSource = "lite"),
            WatchToken(priceUsd = 1.0, liquidityUsd = 100_000.0, level = "high", levelSource = "full"), ev)
        assertTrue(ev.none { it.title.contains("risk went up") })
        assertEquals("high", out.lastLevel)
        assertEquals("full", out.lastLevelSource)
    }

    @Test fun fullToFullLevelChangeAlerts() {
        val ev = mutableListOf<AlertEvent>()
        AlertWorker.evaluate(item().copy(lastLevelSource = "full"),
            WatchToken(priceUsd = 1.0, liquidityUsd = 100_000.0, level = "caution", levelSource = "full"), ev)
        assertTrue(ev.any { it.title.contains("risk went up") })
    }

    @Test fun switchedOffAlertsStayQuiet() {
        val ev = mutableListOf<AlertEvent>()
        AlertWorker.evaluate(item().copy(pricePct = 0, liquidityPct = 0, riskAlerts = false),
            WatchToken(priceUsd = 5.0, liquidityUsd = 1.0, level = "high", mintAuthority = true), ev)
        assertTrue(ev.isEmpty())
    }
}
