package ru.tac721991.pjcancc4

import android.graphics.*
import android.graphics.drawable.Drawable

/** Consistent, original automotive outline symbols on a 32-unit square. */
internal enum class AutoGlyph {
    CAR,FAN,DATA,CLOCK,BLUETOOTH,JOURNAL,BATTERY,THERMOMETER,FUEL,CONSUMPTION,COOLANT,
    BELT,LEFT,RIGHT,POWER,SNOW,FACE,FEET,WINDSHIELD,INTAKE,RECIRC,REAR_DEFROST,ENGINE,BRAKE,REVERSE,SETTINGS
}

internal object GlyphPainter {
    fun draw(c:Canvas,g:AutoGlyph,cx:Float,cy:Float,size:Float,tone:Int,secondary:Int=tone) {
        c.save();c.translate(cx-size/2f,cy-size/2f);c.scale(size/32f,size/32f)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{
            color=tone;style=Paint.Style.STROKE;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
        }
        fun path(block:Path.()->Unit){c.drawPath(Path().apply(block),p)}
        fun line(x:Float,y:Float,u:Float,v:Float)=c.drawLine(x,y,u,v,p)
        fun poly(vararg v:Float)=path{moveTo(v[0],v[1]);for(i in 2 until v.size step 2)lineTo(v[i],v[i+1])}
        fun rect(l:Float,t:Float,r:Float,b:Float,radius:Float=2f)=c.drawRoundRect(l,t,r,b,radius,radius,p)
        fun circle(x:Float,y:Float,r:Float)=c.drawCircle(x,y,r,p)
        fun solidCircle(x:Float,y:Float,r:Float){p.style=Paint.Style.FILL;circle(x,y,r);p.style=Paint.Style.STROKE}
        fun arrow(x:Float,y:Float,ex:Float,ey:Float){
            line(x,y,ex,ey)
            val a=kotlin.math.atan2((ey-y).toDouble(),(ex-x).toDouble())
            val s=4.5
            line(ex,ey,(ex-s*kotlin.math.cos(a-.62)).toFloat(),(ey-s*kotlin.math.sin(a-.62)).toFloat())
            line(ex,ey,(ex-s*kotlin.math.cos(a+.62)).toFloat(),(ey-s*kotlin.math.sin(a+.62)).toFloat())
        }
        fun lettering(value:String,x:Float,y:Float,sz:Float){
            p.style=Paint.Style.FILL;p.textSize=sz;p.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);p.textAlign=Paint.Align.CENTER
            c.drawText(value,x,y,p);p.style=Paint.Style.STROKE
        }
        when(g){
            AutoGlyph.CAR->{
                path{moveTo(3f,13f);lineTo(6f,7f);quadTo(7f,5f,10f,5f);lineTo(22f,5f);quadTo(25f,5f,26f,7f);lineTo(29f,13f)
                    quadTo(31f,16f,30f,24f);lineTo(25f,24f);lineTo(25f,21f);lineTo(7f,21f);lineTo(7f,24f);lineTo(2f,24f);quadTo(1f,16f,3f,13f);close()}
                line(4f,13f,28f,13f);poly(6f,16f,11f,17f);poly(21f,17f,26f,16f);line(12f,19f,20f,19f)
            }
            AutoGlyph.FAN->{
                circle(16f,16f,2.1f)
                for(i in 0..2){c.save();c.rotate(i*120f,16f,16f);path{moveTo(15f,13.4f);cubicTo(5f,5f,12f,-.5f,18f,5f)
                    cubicTo(22f,9f,18f,12f,16.8f,13.8f);close()};c.restore()}
            }
            AutoGlyph.DATA->{line(6f,27f,6f,19f);line(13f,27f,13f,14f);line(20f,27f,20f,9f);line(27f,27f,27f,4f)}
            AutoGlyph.CLOCK->{circle(16f,16f,12f);poly(16f,8f,16f,16f,22f,19f)}
            AutoGlyph.BLUETOOTH->{poly(16f,2f,24f,9f,8f,23f);poly(8f,9f,24f,23f,16f,30f,16f,2f)}
            AutoGlyph.JOURNAL->{rect(6f,4f,26f,28f,2f);for(i in 0..3)line(11f,10f+i*4f,21f,10f+i*4f)}
            AutoGlyph.BATTERY->{rect(2f,9f,30f,25f);rect(6f,6f,10f,9f,0f);rect(22f,6f,26f,9f,0f);line(7f,17f,13f,17f);line(20f,17f,26f,17f);line(23f,14f,23f,20f)}
            AutoGlyph.THERMOMETER,AutoGlyph.COOLANT->{
                path{moveTo(13f,19f);lineTo(13f,6f);quadTo(13f,2f,16f,2f);quadTo(19f,2f,19f,6f);lineTo(19f,19f)
                    cubicTo(25f,24f,20f,30f,16f,30f);cubicTo(9f,30f,8f,23f,13f,19f);close()}
                line(22f,7f,26f,7f);line(22f,12f,25f,12f)
                p.color=secondary;line(16f,9f,16f,23f);solidCircle(16f,24f,2.5f)
                if(g==AutoGlyph.COOLANT){p.color=tone;path{moveTo(1f,25f);quadTo(4f,22f,7f,25f);quadTo(9f,27f,11f,25f)}
                    path{moveTo(22f,25f);quadTo(24f,22f,27f,25f);quadTo(29f,27f,31f,25f)}}
            }
            AutoGlyph.FUEL,AutoGlyph.CONSUMPTION->{
                rect(5f,3f,20f,28f,1.5f);rect(8f,7f,17f,14f,1f);line(2f,28f,22f,28f)
                path{moveTo(20f,16f);lineTo(23f,16f);quadTo(25f,16f,25f,19f);lineTo(25f,22f);quadTo(25f,25f,28f,24f);lineTo(28f,12f);lineTo(24f,8f)}
                if(g==AutoGlyph.CONSUMPTION){p.color=secondary;line(9f,21f,16f,21f)}
            }
            AutoGlyph.BELT->{
                solidCircle(13f,5f,3.1f)
                path{moveTo(12f,10f);quadTo(7f,11f,7f,17f);lineTo(7f,23f);lineTo(15f,23f)
                    lineTo(18f,29f);lineTo(23f,29f);lineTo(20f,20f);quadTo(18f,17f,15f,17f);lineTo(15f,12f)}
                line(22f,4f,7f,25f);rect(16f,17f,21f,21f,1f)
            }
            AutoGlyph.LEFT,AutoGlyph.RIGHT->{
                if(g==AutoGlyph.RIGHT){c.translate(32f,0f);c.scale(-1f,1f)}
                path{moveTo(3f,16f);lineTo(15f,5f);lineTo(15f,11f);lineTo(29f,11f);lineTo(29f,21f);lineTo(15f,21f);lineTo(15f,27f);close()}
            }
            AutoGlyph.POWER->{c.drawArc(RectF(4f,5f,28f,29f),-51f,282f,false,p);line(16f,1f,16f,15f)}
            AutoGlyph.SNOW->{for(i in 0..5){c.save();c.rotate(i*60f,16f,16f);line(16f,16f,16f,2f);poly(11.5f,6f,16f,10f,20.5f,6f);c.restore()}}
            AutoGlyph.FACE,AutoGlyph.FEET,AutoGlyph.WINDSHIELD->{
                // seated person, plus an airflow direction arrow
                solidCircle(14f,7f,3.2f)
                path{moveTo(12f,12f);lineTo(15f,20f);lineTo(23f,20f);lineTo(27f,28f)}
                path{moveTo(7f,12f);lineTo(10f,25f);lineTo(21f,25f)}
                p.color=secondary
                when(g){AutoGlyph.FACE->arrow(1f,6f,8f,6f);AutoGlyph.FEET->arrow(21f,13f,26f,18f)
                    else->arrow(21f,10f,28f,3f)}
            }
            AutoGlyph.INTAKE,AutoGlyph.RECIRC->{
                path{moveTo(2f,23f);lineTo(2f,16f);lineTo(6f,12f);lineTo(11f,7f);lineTo(22f,7f)
                    lineTo(27f,13f);lineTo(30f,16f);lineTo(30f,23f);lineTo(25f,23f);lineTo(25f,21f);lineTo(7f,21f);lineTo(7f,23f);close()}
                if(g==AutoGlyph.RECIRC){path{moveTo(9f,15f);quadTo(15f,9f,23f,15f);quadTo(25f,19f,16f,18f)};poly(20f,15f,16f,18f,20f,21f)}
                else arrow(1f,10f,13f,16f)
            }
            AutoGlyph.REAR_DEFROST->{
                rect(3f,5f,29f,27f,2f)
                for(i in 0..2){val x=9f+i*7f;path{moveTo(x,24f);quadTo(x-3f,21f,x,17f);quadTo(x+3f,14f,x,10f)}
                    poly(x-3f,13f,x,9f,x+3f,13f)}
            }
            AutoGlyph.ENGINE->{path{moveTo(3f,12f);lineTo(8f,12f);lineTo(8f,7f);lineTo(22f,7f);lineTo(25f,11f);lineTo(29f,11f);lineTo(29f,25f);lineTo(26f,25f);lineTo(24f,22f);lineTo(8f,22f);lineTo(8f,19f);lineTo(3f,19f);close()};line(13f,4f,20f,4f)}
            AutoGlyph.BRAKE->{circle(16f,16f,10f);c.drawArc(RectF(1f,1f,31f,31f),128f,102f,false,p);c.drawArc(RectF(1f,1f,31f,31f),-52f,102f,false,p);lettering("P",16f,21f,14f)}
            AutoGlyph.SETTINGS->{
                circle(16f,16f,4.5f)
                path{
                    for(i in 0 until 32){
                        val a=(i*.19634954084936207)-.19634954084936207/2
                        val r=if(i%4==1 || i%4==2)14f else 11f
                        val x=16f+(r*kotlin.math.cos(a)).toFloat()
                        val y=16f+(r*kotlin.math.sin(a)).toFloat()
                        if(i==0)moveTo(x,y)else lineTo(x,y)
                    }
                    close()
                }
            }
            AutoGlyph.REVERSE->{rect(4f,4f,28f,28f,5f);lettering("R",16f,22f,18f)}
        }
        c.restore()
    }
}

internal class NavGlyph(private val page:Int,private val size:Int,private val tone:Int):Drawable() {
    override fun getIntrinsicWidth()=size
    override fun getIntrinsicHeight()=size
    override fun draw(c:Canvas) {
        val glyph=when(page){6->AutoGlyph.CAR;5->AutoGlyph.FAN;1->AutoGlyph.DATA;2->AutoGlyph.CLOCK;3->AutoGlyph.BLUETOOTH;7->AutoGlyph.SETTINGS;else->AutoGlyph.JOURNAL}
        GlyphPainter.draw(c,glyph,bounds.exactCenterX(),bounds.exactCenterY(),minOf(bounds.width(),bounds.height()).toFloat(),tone)
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Soft red edge, not a bright rectangular outline. */
internal class RailSelection:Drawable(){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c:Canvas){
        val r=RectF(bounds);val radius=r.height().coerceAtMost(18f)
        paint.shader=LinearGradient(r.left,r.top,r.right,r.top,intArrayOf(Color.rgb(47,25,29),Color.rgb(21,25,27),Color.TRANSPARENT),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        c.drawRoundRect(r,radius,radius,paint)
        paint.shader=LinearGradient(r.left,r.top,r.left,r.bottom,intArrayOf(Color.TRANSPARENT,AutomotiveColors.red,AutomotiveColors.red,Color.TRANSPARENT),floatArrayOf(0f,.18f,.82f,1f),Shader.TileMode.CLAMP)
        val width=(r.width()*.055f).coerceAtLeast(3f)
        c.drawRoundRect(r.left,r.top+2f,r.left+width,r.bottom-2f,width,width,paint)
        paint.shader=null
    }
    override fun setAlpha(alpha:Int){paint.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
