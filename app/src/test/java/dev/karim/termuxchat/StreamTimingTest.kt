package dev.karim.termuxchat

import dev.karim.termuxchat.core.Ai
import dev.karim.termuxchat.core.AiClient
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

/**
 * Does the real client hand text over while the server is still talking, or only after the reply is finished?
 * A fake llama-server on 127.0.0.1:8080 sends chunked event-stream pieces with pauses, one of them 1.5 s long.
 * This runs on the JVM's HTTP client, not Android's, so it does not prove device behaviour.
 */
class StreamTimingTest {
    @Test fun clientDeliversPiecesAsTheyArrive() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        AiClient.testPort = server.localPort
        val sentAt = LongArray(6)
        val t = Thread {
            server.accept().use { s ->
                val inp = s.getInputStream(); val buf = ByteArray(8192)
                var got = 0; val sb = StringBuilder()
                while (!sb.contains("\r\n\r\n")) { val n = inp.read(buf); if (n < 0) return@use; sb.append(String(buf, 0, n)); got += n }
                // body may follow headers; drain what is already there
                Thread.sleep(100)
                val out = s.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray()); out.flush()
                fun chunk(str: String) { out.write((Integer.toHexString(str.length) + "\r\n" + str + "\r\n").toByteArray()); out.flush() }
                val pieces = listOf("one ", "two ", "three ", "four ", "five ")
                for ((i, p) in pieces.withIndex()) {
                    if (i == 3) Thread.sleep(1500) else Thread.sleep(200)
                    sentAt[i] = System.nanoTime()
                    chunk("data: {\"choices\":[{\"delta\":{\"content\":\"$p\"}}]}\n\n")
                }
                chunk("data: [DONE]\n\n"); out.write("0\r\n\r\n".toByteArray()); out.flush()
            }
        }
        t.start()
        val gotAt = ArrayList<Long>(); val texts = ArrayList<String>()
        try {
            AiClient.chat(listOf(Ai.Msg(true, "hi")), Ai.Settings(), { true }, {}) { texts.add(it); gotAt.add(System.nanoTime()) }
        } finally { server.close(); AiClient.testPort = null }
        t.join(5000)
        assertEquals(listOf("one ", "two ", "three ", "four ", "five "), texts)
        for (i in 0 until 5) {
            val lagMs = (gotAt[i] - sentAt[i]) / 1_000_000
            assertTrue("piece $i arrived ${lagMs} ms after it was sent", lagMs < 400)
        }
    }
}
