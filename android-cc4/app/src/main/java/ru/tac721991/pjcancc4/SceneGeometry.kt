package ru.tac721991.pjcancc4

import kotlin.math.min
import kotlin.math.roundToInt

/** A single scale for both axes. Extra available height is used by the layout, not by stretching art. */
internal data class SceneGeometry(val scale:Float,val height:Float,val offsetX:Float,val offsetY:Float) {
    companion object {
        const val WIDTH=1000f
        fun forWindow(w:Int,h:Int):SceneGeometry {
            require(w>0 && h>0)
            val s=min(w/WIDTH,h/420f)
            val actualHeight=(h/s).coerceIn(420f,560f)
            return SceneGeometry(s,actualHeight,(w-WIDTH*s)/2f,(h-actualHeight*s)/2f)
        }
    }
}

/** Requested climate setpoint, NOT measured outlet temperature. */
internal object AirflowPalette {
    private val stops=floatArrayOf(16f,18f,22f,25f,29f)
    private val colors=intArrayOf(0xff438bff.toInt(),0xff4bcfff.toInt(),0xff78d3e6.toInt(),0xffffaf69.toInt(),0xffff5d50.toInt())
    fun color(celsius:Double?):Int {
        if(celsius==null || !celsius.isFinite()) return 0xffa1b4bc.toInt()
        val t=celsius.toFloat()
        if(t<=stops.first())return colors.first()
        if(t>=stops.last())return colors.last()
        val i=(0 until stops.lastIndex).first{ t<=stops[it+1] }
        val a=(t-stops[i])/(stops[i+1]-stops[i])
        fun component(shift:Int):Int{
            val v1=(colors[i] shr shift) and 255
            val v2=(colors[i+1] shr shift) and 255
            return (v1+(v2-v1)*a).roundToInt().coerceIn(0,255)
        }
        return 0xff000000.toInt() or (component(16) shl 16) or (component(8) shl 8) or component(0)
    }
}
