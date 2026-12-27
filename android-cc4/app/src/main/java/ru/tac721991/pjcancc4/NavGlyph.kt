package ru.tac721991.pjcancc4

import android.graphics.*
import android.graphics.drawable.Drawable

/** Original, compact navigation symbols. */
internal class NavGlyph(private val page:Int, private val size:Int, private val tone:Int) : Drawable() {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=tone; style=Paint.Style.STROKE; strokeWidth=1.65f
        strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
    }
    override fun getIntrinsicWidth()=size
    override fun getIntrinsicHeight()=size
    override fun draw(c:Canvas){
        c.save(); c.translate(bounds.left.toFloat(),bounds.top.toFloat())
        c.scale(bounds.width()/24f,bounds.height()/24f)
        fun path(vararg points:Float){ val a=Path(); a.moveTo(points[0],points[1])
            for(i in 2 until points.size step 2)a.lineTo(points[i],points[i+1]);c.drawPath(a,p) }
        fun line(x:Float,y:Float,u:Float,v:Float)=c.drawLine(x,y,u,v,p)
        when(page){
            0->{path(2f,11f,12f,3f,22f,11f);path(5f,10f,5f,21f,10f,21f,10f,15f,14f,15f,14f,21f,19f,21f,19f,10f)}
            5->{c.drawCircle(12f,12f,2.1f,p)
                for(i in 0..3){c.save();c.rotate(i*90f,12f,12f);val a=Path()
                    a.moveTo(12f,10f);a.cubicTo(5f,4f,11f,1f,14f,4f);a.cubicTo(17f,6f,14f,9f,12f,10f);c.drawPath(a,p);c.restore()}}
            6->{path(4f,9f,7f,4f,17f,4f,20f,9f);c.drawRoundRect(2.5f,9f,21.5f,18f,2f,2f,p)
                line(5f,13f,8f,13f);line(16f,13f,19f,13f);line(5f,18f,5f,21f);line(19f,18f,19f,21f)}
            1->{line(4f,21f,4f,14f);line(9f,21f,9f,10f);line(14f,21f,14f,6f);line(19f,21f,19f,3f)}
            2->{c.drawCircle(12f,12f,9f,p);path(12f,6f,12f,12f,17f,14f)}
            3->{path(12f,2f,18f,7f,6f,17f);path(6f,7f,18f,17f,12f,22f,12f,2f)}
            4->{c.drawRoundRect(4f,3f,20f,21f,2f,2f,p);for(i in 0..2)line(8f,8f+i*4f,16f,8f+i*4f)}
        }
        c.restore()
    }
    override fun setAlpha(alpha:Int){p.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){p.colorFilter=filter}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
