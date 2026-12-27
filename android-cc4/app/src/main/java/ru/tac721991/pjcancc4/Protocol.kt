package ru.tac721991.pjcancc4

import java.util.UUID

/** PJCAN read requests, periodic read telemetry, and allowlisted onboard-display buttons. */
object Protocol {
    val SERVICE: UUID = UUID.fromString("cc9e7b30-9834-488f-b762-aa62f5022dd4")
    val CHARACTERISTIC: UUID = UUID.fromString("cc9e7b31-9834-488f-b762-aa62f5022dd4")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    enum class Query(val id: Int, val title: String) {
        VERSION(0x00, "Версия"),
        DEVICE(0x03, "Адаптер"),
        ENGINE(0x91, "Двигатель"),
        FUEL(0xa1, "Топливо"),
        MOVEMENT(0xb1, "Движение"),
        CLIMATE(0x71, "Климат"),
        DOORS(0x81, "Двери"),
        SENSORS(0xc1, "Сигналы"),
        TEMPERATURE(0xd1, "Температура")
    }

    val telemetryQueries = listOf(Query.DEVICE, Query.ENGINE, Query.FUEL, Query.MOVEMENT,
        Query.CLIMATE, Query.DOORS, Query.SENSORS, Query.TEMPERATURE)

    // PJ82RU/pjcan-app branches 4.1/4.2: OnboardConfig, OnboardAction, TButtonExec.
    // Seven manual display actions used on the tested Mazda 3 BK.
    const val ONBOARD_CONFIG_ID = 0x40
    const val ONBOARD_ACTION_ID = 0x42
    const val MAZDA_3_BK = 1
    enum class OnboardButton(val code: Int, val title: String, val longPress: Boolean = false) {
        INFO(19, "INFO"), CLOCK(20, "CLOCK"), HOURS(21, "Часы +"),
        MINUTES(22, "Минуты +"), FORMAT(23, "24/12 ч"),
        HOLD_INFO(26, "Удержание INFO", true), HOLD_CLOCK(27, "Удержание CLOCK", true)
    }
    data class OnboardConfig(val carModel: Int, val lcdEnabled: Boolean, val clock24: Boolean)
    fun onboardConfigRequest(): ByteArray = byteArrayOf(ONBOARD_CONFIG_ID.toByte(), 0, 0)
    fun onboardAction(button: OnboardButton): ByteArray =
        byteArrayOf(ONBOARD_ACTION_ID.toByte(), 2, 0, 0, button.code.toByte())
    fun decodeOnboardConfig(data: ByteArray): OnboardConfig? {
        if (data.size != 49 || data.u8(0) != ONBOARD_CONFIG_ID || data.u16(1) != 46) return null
        return OnboardConfig(data.u8(4), data.bit(3, 0), data.bit(3, 1))
    }
    fun isOnboardAck(data: ByteArray): Boolean = data.contentEquals(byteArrayOf(ONBOARD_ACTION_ID.toByte(), 0, 0))

    /** Independent of unsolicited telemetry. Configuration needs a reply; button writes complete on GATT. */
    class OnboardExchange(val button: OnboardButton?) {
        val data: ByteArray get() = button?.let(::onboardAction) ?: onboardConfigRequest()
        var writeConfirmed = false
            private set
        var responseReceived = false
            private set
        var config: OnboardConfig? = null
            private set
        val complete: Boolean get() = writeConfirmed && (button != null || responseReceived)
        fun acknowledgeWrite() { writeConfirmed = true }
        fun receive(data: ByteArray): Boolean {
            if (responseReceived) return false
            if (button == null) config = decodeOnboardConfig(data) ?: return false
            else if (!isOnboardAck(data)) return false
            responseReceived = true
            return true
        }
    }

    fun request(query: Query): ByteArray = byteArrayOf(query.id.toByte(), 0, 0)
    fun versionRequest(): ByteArray = request(Query.VERSION)
    fun hex(bytes: ByteArray): String = buildString(bytes.size * 3) {
        val digits = "0123456789ABCDEF"
        for ((i, byte) in bytes.withIndex()) {
            if (i > 0) append(' ')
            val n = byte.toInt() and 0xff
            append(digits[n shr 4]); append(digits[n and 15])
        }
    }

    /** Read-only ChoiceValue: repeat is an integer count of 250 ms intervals. */
    const val CHOICE_ID = 0x10
    const val STREAM_INTERVAL_MS = 250
    fun streamStart(): ByteArray =
        byteArrayOf(CHOICE_ID.toByte(), (telemetryQueries.size + 1).toByte(), 0, (STREAM_INTERVAL_MS / 250).toByte()) +
            telemetryQueries.map { it.id.toByte() }.toByteArray()
    fun streamStop(): ByteArray = byteArrayOf(CHOICE_ID.toByte(), 1, 0, 0)

    // PJCAN 4.1 DeviceScannerValue / DeviceScannerAction, passive capture only.
    // Adapter timeout is five seconds; the app never sends arbitrary CAN frames.
    const val SCANNER_VALUE_ID = 0x06
    const val SCANNER_ACTION_ID = 0x07
    const val SCANNER_MTU = 343
    fun scannerAction(enabled:Boolean) = byteArrayOf(SCANNER_ACTION_ID.toByte(),2,0,
        if(enabled) 1 else 0,5)
    fun scannerRead() = byteArrayOf(SCANNER_VALUE_ID.toByte(),0,0)
    fun isScannerAck(bytes:ByteArray) = bytes.contentEquals(byteArrayOf(SCANNER_ACTION_ID.toByte(),0,0))
    data class CanFrame(val id:Long,val data:ByteArray,val timestamp:ULong)
    fun decodeScanner(bytes:ByteArray):List<CanFrame>? {
        if(bytes.size!=340 || bytes.u8(0)!=SCANNER_VALUE_ID || bytes.u16(1)!=337)return null
        val count=bytes.u8(3)
        if(count>16)return null
        val result=ArrayList<CanFrame>(count)
        for(i in 0 until count){
            val at=4+21*i
            val len=bytes.u8(at+12)
            if(len>8)return null
            var time=0uL
            for(j in 0..7)time=time or (bytes.u8(at+13+j).toULong() shl (8*j))
            result.add(CanFrame(bytes.u32(at),bytes.copyOfRange(at+4,at+4+len),time))
        }
        return result
    }

    /** Parse nested, length-prefixed frames without allowing unexpected command IDs. */
    fun decodeChoice(bytes: ByteArray): Map<Query, Reading>? {
        if (bytes.size < 3 || bytes.u8(0) != CHOICE_ID || bytes.u16(1) != bytes.size - 3) return null
        val result = linkedMapOf<Query, Reading>()
        var offset = 3
        while (offset < bytes.size) {
            if (bytes.size - offset < 3) return null
            val query = telemetryQueries.find { it.id == bytes.u8(offset) } ?: return null
            val end = offset + 3 + bytes.u16(offset + 1)
            if (end > bytes.size || query in result) return null
            result[query] = decode(query, bytes.copyOfRange(offset, end)) ?: return null
            offset = end
        }
        return result
    }

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xff
    private fun ByteArray.u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun ByteArray.i16(i: Int) = u16(i).toShort().toInt()
    private fun ByteArray.u32(i: Int) = (u16(i).toLong()) or (u16(i + 2).toLong() shl 16)
    private fun ByteArray.bit(i: Int, bit: Int) = (u8(i) and (1 shl bit)) != 0

    sealed interface Reading {
        data class Version(val major: Int, val minor: Int, val build: Int, val revision: Int) : Reading {
            override fun toString() = "$major.$minor.$build.$revision"
            val supported: Boolean get() = major == 4 && minor in 1..2
        }
        data class Device(val activated: Boolean, val hardware: String, val voltage: Double,
            val uptimeSeconds: Long, val reverseOutput: Boolean, val ampOutput: Boolean) : Reading
        data class Engine(val running: Boolean, val coolant: Int, val rpm: Int, val tripSeconds: Long,
            val tripRevolutions: Long, val load: Double, val throttle: Double, val totalSeconds: Long,
            val totalThousandsRpm: Long, val oilPercent: Int?, val oilDistance: Int?) : Reading
        data class Fuel(val current: Double, val average: Double) : Reading
        data class Movement(val speed: Double, val average: Int, val range: Double) : Reading
        data class Climate(val on: Boolean, val auto: Boolean, val ac: Boolean, val eco: Boolean,
            val feet: Boolean, val body: Boolean, val windshield: Boolean, val rearDefrost: Boolean,
            val inside: Boolean, val outside: Boolean, val ambient: Boolean, val celsius: Boolean,
            val fahrenheit: Boolean, val fan: Int, val temperature: Double?) : Reading
        data class Doors(val frontLeft: Boolean, val frontRight: Boolean, val rearLeft: Boolean,
            val rearRight: Boolean, val trunk: Boolean, val bonnet: Boolean) : Reading
        data class Sensors(val acc: Boolean, val handbrake: Boolean, val reverse: Boolean,
            val driverBelt: Boolean, val passengerBelt: Boolean, val left: Boolean,
            val right: Boolean, val highBeam: Boolean) : Reading
        data class Temperature(val inside: Double?, val outside: Double?) : Reading
    }

    fun parseVersion(bytes: ByteArray): String? = (decode(Query.VERSION, bytes) as? Reading.Version)?.toString()

    /** Strict framing and known layout variants; offsets relative to payload, little-endian. */
    fun decode(query: Query, bytes: ByteArray): Reading? {
        if (bytes.size < 3 || bytes.u8(0) != query.id || bytes.u16(1) != bytes.size - 3) return null
        val b = bytes.copyOfRange(3, bytes.size)
        return when (query) {
            Query.VERSION -> if (b.size == 4) Reading.Version(b.u8(0), b.u8(1), b.u8(2), b.u8(3)) else null
            Query.DEVICE -> if (b.size == 12) Reading.Device(b.bit(0, 0),
                (1..4).joinToString(".") { b.u8(it).toString() },
                b.u16(6) / 100.0, b.u32(8), b.bit(0, 2), b.bit(0, 4)) else null
            Query.ENGINE -> if (b.size == 25 || b.size == 36) {
                val stats = if (b.size == 36) 27 else 16
                Reading.Engine(b.bit(0, 0), b[1].toInt(), b.u16(2), b.u32(4), b.u32(8),
                    b.u16(12) / 1000.0, b.u16(14) / 100.0,
                    b.u16(stats) * 86400L + b.u8(stats + 2) * 3600L + b.u8(stats + 3) * 60L + b.u8(stats + 4),
                    b.u32(stats + 5), if (b.size == 36) b.u8(26) else null,
                    if (b.size == 36) b.u16(24) else null)
            } else null
            Query.FUEL -> if (b.size == 4) Reading.Fuel(b.u16(0) / 10.0, b.u16(2) / 10.0) else null
            // Current model uses uint8 average; older documentation uses uint16.
            Query.MOVEMENT -> when (b.size) {
                9 -> Reading.Movement(b.u32(0) / 100.0, b.u8(4), b.u32(5) / 100.0)
                10 -> Reading.Movement(b.u32(0) / 100.0, b.u16(4), b.u32(6) / 100.0)
                else -> null
            }
            Query.CLIMATE -> if (b.size == 5) Reading.Climate(
                b.bit(0, 0), b.bit(0, 1), b.bit(0, 2), b.bit(0, 3), b.bit(0, 4),
                b.bit(0, 5), b.bit(0, 6), b.bit(0, 7), b.bit(1, 0), b.bit(1, 1),
                b.bit(1, 3), b.bit(1, 4), b.bit(1, 5), b.u8(2),
                b.u16(3).takeIf { it != 0 }?.div(10.0)) else null
            Query.DOORS -> if (b.size == 1) Reading.Doors(b.bit(0, 0), b.bit(0, 1),
                b.bit(0, 2), b.bit(0, 3), b.bit(0, 4), b.bit(0, 5)) else null
            Query.SENSORS -> if (b.size == 1) Reading.Sensors(b.bit(0, 0), b.bit(0, 1),
                b.bit(0, 2), b.bit(0, 3), b.bit(0, 4), b.bit(0, 5), b.bit(0, 6), b.bit(0, 7)) else null
            Query.TEMPERATURE -> when (b.size) {
                3 -> Reading.Temperature(if (b.bit(0, 0)) b[1].toDouble() else null,
                    if (b.bit(0, 1)) b[2].toDouble() else null)
                // Old web model does not mark the inside value as available.
                4 -> Reading.Temperature(null, b.i16(2) / 10.0)
                else -> null
            }
        }
    }
}
