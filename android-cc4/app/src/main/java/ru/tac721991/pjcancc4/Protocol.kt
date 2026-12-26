package ru.tac721991.pjcancc4

import java.util.UUID

/** Diagnostic subset of the documented PJCAN protocol. No configuration or CAN write commands. */
object Protocol {
    val SERVICE: UUID = UUID.fromString("cc9e7b30-9834-488f-b762-aa62f5022dd4")
    val CHARACTERISTIC: UUID = UUID.fromString("cc9e7b31-9834-488f-b762-aa62f5022dd4")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun versionRequest(): ByteArray = byteArrayOf(0, 0, 0)

    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

    fun parseVersion(bytes: ByteArray): String? {
        if (bytes.size != 7 || bytes[0] != 0.toByte()) return null
        val size = (bytes[1].toInt() and 0xff) or ((bytes[2].toInt() and 0xff) shl 8)
        if (size != 4) return null
        return bytes.drop(3).joinToString(".") { (it.toInt() and 0xff).toString() }
    }
}
