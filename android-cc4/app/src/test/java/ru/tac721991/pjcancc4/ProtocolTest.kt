package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test fun versionRequestIsReadOnly() {
        assertArrayEquals(byteArrayOf(0, 0, 0), Protocol.versionRequest())
    }
    @Test fun decodesObservedCc4Packet() {
        assertEquals("4.1.8.1", Protocol.parseVersion(byteArrayOf(0, 4, 0, 4, 1, 8, 1)))
    }
    @Test fun rejectsMalformedPackets() {
        assertNull(Protocol.parseVersion(byteArrayOf(0, 4, 0)))
        assertNull(Protocol.parseVersion(byteArrayOf(1, 4, 0, 4, 1, 8, 1)))
        assertNull(Protocol.parseVersion(byteArrayOf(0, 3, 0, 4, 1, 8, 1)))
        assertNull(Protocol.parseVersion(byteArrayOf(0, 4, 1, 4, 1, 8, 1)))
    }
    @Test fun unsignedComponentsAndHex() {
        assertEquals("255.128.0.1", Protocol.parseVersion(byteArrayOf(0, 4, 0, -1, -128, 0, 1)))
        assertEquals("00 FF 80", Protocol.hex(byteArrayOf(0, -1, -128)))
    }
}
