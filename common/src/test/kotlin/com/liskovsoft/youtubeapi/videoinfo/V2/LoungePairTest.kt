package com.liskovsoft.youtubeapi.videoinfo.V2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoungePairTest {
    @Test
    fun readsAScreenId() {
        assertTrue(screenIdUrl().contains("/api/lounge/pairing/generate_screen_id"))
        assertEquals("abc", screenId("  abc \n"))
        assertNull(screenId(" \n"))
    }

    @Test
    fun readsTheLoungeToken() {
        val query = loungeTokenQuery("abc")
        assertTrue(query.url.contains("/api/lounge/pairing/get_lounge_token_batch"))
        assertEquals("application/x-www-form-urlencoded", query.headers["Content-Type"])
        assertFalse(query.headers.containsKey("X-Youtube-Client-Name"))
        assertTrue(query.body.contains("screen_ids=abc"))
        val screen = loungeScreen("""{"screens":[{"screenId":"abc","loungeToken":"tok"}]}""")
        assertEquals("abc", screen?.screenId)
        assertEquals("tok", screen?.loungeToken)
    }

    @Test
    fun formatsThePairingCode() {
        val query = pairingQuery("tok", "abc", "Receiver", "device-1")
        assertTrue(query.url.contains("/api/lounge/pairing/get_pairing_code?ctx=pair"))
        assertTrue(query.body.contains("lounge_token=tok"))
        assertTrue(query.body.contains("screen_id=abc"))
        assertTrue(query.body.contains("access_type=permanent"))
        assertTrue(query.body.contains("app=lb-v4"))
        assertTrue(query.body.contains("qr=1"))
        assertEquals("ABC DEF GHI JKL", pairingCode("""{"code":"ABCDEFGHIJKL"}"""))
    }

    @Test fun liveBareDecimalResponsePreservesLeadingZeroes() {
        assertEquals("001 234 567 890", pairingCode(" 001234567890\n"))
        for (invalid in listOf("12345", "12345678901234567", "-123456", "1.23456e8", "123456 trailing", "<html>123456</html>", "１２３４５６"))
            assertNull(pairingCode(invalid))
    }

    @Test
    fun blankNameProducesEmptyQuery() {
        assertEquals("", pairingQuery("tok", "abc", " \n", "device-1").url)
    }
}
