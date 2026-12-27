package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun neverConnectsWithoutUserSelectedSavedAddressOrInBackground() {
        var address: String? = null
        val p = ReconnectPolicy { address }
        assertNull(p.target)
        p.foreground = true
        assertNull(p.target)
        address = "AA:BB:CC:DD:EE:FF"
        assertEquals(address, p.target)
        p.foreground = false
        assertNull(p.target)
        p.foreground = true
        assertEquals(address, p.target)
        p.enabled = false
        assertNull(p.target)
        p.enabled = true
        address = null
        assertNull(p.target)
    }

    @Test fun retryUserSelectionEvenWhenFirstHandshakeFails() {
        var selected: String? = null
        val p = ReconnectPolicy { selected }
        p.foreground = true
        p.pause() // manual scan
        assertNull(p.target)
        selected = "AA:BB:CC:DD:EE:FF" // explicit tap, not automatically discovered
        p.resume()
        assertEquals(selected, p.target) // firmware verification has not completed yet
        assertEquals(2000L, p.nextDelayMs())
        assertEquals(selected, p.target)
        selected = null // forget
        assertNull(p.target)
    }

    @Test fun deliberateDisconnectStaysPausedAcrossForegroundTransitions() {
        val p = ReconnectPolicy { "AA:BB:CC:DD:EE:FF" }
        p.foreground = true
        p.pause()
        assertNull(p.target)
        p.foreground = false
        p.foreground = true
        assertNull(p.target)
        p.resume()
        assertNotNull(p.target)
    }

    @Test fun cappedBackoffResetsAfterStableConnectionOrUserRetry() {
        val p = ReconnectPolicy { null }
        assertEquals(listOf(2000L, 5000L, 10000L, 20000L, 30000L, 30000L),
            List(6) { p.nextDelayMs() })
        p.healthy()
        assertEquals(2000L, p.nextDelayMs())
        p.nextDelayMs()
        p.pause()
        p.resume()
        assertEquals(2000L, p.nextDelayMs())
    }
}
