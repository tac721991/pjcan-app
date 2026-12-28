package ru.tac721991.pjcancc4

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/** Foreground-only LAN service. Binds the selected Wi-Fi address, rejects other subnets,
 * no shell, path traversal, CORS, BLE writes or arbitrary input commands. */
internal class DiagnosticServer(
    private val address:Inet4Address, private val prefix:Int, private val panel:ByteArray,
    private val state:()->String, private val screenshot:()->ByteArray?,
    private val export:()->ByteArray?, private val action:(String)->Boolean
) {
    val code=String.format(Locale.ROOT,"%08d",SecureRandom().nextInt(100_000_000))
    @Volatile private var server:ServerSocket?=null
    @Volatile private var session:Socket?=null
    private var failures=0
    private var lastAction=0L
    val port get()=server?.localPort ?: 0
    val running get()=server?.isClosed==false
    fun start(){
        check(server==null)
        val listener=ServerSocket()
        try{
            listener.reuseAddress=true
            listener.bind(InetSocketAddress(address,0),4)
            server=listener
            Thread({
                while(server===listener && !listener.isClosed){
                    val client=try{listener.accept()}catch(_:Exception){break}
                    session=client
                    try{client.use{if(server===listener && sameSubnet(address,it.inetAddress,prefix))handle(it)}}
                    catch(_:Exception){ /* Drop malformed or interrupted clients. */ }
                    finally{session=null}
                }
                runCatching{listener.close()}
            },"pjcan-local-panel").apply{isDaemon=true;start()}
        }catch(e:Exception){listener.close();server=null;throw e}
    }
    fun stop(){
        val listener=server
        server=null
        runCatching{listener?.close()}
        runCatching{session?.close()}
    }
    private fun handle(client:Socket){
        client.soTimeout=2000
        val input=BufferedInputStream(client.getInputStream())
        // Strict bounded headers; one request per connection, no request bodies.
        val header=ByteArrayOutputStream()
        var tail=0
        while(header.size()<8192){
            val b=input.read();if(b<0)return
            header.write(b);tail=(tail shl 8) or b
            if(tail==0x0d0a0d0a)break
        }
        if(tail!=0x0d0a0d0a)return
        val lines=header.toString("US-ASCII").split("\r\n")
        val request=lines.firstOrNull()?.split(' ') ?:return
        if(request.size!=3 || request[2] !in listOf("HTTP/1.0","HTTP/1.1"))return
        val method=request[0];val path=request[1]
        val headers=mutableMapOf<String,String>()
        for(line in lines.drop(1).filter{it.isNotBlank()}){
            val at=line.indexOf(':');if(at<=0)return
            val key=line.substring(0,at).lowercase(Locale.ROOT)
            if(headers.put(key,line.substring(at+1).trim())!=null)return
        }
        if(headers["transfer-encoding"]!=null || headers["content-length"]?.let{it!="0"}==true)return
        val expectedHost="${address.hostAddress}:$port"
        if(headers["host"]!=expectedHost)return reply(client,400,"Bad Request")
        val origin=headers["origin"]
        if(origin!=null && origin!="http://$expectedHost")return reply(client,403,"Forbidden")
        if(method=="GET" && path=="/")return reply(client,200,"OK",panel,"text/html; charset=utf-8")
        if(!path.startsWith("/api/"))return reply(client,404,"Not Found")
        if(failures>=10)return reply(client,423,"Restart diagnostic mode")
        val key=headers["x-cc4-key"].orEmpty()
        if(!MessageDigest.isEqual(code.toByteArray(),key.toByteArray())){
            failures++
            return reply(client,401,"Incorrect access code")
        }
        failures=0
        if(server==null)return
        when{
            method=="GET" && path=="/api/state"->reply(client,200,"OK",state().toByteArray(),"application/json; charset=utf-8")
            method=="GET" && path=="/api/screen"->{
                val image=screenshot() ?:return reply(client,409,"Screen unavailable")
                reply(client,200,"OK",image,"image/jpeg")
            }
            method=="GET" && path=="/api/trace"->{
                val zip=export() ?:return reply(client,409,"No recording")
                reply(client,200,"OK",zip,"application/zip","pjcan-session.zip")
            }
            method=="POST" && path.startsWith("/api/action/")->{
                val cmd=path.removePrefix("/api/action/")
                if(cmd !in actions)return reply(client,403,"Action not allowed")
                val now=System.nanoTime()/1_000_000
                if(now-lastAction<250)return reply(client,429,"Wait")
                lastAction=now
                if(action(cmd))reply(client,200,"OK") else reply(client,409,"Unavailable; check parked vehicle and app dialog")
            }
            else->reply(client,404,"Not Found")
        }
    }
    private fun reply(client:Socket,status:Int,reason:String,body:ByteArray=reason.toByteArray(),
                      type:String="text/plain; charset=utf-8",filename:String?=null){
        val out=client.getOutputStream()
        val head=buildString{
            append("HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n")
            append("Connection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; img-src blob: data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n")
            if(filename!=null)append("Content-Disposition: attachment; filename=$filename\r\n")
            append("\r\n")
        }
        out.write(head.toByteArray(StandardCharsets.US_ASCII));out.write(body);out.flush()
    }
    companion object{
        val actions=setOf("auto","climate","data","journal","record","stop","mark")
        fun sameSubnet(local:InetAddress,remote:InetAddress,prefix:Int):Boolean{
            if(local !is Inet4Address || remote !is Inet4Address || prefix !in 1..32)return false
            val a=local.address;val b=remote.address
            return (0 until prefix).all{i->((a[i/8].toInt() xor b[i/8].toInt()) and (128 shr (i%8)))==0}
        }
    }
}
