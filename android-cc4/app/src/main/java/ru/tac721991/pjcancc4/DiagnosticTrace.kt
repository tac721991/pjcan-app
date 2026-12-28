package ru.tac721991.pjcancc4

import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.ByteArrayOutputStream

/** Small, versioned JSONL trace. A bounded session stops rather than silently dropping its beginning.
 * No commands can be reconstructed or run by this recorder. */
internal class DiagnosticTrace(private val clock:()->Long, private val maxBytes:Int=8*1024*1024,
                               private val maxMs:Long=300_000L) {
    private val lines=ArrayList<String>()
    private var started=0L
    private var bytes=0
    var active=false
        private set
    var endReason=""
        private set
    val count get()=synchronized(this){lines.size}
    val hasData get()=synchronized(this){lines.isNotEmpty()}
    val duration get()=synchronized(this){if(active)(clock()-started).coerceAtLeast(0) else endedAt}
    private var endedAt=0L
    @Synchronized fun start(meta:String){
        lines.clear();bytes=0;started=clock();endedAt=0;endReason="";active=true
        add("meta",meta)
    }
    @Synchronized fun add(kind:String,json:String,at:Long=clock()){
        if(!active)return
        val elapsed=(at-started).coerceAtLeast(0)
        if(clock()-started>=maxMs){stop("limit_time");return}
        val line="{\"t\":$elapsed,\"kind\":${quote(kind)},\"data\":$json}\n"
        val size=line.toByteArray(StandardCharsets.UTF_8).size
        if(bytes+size>maxBytes-256){stop("limit_size");return}
        lines.add(line);bytes+=size
    }
    @Synchronized fun stop(reason:String){
        if(!active)return
        active=false;endedAt=(clock()-started).coerceAtLeast(0);endReason=reason
        lines.add("{\"t\":$endedAt,\"kind\":\"end\",\"data\":${quote(reason)}}\n")
    }
    @Synchronized fun snapshot():List<String> {
        // A download while recording intentionally contains the partial session.
        return lines.toList()
    }
    companion object {
        fun quote(value:String)=buildString(value.length+2){
            append('"')
            value.forEach { c ->
                when(c){
                    '"'->append("\\\"")
                    '\\'->append("\\\\")
                    '\n'->append("\\n")
                    '\r'->append("\\r")
                    '\t'->append("\\t")
                    else->if(c.code<32)append("\\u"+c.code.toString(16).padStart(4,'0')) else append(c)
                }
            }
            append('"')
        }
        /** Re-decode a captured RX packet offline. No live BLE path is reachable here. */
        fun replayRx(hex:String):Map<Protocol.Query,Protocol.Reading>{
            val tokens=hex.trim().split(' ')
            if(tokens.size !in 3..517 || tokens.any{it.length!=2 || it.toIntOrNull(16)==null})return emptyMap()
            val bytes=tokens.map{it.toInt(16).toByte()}.toByteArray()
            if((bytes[0].toInt() and 255)==Protocol.CHOICE_ID)return Protocol.decodeChoice(bytes).orEmpty()
            val query=Protocol.Query.entries.firstOrNull{it.id==(bytes[0].toInt() and 255)} ?:return emptyMap()
            return Protocol.decode(query,bytes)?.let{mapOf(query to it)}.orEmpty()
        }
        fun archive(lines:List<String>,panel:ByteArray,description:ByteArray):ByteArray{
            val bytes=ByteArrayOutputStream()
            ZipOutputStream(bytes).use{zip->
                zip.putNextEntry(ZipEntry("session.jsonl"))
                lines.forEach{zip.write(it.toByteArray(StandardCharsets.UTF_8))}
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("panel.html"));zip.write(panel);zip.closeEntry()
                zip.putNextEntry(ZipEntry("README.txt"));zip.write(description);zip.closeEntry()
            }
            return bytes.toByteArray()
        }
    }
}
