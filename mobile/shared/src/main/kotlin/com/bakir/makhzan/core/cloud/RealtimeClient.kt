package com.bakir.makhzan.core.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocketFactory

/** إشارة من جهاز آخر في المحل: «تغيّر شيء، اسحب الآن». لا تحمل بيانات (الأرقام تأتي من السحب بصلاحياتك). */
data class RealtimeSignal(val fromDevice: String, val by: String, val changes: Int)

/** مقبس نصي (WebSocket) بسيط لقابلية الاستبدال في الاختبارات. */
interface RealtimeSocket {
    suspend fun connect(url: String)
    suspend fun send(text: String)

    /** الرسالة التالية، أو null إن أُغلق الاتصال. */
    suspend fun receive(): String?
    fun close()
}

/**
 * عميل WebSocket (RFC 6455) مصغّر بلا مكتبات خارجية (يعمل على JVM وأندرويد): مصافحة، إطارات نصية مقنَّعة، ping/pong، إغلاق.
 */
class RawWebSocket(private val timeoutMs: Int = 15_000) : RealtimeSocket {
    @Volatile private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private val random = SecureRandom()
    private val sendLock = Any()

    override suspend fun connect(url: String) = withContext(Dispatchers.IO) {
        val uri = URI(url)
        val secure = uri.scheme == "wss"
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        val s = if (secure) SSLSocketFactory.getDefault().createSocket() else Socket()
        s.connect(java.net.InetSocketAddress(uri.host, port), timeoutMs)
        if (secure) (s as javax.net.ssl.SSLSocket).startHandshake()
        s.soTimeout = 0
        s.tcpNoDelay = true
        socket = s
        input = s.getInputStream().buffered()
        output = s.getOutputStream().buffered()
        val keyBytes = ByteArray(16).also(random::nextBytes)
        val key = Base64.getEncoder().encodeToString(keyBytes)
        val path = (uri.rawPath.ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" } ?: "")
        val req = "GET $path HTTP/1.1\r\nHost: ${uri.host}${if (uri.port > 0) ":${uri.port}" else ""}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
        output!!.write(req.toByteArray(Charsets.ISO_8859_1))
        output!!.flush()
        val head = readHeaders(input!!)
        if (!head.lines().first().contains(" 101")) throw IOException("WebSocket handshake failed: ${head.lines().first()}")
        val expected = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).toByteArray(Charsets.ISO_8859_1)))
        val accept = head.lines().firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }?.substringAfter(':')?.trim()
        if (accept != expected) throw IOException("WebSocket handshake: bad accept key")
    }

    private fun readHeaders(ins: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = ins.read()
            if (b < 0) throw IOException("closed during handshake")
            sb.append(b.toChar())
            if (sb.length > 16_384) throw IOException("handshake too long")
        }
        return sb.toString()
    }

    override suspend fun send(text: String) = withContext(Dispatchers.IO) {
        writeFrame(0x1, text.toByteArray(Charsets.UTF_8))
    }

    private fun writeFrame(opcode: Int, payload: ByteArray) {
        val out = output ?: throw IOException("not connected")
        val mask = ByteArray(4).also(random::nextBytes)
        val header = ByteArrayOutputStream()
        header.write(0x80 or opcode)
        when {
            payload.size < 126 -> header.write(0x80 or payload.size)
            payload.size <= 0xFFFF -> {
                header.write(0x80 or 126)
                header.write(payload.size ushr 8)
                header.write(payload.size and 0xFF)
            }
            else -> {
                header.write(0x80 or 127)
                for (i in 7 downTo 0) header.write(((payload.size.toLong() ushr (8 * i)) and 0xFF).toInt())
            }
        }
        header.write(mask)
        val body = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        synchronized(sendLock) {
            out.write(header.toByteArray())
            out.write(body)
            out.flush()
        }
    }

    override suspend fun receive(): String? = withContext(Dispatchers.IO) {
        val ins = DataInputStream(input ?: return@withContext null)
        var message: ByteArrayOutputStream? = null
        try {
            while (true) {
                val b0 = ins.read()
                if (b0 < 0) return@withContext null
                val fin = b0 and 0x80 != 0
                val opcode = b0 and 0x0F
                val b1 = ins.readUnsignedByte()
                val masked = b1 and 0x80 != 0
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) len = ins.readUnsignedShort().toLong() else if (len == 127L) len = ins.readLong()
                val mask = if (masked) ByteArray(4).also { ins.readFully(it) } else null
                if (len > 16 * 1024 * 1024) throw IOException("frame too large")
                val payload = ByteArray(len.toInt())
                ins.readFully(payload)
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (opcode) {
                    0x8 -> {
                        runCatching { writeFrame(0x8, ByteArray(0)) }
                        return@withContext null
                    }
                    0x9 -> writeFrame(0xA, payload)
                    0xA -> Unit
                    0x1, 0x0 -> {
                        val m = message ?: ByteArrayOutputStream().also { message = it }
                        m.write(payload)
                        if (fin) return@withContext m.toString(Charsets.UTF_8)
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        } catch (_: IOException) {
            null
        }
    }

    override fun close() {
        runCatching { socket?.close() }
    }

    private companion object {
        const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    }
}

/**
 * قناة Supabase Realtime (Broadcast) على قناة عامة باسم المحل: لا تحتاج أي إعداد في الباكند. كل جهاز يُرسل إشارة بعد رفع تعديلاته،
 * وكل الأجهزة الأخرى تسحب فوراً عند وصولها. تعيد الاتصال تلقائياً بتأخير متصاعد، ونبض كل 25 ثانية.
 * البروتوكول: Phoenix channels v1 (phx_join، heartbeat، broadcast). مطابق لـ RealtimeClient في C#.
 */
class RealtimeClient(
    private val scope: CoroutineScope,
    private val factory: () -> RealtimeSocket,
    private val url: String,
    channel: String,
    private val deviceId: String,
    private val heartbeatMs: Long = 25_000,
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000),
) {
    private val topic = "realtime:$channel"
    private val refs = AtomicInteger()
    private var job: Job? = null
    @Volatile private var socket: RealtimeSocket? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _signals = MutableSharedFlow<RealtimeSignal>(extraBufferCapacity = 64)

    /** وصلت إشارة من جهاز آخر (لا تصل إشارتك أنت). */
    val signals: SharedFlow<RealtimeSignal> = _signals.asSharedFlow()

    val isConnected: Boolean get() = _connected.value

    fun start() {
        if (job != null) return
        job = scope.launch(Dispatchers.IO) { runLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close()
        _connected.value = false
    }

    /** يُعلم الأجهزة الأخرى أن تعديلاً رُفع. يُرجع false إن لم نكن متصلين (تلتقطها المزامنة الدورية). */
    suspend fun broadcast(by: String, changes: Int): Boolean {
        val s = socket ?: return false
        if (!isConnected) return false
        val msg = buildJsonObject {
            put("topic", topic)
            put("event", "broadcast")
            put("payload", buildJsonObject {
                put("type", "broadcast")
                put("event", EVENT)
                put("payload", buildJsonObject { put("from", deviceId); put("by", by); put("n", changes) })
            })
            put("ref", refs.incrementAndGet().toString())
        }
        return try {
            s.send(msg.toString())
            true
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun runLoop() {
        var attempt = 0
        while (scope.isActive && job?.isActive != false) {
            var joined = false
            try {
                joined = session()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // انقطاع: نعيد المحاولة
            }
            _connected.value = false
            attempt = if (joined) 0 else minOf(attempt + 1, backoffMs.size)
            delay(backoffMs[attempt.coerceIn(0, backoffMs.size - 1)])
        }
    }

    private suspend fun session(): Boolean {
        val s = factory()
        socket = s
        var joined = false
        var lastRx = System.currentTimeMillis()
        var beat: Job? = null
        try {
            s.connect(url)
            val joinRef = refs.incrementAndGet().toString()
            s.send(
                buildJsonObject {
                    put("topic", topic)
                    put("event", "phx_join")
                    put("payload", buildJsonObject {
                        put("config", buildJsonObject {
                            put("broadcast", buildJsonObject { put("self", false); put("ack", false) })
                            put("presence", buildJsonObject { put("key", "") })
                            put("private", false)
                        })
                    })
                    put("ref", joinRef)
                    put("join_ref", joinRef)
                }.toString(),
            )
            beat = scope.launch(Dispatchers.IO) {
                while (isActive) {
                    delay(heartbeatMs)
                    if (System.currentTimeMillis() - lastRx > heartbeatMs * 2.8) {
                        s.close() // لا ردّ: اقطع ليعيد الاتصال
                        return@launch
                    }
                    runCatching {
                        s.send(buildJsonObject { put("topic", "phoenix"); put("event", "heartbeat"); put("payload", JsonObject(emptyMap())); put("ref", refs.incrementAndGet().toString()) }.toString())
                    }
                }
            }
            while (true) {
                val text = s.receive() ?: break
                lastRx = System.currentTimeMillis()
                val root = kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject
                when (root["event"]?.jsonPrimitive?.contentOrNull) {
                    "phx_reply" -> if (root["ref"]?.jsonPrimitive?.contentOrNull == joinRef) {
                        if (root["payload"]?.jsonObject?.get("status")?.jsonPrimitive?.contentOrNull != "ok") break
                        joined = true
                        _connected.value = true
                    }
                    "broadcast" -> {
                        val p = root["payload"] as? JsonObject
                        if (p?.get("event")?.jsonPrimitive?.contentOrNull == EVENT) {
                            val inner = p["payload"] as? JsonObject
                            val from = (inner?.get("from") as? JsonPrimitive)?.contentOrNull ?: ""
                            if (from != deviceId) {
                                _signals.tryEmit(
                                    RealtimeSignal(from, (inner?.get("by") as? JsonPrimitive)?.contentOrNull ?: "", (inner?.get("n") as? JsonPrimitive)?.intOrNull ?: 0),
                                )
                            }
                        }
                    }
                    "phx_error", "phx_close" -> break
                }
            }
        } finally {
            beat?.cancel()
            s.close()
            socket = null
        }
        return joined
    }

    companion object {
        private const val EVENT = "changed"

        /** عنوان WebSocket لمشروع Supabase مع المفتاح العام. */
        fun urlFor(config: CloudConfig): String =
            config.url.replace("https://", "wss://").replace("http://", "ws://").trimEnd('/') +
                "/realtime/v1/websocket?apikey=" + java.net.URLEncoder.encode(config.key, "UTF-8") + "&vsn=1.0.0"

        /** اسم قناة المحل (عام ولا يُكشف إلا لأعضائه). */
        fun channelFor(shopId: String) = "makhzan-$shopId"
    }
}
