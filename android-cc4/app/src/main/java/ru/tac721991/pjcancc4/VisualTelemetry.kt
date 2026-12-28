package ru.tac721991.pjcancc4

/** Presentation-only state. Never sends commands or substitutes demonstration values. */
internal class VisualTelemetry {
    private val data = mutableMapOf<Protocol.Query, Protocol.Reading>()
    var live = false
    fun reading(query: Protocol.Query, value: Protocol.Reading) { data[query] = value }
    fun unavailable(query: Protocol.Query) { data.remove(query) }
    fun clear() { data.clear(); live = false }

    val device get() = data[Protocol.Query.DEVICE] as? Protocol.Reading.Device
    val movement get() = data[Protocol.Query.MOVEMENT] as? Protocol.Reading.Movement
    val engine get() = data[Protocol.Query.ENGINE] as? Protocol.Reading.Engine
    val fuel get() = data[Protocol.Query.FUEL] as? Protocol.Reading.Fuel
    val climate get() = data[Protocol.Query.CLIMATE] as? Protocol.Reading.Climate
    val doors get() = data[Protocol.Query.DOORS] as? Protocol.Reading.Doors
    val sensors get() = data[Protocol.Query.SENSORS] as? Protocol.Reading.Sensors
    val temperature get() = data[Protocol.Query.TEMPERATURE] as? Protocol.Reading.Temperature

    // PJ41 exposes ACC, parking brake, reverse, turn pulses and high beam.
    // No separate ignition, low-beam or position-lamp field is available.
    val liveSensors get() = sensors?.takeIf { live }
    val ignition get()=IgnitionEvidence.from(liveSensors,engine?.running?.takeIf{live})
    val parkingBrake get()=IgnitionEvidence.brake(liveSensors,engine?.running?.takeIf{live})
    val lamps get() = VehicleLamps.from(liveSensors,engine?.running?.takeIf{live})
    val flowFan: Int get() = climate?.takeIf { live && it.on && it.fan in 1..7 }?.fan ?: 0
    val setpoint: Double? get() = climate?.takeIf { it.on && !it.ambient }?.temperature
    val setpointCelsius:Double? get()=climate?.let{ cl->
        setpoint?.takeIf{it.isFinite()}?.let{t->when{
            cl.fahrenheit && !cl.celsius -> (t-32.0)*5.0/9.0
            cl.celsius && !cl.fahrenheit -> t
            else -> null
        }}
    }
    // Sprite sheet order: closed, front-left open, rear-left open, both left open.
    val leftDoorPose: Int? get() = doors?.let { (if(it.frontLeft) 1 else 0) + (if(it.rearLeft) 2 else 0) }
    val opened: List<Pair<String, Boolean>>? get() = doors?.let {
        listOf("Передняя левая" to it.frontLeft, "Передняя правая" to it.frontRight,
            "Задняя левая" to it.rearLeft, "Задняя правая" to it.rearRight,
            "Багажник" to it.trunk)
    }
}


internal enum class BeltStatus { UNKNOWN, UNFASTENED, FASTENED }

/** Display-only interpretation; seatbelt polarity verified on this Mazda 3 BK; not an occupancy indication. */
internal data class VehicleLamps(
    val left:Boolean?, val right:Boolean?, val reverse:Boolean?, val highBeam:Boolean?,
    val angelEyes:Boolean?, val driverBelt:BeltStatus, val passengerBelt:BeltStatus
) {
    companion object {
        fun from(s:Protocol.Reading.Sensors?,running:Boolean?=null):VehicleLamps {
            fun belt(fastened:Boolean?)=when {
                s?.acc!=true || fastened==null -> BeltStatus.UNKNOWN
                fastened -> BeltStatus.FASTENED
                else -> BeltStatus.UNFASTENED
            }
            return VehicleLamps(s?.left,s?.right,s?.reverse,s?.highBeam,
                IgnitionEvidence.angelEyes(s,running),belt(s?.driverBelt),belt(s?.passengerBelt))
        }
    }
}
