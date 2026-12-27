package ru.tac721991.pjcancc4

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

internal object AutomotiveColors {
    val bg = Color.rgb(7, 12, 15)
    val panel = Color.rgb(12, 19, 23)
    val surface = Color.rgb(19, 32, 38)
    val edge = Color.rgb(42, 63, 69)
    val muted = Color.rgb(169, 182, 188)
    val bright = Color.rgb(239, 244, 246)
    val cyan = Color.rgb(99, 221, 237)
    val red = Color.rgb(232, 58, 65)
    val amber = Color.rgb(255, 183, 81)
}

/** Fixed design grid scaled to available viewport, independent of system font magnification.
 * Read-only presentation only, all imagery is decorative and all values are decoded telemetry. */
internal abstract class AutomotiveView(context: Context, protected val model: VisualTelemetry) : View(context) {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    protected val bg = AutomotiveColors.bg
    protected val panel = AutomotiveColors.panel
    protected val edge = AutomotiveColors.edge
    protected val muted = AutomotiveColors.muted
    protected val bright = AutomotiveColors.bright
    protected val cyan = AutomotiveColors.cyan
    protected val red = AutomotiveColors.red
    protected val amber = AutomotiveColors.amber
    protected val normal = Typeface.create("sans-serif", Typeface.NORMAL)
    protected val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    init { setBackgroundColor(bg); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }
    protected fun asset(name: String): Bitmap = context.assets.open(name).use {
        requireNotNull(BitmapFactory.decodeStream(it))
    }
    final override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val sx = width / 1000f
        val sy = height / 440f
        // Use more of a typical CC4 landscape viewport without heavily distorting imagery.
        val base = min(sx,sy)
        val xScale = min(sx,base*1.10f)
        val yScale = min(sy,base*1.10f)
        canvas.save()
        canvas.translate((width - 1000f*xScale)/2f, (height - 440f*yScale)/2f)
        canvas.scale(xScale, yScale)
        canvas.clipRect(0f, 0f, 1000f, 440f)
        drawPage(canvas)
        canvas.restore()
    }
    abstract fun drawPage(c: Canvas)
    protected fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = bright,
                       strong: Boolean = false, maxWidth: Float = 1000f, align: Paint.Align = Paint.Align.LEFT) {
        p.reset(); p.isAntiAlias = true; p.color = color
        p.typeface = if (strong) medium else normal
        p.textAlign = align; p.textSize = size
        val measured = p.measureText(value)
        if (measured > maxWidth && measured > 0) p.textSize = size * maxWidth / measured
        c.drawText(value, x, y, p)
        p.textAlign = Paint.Align.LEFT
    }
    protected fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float = 0f) {
        p.reset(); p.isAntiAlias = true; p.color = color
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, p)
    }
    protected fun card(c: Canvas,x:Float,y:Float,w:Float,h:Float) {
        p.reset(); p.isAntiAlias=true
        p.shader=LinearGradient(x,y,x+w,y+h,Color.rgb(17,27,32),Color.rgb(8,15,19),Shader.TileMode.CLAMP)
        c.drawRoundRect(x,y,x+w,y+h,10f,10f,p)
        p.shader=null; p.style=Paint.Style.STROKE; p.strokeWidth=1f; p.color=edge
        c.drawRoundRect(x+.5f,y+.5f,x+w-.5f,y+h-.5f,10f,10f,p)
        p.style=Paint.Style.FILL
    }
    protected fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int = edge, stroke: Float = 1f) {
        p.reset(); p.isAntiAlias = true; p.color = color; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND
        c.drawLine(x1,y1,x2,y2,p)
    }
    protected fun circle(c: Canvas,x:Float,y:Float,r:Float,color:Int) {
        p.reset(); p.isAntiAlias = true; p.color = color; c.drawCircle(x,y,r,p)
    }
    protected fun title(c: Canvas, value: String, x: Float = 20f, y: Float = 34f) {
        text(c,value,x,y,23f,bright,true); box(c,x,y+9,48f,3f,red,1.5f)
    }
    protected fun decimal(v: Double?, digits: Int = 1): String =
        v?.let { String.format(Locale.ROOT, "%.${digits}f", it) } ?: "—"
    protected fun positive(v: Double?, digits: Int = 1) = decimal(v?.takeIf { it > 0 }, digits)
    protected fun integer(v: Number?) = v?.toInt()?.toString() ?: "—"
    protected fun activeColor(value: Boolean?) = when(value) { true -> cyan; false -> muted; null -> muted }
    protected fun flag(v: Boolean?) = when (v) { true -> "Вкл."; false -> "Выкл."; null -> "—" }
    protected fun cover(c: Canvas, bitmap: Bitmap, frame: RectF): RectF {
        val scale = maxOf(frame.width()/bitmap.width, frame.height()/bitmap.height)
        val w = bitmap.width * scale; val h = bitmap.height * scale
        val rect = RectF(frame.centerX()-w/2, frame.centerY()-h/2, frame.centerX()+w/2, frame.centerY()+h/2)
        c.save(); c.clipRect(frame); p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true
        c.drawBitmap(bitmap, null, rect, p); c.restore(); return rect
    }
    protected fun fade(c: Canvas, x: Float, y: Float, w: Float, h: Float, start: Int, end: Int, vertical: Boolean = false) {
        p.reset(); p.shader = LinearGradient(x,y,if(vertical)x else x+w,if(vertical)y+h else y,
            start,end,Shader.TileMode.CLAMP)
        c.drawRect(x,y,x+w,y+h,p); p.shader=null
    }
    protected fun metric(c: Canvas, label:String, value:String, unit:String, x:Float, y:Float, w:Float, large:Boolean=false) {
        text(c,label,x,y,16f,muted,maxWidth=w)
        val sz = if (large) 53f else 32f
        text(c,value,x,y+sz+7f,sz,bright,true,maxWidth=w)
        text(c,unit,x,y+sz+25f,14f,muted,maxWidth=w)
    }
}

internal class OverviewArtView(context:Context, model:VisualTelemetry) : AutomotiveView(context,model) {
    init { contentDescription = "Обзор автомобиля: скорость, обороты, поездка, климат и питание" }
    override fun drawPage(c: Canvas) {
        val m=model.movement; val e=model.engine; val d=model.device; val f=model.fuel; val cl=model.climate
        title(c,"Обзор")
        text(c,"Mazda 3 BK",980f,34f,19f,muted,maxWidth=250f,align=Paint.Align.RIGHT)
        line(c,20f,52f,980f,52f)
        // Large numeric instrumentation – no artificial maximum, speed or RPM.
        card(c,20f,65f,460f,186f)
        line(c,41f,66f,132f,66f,red,2f)
        metric(c,"Скорость",m?.speed?.roundToInt()?.toString()?:"—","км/ч",40f,97f,210f,true)
        metric(c,"Обороты",integer(e?.rpm),"об/мин",264f,97f,195f,true)
        line(c,250f,86f,250f,175f)
        line(c,40f,188f,460f,188f)
        text(c,"Антифриз",40f,218f,15f,muted)
        text(c,e?.takeIf{it.running}?.let{"${it.coolant} °C"}?:"—",225f,219f,22f,bright,true,100f,Paint.Align.RIGHT)
        text(c,"Бортсеть",264f,218f,15f,muted)
        text(c,d?.voltage?.takeIf{it>0}?.let{decimal(it)+" В"}?:"—",459f,219f,22f,bright,true,100f,Paint.Align.RIGHT)

        card(c,496f,65f,484f,186f)
        line(c,517f,66f,608f,66f,cyan,2f)
        metric(c,"Запас хода",positive(m?.range,0),"км",516f,97f,215f,true)
        metric(c,"Средний расход",positive(f?.average),"л/100 км",747f,97f,212f,true)
        line(c,735f,86f,735f,175f)
        line(c,516f,188f,960f,188f)
        text(c,"Мгновенный",516f,218f,15f,muted)
        text(c,f?.current?.takeIf{it>0}?.let{decimal(it)+" л/100"}?:"—",720f,219f,19f,bright,true,115f,Paint.Align.RIGHT)
        text(c,"Ср. скорость",747f,218f,15f,muted)
        text(c,m?.average?.takeIf{it>0}?.let{"$it км/ч"}?:"—",958f,219f,19f,bright,true,108f,Paint.Align.RIGHT)
        card(c,20f,266f,460f,153f)
        text(c,"КЛИМАТ",40f,293f,15f,cyan,true)
        val unit= when { cl?.celsius == true -> "°C"; cl?.fahrenheit == true -> "°F"; else -> "°" }
        metric(c,"Уставка",decimal(model.setpoint),unit,40f,320f,150f)
        metric(c,"На улице",decimal(model.temperature?.outside),"°C",200f,320f,130f)
        text(c,"Вентилятор",342f,322f,15f,muted,maxWidth=120f)
        text(c,cl?.takeIf{it.on && it.fan in 0..7}?.let{"${it.fan}/7"}?:"—",342f,365f,32f,bright,true)
        card(c,496f,266f,484f,153f)
        text(c,"АВТОМОБИЛЬ",516f,293f,15f,cyan,true)
        val count=model.opened?.count{it.second}
        text(c,"Двери",516f,322f,16f,muted)
        text(c,when(count){null->"—";0->"Закрыты";else->"Открыто: $count"},960f,323f,19f,
            if(count!=null && count>0) amber else bright,true,240f,Paint.Align.RIGHT)
        text(c,"Двигатель",516f,357f,16f,muted)
        text(c,e?.let{if(it.running)"Работает" else "Остановлен"}?:"—",960f,358f,19f,activeColor(e?.running),true,260f,Paint.Align.RIGHT)
        text(c,"ACC",516f,393f,16f,muted)
        text(c,flag(model.sensors?.acc),960f,394f,19f,activeColor(model.sensors?.acc),true,200f,Paint.Align.RIGHT)
    }
}

internal class ClimateArtView(context:Context, model:VisualTelemetry) : AutomotiveView(context,model) {
    private val cabin=asset("cabin.jpg")
    init { contentDescription = "Климат: уставка, наружная температура, вентилятор, направление потока и режимы" }

    override fun drawPage(c:Canvas) {
        val cl=model.climate
        val frame=RectF(220f,0f,1000f,368f)
        val r=cover(c,cabin,frame)
        // The miniature LCD and radio screen are illustration, not a second instrument.
        c.save(); c.clipRect(frame)
        fun x(v:Float)=r.left+r.width()*v
        fun y(v:Float)=r.top+r.height()*v
        box(c,x(.471f),y(.284f),r.width()*.086f,r.height()*.029f,Color.rgb(168,13,16),1f)
        val fan=model.flowFan
        val screenX=x(.516f); val screenY=y(.411f)
        val screenRadius=r.width()*.036f
        if(cl!=null && cl.on) {
            p.reset(); p.isAntiAlias=true; p.style=Paint.Style.STROKE; p.strokeWidth=2.7f; p.strokeCap=Paint.Cap.ROUND
            val ring=RectF(screenX-screenRadius,screenY-screenRadius,screenX+screenRadius,screenY+screenRadius)
            p.color=edge; c.drawArc(ring,190f,160f,false,p)
            p.color=cyan; c.drawArc(ring,190f,160f*(cl.fan.coerceIn(0,7)/7f),false,p)
            p.style=Paint.Style.FILL
            text(c,model.setpoint?.let{decimal(it)+if(cl.fahrenheit)"°F" else "°C"}?:"—",
                screenX,screenY+9f,12f,bright,true,screenRadius*2,Paint.Align.CENTER)
        }
        if(fan>0 && cl!=null) {
            val phase=(SystemClock.elapsedRealtime()%2400L).toFloat()/2400f
            fun flow(a:Float,b:Float, dx:Float,dy:Float, bend:Float, spread:Float) {
                val sx=x(a); val sy=y(b); val ex=x(dx); val ey=y(dy)
                // Continuous curved ribbons, tapering and fading into the cabin, no dashed outlines.
                val ribbon=Path().apply {
                    moveTo(sx-4f,sy)
                    cubicTo(sx+bend-6f,sy+(ey-sy)*.35f,ex-spread,ey-(ey-sy)*.28f,ex-spread,ey)
                    lineTo(ex+spread,ey)
                    cubicTo(ex+spread,ey-(ey-sy)*.28f,sx+bend+6f,sy+(ey-sy)*.35f,sx+4f,sy)
                    close()
                }
                p.reset();p.isAntiAlias=true
                p.shader=LinearGradient(sx,sy,ex,ey,intArrayOf(Color.argb(150+fan*9,38,211,255),
                    Color.argb(39+fan*8,17,163,210),Color.TRANSPARENT),floatArrayOf(0f,.53f,1f),Shader.TileMode.CLAMP)
                c.drawPath(ribbon,p);p.shader=null
                for(i in -2..2) {
                    val path=Path().apply {
                        moveTo(sx+i*1.6f,sy)
                        cubicTo(sx+bend+i*3f,sy+(ey-sy)*.33f,ex+i*spread*.38f,ey-(ey-sy)*.32f,ex+i*spread*.46f,ey)
                    }
                    p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeCap=Paint.Cap.ROUND
                    p.strokeWidth=2f+fan*.16f
                    p.shader=LinearGradient(sx,sy,ex,ey,intArrayOf(Color.argb(180+fan*5,108,238,255),
                        Color.argb(66+fan*7,42,205,245),Color.TRANSPARENT),floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
                    c.drawPath(path,p)
                    p.shader=null
                    val measure=PathMeasure(path,false)
                    val t=(phase*(.65f+fan*.12f)+i*.09f+1f)%1f
                    val segment=Path()
                    val len=measure.length
                    measure.getSegment(t*len,min(len,(t+.16f)*len),segment,true)
                    p.color=Color.argb(((1-t)*36+8).toInt(),103,227,255); p.strokeWidth=3f
                    c.drawPath(segment,p)
                }
            }
            if(cl.body) {
                flow(.17f,.235f,.10f,.71f,-20f,24f)
                flow(.474f,.218f,.31f,.79f,-18f,37f)
                flow(.56f,.218f,.72f,.79f,18f,37f)
                flow(.831f,.233f,.93f,.71f,20f,24f)
            }
            if(cl.feet) {
                flow(.438f,.635f,.36f,.745f,-13f,20f)
                flow(.599f,.635f,.69f,.745f,13f,20f)
            }
            if(cl.windshield) {
                flow(.37f,.082f,.28f,.006f,-15f,22f)
                flow(.48f,.067f,.43f,.003f,-5f,20f)
                flow(.57f,.067f,.61f,.003f,5f,20f)
                flow(.68f,.082f,.77f,.006f,15f,22f)
            }
            if (isShown && (cl.body || cl.feet || cl.windshield)) postInvalidateDelayed(40L)
        }
        c.restore()
        fade(c,220f,0f,85f,368f,bg,Color.TRANSPARENT)
        box(c,0f,0f,220f,368f,bg)
        title(c,"КЛИМАТ",18f,32f)
        text(c,"Уставка климата",18f,83f,17f,muted)
        val unit=when { cl?.celsius==true -> "°C"; cl?.fahrenheit==true -> "°F"; else -> "°" }
        text(c,if(model.setpoint!=null) decimal(model.setpoint)+unit else "—",17f,147f,54f,bright,true,194f)
        fade(c,18f,169f,184f,3f,red,Color.TRANSPARENT)
        text(c,"Вентилятор",18f,212f,17f,muted)
        val level=cl?.takeIf{it.on && it.fan in 0..7}?.fan
        text(c,level?.let{"$it / 7"}?:if(cl?.on==false)"Выкл." else "—",18f,255f,38f,bright,true,190f)
        for(i in 0..6) box(c,18f+i*26f,272f,21f,7f,if(level!=null && i<level)cyan else edge,3.5f)
        line(c,18f,309f,202f,309f)
        text(c,"На улице",18f,332f,16f,muted)
        text(c,model.temperature?.outside?.let{decimal(it)+" °C"}?:"—",18f,362f,27f,bright,true)
        card(c,0f,376f,1000f,64f)
        val modes=if(cl?.on==true) listOfNotNull("Лицо".takeIf{cl.body},"Ноги".takeIf{cl.feet},"Стекло".takeIf{cl.windshield}).joinToString(" + ") else ""
        val source=if(cl?.on==true) listOfNotNull("Салон".takeIf{cl.inside},"Улица".takeIf{cl.outside}).joinToString(" + ") else ""
        val items=listOf(
            Triple("Состояние",if(cl==null)"—" else if(cl.on)"Вкл." else "Выкл.",cl?.on),
            Triple("AUTO",flag(cl?.takeIf{it.on}?.auto),cl?.takeIf{it.on}?.auto),
            Triple("A/C",flag(cl?.takeIf{it.on}?.ac),cl?.takeIf{it.on}?.ac),
            Triple("Поток",modes.ifEmpty{"—"},modes.isNotEmpty()),
            Triple("Забор воздуха",source.ifEmpty{"—"},source.isNotEmpty()),
            Triple("Обогрев стекла",flag(cl?.rearDefrost),cl?.rearDefrost))
        val widths=floatArrayOf(140f,105f,105f,258f,214f,178f)
        var at=0f
        items.forEachIndexed { index, item ->
            val w=widths[index]
            text(c,item.first,at+10f,397f,14f,muted,maxWidth=w-20)
            text(c,item.second,at+10f,424f,21f,activeColor(item.third),true,w-20)
            if(index<items.lastIndex)line(c,at+w,390f,at+w,427f)
            at+=w
        }
    }
}

internal class VehicleArtView(context:Context, model:VisualTelemetry) : AutomotiveView(context,model) {
    private val car=asset("mazda_states.jpg")
    private val top=asset("mazda_top.png")
    init { contentDescription = "Автомобиль: индикация открытых дверей, багажника, капота и сигналов" }
    override fun drawPage(c:Canvas) {
        val doors=model.doors; val sensors=model.sensors
        val frame=RectF(0f,0f,641f,360f)
        val pose=model.leftDoorPose ?: 0
        val w=car.width/2; val h=car.height/2
        val src=Rect((pose%2)*w,(pose/2)*h,(pose%2+1)*w,(pose/2+1)*h)
        p.reset(); p.isAntiAlias=true; p.isFilterBitmap=true
        c.drawBitmap(car,src,frame,p)
        fade(c,0f,0f,641f,23f,bg,Color.TRANSPARENT,true)
        fade(c,0f,326f,641f,34f,Color.TRANSPARENT,bg,true)
        if(doors==null) text(c,"Состояние дверей неизвестно",20f,349f,15f,muted,maxWidth=590f)
        title(c,"АВТОМОБИЛЬ")
        text(c,"Mazda 3 BK · 2007",20f,66f,17f,muted)
        card(c,0f,360f,641f,80f)
        val e=model.engine;val s=model.sensors
        val flags=listOf("ACC" to s?.acc,"ДВС" to e?.running,"Ручник" to s?.handbrake,"Задний ход" to s?.reverse)
        flags.forEachIndexed{ i, (name,value) ->
            val x=15f+i*158
            circle(c,x+6,384f,4f,if(value==true) if(i>=2)amber else cyan else edge)
            text(c,name,x+16,390f,15f,muted,maxWidth=135f)
            text(c,flag(value),x+16,420f,22f,if(value==true && i>=2)amber else activeColor(value),true,135f)
        }

        line(c,652f,15f,652f,425f)
        text(c,"Состояние кузова",669f,31f,18f,bright,true)
        drawSchematic(c,doors,668f,47f)
        val list=model.opened
        val labels=listOf("Передняя левая","Передняя правая","Задняя левая","Задняя правая","Багажник","Капот")
        labels.forEachIndexed { i,name ->
            val flag=list?.get(i)?.second
            val y=64f+i*29f
            circle(c,814f,y-5f,4f,when(flag){true->amber;false->cyan;null->edge})
            text(c,name,824f,y,14f,if(flag==true)amber else muted,maxWidth=122f)
            text(c,when(flag){true->"Откр.";false->"Закр.";null->"—"},990f,y,15f,
                when(flag){true->amber;false->bright;null->muted},true,45f,Paint.Align.RIGHT)
        }
        line(c,669f,238f,990f,238f)
        fun status(label:String,value:String,y:Float){
            text(c,label,669f,y,17f,muted,maxWidth=180f)
            text(c,value,990f,y,24f,bright,true,138f,Paint.Align.RIGHT)
            line(c,669f,y+14,990f,y+14)
        }
        status("Бортсеть",model.device?.voltage?.takeIf{it>0}?.let{decimal(it)+" В"}?:"—",272f)
        status("На улице",model.temperature?.outside?.let{decimal(it)+" °C"}?:"—",316f)
        status("Запас хода",model.movement?.range?.takeIf{it>0}?.let{decimal(it,0)+" км"}?:"—",360f)
        text(c,"Сигналы ремней · В / П",669f,394f,15f,muted,maxWidth=190f)
        text(c,sensors?.let {"${flag(it.driverBelt)} / ${flag(it.passengerBelt)}"}?:"—",990f,394f,16f,bright,true,130f,Paint.Align.RIGHT)
        text(c,"Повороты",669f,421f,15f,muted)
        text(c,sensors?.let{signal -> listOfNotNull("←".takeIf{signal.left},"→".takeIf{signal.right}).joinToString(" ").ifEmpty{"Выкл."}}?:"—",
            990f,421f,18f,activeColor(sensors?.let{it.left||it.right}),true,100f,Paint.Align.RIGHT)
    }

    /** Realistic overhead illustration, dynamic independent door markers. Front is up. */
    private fun drawSchematic(c:Canvas,d:Protocol.Reading.Doors?,x:Float,y:Float) {
        c.save(); c.translate(x,y)
        val rect=RectF(0f,0f,137f,188f)
        p.reset(); p.isAntiAlias=true; p.isFilterBitmap=true; p.alpha=if(d==null)125 else 255
        c.drawBitmap(top,null,rect,p)
        fun openDoor(left:Boolean,front:Boolean,open:Boolean?) {
            if(open!=true) return
            val hinge=if(left)32f else 105f
            val yy=if(front)70f else 107f
            val side=if(left)-1f else 1f
            c.save(); c.rotate(if(left)48f else -48f,hinge,yy)
            val door=Path().apply {
                moveTo(hinge,yy); lineTo(hinge+side*8f,yy+4f)
                quadTo(hinge+side*11f,yy+21f,hinge+side*5f,yy+32f)
                lineTo(hinge,yy+34f); close()
            }
            p.reset(); p.isAntiAlias=true
            p.shader=LinearGradient(hinge,yy,hinge+side*10,yy+34f,Color.rgb(70,35,39),Color.rgb(135,76,43),Shader.TileMode.CLAMP)
            c.drawPath(door,p);p.shader=null
            p.style=Paint.Style.STROKE;p.strokeJoin=Paint.Join.ROUND;p.strokeWidth=4f;p.color=Color.argb(58,255,170,72)
            c.drawPath(door,p);p.strokeWidth=1.6f;p.color=amber;c.drawPath(door,p)
            c.restore()
        }
        openDoor(true,true,d?.frontLeft);openDoor(false,true,d?.frontRight)
        openDoor(true,false,d?.rearLeft);openDoor(false,false,d?.rearRight)
        fun hatch(open:Boolean?,front:Boolean) {
            if(open!=true)return
            val yy=if(front)13f else 160f
            val path=Path().apply {
                moveTo(44f,yy+7);quadTo(68f,yy-3,92f,yy+7)
                lineTo(95f,yy+23f);quadTo(68f,yy+30f,41f,yy+23f);close()
            }
            p.reset();p.isAntiAlias=true;p.color=Color.argb(86,255,183,81);c.drawPath(path,p)
            p.color=amber;p.style=Paint.Style.STROKE;p.strokeWidth=2f;c.drawPath(path,p)
        }
        hatch(d?.bonnet,true);hatch(d?.trunk,false)
        c.restore()
    }
}
