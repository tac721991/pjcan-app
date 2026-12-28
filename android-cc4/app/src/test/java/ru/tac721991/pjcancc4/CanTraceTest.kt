package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class CanTraceTest{
    private fun f(value:Int,time:Long)=Protocol.CanFrame(0x433L,byteArrayOf(0,value.toByte()),time.toULong())
    @Test fun marksRequireStableRepeatAndDeduplicate(){
        val trace=CanTrace(1000L,"Off")
        trace.receive(listOf(f(0,1),f(0,1),f(0,2)),3000L)
        trace.mark("Low",4000L)
        // Old buffered frame and immediate transition, excluded from stable statistics.
        trace.receive(listOf(f(0,2),f(8,3)),4100L)
        trace.receive(listOf(f(2,4),f(2,5)),6000L)
        trace.mark("Off",7000L)
        trace.receive(listOf(f(0,6),f(0,7)),9000L)
        val result=trace.report(10000L)
        assertTrue(result.contains("duplicate=2"))
        assertTrue(result.contains("ID=433 DLC=2 byte=2 bit=1 mask=02 • Off=0 | Low=1"))
        assertFalse(result.contains("byte=2 bit=3 mask=08"))
        assertTrue(result.contains("adapterBefore=2"))
        assertTrue(result.contains("XOR="))
    }
    @Test fun incompleteOrVariablePhasesNotCandidates(){
        val trace=CanTrace(0L,"Off")
        trace.receive(listOf(f(0,1),f(2,2)),2000L)
        trace.mark("Low",3000L)
        trace.receive(listOf(f(2,3),f(2,4)),5000L)
        assertTrue(trace.report(7000L).contains("Нет устойчивых кандидатов"))
        trace.mark("Off",6000L)
        assertTrue(trace.report(7000L).contains("Нет устойчивых кандидатов"))
    }

    @Test fun shortDuplicateStartDoesNotHidePairCandidate(){
        val trace=CanTrace(0L,"Выкл.")
        trace.mark("Выкл.",1000L)
        trace.receive(listOf(f(0,1),f(0,2)),3000L)
        trace.mark("Габариты",5000L)
        trace.receive(listOf(f(2,3),f(2,4)),7000L)
        trace.mark("Тормоз нажат",9000L)
        trace.receive(listOf(f(3,5),f(1,6)),11000L)
        val result=trace.report(13000L)
        assertTrue(result.contains("Сравнение Выкл. ↔ Габариты"))
        assertTrue(result.contains("byte=2 bit=1 mask=02 • Выкл.=0 | Габариты=1"))
        assertTrue(result.contains("values "))
    }
}
