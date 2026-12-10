package com.tailcheck

import com.tailcheck.ui.searchTermIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Shared text with no address: a ticker or short name becomes a search, anything else doesn't. */
class SearchTermTest {
    @Test fun tickerInsideATweet() = assertEquals("BONK", searchTermIn("Just aped into \$BONK, to the moon"))
    @Test fun bareName() = assertEquals("bonk", searchTermIn("  bonk "))
    @Test fun shortPhrase() = assertEquals("Seeker token", searchTermIn("Seeker token"))
    @Test fun linkWithoutAddress() = assertNull(searchTermIn("https://x.com/someone/status/123"))
    @Test fun longText() = assertNull(searchTermIn("this is a long sentence that is not a token name at all"))
    @Test fun empty() = assertNull(searchTermIn("   "))
    @Test fun dollarAmountIsNotATicker() = assertNull(searchTermIn("I lost \$100 on this today, never again ok"))
}
