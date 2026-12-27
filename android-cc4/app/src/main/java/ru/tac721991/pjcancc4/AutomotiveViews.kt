package ru.tac721991.pjcancc4

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

internal object AutomotiveColors {
    val bg = Color.rgb(9, 14, 17)
    val panel = Color.rgb(18, 25, 30)
    val surface = Color.rgb(25, 34, 39)
    val edge = Color.rgb(48, 65, 72)
    val muted = Color.rgb(157, 177, 185)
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
        val s = min(width / 1000f, height / 440f)
        canvas.save()
        canvas.translate((width - 1000f*s)/2f, (height - 440f*s)/2f)
        canvas.scale(s, s)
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
        val sz = if (large) 46f else 32f
        text(c,value,x,y+sz+7f,sz,bright,true,maxWidth=w)
        text(c,unit,x,y+sz+26f,14f,muted,maxWidth=w)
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
        box(c,20f,65f,460f,186f,panel,13f)
        metric(c,"Скорость",m?.speed?.roundToInt()?.toString()?:"—","км/ч",40f,97f,210f,true)
        metric(c,"Обороты",integer(e?.rpm),"об/мин",264f,97f,195f,true)
        line(c,250f,86f,250f,175f)
        line(c,40f,188f,460f,188f)
        text(c,"Антифриз",40f,218f,15f,muted)
        text(c,e?.takeIf{it.running}?.let{"${it.coolant} °C"}?:"—",225f,219f,22f,bright,true,100f,Paint.Align.RIGHT)
        text(c,"Бортсеть",264f,218f,15f,muted)
        text(c,positive(d?.voltage)+" В",459f,219f,22f,bright,true,100f,Paint.Align.RIGHT)

        box(c,496f,65f,484f,186f,panel,13f)
        metric(c,"Запас хода",positive(m?.range,0),"км",516f,97f,215f,true)
        metric(c,"Средний расход",positive(f?.average),"л/100 км",747f,97f,212f,true)
        line(c,735f,86f,735f,175f)
        line(c,516f,188f,960f,188f)
        text(c,"Мгновенный",516f,218f,15f,muted)
        text(c,positive(f?.current)+" л/100",720f,219f,19f,bright,true,115f,Paint.Align.RIGHT)
        text(c,"Ср. скорость",747f,218f,15f,muted)
        text(c,m?.average?.takeIf{it>0}?.let{"$it км/ч"}?:"—",958f,219f,19f,bright,true,108f,Paint.Align.RIGHT)
        box(c,20f,266f,460f,153f,panel,13f)
        text(c,"КЛИМАТ",40f,293f,15f,cyan,true)
        val unit= when { cl?.celsius == true -> "°C"; cl?.fahrenheit == true -> "°F"; else -> "°" }
        metric(c,"Уставка",decimal(model.setpoint),unit,40f,320f,150f)
        metric(c,"На улице",decimal(model.temperature?.outside),"°C",200f,320f,130f)
        text(c,"Вентилятор",342f,322f,15f,muted,maxWidth=120f)
        text(c,cl?.takeIf{it.on && it.fan in 0..7}?.let{"${it.fan}/7"}?:"—",342f,365f,32f,bright,true)
        box(c,496f,266f,484f,153f,panel,13f)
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
        // The small photographed LCD is a decorative part of the cabin. Mask the fictional text.
        c.save(); c.clipRect(frame)
        box(c,r.left+r.width()*.471f,r.top+r.height()*.284f,r.width()*.086f,r.height()*.029f,Color.rgb(168,13,16),1f)
        val fan=model.flowFan
        if(fan>0 && cl!=null) {
            fun x(v:Float)=r.left+r.width()*v
            fun y(v:Float)=r.top+r.height()*v
            fun flow(a:Float,b:Float, dx:Float,dy:Float, side:Float) {
                for (i in -2..2) {
                    val delta=i*4f
                    val path=Path().apply {
                        moveTo(x(a)+delta,y(b))
                        cubicTo(x(a)+side*30f+delta,y(b)+32f,x(dx)-side*18f+delta,y(dy)-55f,x(dx)+delta*2,y(dy))
                    }
                    val phase=(SystemClock.elapsedRealtime()%10000L).toFloat()*(.052f+fan*.019f)
                    p.reset();p.isAntiAlias=true;p.style=Paint.Style.STROKE;p.strokeCap=Paint.Cap.ROUND
                    p.color=Color.argb(13+fan*4,50,203,246);p.strokeWidth=10f+fan*1.1f
                    c.drawPath(path,p)
                    p.color=Color.argb(57+fan*17,91,224,255);p.strokeWidth=1.1f+fan*.27f
                    p.pathEffect=DashPathEffect(floatArrayOf(14f+fan*4f,19f),-phase+i*7f)
                    c.drawPath(path,p);p.pathEffect=null
                }
            }
            if(cl.body) {
                flow(.166f,.226f,.26f,.70f,1f)
                flow(.473f,.211f,.34f,.82f,-1f)
                flow(.560f,.211f,.69f,.82f,1f)
                flow(.831f,.228f,.75f,.70f,-1f)
            }
            if(cl.feet) {
                flow(.431f,.62f,.34f,.91f,-1f)
                flow(.60f,.62f,.69f,.91f,1f)
            }
            if(cl.windshield) {
                for(i in 0..3) {
                    p.reset();p.isAntiAlias=true;p.color=Color.argb(65+fan*18,99,221,237)
                    p.style=Paint.Style.STROKE;p.strokeWidth=2f+fan*.3f
                    val path=Path().apply {
                        val j=(i-1.5f)*.10f
                        moveTo(x(.52f+j),y(.087f))
                        quadTo(x(.52f+j*1.5f),y(.035f),x(.52f+j*1.8f),y(.005f))
                    }
                    p.pathEffect=DashPathEffect(floatArrayOf(10f,9f),-(SystemClock.elapsedRealtime()%600L).toFloat()*.09f)
                    c.drawPath(path,p);p.pathEffect=null
                }
            }
            if (isShown && (cl.body || cl.feet || cl.windshield)) postInvalidateDelayed(33L)
        }
        c.restore()
        fade(c,220f,0f,85f,368f,bg,Color.TRANSPARENT)
        box(c,0f,0f,220f,368f,bg)
        title(c,"КЛИМАТ",18f,32f)
        text(c,"Уставка климата",18f,83f,17f,muted)
        val unit=when { cl?.celsius==true -> "°C"; cl?.fahrenheit==true -> "°F"; else -> "°" }
        text(c,if(model.setpoint!=null) decimal(model.setpoint)+unit else "—",17f,147f,54f,bright,true,194f)
        line(c,18f,172f,202f,172f,red,2f)
        text(c,"Вентилятор",18f,212f,17f,muted)
        val level=cl?.takeIf{it.on && it.fan in 0..7}?.fan
        text(c,level?.let{"$it / 7"}?:if(cl?.on==false)"Выкл." else "—",18f,255f,38f,bright,true,190f)
        for(i in 0..6) box(c,18f+i*26f,272f,21f,7f,if(level!=null && i<level)cyan else edge,3.5f)
        line(c,18f,309f,202f,309f)
        text(c,"На улице",18f,332f,16f,muted)
        text(c,model.temperature?.outside?.let{decimal(it)+" °C"}?:"—",18f,362f,27f,bright,true)
        box(c,0f,376f,1000f,64f,panel,9f)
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
    private val car=asset("mazda.jpg")
    init { contentDescription = "Автомобиль: индикация открытых дверей, багажника, капота и сигналов" }
    override fun drawPage(c:Canvas) {
        val doors=model.doors; val sensors=model.sensors
        val frame=RectF(0f,45f,641f,361f)
        cover(c,car,frame)
        fade(c,0f,45f,641f,44f,bg,Color.TRANSPARENT,true)
        fade(c,0f,314f,641f,47f,Color.TRANSPARENT,bg,true)
        title(c,"АВТОМОБИЛЬ")
        text(c,"Mazda 3 BK · 2007",20f,66f,17f,muted)
        box(c,0f,360f,641f,80f,panel,9f)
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
        drawSchematic(c,doors,674f,47f)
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

    /** Top-down schematic: front is up, each door is independent. Unknown is never shown as closed. */
    private fun drawSchematic(c:Canvas,d:Protocol.Reading.Doors?,x:Float,y:Float) {
        c.save();c.translate(x,y)
        val body=Path().apply {
            moveTo(41f,3f);quadTo(13f,3f,10f,29f);lineTo(10f,147f)
            quadTo(12f,181f,41f,184f);lineTo(72f,184f);quadTo(102f,181f,104f,147f)
            lineTo(104f,29f);quadTo(100f,3f,72f,3f);close()
        }
        p.reset();p.isAntiAlias=true;p.color=Color.rgb(65,36,55);c.drawPath(body,p)
        p.style=Paint.Style.STROKE;p.color=Color.rgb(135,99,124);p.strokeWidth=1.5f;c.drawPath(body,p)
        box(c,21f,32f,72f,27f,Color.rgb(45,64,76),7f)
        box(c,27f,66f,60f,70f,Color.rgb(30,40,47),8f)
        box(c,21f,144f,72f,22f,Color.rgb(45,64,76),6f)
        box(c,17f,17f,14f,4f,bright,2f);box(c,83f,17f,14f,4f,bright,2f)
        box(c,17f,171f,14f,4f,red,2f);box(c,83f,171f,14f,4f,red,2f)
        fun door(left:Boolean,front:Boolean,open:Boolean?){
            val pos=if(left)17f else 97f;val yy=if(front)57f else 104f
            val col=when(open){true->amber;false->Color.rgb(157,177,185);null->edge}
            c.save()
            if(open==true)c.rotate(if(left)38f else -38f,pos,yy)
            box(c,pos-4f,yy,8f,43f,col,2f)
            c.restore()
        }
        door(true,true,d?.frontLeft);door(false,true,d?.frontRight)
        door(true,false,d?.rearLeft);door(false,false,d?.rearRight)
        line(c,26f,177f,88f,177f,when(d?.trunk){true->amber;false->muted;null->edge},if(d?.trunk==true)5f else 2f)
        line(c,26f,26f,88f,26f,when(d?.bonnet){true->amber;false->muted;null->edge},if(d?.bonnet==true)5f else 2f)
        c.restore()
    }
}
