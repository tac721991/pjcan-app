package ru.tac721991.pjcancc4

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Explicit, foreground-only observation of this app, never a vehicle-control endpoint. */
internal class DeveloperDiagnostics(
    private val activity:Activity,
    private val stateProvider:()->JSONObject,
    private val captureView:()->View?,
    private val navigate:(String)->Boolean,
    private val parked:()->Boolean,
    private val indicator:(Boolean)->Unit
) {
    private val ui=Handler(Looper.getMainLooper())
    private val trace=DiagnosticTrace(SystemClock::elapsedRealtime)
    private val panel by lazy{activity.assets.open("developer-panel.html").use{it.readBytes()}}
    private var server:DiagnosticServer?=null
    private var wifi:Pair<Inet4Address,Int>?=null
    private var dialog:AlertDialog?=null
    private var status:TextView?=null
    private var lanButton:Button?=null
    private var recordButton:Button?=null
    private var exportButton:Button?=null
    private var markButton:Button?=null
    private var note=""
    private var epoch=0L
    @Volatile private var cached="{}"
    val showing get()=dialog?.isShowing==true
    private val tick=object:Runnable {
        override fun run(){
            if(server!=null && (wifi!=wifiAddress() || server?.running!=true)){
                stopLan();note="Wi-Fi изменился. LAN выключен."
            }
            if(server!=null || trace.active){
                publish()
                ui.postDelayed(this,500)
            }
            updateDialog()
        }
    }
    private fun wifiAddress():Pair<Inet4Address,Int>?=runCatching{
        val cm=activity.getSystemService(ConnectivityManager::class.java) ?:return null
        val net=cm.activeNetwork ?:return null
        val caps=cm.getNetworkCapabilities(net) ?:return null
        if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return null
        cm.getLinkProperties(net)?.linkAddresses?.firstNotNullOfOrNull{
            val address=it.address as? Inet4Address
            if(address!=null && address.isSiteLocalAddress && it.prefixLength in 1..32) address to it.prefixLength else null
        }
    }.getOrNull()
    private fun <T> onUi(fallback:T,work:()->T):T{
        val task=FutureTask(work)
        ui.post(task)
        return try{task.get(1500,TimeUnit.MILLISECONDS)}catch(_:Exception){
            task.cancel(false);ui.removeCallbacks(task);fallback
        }
    }
    private fun startLan(){
        if(server!=null)return
        val address=wifiAddress()
        if(address==null){note="Подключите CC4 к домашней Wi-Fi сети (не VPN).";updateDialog();return}
        val id=++epoch
        try{
            val srv=DiagnosticServer(address.first,address.second,panel,
                {cached},
                {screen(id)},
                {archive()},
                {cmd->onUi(false){if(epoch!=id || server==null)false else perform(cmd)}})
            srv.start();server=srv;wifi=address
            note="Откройте адрес в браузере устройства в той же сети. Код вводится один раз за подключение."
            restartTick()
        }catch(e:Exception){note="LAN: ${e.message}";updateDialog()}
    }
    private fun stopLan(){
        epoch++
        server?.stop();server=null;wifi=null
        indicator(trace.active);updateDialog()
    }
    private fun publish(){
        val s=stateProvider()
        s.put("parked",parked() && !showing)
        if(trace.active){
            val frame=JSONObject(s.toString());frame.remove("logs")
            trace.add("snapshot",frame.toString())
        }
        s.put("recording",trace.active).put("recordMs",trace.duration)
            .put("recordCount",trace.count).put("recordEnd",trace.endReason)
        cached=s.toString()
        indicator(server!=null || trace.active)
    }
    private fun restartTick(){ui.removeCallbacks(tick);tick.run()}
    private fun startRecording():Boolean{
        if(trace.active)return false
        trace.start(JSONObject().put("format",1).put("app","PJCAN CC4 0.7.4")
            .put("wallTime",System.currentTimeMillis()).put("timebase","elapsedRealtime ms")
            .put("note","TX = BLE write submitted; RX = received; no added CAN queries").toString())
        note="Запись идёт (до 5 минут / 8 МиБ)."
        restartTick();return true
    }
    private fun stopRecording(reason:String){
        trace.stop(reason);note="Запись завершена: $reason";restartTick()
    }
    fun frame(direction:String,bytes:ByteArray,at:Long){
        if(trace.active)trace.add(direction,DiagnosticTrace.quote(Protocol.hex(bytes)),at)
    }
    fun event(kind:String,json:String,at:Long=SystemClock.elapsedRealtime()){
        if(trace.active)trace.add(kind,json,at)
    }
    fun log(message:String){if(trace.active)trace.add("log",DiagnosticTrace.quote(redact(message)))}
    private fun perform(cmd:String):Boolean{
        val ok=when(cmd){
            "record"->parked() && !showing && startRecording()
            "stop"->if(trace.active){stopRecording("remote_stop");true}else false
            "mark"->if(trace.active){event("mark",DiagnosticTrace.quote("Метка из LAN"));true}else false
            "auto","climate","data","journal"->!showing && parked() && navigate(cmd)
            else->false
        }
        if(ok)publish()
        return ok
    }
    private fun screen(id:Long):ByteArray?{
        val bitmap=onUi<Bitmap?>(null){
            if(epoch!=id || server==null)return@onUi null
            val view=captureView() ?:return@onUi null
            if(view.width<=0 || view.height<=0)return@onUi null
            val scale=minOf(1f,1280f/view.width,850f/view.height)
            runCatching{
                Bitmap.createBitmap((view.width*scale).toInt().coerceAtLeast(1),(view.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).also{
                    val canvas=Canvas(it);canvas.scale(scale,scale);view.draw(canvas)
                }
            }.getOrNull()
        } ?:return null
        return try{ByteArrayOutputStream().use{out->bitmap.compress(Bitmap.CompressFormat.JPEG,82,out);out.toByteArray()}}
        finally{bitmap.recycle()}
    }
    private fun archive():ByteArray?{
        val lines=trace.snapshot()
        if(lines.isEmpty())return null
        return DiagnosticTrace.archive(lines,panel,("PJCAN CC4 0.7.4\n"+
            "session.jsonl – milliseconds from start, raw BLE TX/RX, CAN scanner frames (when explicitly used), snapshots and marks.\n"+
            "Open panel.html and select session.jsonl to replay metrics locally. Never sends vehicle commands.\n"+
            "Screen preview is live only and excludes system IME, other apps and the PIN dialog.\n"+
            "May contain vehicle data and LCD settings. Share only with trusted recipients.\n").toByteArray())
    }
    fun exportTo(uri:Uri){
        Thread{
            val ok=runCatching{
                val bytes=archive() ?:error("Нет записи")
                checkNotNull(activity.contentResolver.openOutputStream(uri)).use{it.write(bytes)}
            }.isSuccess
            ui.post{if(!activity.isDestroyed)Toast.makeText(activity,if(ok)"Архив сохранён" else "Не удалось сохранить архив",Toast.LENGTH_LONG).show()}
        }.start()
    }
    private fun save(){
        if(!trace.hasData)return
        if(trace.active)stopRecording("local_export")
        runCatching{
            activity.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                addCategory(Intent.CATEGORY_OPENABLE);type="application/zip";putExtra(Intent.EXTRA_TITLE,"pjcan-cc4-session.zip")
            },EXPORT_REQUEST)
        }.onFailure{note="Нет выбора файла. Скачайте через LAN.";updateDialog()}
    }
    fun show(){
        if(showing)return
        val content=LinearLayout(activity).apply{
            orientation=LinearLayout.VERTICAL
            val p=(16*resources.displayMetrics.density).toInt();setPadding(p,p,p,p)
        }
        status=TextView(activity).apply{textSize=15f}
        content.addView(status)
        fun button(label:String,click:()->Unit)=Button(activity).apply{text=label;isAllCaps=false;setOnClickListener{click()}}
        lanButton=button("Включить LAN"){if(server==null)startLan() else{stopLan();note="LAN выключен.";updateDialog()}}
        recordButton=button("Начать запись"){if(trace.active)stopRecording("local_stop") else startRecording()}
        markButton=button("Добавить метку"){event("mark",DiagnosticTrace.quote("Метка на CC4"));updateDialog()}
        exportButton=button("Сохранить ZIP"){save()}
        for(row in listOf(listOf(lanButton!!,recordButton!!),listOf(markButton!!,exportButton!!))){
            content.addView(LinearLayout(activity).apply{row.forEach{addView(it,LinearLayout.LayoutParams(0,-2,1f))}})
        }
        val d=AlertDialog.Builder(activity).setTitle("Диагностика / LAN").setView(content)
            .setNegativeButton("Закрыть",null).create()
        dialog=d;d.setOnDismissListener{dialog=null;status=null;lanButton=null;recordButton=null;markButton=null;exportButton=null;if(server!=null || trace.active)publish()}
        d.show();updateDialog()
    }
    private fun updateDialog(){
        val srv=server
        status?.text=buildString{
            append(if(srv!=null) "http://${wifi?.first?.hostAddress}:${srv.port}\nКод: ${srv.code}\n" else "LAN выключен\n")
            append(if(trace.active) "Запись: ${trace.duration/1000} с · ${trace.count} событий\n" else if(trace.hasData)"Сохранено в памяти: ${trace.count} событий\n" else "Нет записи\n")
            append("Тесты — только на стоянке. LAN работает лишь при открытом приложении.\n")
            append(note)
        }
        lanButton?.text=if(srv==null)"Включить LAN" else "Выключить LAN"
        recordButton?.text=if(trace.active)"Остановить запись" else "Начать запись"
        markButton?.isEnabled=trace.active;exportButton?.isEnabled=trace.hasData
    }
    fun background(){
        stopLan();trace.stop("app_background");dialog?.dismiss()
        ui.removeCallbacks(tick);indicator(false)
    }
    companion object{
        const val EXPORT_REQUEST=741
        private val mac=Regex("(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")
        fun redact(s:String)=s.replace(mac,"[MAC]")
    }
}
