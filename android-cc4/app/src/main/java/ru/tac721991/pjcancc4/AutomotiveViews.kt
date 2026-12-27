package ru.tac721991.pjcancc4

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Locale
import kotlin.math.*

internal object AutomotiveColors {
    val bg=Color.rgb(7,9,10)
    val panel=Color.rgb(13,16,18)
    val surface=Color.rgb(23,27,29)
    val edge=Color.rgb(48,57,60)
    val muted=Color.rgb(167,178,183)
    val bright=Color.rgb(237,241,242)
    val cyan=Color.rgb(121,205,216)
    val red=Color.rgb(238,62,70)
    val amber=Color.rgb(255,183,81)
    val green=Color.rgb(67,221,119)
    val inactive=Color.rgb(65,76,80)
}

/** A single scale keeps all art and text in proportion. Layout adapts to actual height. */
internal abstract class AutomotiveView(context:Context,protected val model:VisualTelemetry):View(context){
    protected val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    protected val bg=AutomotiveColors.bg
    protected val panel=AutomotiveColors.panel
    protected val edge=AutomotiveColors.edge
    protected val muted=AutomotiveColors.muted
    protected val bright=AutomotiveColors.bright
    protected val cyan=AutomotiveColors.cyan
    protected val red=AutomotiveColors.red
    protected val amber=AutomotiveColors.amber
    protected val normal=Typeface.create("sans-serif",Typeface.NORMAL)
    protected val medium=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    protected var H=440f
        private set
    init {setBackgroundColor(bg);importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES}
    protected fun asset(name:String):Bitmap=context.assets.open(name).use { requireNotNull(BitmapFactory.decodeStream(it)) }
    final override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(width<=0 || height<=0)return
        val scene=SceneGeometry.forWindow(width,height)
        H=scene.height
        canvas.save();canvas.translate(scene.offsetX,scene.offsetY);canvas.scale(scene.scale,scene.scale)
        canvas.clipRect(0f,0f,1000f,H)
        drawPage(canvas)
        canvas.restore()
    }
    abstract fun drawPage(c:Canvas)
    protected fun text(c:Canvas,v:String,x:Float,y:Float,size:Float,col:Int=bright,strong:Boolean=false,maxWidth:Float=1000f,align:Paint.Align=Paint.Align.LEFT){
        p.reset();p.isAntiAlias=true;p.color=col;p.typeface=if(strong)medium else normal;p.textSize=size;p.textAlign=align
        val measured=p.measureText(v)
        if(measured>maxWidth && measured>0)p.textSize=size*maxWidth/measured
        c.drawText(v,x,y,p)
    }
    protected fun line(c:Canvas,x:Float,y:Float,ex:Float,ey:Float,color:Int=edge,stroke:Float=.8f){
        p.reset();p.isAntiAlias=true;p.color=color;p.strokeWidth=stroke;p.strokeCap=Paint.Cap.ROUND;c.drawLine(x,y,ex,ey,p)
    }
    protected fun box(c:Canvas,x:Float,y:Float,w:Float,h:Float,color:Int,radius:Float=0f){
        p.reset();p.isAntiAlias=true;p.color=color;c.drawRoundRect(x,y,x+w,y+h,radius,radius,p)
    }
    protected fun fade(c:Canvas,x:Float,y:Float,w:Float,h:Float,start:Int,end:Int,vertical:Boolean=false){
        if(w<=0 || h<=0)return
        p.reset();p.isAntiAlias=true;p.shader=LinearGradient(x,y,if(vertical)x else x+w,if(vertical)y+h else y,start,end,Shader.TileMode.CLAMP)
        c.drawRect(x,y,x+w,y+h,p);p.shader=null
    }
    protected fun decimal(v:Double?,digits:Int=1):String=v?.takeIf{it.isFinite()}?.let{String.format(Locale.ROOT,"%."+digits+"f",it)}?:"—"
    protected fun glyph(c:Canvas,g:AutoGlyph,x:Float,y:Float,s:Float,col:Int=cyan,secondary:Int=col)=GlyphPainter.draw(c,g,x,y,s,col,secondary)
    protected fun tone(active:Boolean?,on:Int=cyan)=when(active){true->on;false->AutomotiveColors.inactive;null->Color.rgb(37,44,47)}
    protected fun fit(c:Canvas,b:Bitmap,frame:RectF,src:Rect?=null,opacity:Int=255):RectF{
        val bw=src?.width()?:b.width;val bh=src?.height()?:b.height
        val k=min(frame.width()/bw,frame.height()/bh)
        val w=bw*k;val h=bh*k
        val dst=RectF(frame.centerX()-w/2,frame.centerY()-h/2,frame.centerX()+w/2,frame.centerY()+h/2)
        p.reset();p.isAntiAlias=true;p.isFilterBitmap=true;p.alpha=opacity;c.drawBitmap(b,src,dst,p);return dst
    }
    protected fun cover(c:Canvas,b:Bitmap,frame:RectF):RectF{
        val k=min(frame.height()/b.height,frame.width()/b.width*1.12f)
        val w=b.width*k;val h=b.height*k
        val dst=RectF(frame.centerX()-w/2,frame.centerY()-h/2,frame.centerX()+w/2,frame.centerY()+h/2)
        c.save();c.clipRect(frame);p.reset();p.isAntiAlias=true;p.isFilterBitmap=true;c.drawBitmap(b,null,dst,p);c.restore();return dst
    }
    protected fun title(c:Canvas,value:String,x:Float=20f,y:Float=35f){
        text(c,value,x,y,27f,bright,true);fade(c,x,y+9,100f,3f,red,Color.TRANSPARENT)
    }
    protected fun topHairline(c:Canvas,start:Float=300f,y:Float=48f,end:Float=990f){
        val path=Path().apply{moveTo(start,y);lineTo(652f,y);cubicTo(670f,y,675f,y-13f,695f,y-13f);lineTo(end,y-13f)}
        p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeCap=Paint.Cap.ROUND
        p.shader=LinearGradient(start,y,end,y-13f,intArrayOf(Color.TRANSPARENT,Color.rgb(39,94,105),cyan),floatArrayOf(0f,.42f,1f),Shader.TileMode.CLAMP)
        p.alpha=85;p.strokeWidth=3.5f;c.drawPath(path,p);p.alpha=255;p.strokeWidth=1f;c.drawPath(path,p);p.shader=null
    }
    protected fun separator(c:Canvas,x:Float,y:Float,w:Float){fade(c,x,y,w,.9f,Color.rgb(53,66,69),Color.TRANSPARENT)}
}

internal class VehicleArtView(context:Context,model:VisualTelemetry):AutomotiveView(context,model){
    private val car=asset("mazda_states.jpg")
    private val overheadClosed=asset("mazda_overhead_closed.png")
    private val overheadOpen=asset("mazda_overhead_open.png")
    init {contentDescription="Автомобиль: скорость, обороты, двери, багажник, ремни, повороты и параметры поездки"}
    override fun drawPage(c:Canvas){
        val movement=model.movement;val engine=model.engine;val device=model.device;val fuel=model.fuel;val sensors=model.sensors;val doors=model.doors
        val stage=RectF(0f,56f,636f,H-45f)
        val cellW=car.width/2;val cellH=car.height/2;val pose=model.leftDoorPose?:0
        val crop=Rect((pose%2)*cellW,(pose/2)*cellH,(pose%2+1)*cellW,(pose/2+1)*cellH)
        val hero=fit(c,car,stage,crop)
        fade(c,hero.left,hero.top,hero.width(),min(26f,hero.height()*.10f),bg,Color.TRANSPARENT,true)
        fade(c,hero.left,hero.bottom-22f,hero.width(),22f,Color.TRANSPARENT,bg,true)
        fade(c,hero.left,hero.top,25f,hero.height(),bg,Color.TRANSPARENT)
        fade(c,hero.right-25f,hero.top,25f,hero.height(),Color.TRANSPARENT,bg)
        fun illuminatedDoor(rear:Boolean){
            fun x(v:Float)=hero.left+hero.width()*v/630f
            fun y(v:Float)=hero.top+hero.height()*v/354f
            val path=Path().apply{
                if(!rear){moveTo(x(334f),y(153f));cubicTo(x(371f),y(111f),x(426f),y(90f),x(476f),y(88f))
                    lineTo(x(445f),y(161f));lineTo(x(440f),y(274f));lineTo(x(338f),y(264f))}
                else if(pose==2){moveTo(x(461f),y(66f));lineTo(x(548f),y(80f));lineTo(x(540f),y(151f));lineTo(x(508f),y(246f));lineTo(x(453f),y(233f))}
                else{moveTo(x(470f),y(65f));lineTo(x(569f),y(82f));lineTo(x(558f),y(151f));lineTo(x(526f),y(248f));lineTo(x(465f),y(233f))}
            }
            p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeJoin=Paint.Join.ROUND;p.strokeCap=Paint.Cap.ROUND
            p.color=Color.argb(38,255,177,70);p.strokeWidth=5f;c.drawPath(path,p)
            p.color=Color.argb(195,255,192,103);p.strokeWidth=1.1f;c.drawPath(path,p)
        }
        if(doors?.frontLeft==true)illuminatedDoor(false)
        if(doors?.rearLeft==true)illuminatedDoor(true)
        title(c,"АВТОМОБИЛЬ")
        text(c,"Mazda 3 BK",20f,75f,22f,bright,true)
        text(c,"Хэтчбек · 2007",20f,96f,14f,muted)
        topHairline(c,310f,48f,802f)
        val speed=movement?.speed?.takeIf{it.isFinite()}?.roundToInt()?.toString()?:"—"
        text(c,speed,985f,39f,43f,bright,true,178f,Paint.Align.RIGHT)
        text(c,"км/ч",985f,56f,13f,muted,false,130f,Paint.Align.RIGHT)
        fade(c,649f,62f,1f,H-72f,Color.rgb(49,62,66),Color.TRANSPARENT,true)
        val rightX=664f;val rightEnd=986f
        val rpmSpace=54f
        val rowHeight=((H-420f)*.13f+27f).coerceIn(27f,40f)
        val rowsTop=H-rpmSpace-rowHeight*6f-6f
        val topY=64f;val topH=(rowsTop-topY-7f).coerceAtLeast(92f)
        val topW=topH*overheadClosed.width/overheadClosed.height
        val center=(rightX+rightEnd)/2
        val topRect=RectF(center-topW/2,topY,center+topW/2,topY+topH)
        p.reset();p.isAntiAlias=true
        p.shader=RadialGradient(center,topRect.centerY(),topH*.72f,intArrayOf(Color.argb(37,40,107,117),Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        c.drawRect(rightX,topY,rightEnd,topY+topH,p);p.shader=null
        drawOverhead(c,topRect,doors)
        val side1=rightX+32f;val side2=rightEnd-32f
        glyph(c,AutoGlyph.LEFT,side1,topY+topH*.23f,28f,tone(sensors?.left,AutomotiveColors.green))
        glyph(c,AutoGlyph.RIGHT,side2,topY+topH*.23f,28f,tone(sensors?.right,AutomotiveColors.green))
        glyph(c,AutoGlyph.BELT,side1,topY+topH*.72f,30f,tone(sensors?.driverBelt,red))
        glyph(c,AutoGlyph.BELT,side2,topY+topH*.72f,30f,tone(sensors?.passengerBelt,red))
        separator(c,rightX,rowsTop,rightEnd-rightX)
        data class Metric(val icon:AutoGlyph,val label:String,val v:String,val unit:String,val mark:Int=AutomotiveColors.cyan)
        val metrics=listOf(
            Metric(AutoGlyph.BATTERY,"Бортсеть",decimal(device?.voltage?.takeIf{it>0}),"В"),
            Metric(AutoGlyph.THERMOMETER,"На улице",decimal(model.temperature?.outside),"°C",cyan),
            Metric(AutoGlyph.FUEL,"Запас хода",decimal(movement?.range?.takeIf{it>0},0),"км"),
            Metric(AutoGlyph.CONSUMPTION,"Средний расход",decimal(fuel?.average?.takeIf{it>0}),"л/100 км"),
            Metric(AutoGlyph.CONSUMPTION,"Мгнов. расход",decimal(fuel?.current?.takeIf{it>0}),"л/100 км"),
            Metric(AutoGlyph.COOLANT,"Антифриз",engine?.takeIf{it.running}?.coolant?.toString()?:"—","°C",red))
        metrics.forEachIndexed{i,m->
            val y=rowsTop+(i+.5f)*rowHeight
            glyph(c,m.icon,rightX+13f,y,22f,cyan,m.mark)
            text(c,m.label,rightX+33f,y+4.5f,14f,muted,false,132f)
            val shown=if(m.v=="—")"—" else m.v+" "+m.unit
            text(c,shown,rightEnd,y+6.5f,19f,bright,false,150f,Paint.Align.RIGHT)
            separator(c,rightX,y+rowHeight/2,rightEnd-rightX)
        }
        text(c,engine?.rpm?.toString()?:"—",rightEnd,H-19f,34f,bright,true,290f,Paint.Align.RIGHT)
        text(c,"об/мин",rightEnd,H-3f,12f,muted,false,125f,Paint.Align.RIGHT)
        separator(c,18f,H-43f,608f)
        val signals=listOf(Triple(AutoGlyph.POWER,"ACC",sensors?.acc),Triple(AutoGlyph.ENGINE,"ДВС",engine?.running),
            Triple(AutoGlyph.BRAKE,"Ручник",sensors?.handbrake),Triple(AutoGlyph.REVERSE,"R",sensors?.reverse))
        signals.forEachIndexed{i,(g,label,active)->
            val x=22f+i*153f
            val col=tone(active,if(i==2 || i==3)amber else cyan)
            glyph(c,g,x+12f,H-21f,24f,col)
            text(c,label,x+30f,H-16f,15f,if(active==true)col else muted,false,112f)
            if(active==null)text(c,"—",x+105f,H-16f,12f,muted)
        }
        if(doors==null)text(c,"Состояние дверей —",20f,H-51f,12f,muted)
    }

    /** Two aligned overhead artworks independently tiled by door state. Each region is drawn once. */
    private fun drawOverhead(c:Canvas,r:RectF,d:Protocol.Reading.Doors?){
        fun tile(left:Float,top:Float,right:Float,bottom:Float,opened:Boolean){
            c.save();c.clipRect(r.left+r.width()*left,r.top+r.height()*top,r.left+r.width()*right,r.top+r.height()*bottom)
            p.reset();p.isAntiAlias=true;p.isFilterBitmap=true;p.alpha=if(d==null)115 else 255
            c.drawBitmap(if(opened)overheadOpen else overheadClosed,null,r,p);c.restore()
        }
        tile(0f,0f,1f,.305f,false)
        tile(0f,.305f,.5f,.521f,d?.frontLeft==true)
        tile(.5f,.305f,1f,.521f,d?.frontRight==true)
        tile(0f,.521f,.5f,.782f,d?.rearLeft==true)
        tile(.5f,.521f,1f,.782f,d?.rearRight==true)
        tile(0f,.782f,1f,1f,d?.trunk==true)
    }
}

internal class ClimateArtView(context:Context,model:VisualTelemetry):AutomotiveView(context,model){
    private val cabin=asset("cabin.jpg")
    private val plume=asset("airflow.png")
    private val spriteMatrix=Matrix()
    init {contentDescription="Климат: заданная температура, вентилятор, направление потока, режимы и наружная температура"}
    override fun drawPage(c:Canvas){
        val cl=model.climate
        val footer=H-62f
        val imageFrame=RectF(181f,0f,1000f,footer-3f)
        val r=cover(c,cabin,imageFrame)
        val level=cl?.takeIf{it.on && it.fan in 0..7}?.fan
        val fan=model.flowFan
        val tint=AirflowPalette.color(model.setpointCelsius)
        val unit=when{cl?.fahrenheit==true->"°F";cl?.celsius==true->"°C";else->"°"}
        fun x(v:Float)=r.left+r.width()*v
        fun y(v:Float)=r.top+r.height()*v
        c.save();c.clipRect(imageFrame)
        box(c,x(.471f),y(.284f),r.width()*.086f,r.height()*.029f,Color.rgb(128,12,16),1f)
        if(cl?.on==true){
            val sx=x(.516f);val sy=y(.410f);val radius=r.width()*.033f
            p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeWidth=2.1f;p.strokeCap=Paint.Cap.ROUND
            val arc=RectF(sx-radius,sy-radius,sx+radius,sy+radius)
            p.color=edge;c.drawArc(arc,193f,154f,false,p)
            if(level!=null){p.color=tint;c.drawArc(arc,193f,154f*level/7f,false,p)}
            text(c,model.setpoint?.let{decimal(it)+unit}?:"—",sx,sy+9f,12f,bright,true,radius*2,Paint.Align.CENTER)
        }
        if(cl!=null && fan>0){
            val seconds=SystemClock.elapsedRealtime()/1000.0
            fun flow(a:Float,b:Float,ex:Float,ey:Float,width:Float,mirror:Boolean=false,offset:Double=0.0){
                val sx=x(a);val sy=y(b)
                val phase=seconds*(.50+fan*.18)+offset
                val dx=x(ex)+sin(phase*.75).toFloat()*2.0f
                val dy=y(ey)+sin(phase+1.6).toFloat()*2.5f
                drawPlume(c,sx,sy,dx,dy,width*(.72f+fan*.066f),tint,fan,phase,mirror)
            }
            if(cl.body){
                flow(.166f,.234f,.083f,.72f,94f,true,.2)
                flow(.474f,.217f,.325f,.77f,130f,false,.8)
                flow(.56f,.217f,.714f,.77f,130f,true,1.7)
                flow(.831f,.234f,.94f,.72f,94f,false,2.4)
            }
            if(cl.feet){
                flow(.434f,.629f,.35f,.83f,80f,false,1.0)
                flow(.60f,.629f,.69f,.83f,80f,true,2.0)
            }
            if(cl.windshield){
                flow(.387f,.10f,.29f,.015f,68f,true,.4)
                flow(.485f,.078f,.43f,.008f,76f,false,1.2)
                flow(.56f,.078f,.61f,.008f,76f,true,1.9)
                flow(.659f,.10f,.76f,.015f,68f,false,2.6)
            }
            if(isShown && (cl.body||cl.feet||cl.windshield))postInvalidateDelayed(40L)
        }
        c.restore()
        // The illustration is centered with its original aspect ratio; feather the top/bottom edges.
        fade(c,181f,r.top,819f,15f,bg,Color.TRANSPARENT,true)
        fade(c,181f,r.bottom-18f,819f,18f,Color.TRANSPARENT,bg,true)
        fade(c,181f,0f,105f,footer,bg,Color.TRANSPARENT)
        box(c,0f,0f,181f,footer,bg)
        val swoop=Path().apply{moveTo(3f,77f);cubicTo(12f,23f,45f,4f,116f,4f)}
        p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeWidth=1.7f;p.strokeCap=Paint.Cap.ROUND
        p.shader=LinearGradient(3f,77f,116f,4f,intArrayOf(Color.TRANSPARENT,red,Color.TRANSPARENT),floatArrayOf(0f,.46f,1f),Shader.TileMode.CLAMP)
        c.drawPath(swoop,p);p.shader=null
        title(c,"КЛИМАТ",18f,35f)
        val tempY=footer*.35f
        text(c,"Уставка климата",18f,tempY-52f,15f,muted)
        text(c,model.setpoint?.let{decimal(it)+unit}?:"—",16f,tempY,47f,bright,true,169f)
        val curve=Path().apply{moveTo(18f,tempY+19f);cubicTo(66f,tempY+3f,127f,tempY+23f,180f,tempY+4f)}
        p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeWidth=2f
        p.shader=LinearGradient(18f,tempY+19f,180f,tempY+4f,intArrayOf(Color.TRANSPARENT,tint,Color.TRANSPARENT),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        c.drawPath(curve,p);p.shader=null
        val fanY=footer*.63f
        glyph(c,AutoGlyph.FAN,33f,fanY-8f,29f,if(level!=null && level>0)tint else muted)
        text(c,level?.let{"$it / 7"}?:if(cl?.on==false)"Выкл." else "—",56f,fanY,30f,bright,true,118f)
        for(i in 0..6)box(c,20f+i*22f,fanY+15f,18f,5f,if(level!=null && i<level)tint else edge,2.5f)
        separator(c,17f,footer-62f,164f)
        glyph(c,AutoGlyph.THERMOMETER,30f,footer-32f,24f,muted,cyan)
        text(c,model.temperature?.outside?.let{decimal(it)+" °C"}?:"—",50f,footer-25f,24f,bright,false,132f)
        drawClimateFooter(c,footer,cl)
    }

    private fun drawPlume(c:Canvas,sx:Float,sy:Float,ex:Float,ey:Float,width:Float,tint:Int,fan:Int,phase:Double,mirror:Boolean){
        val dx=ex-sx;val dy=ey-sy;val length=hypot(dx,dy)
        if(length<2f)return
        val nx=dy/length*width*(if(mirror)-1f else 1f)
        val ny=-dx/length*width*(if(mirror)-1f else 1f)
        val src=floatArrayOf(plume.width*.5f,plume.height*.047f,plume.width.toFloat(),plume.height*.047f,
            plume.width*.5f,plume.height*.94f)
        val dst=floatArrayOf(sx,sy,sx+nx/2,sy+ny/2,ex,ey)
        spriteMatrix.reset();if(!spriteMatrix.setPolyToPoly(src,0,dst,0,3))return
        p.reset();p.isAntiAlias=true;p.isFilterBitmap=true;p.colorFilter=PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN)
        p.alpha=(83+fan*17+(sin(phase)*8).roundToInt()).coerceIn(0,255)
        c.drawBitmap(plume,spriteMatrix,p)
        // Moving diffuse glow, masked by the same plume; small offscreen drawing layer only.
        val bounds=RectF(0f,0f,plume.width.toFloat(),plume.height.toFloat());spriteMatrix.mapRect(bounds)
        val wave=((phase*.20)%1.0).toFloat()
        val a=(wave-.28f).coerceAtLeast(0f);val b=wave.coerceIn(.02f,.98f);val end=(wave+.28f).coerceAtMost(1f)
        if(a<b && b<end){
            val layer=c.saveLayer(bounds,null)
            p.alpha=60+fan*7;c.drawBitmap(plume,spriteMatrix,p)
            p.reset();p.shader=LinearGradient(sx,sy,ex,ey,intArrayOf(Color.TRANSPARENT,Color.WHITE,Color.TRANSPARENT),floatArrayOf(a,b,end),Shader.TileMode.CLAMP)
            p.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN);c.drawRect(bounds,p)
            p.xfermode=null;p.shader=null;c.restoreToCount(layer)
        }
    }

    private fun drawClimateFooter(c:Canvas,y:Float,cl:Protocol.Reading.Climate?){
        fade(c,0f,y,1000f,H-y,Color.rgb(16,19,21),bg,true)
        separator(c,7f,y,986f)
        val active=cl?.takeIf{it.on}
        val cy=y+(H-y)*.51f
        val modes=active?.let{climate->listOfNotNull("Лицо".takeIf{climate.body},"Ноги".takeIf{climate.feet},"Стекло".takeIf{climate.windshield}).joinToString(" + ")}.orEmpty()
        val widths=floatArrayOf(90f,145f,140f,255f,220f,150f)
        var at=0f
        widths.forEachIndexed{i,w->
            val center=at+w/2
            when(i){
                0->glyph(c,AutoGlyph.POWER,center,cy,28f,tone(cl?.on,cyan))
                1->text(c,"AUTO",center,cy+6f,19f,tone(active?.auto,bright),false,w-12f,Paint.Align.CENTER)
                2->{glyph(c,AutoGlyph.SNOW,at+30f,cy,29f,tone(active?.ac));text(c,"A/C",at+55f,cy+6f,19f,tone(active?.ac,bright))}
                3->{
                    val g=when{active?.body==true->AutoGlyph.FACE;active?.feet==true->AutoGlyph.FEET;else->AutoGlyph.WINDSHIELD}
                    val valid=active?.let{it.body||it.feet||it.windshield}
                    glyph(c,g,at+25f,cy,29f,tone(valid,bright),tone(valid,cyan))
                    text(c,modes.ifEmpty{"—"},at+49f,cy+6f,18f,tone(valid,bright),false,w-55f)
                }
                4->{
                    val g=if(active?.inside==true)AutoGlyph.RECIRC else AutoGlyph.INTAKE
                    val valid=active?.let{it.inside||it.outside}
                    glyph(c,g,at+24f,cy,31f,tone(valid,bright))
                    val label=when{active?.inside==true && active.outside->"Смешанный";active?.inside==true->"Салон";active?.outside==true->"С улицы";else->"—"}
                    text(c,label,at+49f,cy+6f,18f,tone(valid,bright),false,w-55f)
                }
                else->glyph(c,AutoGlyph.REAR_DEFROST,center,cy,30f,tone(cl?.rearDefrost,cyan))
            }
            if(i<widths.lastIndex)line(c,at+w,y+16f,at+w,H-16f,edge)
            at+=w
        }
    }
}
