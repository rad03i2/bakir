package com.bakir.makhzan.cloud

import com.bakir.makhzan.core.cloud.CloudConfig
import com.bakir.makhzan.core.cloud.RawWebSocket
import com.bakir.makhzan.core.cloud.RealtimeClient
import com.bakir.makhzan.core.cloud.RealtimeSignal
import com.bakir.makhzan.core.cloud.RealtimeSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.DataInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** خادم Phoenix مصغّر في الذاكرة: انضمام وردّ وتوزيع إشارات البث على بقية الأعضاء. */
class FakeHub {
    private val members = CopyOnWriteArrayList<FakeSocket>()
    @Volatile var connects = 0

    fun newSocket() = FakeSocket(this)
    internal fun add(s: FakeSocket) { connects++; members += s }
    internal fun remove(s: FakeSocket) { members -= s }
    internal fun fanout(from: FakeSocket, json: String) { members.filter { it !== from && it.joined }.forEach { it.inbox.trySend(json) } }

    /** يقطع كل الاتصالات (محاكاة انقطاع الشبكة). */
    fun dropAll() { members.forEach { it.inbox.close() } }
}

class FakeSocket(private val hub: FakeHub) : RealtimeSocket {
    internal val inbox = Channel<String>(Channel.UNLIMITED)
    @Volatile var joined = false

    override suspend fun connect(url: String) { hub.add(this) }

    override suspend fun send(text: String) {
        val root = Json.parseToJsonElement(text).jsonObject
        when (root["event"]?.jsonPrimitive?.content) {
            "phx_join" -> {
                joined = true
                inbox.trySend(buildJsonObject {
                    put("ref", root["ref"]!!.jsonPrimitive.content); put("event", "phx_reply")
                    put("payload", buildJsonObject { put("status", "ok") }); put("topic", root["topic"]!!.jsonPrimitive.content)
                }.toString())
            }
            "broadcast" -> hub.fanout(this, text)
        }
    }

    override suspend fun receive(): String? = inbox.receiveCatching().getOrNull()

    override fun close() { hub.remove(this); inbox.close() }
}

private suspend fun waitFor(ms: Long = 3000, cond: () -> Boolean): Boolean {
    val until = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < until) {
        if (cond()) return true
        delay(10)
    }
    return cond()
}

class RealtimeTest {
    private val fast = listOf(20L, 40L)

    private fun client(scope: CoroutineScope, hub: FakeHub, device: String) =
        RealtimeClient(scope, hub::newSocket, "wss://x/realtime", RealtimeClient.channelFor("shop1"), device, heartbeatMs = 200, backoffMs = fast)

    @Test
    fun `uri and channel names`() {
        assertEquals("wss://abc.supabase.co/realtime/v1/websocket?apikey=sb_publishable_x&vsn=1.0.0", RealtimeClient.urlFor(CloudConfig("https://abc.supabase.co/", "sb_publishable_x")))
        assertEquals("makhzan-s1", RealtimeClient.channelFor("s1"))
    }

    @Test
    fun `a broadcast reaches the other devices but not the sender`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val hub = FakeHub()
        val a = client(scope, hub, "A")
        val b = client(scope, hub, "B")
        val gotA = CopyOnWriteArrayList<RealtimeSignal>()
        val gotB = CopyOnWriteArrayList<RealtimeSignal>()
        val ja = scope.launchCollect(a, gotA)
        val jb = scope.launchCollect(b, gotB)
        a.start(); b.start()
        assertTrue(waitFor { a.isConnected && b.isConnected })
        assertTrue(a.broadcast("علي", 3))
        assertTrue(waitFor { gotB.size == 1 })
        assertEquals(RealtimeSignal("A", "علي", 3), gotB[0])
        delay(100)
        assertTrue(gotA.isEmpty())
        a.stop(); b.stop(); ja.cancel(); jb.cancel(); scope.cancel()
    }

    private fun CoroutineScope.launchCollect(c: RealtimeClient, into: MutableList<RealtimeSignal>) =
        this.launch(Dispatchers.Default) { c.signals.collect { into += it } }

    @Test
    fun `broadcast is refused while disconnected`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        assertFalse(client(scope, FakeHub(), "A").broadcast("x", 1))
        scope.cancel()
    }

    @Test
    fun `it reconnects after a drop and keeps receiving`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val hub = FakeHub()
        val a = client(scope, hub, "A")
        val b = client(scope, hub, "B")
        val gotB = CopyOnWriteArrayList<RealtimeSignal>()
        val jb = scope.launchCollect(b, gotB)
        a.start(); b.start()
        assertTrue(waitFor { a.isConnected && b.isConnected })
        hub.dropAll()
        assertTrue(waitFor { hub.connects >= 4 && a.isConnected && b.isConnected })
        assertTrue(a.broadcast("س", 1))
        assertTrue(waitFor { gotB.size == 1 })
        a.stop(); b.stop(); jb.cancel(); scope.cancel()
    }

    // ------------------------------------------------------------------ المقبس الحقيقي على خادم محلي
    private fun readFrame(ins: DataInputStream): Pair<Int, ByteArray> {
        val b0 = ins.readUnsignedByte()
        val b1 = ins.readUnsignedByte()
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) len = ins.readUnsignedShort().toLong() else if (len == 127L) len = ins.readLong()
        val mask = ByteArray(4).also { ins.readFully(it) }
        val payload = ByteArray(len.toInt()).also { ins.readFully(it) }
        for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        return (b0 and 0x0F) to payload
    }

    private fun writeServerFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        out.write(0x80 or opcode)
        if (payload.size < 126) out.write(payload.size) else { out.write(126); out.write(payload.size ushr 8); out.write(payload.size and 0xFF) }
        out.write(payload)
        out.flush()
    }

    @Test
    fun `the raw websocket talks to a local server - handshake, frames of every size, ping and close`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val received = Channel<String>(Channel.UNLIMITED)
        val serverThread = Thread {
            server.accept().use { s ->
                val ins = DataInputStream(s.getInputStream().buffered())
                val out = s.getOutputStream().buffered()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(ins.read().toChar())
                val key = head.lines().first { it.startsWith("Sec-WebSocket-Key:", true) }.substringAfter(':').trim()
                val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
                out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                out.flush()
                repeat(3) { received.trySend(String(readFrame(ins).second, Charsets.UTF_8)) } // قصير ومتوسط (126) وطويل (127)
                writeServerFrame(out, 0x9, "ping".toByteArray()) // ping ← يجب أن يردّ العميل pong بلا تعطّل
                writeServerFrame(out, 0x1, "مرحباً من الخادم".toByteArray())
                val pong = readFrame(ins)
                received.trySend("pong:" + pong.first)
                writeServerFrame(out, 0x8, ByteArray(0))
            }
        }
        serverThread.start()
        val ws = RawWebSocket()
        ws.connect("ws://127.0.0.1:$port/realtime/v1/websocket?apikey=k")
        val short = "x"
        val medium = "م".repeat(100) // 200 بايت (>125)
        val long = "a".repeat(70_000) // >65535
        ws.send(short); ws.send(medium); ws.send(long)
        withTimeout(5000) {
            assertEquals(short, received.receive())
            assertEquals(medium, received.receive())
            assertEquals(long, received.receive())
            assertEquals("مرحباً من الخادم", ws.receive())
            assertEquals("pong:10", received.receive()) // opcode 0xA = 10
            assertEquals(null, ws.receive()) // إغلاق
        }
        ws.close()
        server.close()
    }
}
