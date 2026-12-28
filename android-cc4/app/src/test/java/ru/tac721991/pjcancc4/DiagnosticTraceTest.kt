package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.util.zip.ZipInputStream

class DiagnosticTraceTest {
    @Test fun boundedSessionAndArchive(){
        var now=100L
        val trace=DiagnosticTrace({now},4096,1000)
        trace.start("{\"format\":1}")
        now=350
        trace.add("rx",DiagnosticTrace.quote("10 00 00"))
        assertTrue(trace.active)
        assertTrue(trace.snapshot()[1].contains("\"t\":250"))
        now=1101
        trace.add("log","\"late\"")
        assertFalse(trace.active)
        assertEquals("limit_time",trace.endReason)
        assertTrue(trace.snapshot().last().contains("\"kind\":\"end\""))
        val zip=DiagnosticTrace.archive(trace.snapshot(),"panel".toByteArray(),"readme".toByteArray())
        val names=mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zip)).use{z->
            while(true){val e=z.nextEntry ?:break;names.add(e.name);z.closeEntry()}
        }
        assertEquals(listOf("session.jsonl","panel.html","README.txt"),names)
        trace.start("{}")
        trace.add("log",DiagnosticTrace.quote("x".repeat(5000)))
        assertFalse(trace.active);assertEquals("limit_size",trace.endReason)
    }
    @Test fun quotedStringsAndReplayValidation(){
        assertEquals("\"a\\n\\\"\\\\\\u0001\"",DiagnosticTrace.quote("a\n\"\\\u0001"))
        assertTrue(DiagnosticTrace.replayRx("garbage").isEmpty())
        assertTrue(DiagnosticTrace.replayRx("10 01 00").isEmpty())
        assertTrue(DiagnosticTrace.replayRx("10 00 00").isEmpty())
    }
    @Test fun subnetAndAllowlist(){
        val a=InetAddress.getByName("192.168.1.8")
        assertTrue(DiagnosticServer.sameSubnet(a,InetAddress.getByName("192.168.1.33"),24))
        assertFalse(DiagnosticServer.sameSubnet(a,InetAddress.getByName("192.168.2.33"),24))
        assertFalse(DiagnosticServer.sameSubnet(a,InetAddress.getByName("192.168.1.33"),32))
        assertFalse(DiagnosticServer.sameSubnet(a,InetAddress.getByName("192.168.1.33"),0))
        assertFalse("can" in DiagnosticServer.actions)
        assertFalse("shell" in DiagnosticServer.actions)
    }
    @Test fun lanAuthAndPolicy(){
        val a=InetAddress.getByName("127.0.0.1") as Inet4Address
        var called=""
        val srv=DiagnosticServer(a,8,"panel".toByteArray(),{"{\"ok\":true}"},{null},{null},{called=it;true})
        srv.start()
        try{
            fun request(method:String,path:String,key:String?=null,origin:String?=null):String{
                return Socket(a,srv.port).use{s->
                    s.soTimeout=3000
                    val h="Host: 127.0.0.1:${srv.port}\r\n"+(key?.let{"X-CC4-Key: $it\r\n"} ?: "")+
                        (origin?.let{"Origin: $it\r\n"} ?: "")
                    s.getOutputStream().write(("$method $path HTTP/1.1\r\n"+h+"Connection: close\r\n\r\n").toByteArray())
                    s.getInputStream().bufferedReader().readText()
                }
            }
            assertTrue(request("GET","/").startsWith("HTTP/1.1 200"))
            assertTrue(request("GET","/api/state").startsWith("HTTP/1.1 401"))
            assertTrue(request("GET","/api/state",srv.code).endsWith("{\"ok\":true}"))
            assertTrue(request("POST","/api/action/can",srv.code).startsWith("HTTP/1.1 403"))
            assertTrue(request("POST","/api/action/auto",srv.code,"http://example.com").startsWith("HTTP/1.1 403"))
            assertEquals("",called)
            assertTrue(request("POST","/api/action/auto",srv.code).startsWith("HTTP/1.1 200"))
            assertEquals("auto",called)
            repeat(10){assertTrue(request("GET","/api/state","bad").startsWith("HTTP/1.1 401"))}
            assertTrue(request("GET","/api/state",srv.code).startsWith("HTTP/1.1 423"))
        }finally{srv.stop()}
        assertFalse(srv.running)
    }
}
