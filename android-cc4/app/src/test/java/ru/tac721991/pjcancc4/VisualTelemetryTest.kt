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
        assertEquals(listOf(true,false,false,true,true),state.opened!!.map{it.second})
        state.unavailable(Protocol.Query.DOORS)
        assertNull(state.opened)
        state.reading(Protocol.Query.DOORS, Protocol.Reading.Doors(false,false,false,false,false,true))
        assertTrue(state.opened!!.none{it.second})
        state.clear(); assertNull(state.opened); assertFalse(state.live)
    }
    @Test fun lampAndBeltStatesUseOnlyLiveSensorBits() {
        val visual=VisualTelemetry()
        val inputs=Protocol.Reading.Sensors(true,false,true,true,false,true,false,true)
        visual.reading(Protocol.Query.SENSORS,inputs)
        assertNull(visual.lamps.angelEyes)
        assertEquals(BeltStatus.UNKNOWN,visual.lamps.driverBelt)
        visual.live=true
        assertNull(visual.lamps.angelEyes)
        assertNull(visual.parkingBrake)
        assertEquals(IgnitionEvidence.ACC_OR_ON,visual.ignition)
        assertEquals(true,IgnitionEvidence.angelEyes(inputs,true))
        assertEquals(false,IgnitionEvidence.brake(inputs,true))
        assertEquals(true,visual.lamps.left)
        assertEquals(false,visual.lamps.right)
        assertEquals(true,visual.lamps.highBeam)
        assertEquals(true,visual.lamps.reverse)
        assertEquals(BeltStatus.FASTENED,visual.lamps.driverBelt)
        assertEquals(BeltStatus.UNFASTENED,visual.lamps.passengerBelt)
        visual.reading(Protocol.Query.SENSORS,inputs.copy(handbrake=true))
        assertEquals(false,visual.lamps.angelEyes)
        assertEquals(true,visual.parkingBrake)
        visual.reading(Protocol.Query.SENSORS,inputs.copy(acc=false,handbrake=false))
        assertEquals(false,visual.lamps.angelEyes)
        assertEquals(BeltStatus.UNKNOWN,visual.lamps.passengerBelt)
        visual.unavailable(Protocol.Query.SENSORS)
        assertNull(visual.lamps.left)
    }
}
