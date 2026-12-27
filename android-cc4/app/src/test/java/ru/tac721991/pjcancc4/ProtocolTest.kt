package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    private fun frame(query: Protocol.Query, vararg payload: Int): ByteArray =
        byteArrayOf(query.id.toByte(), payload.size.toByte(), 0) + payload.map { it.toByte() }.toByteArray()

    @Test fun allRequestsAreAllowlistedAndEmpty() {
        assertEquals(listOf(0x00, 0x03, 0x91, 0xa1, 0xb1, 0x71, 0x81, 0xc1, 0xd1),
            Protocol.Query.entries.map { it.id })
        for (q in Protocol.Query.entries) assertArrayEquals(byteArrayOf(q.id.toByte(), 0, 0), Protocol.request(q))
        assertEquals(8, Protocol.telemetryQueries.size)
    }
    @Test fun decodesObservedCc4Packet() {
        assertEquals("4.1.8.1", Protocol.parseVersion(byteArrayOf(0, 4, 0, 4, 1, 8, 1)))
        assertTrue((Protocol.decode(Protocol.Query.VERSION, frame(Protocol.Query.VERSION, 4, 1, 8, 1)) as Protocol.Reading.Version).supported)
        assertFalse(Protocol.Reading.Version(4, 3, 0, 0).supported)
    }
    @Test fun rejectsMalformedPackets() {
        assertNull(Protocol.parseVersion(byteArrayOf(0, 4, 0)))
        assertNull(Protocol.parseVersion(byteArrayOf(1, 4, 0, 4, 1, 8, 1)))
        assertNull(Protocol.parseVersion(byteArrayOf(0, 3, 0, 4, 1, 8, 1)))
        assertNull(Protocol.parseVersion(byteArrayOf(0, 4, 1, 4, 1, 8, 1)))
        for (q in Protocol.telemetryQueries) {
            assertNull(Protocol.decode(q, frame(q)))
            assertNull(Protocol.decode(q, frame(Protocol.Query.VERSION, 4, 1, 8, 1)))
        }
    }
    @Test fun unsignedComponentsAndHex() {
        assertEquals("255.128.0.1", Protocol.parseVersion(byteArrayOf(0, 4, 0, -1, -128, 0, 1)))
        assertEquals("00 FF 80", Protocol.hex(byteArrayOf(0, -1, -128)))
    }
    @Test fun adapterDevice() {
        val q = Protocol.Query.DEVICE
        val d = Protocol.decode(q, frame(q, 0x15, 4, 2, 0, 0, 1, 0x42, 0x05, 0x80, 0x51, 0x01, 0)) as Protocol.Reading.Device
        assertTrue(d.activated)
        assertTrue(d.reverseOutput)
        assertTrue(d.ampOutput)
        assertEquals("4.2.0.0", d.hardware)
        assertEquals(13.46, d.voltage, 0.0001)
        assertEquals(86400L, d.uptimeSeconds)
    }
    @Test fun engineLayouts() {
        val q = Protocol.Query.ENGINE
        val prefix = intArrayOf(1, -10, 0x20, 0x03, 120, 0, 0, 0, 0x34, 0x12, 0, 0, 0x10, 0x27, 0xd2, 0x04)
        val stats = intArrayOf(2, 0, 3, 4, 5, 0x78, 0x56, 0x34, 0x12)
        val old = Protocol.decode(q, frame(q, *(prefix + stats))) as Protocol.Reading.Engine
        assertTrue(old.running)
        assertEquals(-10, old.coolant)
        assertEquals(800, old.rpm)
        assertEquals(120L, old.tripSeconds)
        assertEquals(0x1234L, old.tripRevolutions)
        assertEquals(10.0, old.load, 0.001)
        assertEquals(12.34, old.throttle, 0.001)
        assertEquals(183845L, old.totalSeconds)
        assertEquals(0x12345678L, old.totalThousandsRpm)
        assertNull(old.oilPercent)
        val extra = intArrayOf(0,0,0,0,0,0,0,0,0x10,0x27,87)
        val modern = Protocol.decode(q, frame(q, *(prefix + extra + stats))) as Protocol.Reading.Engine
        assertEquals(old.totalSeconds, modern.totalSeconds)
        assertEquals(87, modern.oilPercent!!)
        assertEquals(10000, modern.oilDistance!!)
    }
    @Test fun fuelAndMovement() {
        val f = Protocol.Query.FUEL
        val fuel = Protocol.decode(f, frame(f, 0x7b, 0, 0x56, 0)) as Protocol.Reading.Fuel
        assertEquals(12.3, fuel.current, 0.001)
        assertEquals(8.6, fuel.average, 0.001)
        val m = Protocol.Query.MOVEMENT
        val current = Protocol.decode(m, frame(m, 0x28, 0x23, 0, 0, 42, 0x50, 0xc3, 0, 0)) as Protocol.Reading.Movement
        val old = Protocol.decode(m, frame(m, 0x28, 0x23, 0, 0, 42, 0, 0x50, 0xc3, 0, 0))
        assertEquals(current, old)
        assertEquals(90.0, current.speed, 0.001)
        assertEquals(42, current.average)
        assertEquals(500.0, current.range, 0.001)
    }
    @Test fun climateDoorsSensorsTemperature() {
        val c = Protocol.Query.CLIMATE
        val climate = Protocol.decode(c, frame(c, 0x77, 0x11, 5, 0xe6, 0)) as Protocol.Reading.Climate
        assertTrue(climate.on && climate.auto && climate.ac && climate.feet && climate.body && climate.windshield)
        assertTrue(climate.inside && climate.celsius)
        assertFalse(climate.eco || climate.outside)
        assertEquals(5, climate.fan)
        assertEquals(23.0, climate.temperature!!, 0.001)
        val d = Protocol.Query.DOORS
        for (i in 0..5) {
            val r = Protocol.decode(d, frame(d, 1 shl i)) as Protocol.Reading.Doors
            assertEquals(listOf(i == 0, i == 1, i == 2, i == 3, i == 4, i == 5),
                listOf(r.frontLeft, r.frontRight, r.rearLeft, r.rearRight, r.trunk, r.bonnet))
        }
        val s = Protocol.Query.SENSORS
        val signals = Protocol.decode(s, frame(s, 0xa5)) as Protocol.Reading.Sensors
        assertTrue(signals.acc && signals.reverse && signals.left && signals.highBeam)
        assertFalse(signals.handbrake || signals.driverBelt || signals.passengerBelt || signals.right)
        val t = Protocol.Query.TEMPERATURE
        assertEquals(Protocol.Reading.Temperature(21.0, -5.0), Protocol.decode(t, frame(t, 3, 21, -5)))
        assertEquals(Protocol.Reading.Temperature(null, -5.0), Protocol.decode(t, frame(t, 0, 0, 0xce, 0xff)))
        assertEquals(Protocol.Reading.Temperature(null, null), Protocol.decode(t, frame(t, 0, 21, -5)))
    }
    @Test fun choiceStartAndStopMatchPublishedLoop() {
        assertArrayEquals(byteArrayOf(0x10, 9, 0, 2, 0x03, 0x91.toByte(), 0xa1.toByte(),
            0xb1.toByte(), 0x71, 0x81.toByte(), 0xc1.toByte(), 0xd1.toByte()), Protocol.streamStart())
        assertArrayEquals(byteArrayOf(0x10, 1, 0, 0), Protocol.streamStop())
    }

    private fun choice(vararg frames: ByteArray): ByteArray {
        val payload = frames.fold(byteArrayOf()) { a, b -> a + b }
        return byteArrayOf(0x10, payload.size.toByte(), 0) + payload
    }

    @Test fun choiceUsesObservedDoorAndClimateFrames() {
        val d = frame(Protocol.Query.DOORS, 4)
        val c = frame(Protocol.Query.CLIMATE, 0x41, 0x16, 1, 0xd2, 0)
        val t = frame(Protocol.Query.TEMPERATURE, 2, 0, 8)
        val packet = choice(d, c, t)
        val parsed = Protocol.decodeChoice(packet)!!
        assertEquals(3, parsed.size)
        assertTrue((parsed[Protocol.Query.DOORS] as Protocol.Reading.Doors).rearLeft)
        assertFalse((parsed[Protocol.Query.DOORS] as Protocol.Reading.Doors).rearRight)
        assertEquals(21.0, (parsed[Protocol.Query.CLIMATE] as Protocol.Reading.Climate).temperature!!, 0.001)
        assertEquals(8.0, (parsed[Protocol.Query.TEMPERATURE] as Protocol.Reading.Temperature).outside!!, 0.001)
        assertTrue(Protocol.decodeChoice(byteArrayOf(0x10, 0, 0))!!.isEmpty())
        assertNull(Protocol.decodeChoice(packet.copyOf(packet.size - 1)))
        assertNull(Protocol.decodeChoice(choice(d, d)))
        assertNull(Protocol.decodeChoice(choice(byteArrayOf(0x42, 0, 0))))
        assertNull(Protocol.decodeChoice(choice(byteArrayOf(0x81.toByte(), 2, 0, 4))))
        assertNull(Protocol.decodeChoice(choice(byteArrayOf(0x81.toByte(), 0, 0))))
        assertNull(Protocol.decodeChoice(choice(byteArrayOf(0x81.toByte()))))
    }
    @Test fun onboardButtonsMatchPj82Allowlist() {
        val expected = mapOf(
            Protocol.OnboardButton.INFO to 19, Protocol.OnboardButton.CLOCK to 20,
            Protocol.OnboardButton.HOURS to 21, Protocol.OnboardButton.MINUTES to 22,
            Protocol.OnboardButton.FORMAT to 23, Protocol.OnboardButton.ROUND_MINUTES to 24,
            Protocol.OnboardButton.HOLD_INFO to 26, Protocol.OnboardButton.HOLD_CLOCK to 27)
        assertEquals(8, Protocol.OnboardButton.entries.size)
        for ((button, code) in expected) {
            assertArrayEquals(byteArrayOf(0x42, 2, 0, 0, code.toByte()), Protocol.onboardAction(button))
        }
        assertArrayEquals(byteArrayOf(0x40, 0, 0), Protocol.onboardConfigRequest())
    }

    @Test fun explicitInfoEntryContainsExactlyThreeInfoWrites() {
        val sequence = Protocol.InfoEntrySequence()
        repeat(3) { i ->
            assertEquals(i, sequence.confirmed)
            assertArrayEquals(byteArrayOf(0x42, 2, 0, 0, 0x13), Protocol.onboardAction(sequence.nextButton!!))
            sequence.acknowledge()
        }
        assertEquals(3, sequence.confirmed)
        assertNull(sequence.nextButton)
        assertEquals(135L, Protocol.InfoEntrySequence.nextDelayMs(85))
        assertEquals(40L, Protocol.InfoEntrySequence.nextDelayMs(190))
    }

    @Test fun onboardConfigStrictFramingAndPackedFlags() {
        val data = ByteArray(49).apply { this[0] = 0x40; this[1] = 46; this[3] = 3; this[4] = 1 }
        assertEquals(Protocol.OnboardConfig(1, true, true), Protocol.decodeOnboardConfig(data))
        data[4] = 2
        assertEquals(2, Protocol.decodeOnboardConfig(data)!!.carModel)
        assertNull(Protocol.decodeOnboardConfig(data.copyOf(48)))
        data[1] = 45
        assertNull(Protocol.decodeOnboardConfig(data))
        assertFalse(Protocol.isOnboardAck(byteArrayOf(0x42, 1, 0, 0)))
        assertFalse(Protocol.isOnboardAck(byteArrayOf(0x40, 0, 0)))
        assertTrue(Protocol.isOnboardAck(byteArrayOf(0x42, 0, 0)))
    }

    @Test fun onboardActionDoesNotRequireProtocolAckButConfigDoes() {
        val ack = byteArrayOf(0x42, 0, 0)
        val firstWrite = Protocol.OnboardExchange(Protocol.OnboardButton.INFO)
        assertFalse(firstWrite.complete)
        assertFalse(firstWrite.receive(choice(frame(Protocol.Query.DOORS, 1))))
        firstWrite.acknowledgeWrite()
        assertTrue(firstWrite.complete)
        assertFalse(firstWrite.responseReceived)
        assertTrue(firstWrite.receive(ack))
        assertTrue(firstWrite.complete)
        assertFalse(firstWrite.receive(ack))
        val firstReply = Protocol.OnboardExchange(Protocol.OnboardButton.CLOCK)
        assertTrue(firstReply.receive(ack))
        assertFalse(firstReply.complete)
        firstReply.acknowledgeWrite()
        assertTrue(firstReply.complete)
        val config = Protocol.OnboardExchange(null)
        assertFalse(config.receive(ack))
        val data = ByteArray(49).apply { this[0] = 0x40; this[1] = 46; this[4] = 1 }
        assertTrue(config.receive(data))
        assertFalse(config.complete)
        config.acknowledgeWrite()
        assertTrue(config.complete)
        assertEquals(1, config.config!!.carModel)
        val configWriteFirst = Protocol.OnboardExchange(null)
        configWriteFirst.acknowledgeWrite()
        assertFalse(configWriteFirst.complete)
        assertFalse(configWriteFirst.receive(ack))
        assertFalse(configWriteFirst.complete)
        assertTrue(configWriteFirst.receive(data))
        assertTrue(configWriteFirst.complete)
    }

}
