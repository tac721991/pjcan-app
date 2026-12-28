package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class ControlAvailabilityTest {
    @Test fun navigationDoesNotRequireParkingBrakeOrZeroSpeed(){
        val moving=ControlAvailability.evaluate(true,1,false,false,true,25.0,false,false)
        assertTrue(moving.permits(Protocol.OnboardButton.INFO))
        assertTrue(moving.permits(Protocol.OnboardButton.CLOCK))
        assertFalse(moving.permits(Protocol.OnboardButton.HOLD_INFO))
        assertFalse(moving.permits(Protocol.OnboardButton.HOURS))
        assertTrue(moving.read)
        assertFalse(moving.write)
    }
    @Test fun entryAtTrafficStopDoesNotRequireHandbrake(){
        val stopped=ControlAvailability.evaluate(true,1,false,false,true,0.0,false,false)
        assertTrue(stopped.permits(Protocol.OnboardButton.HOLD_INFO))
        assertTrue(stopped.permits(Protocol.OnboardButton.HOLD_CLOCK))
        assertTrue(stopped.permits(Protocol.OnboardButton.FORMAT))
        assertTrue(stopped.write)
        assertTrue(stopped.permitsSetting(AdapterSettings.Item.LCD))
        assertTrue(stopped.permitsSetting(AdapterSettings.Item.VOLUME))
        assertFalse(stopped.permitsSetting(AdapterSettings.Item.HEAD))
        assertFalse(stopped.permitsSetting(AdapterSettings.Item.DOORS))
        assertFalse(stopped.permitsSetting(AdapterSettings.Item.VOLUME_STATUS))
    }
    @Test fun parkedVerifiedVehicleCanConfigure(){
        val parked=ControlAvailability.evaluate(true,1,false,false,true,0.0,true,false)
        assertTrue(parked.read)
        assertTrue(parked.write)
        Protocol.OnboardButton.entries.forEach{assertTrue(parked.permits(it))}
        val cooldown=ControlAvailability.evaluate(true,1,false,false,true,0.0,true,true)
        assertFalse(cooldown.permits(Protocol.OnboardButton.HOLD_INFO))
        assertFalse(cooldown.permits(Protocol.OnboardButton.HOLD_CLOCK))
        assertTrue(cooldown.permits(Protocol.OnboardButton.INFO))
    }
    @Test fun unverifiedOfflineAndBusyDoNotAllowCommandsOrWrites(){
        val blocked=listOf(
            ControlAvailability.evaluate(true,null,false,false,true,0.0,true,false),
            ControlAvailability.evaluate(true,2,false,false,true,0.0,true,false),
            ControlAvailability.evaluate(false,1,false,false,true,0.0,true,false),
            ControlAvailability.evaluate(true,1,false,true,true,0.0,true,false),
            ControlAvailability.evaluate(true,1,false,false,false,0.0,true,false)
        )
        blocked.forEach{
            assertFalse(it.write)
            Protocol.OnboardButton.entries.forEach{button->assertFalse(it.permits(button))}
        }
        val missingSpeed=ControlAvailability.evaluate(true,1,false,false,true,null,true,false)
        assertFalse(missingSpeed.write)
        assertFalse(missingSpeed.enterTrip)
        assertTrue(missingSpeed.navigate)
    }
    @Test fun allLcdSettingsAreReachableExactlyOnce(){
        val cardItems=Protocol.telemetryQueries.flatMap(AdapterSettings::forCard)
        assertTrue(Protocol.telemetryQueries.all{AdapterSettings.forCard(it).isNotEmpty()})
        assertTrue(cardItems.all{it.kind==AdapterSettings.Kind.VIEW || it.kind==AdapterSettings.Kind.VOLUME_STATUS})
        val all=cardItems+AdapterSettings.generalGroups.flatMap{it.second}
        assertEquals(AdapterSettings.Item.entries.size,all.size)
        assertEquals(AdapterSettings.Item.entries.toSet(),all.toSet())
    }
}
