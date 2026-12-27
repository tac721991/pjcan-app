package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class VisualTelemetryTest {
    private fun climate(on:Boolean=true, ambient:Boolean=false, fan:Int=3) = Protocol.Reading.Climate(
        on, true, true, false, false, true, false, false, false, true, ambient, true, false, fan, 22.0)
    @Test fun noDemoData() {
        val state = VisualTelemetry()
        assertNull(state.setpoint); assertNull(state.opened); assertEquals(0,state.flowFan)
    }
    @Test fun fanAndTemperatureDependOnActualReport() {
        val state=VisualTelemetry()
        state.reading(Protocol.Query.CLIMATE, climate())
        assertEquals(22.0,state.setpoint!!,0.0)
        assertEquals(0,state.flowFan)
        state.live=true
        assertEquals(3,state.flowFan)
        state.reading(Protocol.Query.CLIMATE, climate(ambient=true))
        assertNull(state.setpoint)
        state.reading(Protocol.Query.CLIMATE, climate(on=false))
        assertNull(state.setpoint); assertEquals(0,state.flowFan)
        state.reading(Protocol.Query.CLIMATE, climate(fan=255))
        assertEquals(0,state.flowFan)
        state.unavailable(Protocol.Query.CLIMATE)
        assertNull(state.climate); assertEquals(0,state.flowFan)
    }
    @Test fun leftDoorArtMatchesAllFourStates() {
        val state=VisualTelemetry()
        assertNull(state.leftDoorPose)
        for(front in listOf(false,true)) for(rear in listOf(false,true)) {
            state.reading(Protocol.Query.DOORS, Protocol.Reading.Doors(front,true,rear,true,true,true))
            assertEquals((if(front)1 else 0)+(if(rear)2 else 0),state.leftDoorPose)
        }
        state.clear()
        assertNull(state.leftDoorPose)
    }
    @Test fun eachDoorIsIndependentAndUnknownClears() {
        val state=VisualTelemetry()
        state.reading(Protocol.Query.DOORS, Protocol.Reading.Doors(true,false,false,true,true,false))
        assertEquals(listOf(true,false,false,true,true,false),state.opened!!.map{it.second})
        state.unavailable(Protocol.Query.DOORS)
        assertNull(state.opened)
        state.reading(Protocol.Query.DOORS, Protocol.Reading.Doors(false,false,false,false,false,false))
        assertTrue(state.opened!!.none{it.second})
        state.clear(); assertNull(state.opened); assertFalse(state.live)
    }
}
