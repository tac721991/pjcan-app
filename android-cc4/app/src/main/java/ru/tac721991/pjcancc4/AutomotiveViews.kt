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
    init {importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES}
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
    private var shownRpm:Float?=null
    private var rpmFrameTime=0L
    init {contentDescription="Автомобиль: скорость, обороты, двери, багажник, ремни, повороты и параметры поездки"}
    override fun drawPage(c:Canvas){
        val movement=model.movement;val engine=model.engine;val device=model.device;val fuel=model.fuel;val sensors=model.sensors;val doors=model.doors
        val lamps=model.lamps
        val stage=RectF(-3f,57f,644f,H-43f)
        val cellW=car.width/2;val cellH=car.height/2;val pose=model.leftDoorPose?:0
        val crop=Rect((pose%2)*cellW,(pose/2)*cellH,(pose%2+1)*cellW,(pose/2+1)*cellH)
        // The studio photograph blends into the same dark surface, not a separate card.
        bloom(c,stage.centerX(),stage.centerY(),stage.width()*.5f,stage.height()*.5f,Color.rgb(44,91,112),24)
        val photo=c.saveLayer(stage,null)
        val hero=fit(c,car,stage,crop)
        feather(c,hero)
        c.restoreToCount(photo)
        drawHeroLighting(c,hero,lamps)
        text(c,"Mazda 3",20f,39f,33f,bright,true)
        fade(c,20f,48f,110f,3f,red,Color.TRANSPARENT)
        text(c,"BK · Хэтчбек · 2007",20f,68f,15f,muted)
        topHairline(c,265f,48f,802f)
        val speed=movement?.speed?.takeIf{it.isFinite()}?.roundToInt()?.toString()?:"—"
        text(c,speed,985f,43f,51f,bright,true,178f,Paint.Align.RIGHT)
        text(c,"км/ч",985f,59f,14f,muted,false,130f,Paint.Align.RIGHT)
        fade(c,649f,62f,1f,H-72f,Color.rgb(49,62,66),Color.TRANSPARENT,true)
        val rightX=664f;val rightEnd=986f
        val rpmSpace=62f
        val rowHeight=((H-420f)*.13f+27f).coerceIn(27f,40f)
        val rowsTop=H-rpmSpace-rowHeight*6f-6f
        val topY=64f;val topH=(rowsTop-topY-7f).coerceAtLeast(92f)
        val topW=topH*overheadClosed.width/overheadClosed.height
        val center=(rightX+rightEnd)/2
        val topRect=RectF(center-topW/2,topY,center+topW/2,topY+topH)
        p.reset();p.isAntiAlias=true
        p.shader=RadialGradient(center,topRect.centerY(),topH*.72f,intArrayOf(Color.argb(21,40,90,103),Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        c.drawRect(rightX,topY,rightEnd,topY+topH,p);p.shader=null
        drawOverhead(c,topRect,doors)
        drawOverheadLighting(c,topRect,lamps)
        val side1=rightX+32f;val side2=rightEnd-32f
        glyph(c,AutoGlyph.LEFT,side1,topY+topH*.23f,28f,tone(lamps.left,AutomotiveColors.green))
        glyph(c,AutoGlyph.RIGHT,side2,topY+topH*.23f,28f,tone(lamps.right,AutomotiveColors.green))
        glyph(c,AutoGlyph.BELT,side1,topY+topH*.72f,30f,beltColor(lamps.driverBelt))
        glyph(c,AutoGlyph.BELT,side2,topY+topH*.72f,30f,beltColor(lamps.passengerBelt))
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
        drawTachometer(c,rightX,rightEnd,engine?.rpm?.takeIf{model.live && it>=0})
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

    /** Compact linear RPM gauge. Numeric value is real; only the fill is eased. */
    private fun drawTachometer(c:Canvas,left:Float,right:Float,rpm:Int?){
        val now=SystemClock.elapsedRealtime()
        val target=rpm?.toFloat()
        val current=shownRpm
        val dt=if(rpmFrameTime==0L || now-rpmFrameTime>600) .25f else ((now-rpmFrameTime)/1000f).coerceIn(.001f,.25f)
        rpmFrameTime=now
        shownRpm=when{
            target==null->null
            current==null->target
            abs(target-current)<3f->target
            else->current+(target-current)*(1f-exp(-dt/.105f))
        }
        text(c,rpm?.toString()?:"—",right-62f,H-29f,37f,bright,true,225f,Paint.Align.RIGHT)
        text(c,"об/мин",right,H-29f,13f,muted,false,59f,Paint.Align.RIGHT)
        val y=H-16f
        val start=left+4f;val end=right-4f
        val width=end-start
        // Neutral upper range: no guessed engine-specific redline.
        box(c,start,y-3f,width,6f,Color.rgb(48,60,65),3f)
        val f=TachometerScale.fraction(shownRpm)
        if(f!=null && f>0f){
            val tip=start+width*f
            c.save();c.clipRect(start,y-10f,tip,y+10f)
            p.reset();p.isAntiAlias=true
            p.shader=LinearGradient(start,y,end,y,Color.rgb(57,133,153),Color.rgb(156,231,238),Shader.TileMode.CLAMP)
            c.drawRoundRect(start,y-3f,end,y+3f,3f,3f,p)
            p.shader=null;c.restore()
            bloom(c,tip,y,10f,9f,cyan,86)
            box(c,tip-1.5f,y-4f,3f,8f,Color.rgb(208,244,247),1.5f)
        }
        for(i in 0..8){
            val x=start+width*i/8f
            line(c,x,y+5f,x,y+if(i%2==0)9f else 7f,edge,.9f)
            if(i%2==0)text(c,(i*1000).toString(),x,H-1f,9f,muted,false,37f,Paint.Align.CENTER)
        }
        if(target!=null && shownRpm?.let{abs(it-target)>3f}==true && isShown)postInvalidateDelayed(16L)
    }

    private fun beltColor(status:BeltStatus)=when(status){
        BeltStatus.UNFASTENED->red
        BeltStatus.FASTENED->AutomotiveColors.green
        BeltStatus.UNKNOWN->AutomotiveColors.inactive
    }

    private fun feather(c:Canvas,r:RectF){
        val colors=intArrayOf(Color.TRANSPARENT,Color.WHITE,Color.WHITE,Color.TRANSPARENT)
        p.reset();p.isAntiAlias=true
        p.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        p.shader=LinearGradient(r.left,r.top,r.right,r.top,colors,floatArrayOf(0f,.13f,.87f,1f),Shader.TileMode.CLAMP)
        c.drawRect(r,p)
        p.shader=LinearGradient(r.left,r.top,r.left,r.bottom,colors,floatArrayOf(0f,.115f,.82f,1f),Shader.TileMode.CLAMP)
        c.drawRect(r,p)
        p.xfermode=null;p.shader=null
    }

    /** Soft, local light bloom, not a colored contour around the body. */
    private fun bloom(c:Canvas,x:Float,y:Float,rx:Float,ry:Float,col:Int,alpha:Int,angle:Float=0f){
        if(rx<=0f || ry<=0f)return
        c.save();c.translate(x,y);c.rotate(angle);c.scale(rx,ry)
        p.reset();p.isAntiAlias=true
        p.shader=RadialGradient(0f,0f,1f,intArrayOf(
            Color.argb(alpha,Color.red(col),Color.green(col),Color.blue(col)),
            Color.argb((alpha*.36f).toInt(),Color.red(col),Color.green(col),Color.blue(col)),
            Color.TRANSPARENT),floatArrayOf(0f,.42f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(0f,0f,1f,p);p.shader=null;c.restore()
    }
    private fun lens(c:Canvas,x:Float,y:Float,rx:Float,ry:Float,col:Int,ring:Boolean=false,angle:Float=-12f){
        // Diffuse glow beyond the lamp, soft light concentrated inside its lens.
        bloom(c,x,y,rx*3.2f,ry*3.1f,col,107,angle)
        if(ring){
            c.save();c.rotate(angle,x,y)
            p.reset();p.isAntiAlias=true;p.color=col
            p.style=Paint.Style.STROKE;p.strokeWidth=max(.65f,rx*.19f);p.alpha=200
            c.drawOval(x-rx,y-ry,x+rx,y+ry,p);c.restore()
        }else{
            bloom(c,x,y,rx*1.35f,ry*1.35f,col,244,angle)
            bloom(c,x,y,rx*.72f,ry*.72f,Color.rgb(255,235,191),150,angle)
        }
    }

    private fun turnLens(c:Canvas,x:Float,y:Float,rx:Float,ry:Float,angle:Float=-12f){
        // A soft amber halo outside the lamp, plus the existing localized optical core.
        val glow=Color.rgb(255,164,52)
        bloom(c,x,y,rx*5.8f,ry*5.0f,glow,76,angle)
        bloom(c,x,y,rx*3.8f,ry*3.4f,amber,117,angle)
        lens(c,x,y,rx,ry,amber,false,angle)
    }

    private fun drawHeroLighting(c:Canvas,r:RectF,l:VehicleLamps){
        fun x(t:Float)=r.left+r.width()*t
        fun y(t:Float)=r.top+r.height()*t
        val k=r.width()/630f
        val white=Color.rgb(222,244,255)
        // Projected light on the pavement, only while the reported beam is actually active.
        if(l.highBeam==true){
            bloom(c,x(.065f),y(.78f),r.width()*.16f,r.height()*.135f,white,72,-12f)
            bloom(c,x(.315f),y(.595f),25f*k,13f*k,white,142,-12f)
            lens(c,x(.305f),y(.595f),5.4f*k,5.6f*k,Color.WHITE)
        }
        // The source photograph includes reflections in the cold rings. Dim them
        // when the live state is off; add light only when the condition is true.
        if(l.angelEyes!=true && l.highBeam!=true){
            val shadow=Color.rgb(9,15,19)
            bloom(c,x(.305f),y(.595f),8f*k,9f*k,shadow,155)
            bloom(c,x(.343f),y(.588f),7f*k,8f*k,shadow,145)
        }
        // The two visible rings in the near headlight cluster.
        if(l.angelEyes==true){
            lens(c,x(.305f),y(.595f),5.4f*k,6.6f*k,white,true)
            lens(c,x(.343f),y(.588f),4.6f*k,5.7f*k,white,true)
            bloom(c,x(.135f),y(.511f),9f*k,8f*k,white,116)
        }
        if(l.left==true){
            turnLens(c,x(.355f),y(.577f),6.3f*k,3.8f*k)
            turnLens(c,x(.916f),y(.344f),3.0f*k,5.9f*k,-25f)
        }
        if(l.right==true)turnLens(c,x(.132f),y(.516f),2.1f*k,5.1f*k,26f)
        // Rear lamp is partly hidden in the three-quarter front view.
        if(l.reverse==true)bloom(c,x(.920f),y(.353f),5f*k,5f*k,white,180,25f)
    }

    private fun drawOverheadLighting(c:Canvas,r:RectF,l:VehicleLamps){
        fun x(t:Float)=r.left+r.width()*t
        fun y(t:Float)=r.top+r.height()*t
        val k=r.height()/150f
        val white=Color.rgb(224,246,255)
        if(l.angelEyes==true || l.highBeam==true){
            for(t in listOf(.295f,.705f)){
                bloom(c,x(t),y(.092f),6f*k,8f*k,white,if(l.highBeam==true)180 else 105)
                lens(c,x(t),y(.092f),2.3f*k,3.8f*k,white,l.highBeam!=true,if(t<.5f)36f else -36f)
            }
        }
        if(l.left==true){
            turnLens(c,x(.284f),y(.108f),2.6f*k,3.3f*k,28f)
            turnLens(c,x(.278f),y(.910f),2.6f*k,4f*k,-30f)
        }
        if(l.right==true){
            turnLens(c,x(.716f),y(.108f),2.6f*k,3.3f*k,-28f)
            turnLens(c,x(.722f),y(.910f),2.6f*k,4f*k,30f)
        }
        if(l.reverse==true)for(t in listOf(.32f,.68f)){
            lens(c,x(t),y(.937f),2.7f*k,1.9f*k,white)
        }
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
    private val air=AirflowRenderer()
    private var cabinSurface:Bitmap?=null
    private var cabinHeight=-1
    private var cabinArt=RectF()
    // Cache the mask in viewport coordinates. Cropping must never remove the feather.
    // Only rebuilt when geometry changes; animation paints the small airflow meshes.
    private fun cabinLayout(footer:Float):RectF{
        val height=ceil(footer).toInt()
        if(cabinHeight==height && cabinSurface!=null)return cabinArt
        val g=CabinLayout.fit(footer,cabin.width,cabin.height)
        val r=RectF(g.left,g.top,g.right,g.bottom)
        val layer=Bitmap.createBitmap(1000,height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(layer)
        val mask=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(cabin,null,r,mask)
        mask.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        // Alpha, not a blue vignette: artwork merges into the existing graphite surface.
        val colors=intArrayOf(Color.TRANSPARENT,Color.WHITE,Color.WHITE,Color.TRANSPARENT)
        val l=max(153f,r.left);val rr=min(1000f,r.right)
        val t=max(0f,r.top);val bb=min(footer,r.bottom)
        canvas.save();canvas.clipRect(l,t,rr,bb)
        mask.shader=LinearGradient(l,t,rr,t,colors,floatArrayOf(0f,.13f,.955f,1f),Shader.TileMode.CLAMP)
        canvas.drawRect(l,t,rr,bb,mask)
        mask.shader=LinearGradient(l,t,l,bb,colors,floatArrayOf(0f,.045f,.86f,1f),Shader.TileMode.CLAMP)
        canvas.drawRect(l,t,rr,bb,mask)
        canvas.restore()
        // Erase any pixels outside the visible mask region (including cropped source edges).
        mask.shader=null;mask.xfermode=PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        canvas.drawRect(0f,0f,l,footer,mask)
        canvas.drawRect(rr,0f,1000f,footer,mask)
        canvas.drawRect(l,0f,rr,t,mask)
        canvas.drawRect(l,bb,rr,height.toFloat(),mask)
        cabinSurface?.recycle()
        cabinSurface=layer;cabinHeight=height;cabinArt=r
        return r
    }
    private val flowAmounts=FloatArray(3)
    private var animatedFan=0f
    private var animatedTint=AirflowPalette.color(null)
    private var lastFrame=0L
    init {contentDescription="Климат: заданная температура, вентилятор, направление потока, режимы и наружная температура"}
    override fun drawPage(c:Canvas){
        val cl=model.climate
        val footer=H-62f
        val imageFrame=RectF(165f,0f,1000f,footer)
        // Dark, integrated graphite on the cabin side; the original studio accent stays left.
        fade(c,137f,0f,130f,footer,Color.TRANSPARENT,Color.rgb(10,13,17))
        box(c,267f,0f,733f,footer,Color.rgb(10,13,17))
        val r=cabinLayout(footer)
        p.reset();p.isAntiAlias=true;p.isFilterBitmap=true
        cabinSurface?.let{c.drawBitmap(it,null,RectF(0f,0f,1000f,it.height.toFloat()),p)}
        val level=cl?.takeIf{it.on && it.fan in 0..7}?.fan
        val fan=model.flowFan
        val tint=AirflowPalette.color(model.setpointCelsius)
        val unit=when{cl?.fahrenheit==true->"°F";cl?.celsius==true->"°C";else->"°"}
        fun x(v:Float)=r.left+r.width()*v
        fun y(v:Float)=r.top+r.height()*v
        c.save();c.clipRect(imageFrame)
        // The temperature is centered wholly inside the actual drawn head unit.
        if(cl?.on==true){
            val sx=x(.518f);val sy=y(.412f)
            val size=(r.height()*.037f).coerceIn(10f,15f)
            text(c,model.setpoint?.let{decimal(it)+unit}?:"—",sx,sy+size*.34f,
                size,bright,true,r.width()*.12f,Paint.Align.CENTER)
        }
        val now=SystemClock.elapsedRealtime()
        val dt=if(lastFrame==0L) .033f else ((now-lastFrame)/1000f).coerceIn(.001f,.12f)
        lastFrame=now
        val blend=(1f-exp(-dt/ .14f)).coerceIn(0f,1f)
        val targetFan=fan.toFloat()
        if(!model.live || cl==null){
            flowAmounts.fill(0f);animatedFan=0f;animatedTint=tint
        }else{
            val target=booleanArrayOf(fan>0 && cl.body,fan>0 && cl.feet,fan>0 && cl.windshield)
            for(i in target.indices){
                flowAmounts[i]+=( (if(target[i])1f else 0f)-flowAmounts[i])*blend
                if(flowAmounts[i]<.005f)flowAmounts[i]=0f
            }
            animatedFan+=(targetFan-animatedFan)*blend
            fun channel(a:Int,b:Int)=(a+(b-a)*blend).roundToInt().coerceIn(0,255)
            animatedTint=Color.rgb(channel(Color.red(animatedTint),Color.red(tint)),
                channel(Color.green(animatedTint),Color.green(tint)),channel(Color.blue(animatedTint),Color.blue(tint)))
        }
        val seconds=now/1000.0
        fun flow(mode:Int,a:Float,b:Float,q:Float,e:Float,u:Float,v:Float,ex:Float,ey:Float,
                 initial:Float,end:Float,offset:Double){
            air.draw(c,r,a,b,q,e,u,v,ex,ey,initial,end,animatedTint,flowAmounts[mode],animatedFan,seconds,offset)
        }
        // Windshield: broad low-profile fan following the glass, not detached cones.
        flow(2,.29f,.083f,.285f,.048f,.265f,.005f,.242f,-.058f,.14f,.21f,.2)
        flow(2,.505f,.067f,.505f,.031f,.505f,-.015f,.505f,-.075f,.21f,.28f,.4)
        flow(2,.714f,.083f,.719f,.048f,.739f,.005f,.762f,-.058f,.14f,.21f,.6)
        // Feet: wide under-dash outlets, aligned with the middle of each seat/footwell.
        // Steering wheel ends at y≈.66; the visible driver stream starts beneath it.
        flow(1,.295f,CabinLayout.DRIVER_FEET_Y,.294f,.754f,.286f,.83f,.278f,.958f,.12f,.175f,.18)
        flow(1,.739f,.661f,.739f,.746f,.747f,.83f,.757f,.958f,.13f,.175f,.56)
        // Face: each stream starts across the width of its actual grille.
        flow(0,.168f,.229f,.168f,.36f,.205f,.44f,.24f,.68f,.052f,.13f,.0)
        flow(0,.471f,.201f,.471f,.35f,.392f,.45f,.34f,.70f,.060f,.15f,.12)
        flow(0,.562f,.201f,.562f,.35f,.643f,.45f,.68f,.70f,.061f,.15f,.32)
        flow(0,.831f,.229f,.831f,.36f,.802f,.44f,.77f,.68f,.052f,.13f,.48)
        if(isShown && (fan>0 || flowAmounts.any{it>.005f}))postInvalidateDelayed(33L)
        c.restore()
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

    private fun drawClimateFooter(c:Canvas,y:Float,cl:Protocol.Reading.Climate?){
        fade(c,0f,y,1000f,H-y,Color.argb(184,16,22,26),Color.argb(214,7,9,10),true)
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

