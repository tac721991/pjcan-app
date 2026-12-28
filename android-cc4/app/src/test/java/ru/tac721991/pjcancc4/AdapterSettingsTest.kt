package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class AdapterSettingsTest {
    @Test fun readOnlyVolumeTelemetry(){
        val item=AdapterSettings.Item.VOLUME_STATUS
        assertArrayEquals(byteArrayOf(0xe1.toByte(),0,0),AdapterSettings.read(item))
        val payload=AdapterSettings.decode(item,byteArrayOf(0xe1.toByte(),2,0,1,23))!!
        assertEquals(AdapterSettings.Sound(true,23),AdapterSettings.sound(payload))
        assertNull(AdapterSettings.write(item,payload,payload))
        assertEquals(0xe3,AdapterSettings.Item.VOLUME.id)
    }
    private val lcd=AdapterSettings.Item.LCD
    @Test fun lcdReadAndWritePreservesModelAndReservedBits(){
        val base=ByteArray(46).apply{this[0]=0xa0.toByte();this[1]=1}
        val frame=byteArrayOf(0x40,46,0)+base
        assertArrayEquals(base,AdapterSettings.decode(lcd,frame))
        assertArrayEquals(byteArrayOf(0x40,0,0),AdapterSettings.read(lcd))
        val target=base.copyOf()
        target[0]=AdapterSettings.updateBit(target[0],0,true)
        assertTrue(AdapterSettings.putText(target,2,12,"Mazda 3"))
        assertTrue(AdapterSettings.putText(target,14,32,"Welcome"))
        val wire=AdapterSettings.write(lcd,base,target)!!
        assertEquals(49,wire.size)
        assertEquals(0xa1,AdapterSettings.unsigned(wire[3]))
        assertEquals(1,AdapterSettings.unsigned(wire[4]))
        assertEquals("Mazda 3",AdapterSettings.text(target,2,12))
        target[1]=2
        assertNull(AdapterSettings.write(lcd,base,target))
        target[1]=1;target[0]=0
        assertNull(AdapterSettings.write(lcd,base,target))
        assertFalse(AdapterSettings.putText(target,2,12,"Мазда"))
        assertFalse(AdapterSettings.putText(target,2,12,"0123456789ABC"))
    }
    @Test fun groupedViewUsesAggregateReadAndIndividualWrite(){
        val item=AdapterSettings.Item.COOLANT
        val all=ByteArray(28).apply{this[12]=0x41;this[13]=1;this[14]=5;this[15]=9}
        assertArrayEquals(byteArrayOf(0x93.toByte(),0,0),AdapterSettings.read(item))
        val base=AdapterSettings.decode(item,byteArrayOf(0x93.toByte(),28,0)+all)!!
        assertArrayEquals(byteArrayOf(0x41,1,5,9),base)
        val target=base.copyOf().apply{this[2]=7}
        assertArrayEquals(byteArrayOf(0x97.toByte(),4,0,0x41,1,7,9),AdapterSettings.write(item,base,target))
        assertNull(AdapterSettings.decode(item,byteArrayOf(0x93.toByte(),28,0)+all.copyOf(27)))
        assertNull(AdapterSettings.decode(item,byteArrayOf(0x97.toByte(),4,0)+base))
        target[1]=3
        assertNull(AdapterSettings.write(item,base,target))
    }
    @Test fun datetimeSignedHourAndRunningClockVerification(){
        val item=AdapterSettings.Item.DATETIME
        val base=byteArrayOf(0x80.toByte(),0,0,0,0,0)
        val target=base.copyOf()
        target[0]=AdapterSettings.updateBit(target[0],1,true)
        assertTrue(AdapterSettings.syncClock(target,0x01020304,3*3600000))
        assertArrayEquals(byteArrayOf(0x82.toByte(),(-3).toByte(),4,3,2,1),target)
        assertNotNull(AdapterSettings.write(item,base,target))
        val actual=target.copyOf().apply{this[2]=7}
        assertTrue(AdapterSettings.verify(item,target,actual))
        actual[2]=50
        assertFalse(AdapterSettings.verify(item,target,actual))
        assertTrue(AdapterSettings.sameBase(item,target,actual))
        assertFalse(AdapterSettings.syncClock(target,1L,19800000))
    }
    @Test fun headProtocolAndHardwareWritesBlocked(){
        val base=byteArrayOf(0xa0.toByte(),6)
        val target=base.copyOf().apply{this[0]=0xa2.toByte()}
        assertNotNull(AdapterSettings.write(AdapterSettings.Item.HEAD,base,target))
        target[1]=3;assertNull(AdapterSettings.write(AdapterSettings.Item.HEAD,base,target))
        target[1]=6;target[0]=0x82.toByte()
        assertNull(AdapterSettings.write(AdapterSettings.Item.HEAD,base,target))
        assertNull(AdapterSettings.write(AdapterSettings.Item.DEVICE,base,base))
        assertNull(AdapterSettings.write(AdapterSettings.Item.FUEL,base,base))
        assertNull(AdapterSettings.write(AdapterSettings.Item.ENGINE,ByteArray(17),ByteArray(17)))
    }
}
