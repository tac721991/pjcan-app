package ru.tac721991.pjcancc4

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import kotlin.math.*

/**
 * A soft airflow mesh. Its outline is fixed to the outlet; light travels down the
 * sheet, instead of moving a flame-shaped sprite around the cabin.
 * One small reusable texture and buffers; no full-screen bitmap per animation frame.
 */
internal class AirflowRenderer {
    private val cols=12
    private val rows=32
    private val vertices=FloatArray((cols+1)*(rows+1)*2)
    private val colors=IntArray((cols+1)*(rows+1))
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val texture=Bitmap.createBitmap(128,192,Bitmap.Config.ARGB_8888).apply {
        val pixels=IntArray(width*height)
        for(y in 0 until height) {
            val t=y.toFloat()/(height-1)
            val entrance=.12f+.88f*smoothstep((t/.19f).coerceIn(0f,1f))
            val exit=(1f-smoothstep(((t-.38f)/.62f).coerceIn(0f,1f)))
            for(x in 0 until width) {
                val u=x.toFloat()/(width-1)
                val envelope=sin(PI*u).coerceAtLeast(0.0).pow(1.65).toFloat()
                // Broad translucent air, with only a faint suggestion of strands.
                val strand=.84f+.16f*cos((u*4.0+.10*t)*2*PI).toFloat()
                val a=(255*entrance*exit*envelope*strand).roundToInt().coerceIn(0,255)
                pixels[y*width+x]=Color.argb(a,255,255,255)
            }
        }
        setPixels(pixels,0,width,0,0,width,height)
    }
    private fun smoothstep(x:Float)=x*x*(3f-2f*x)
    private var lastTint:Int?=null

    /** Normalized cubic centerline and real outlet span, relative to the cabin artwork. */
    fun draw(c:Canvas,r:RectF,ax:Float,ay:Float,bx:Float,by:Float,cx:Float,cy:Float,
             dx:Float,dy:Float,startWidth:Float,endWidth:Float,
             tint:Int,amount:Float,fan:Float,seconds:Double,phase:Double){
        if(amount<.005f || fan<.01f)return
        val w=r.width();val h=r.height()
        val x0=r.left+ax*w;val y0=r.top+ay*h
        val x1=r.left+bx*w;val y1=r.top+by*h
        val x2=r.left+cx*w;val y2=r.top+cy*h
        val x3=r.left+dx*w;val y3=r.top+dy*h
        val strength=(fan/7f).coerceIn(0f,1f)
        if(lastTint!=tint){paint.colorFilter=PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN);lastTint=tint}
        paint.alpha=(255f*amount*(.42f+.44f*strength)).roundToInt().coerceIn(0,255)
        for(j in 0..rows){
            val t=j.toFloat()/rows;val u=1f-t
            val x=u*u*u*x0+3*u*u*t*x1+3*u*t*t*x2+t*t*t*x3
            val y=u*u*u*y0+3*u*u*t*y1+3*u*t*t*y2+t*t*t*y3
            val tx=3*u*u*(x1-x0)+6*u*t*(x2-x1)+3*t*t*(x3-x2)
            val ty=3*u*u*(y1-y0)+6*u*t*(y2-y1)+3*t*t*(y3-y2)
            val len=hypot(tx,ty).coerceAtLeast(.001f)
            val span=w*(startWidth+(endWidth-startWidth)*smoothstep(t))*(.80f+.20f*strength)
            val nx=-ty/len*span;val ny=tx/len*span
            // Low contrast traveling bands, smoothly advected at the fan's speed.
            val q=t*2.35-seconds*(.48+strength*.9)+phase
            val wave=.74f+.26f*(.5f+.5f*cos(2*PI*q).toFloat())
            val color=Color.argb((wave*255).roundToInt(),255,255,255)
            // Barely visible travelling flex; origin never moves away from the outlet.
            val drift=sin(t*PI).toFloat()*sin(2*PI*(q*.55)).toFloat()*.022f
            for(i in 0..cols){
                val k=j*(cols+1)+i
                val side=i.toFloat()/cols-.5f+drift
                vertices[k*2]=x+nx*side
                vertices[k*2+1]=y+ny*side
                colors[k]=color
            }
        }
        c.drawBitmapMesh(texture,cols,rows,vertices,0,colors,0,paint)
    }
}

