package ru.tac721991.pjcancc4

/** PJCAN exposes ACC but not a validated standalone IGN bit on this car.
 * Positive brake indication is observed only in ON; an absent indication is
 * not evidence of a released brake when the engine is stopped. */
enum class IgnitionEvidence {
    UNKNOWN, ACC_INACTIVE, ACC_OR_ON, ON_CONFIRMED;
    companion object {
        fun from(s:Protocol.Reading.Sensors?, running:Boolean?):IgnitionEvidence=when{
            s==null->UNKNOWN
            running==true || (s.acc && s.handbrake)->ON_CONFIRMED
            s.acc->ACC_OR_ON
            else->ACC_INACTIVE
        }
        fun brake(s:Protocol.Reading.Sensors?,running:Boolean?):Boolean?=
            if(from(s,running)==ON_CONFIRMED)s?.handbrake else null
        fun angelEyes(s:Protocol.Reading.Sensors?,running:Boolean?):Boolean?=when{
            s==null->null
            s.handbrake->false
            from(s,running)==ON_CONFIRMED && s.acc->true
            from(s,running)==ACC_INACTIVE->false
            else->null
        }
    }
}
