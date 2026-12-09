package com.tailcheck

import com.tailcheck.data.Reason
import com.tailcheck.data.Verdict
import com.tailcheck.ui.Fmt
import com.tailcheck.ui.headlineDetail
import com.tailcheck.ui.verdictSubline
import org.junit.Assert.assertEquals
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
