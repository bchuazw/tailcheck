package com.tailcheck

import com.tailcheck.data.Api
import com.tailcheck.data.ReclaimRequest
import com.tailcheck.data.SearchResponse
import com.tailcheck.data.TokenReport
import com.tailcheck.data.WalletReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The additive API fields of 2026-12-09 decode, and old payloads without them still do. */
class ModelsTest {
    @Test fun tokenReportNewFields() {
        val r = Api.json.decodeFromString<TokenReport>(
            """{"mint":"BonkUg9t46HnxF4erZzmnB4Ae6oEcDS4V66zqUoUhwWY","tokenProgram":"token2022",
               "token2022":{"extensions":["permanentDelegate","transferFeeConfig"],"permanentDelegate":"abc","transferFeeBps":300,"transferFeeMax":null,
                 "transferHookProgram":null,"nonTransferable":false,"defaultFrozen":false,"metadataUpdateAuthority":null},
               "impostorOf":{"mint":"DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263","name":"Bonk","symbol":"BONK","coingeckoId":"bonk","marketCapUsd":null,"liquidityUsd":1308120},
               "exit":{"mint":"x","inAmount":100.12,"inAmountRaw":"100120478","inUsd":100,"outSol":1.65,"outUsd":99.8,"priceImpactPct":0,
                 "effectiveLossPct":0.18,"routeFound":true,"routeLabel":"Perena","routeLabels":["Perena"],"slippageBps":300}}"""
        )
        assertEquals("token2022", r.tokenProgram)
        assertEquals(300, r.token2022?.transferFeeBps)
        assertEquals("BONK", r.impostorOf?.symbol)
        assertEquals(true, r.exit?.routeFound)
        val old = Api.json.decodeFromString<TokenReport>("""{"mint":"m","exit":{"routeFound":false,"outSol":null,"routeLabels":[]}}""")
        assertNull(old.token2022)
        assertEquals(false, old.exit?.routeFound)
        assertFalse(old.listed)
        assertNull(old.marketAgeHours)
        val listed = Api.json.decodeFromString<TokenReport>("""{"mint":"m","symbol":"BONK","listed":true,"marketAgeHours":26280.5}""")
        assertTrue(listed.listed)
        assertEquals(26280.5, listed.marketAgeHours!!, 0.0)
        assertEquals("BONK", listed.symbol)
    }

    @Test fun walletThreatsAndTraps() {
        val w = Api.json.decodeFromString<WalletReport>(
            """{"owner":"o","tokens":[{"mint":"m","account":"a","traps":["PERMANENT_DELEGATE"]}],
               "threats":[{"kind":"delegate","account":"a","mint":"m","symbol":"Bonk","detail":"d","delegate":"s","delegatedAmount":1000},
                          {"kind":"frozen","account":"b","mint":"n","symbol":null}]}"""
        )
        assertEquals(listOf("PERMANENT_DELEGATE"), w.tokens.single().traps)
        assertEquals(2, w.threats.size)
        assertEquals(1000.0, w.threats.first().delegatedAmount!!, 0.0)
        assertTrue(Api.json.decodeFromString<WalletReport>("""{"owner":"o"}""").threats.isEmpty())
    }

    @Test fun searchResults() {
        val s = Api.json.decodeFromString<SearchResponse>(
            """{"query":"bonk","results":[{"mint":"a","symbol":"BONK","listed":true,"marketCapRank":158,"liquidityUsd":1,"priceUsd":1,"copycat":false},
               {"mint":"b","symbol":"Bonk","listed":false,"marketCapRank":null,"liquidityUsd":null,"priceUsd":null,"copycat":true}]}"""
        )
        assertTrue(s.results[1].copycat)
        assertFalse(s.results[1].listed)
    }

    @Test fun reclaimRequestOmitsEmptyRevoke() {
        val plain = Api.json.encodeToString(ReclaimRequest.serializer(), ReclaimRequest("o", "mainnet", listOf("c"), emptyList()))
        assertFalse(plain.contains("revoke"))
        val withRevoke = Api.json.encodeToString(ReclaimRequest.serializer(), ReclaimRequest("o", "mainnet", emptyList(), emptyList(), revoke = listOf("r")))
        assertTrue(withRevoke.contains("\"revoke\":[\"r\"]"))
    }
}
