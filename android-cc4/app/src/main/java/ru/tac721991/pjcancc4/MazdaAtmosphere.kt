package ru.tac721991.pjcancc4

import android.graphics.*
import android.graphics.drawable.Drawable

/**
 * One uninterrupted graphite/studio-light backdrop across the entire content viewport to the right of the navigation rail.
 * Static, bounded gradients: the car and cabin artwork blend into it; diagnostic
 * cards retain contrast without importing the car image or repeating it per page.
 */
internal class MazdaAtmosphere:Drawable(){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    override fun draw(canvas:Canvas){
        val w=bounds.width().toFloat();val h=bounds.height().toFloat()
        if(w<=0f || h<=0f)return
        canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat())
        paint.shader=LinearGradient(0f,0f,w*.9f,h,intArrayOf(
            Color.rgb(9,12,16),Color.rgb(12,21,28),Color.rgb(7,9,10)),
            floatArrayOf(0f,.47f,1f),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        glow(canvas,w*.39f,h*.70f,w*.52f,h*.63f,Color.argb(116,28,101,119))
        glow(canvas,w*.81f,h*.22f,w*.45f,h*.64f,Color.argb(48,31,66,100))
        paint.shader=null;canvas.restore()
    }
    private fun glow(c:Canvas,x:Float,y:Float,rx:Float,ry:Float,col:Int){
        c.save();c.translate(x,y);c.scale(rx,ry)
        paint.shader=RadialGradient(0f,0f,1f,intArrayOf(col,
            Color.argb(Color.alpha(col)/3,Color.red(col),Color.green(col),Color.blue(col)),Color.TRANSPARENT),
            floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(0f,0f,1f,paint);c.restore()
    }
    override fun setAlpha(alpha:Int){paint.alpha=alpha;invalidateSelf()}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter;invalidateSelf()}
    @Suppress("DEPRECATION")
    override fun getOpacity()=PixelFormat.OPAQUE
}
