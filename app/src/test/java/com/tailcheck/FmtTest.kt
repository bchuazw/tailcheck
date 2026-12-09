package com.tailcheck

import com.tailcheck.data.PoolInfo
import com.tailcheck.data.Reason
import com.tailcheck.data.TokenReport
import com.tailcheck.data.Verdict
import com.tailcheck.data.isYoungLowRisk
import com.tailcheck.ui.Fmt
import com.tailcheck.ui.fixPlurals
import com.tailcheck.ui.headlineDetail
import com.tailcheck.ui.plural
import com.tailcheck.ui.riskLabel
import com.tailcheck.ui.scoreExplainer
import com.tailcheck.ui.verdictSubline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FmtTest {
    @Test fun usdScales() {
        assertEquals("$1.7K", Fmt.usd(1_712.0))
        assertEquals("$860", Fmt.usd(859.6))
        assertEquals("$12.34", Fmt.usd(12.341))
        assertEquals("$1.3M", Fmt.usd(1_310_000.0))
        assertEquals("$1.0M", Fmt.usd(999_960.0))
        assertEquals("$2.5B", Fmt.usd(2_480_000_000.0))
        assertEquals("$0.0123", Fmt.usd(0.0123))
    }

    @Test fun tinyPricesArePlainDecimals() {
        assertEquals("$0.00001695", Fmt.usd(0.00001695))
        assertEquals("$0.000001881", Fmt.usd(0.000001881151303))
        assertEquals("$0.005", Fmt.usd(0.005))
    }

    @Test fun pluralFixes() {
        assertEquals("Only 1 wallet holds this token", fixPlurals("Only 1 wallets hold this token"))
        assertEquals("In the last 24 hours 1 wallet sold versus 21 wallets", fixPlurals("In the last 24 hours 1 wallets sold versus 21 wallets"))
        assertEquals("0.1 tokens", fixPlurals("0.1 tokens"))
        assertEquals("1 buyer · 2 sellers", plural(1, "buyer", "buyers") + " · " + plural(2, "seller", "sellers"))
    }

    @Test fun scoreLineSaysWhenClamped() {
        val v = Verdict(level = "low", riskScore = 0, reasons = listOf(Reason(severity = "good", points = -5), Reason(severity = "good", points = -3)))
        assertEquals("Risk score = sum of the points shown (−8). Score can't go below 0.", scoreExplainer(v))
        assertEquals("Risk score = sum of the points shown (0–100)", scoreExplainer(Verdict(level = "caution", riskScore = 25, reasons = listOf(Reason(points = 25)))))
    }

    @Test fun youngLowRisk() {
        val low = Verdict(level = "low")
        assertTrue(TokenReport(mint = "m", verdict = low).isYoungLowRisk()) // not CoinGecko-listed
        assertTrue(TokenReport(mint = "m", coingeckoCoinId = "x", pool = PoolInfo(ageHours = 24.0 * 30), verdict = low).isYoungLowRisk())
        assertFalse(TokenReport(mint = "m", coingeckoCoinId = "bonk", pool = PoolInfo(ageHours = 5336.0), verdict = low).isYoungLowRisk())
        assertFalse(TokenReport(mint = "m", verdict = Verdict(level = "high")).isYoungLowRisk())
        assertEquals("Lower risk · young token", riskLabel("low", young = true))
        assertEquals("Risk score 0/100", verdictSubline(Verdict(level = "low", riskScore = 0), young = true))
    }

    @Test fun valueNeverShowsTinyPriceFormat() {
        assertEquals("<$0.01", Fmt.value(0.004))
        assertEquals("$0.42", Fmt.value(0.4234))
        assertEquals("$0", Fmt.value(0.0))
        assertEquals("$12.34", Fmt.value(12.341))
        assertEquals("$1.3M", Fmt.value(1_310_000.0))
        assertEquals("—", Fmt.value(null))
    }

    @Test fun ageRoundsLikeBackend() {
        assertEquals("3 h", Fmt.age(2.6))
        assertEquals("2 days", Fmt.age(47.6))
        assertEquals("4 days", Fmt.age(3.6 * 24))
        assertEquals("1 h", Fmt.age(0.995))
        assertEquals("30 min", Fmt.age(0.5))
    }

    @Test fun headlineDropsLevelPrefix() {
        assertEquals("No red flags found", headlineDetail("Lower risk: no red flags found"))
        assertEquals("2 red flags", headlineDetail("High risk: 2 red flags"))
        assertEquals("Something else", headlineDetail("Something else"))
        assertEquals(null, headlineDetail(" "))
    }

    @Test fun sublineCountsReasons() {
        val v = Verdict(
            level = "high", riskScore = 73,
            reasons = listOf(Reason(severity = "bad"), Reason(severity = "bad"), Reason(severity = "warn"), Reason(severity = "good")),
        )
        assertEquals("2 red flags · 1 warning · risk score 73/100", verdictSubline(v))
        assertEquals("No red flags found · risk score 4/100", verdictSubline(Verdict(level = "low", riskScore = 4)))
    }
}
