package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class SavedScanTest {
    @Test fun exactSelectedMacOnly() {
        val saved = "AA:BB:CC:DD:EE:01"
        assertTrue(SavedScan.matches(saved, saved))
        assertTrue(SavedScan.matches(saved, saved.lowercase()))
        assertFalse(SavedScan.matches(saved, "AA:BB:CC:DD:EE:02"))
        assertFalse(SavedScan.matches(saved, "AA:BB:CC:DD:EE:FF"))
        assertFalse(SavedScan.matches("", ""))
    }
}
