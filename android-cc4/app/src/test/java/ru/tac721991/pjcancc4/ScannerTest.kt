package ru.tac721991.pjcancc4
import org.junit.Assert.*
import org.junit.Test

class ScannerTest {
    @Test fun fixedReadOnlyCommands(){
        assertArrayEquals(byteArrayOf(7,2,0,1,5),Protocol.scannerAction(true))
        assertArrayEquals(byteArrayOf(7,2,0,0,5),Protocol.scannerAction(false))
        assertArrayEquals(byteArrayOf(6,0,0),Protocol.scannerRead())
        assertTrue(Protocol.isScannerAck(byteArrayOf(7,0,0)))
        assertFalse(Protocol.isScannerAck(byteArrayOf(7,1,0,0)))
    }
    @Test fun fixedFrameLayout(){
        val b=ByteArray(340)
        b[0]=6;b[1]=0x51;b[2]=1;b[3]=1
        b[4]=0x23;b[5]=0x01;b[8]=0x65;b[9]=0x7f;b[16]=2;b[17]=42
        val f=Protocol.decodeScanner(b)!!.single()
        assertEquals(0x123L,f.id)
        assertArrayEquals(byteArrayOf(0x65,0x7f),f.data)
        assertEquals(42uL,f.timestamp)
        assertNull(Protocol.decodeScanner(b.copyOf(339)))
        b[16]=9;assertNull(Protocol.decodeScanner(b))
        b[16]=2;b[3]=17;assertNull(Protocol.decodeScanner(b))
        b[3]=0;assertTrue(Protocol.decodeScanner(b)!!.isEmpty())
    }
}
