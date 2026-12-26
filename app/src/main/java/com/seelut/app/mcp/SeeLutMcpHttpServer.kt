package com.seelut.app.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.seelut.app.MainActivity
import com.seelut.app.R
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Pure Kotlin embedded HTTP/1.1 + Streamable HTTP (/mcp) + Legacy SSE (/sse, /messages)
 * MCP server with zero external dependencies and constant-time Bearer token auth.
 */
class SeeLutMcpHttpServer(
    private val context: Context,
    private val config: McpConfig
) {
    private val engine = SeeLutMcpEngine(context)
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "SeeLut-MCP").apply { isDaemon = true }
    }
    private val sseSessions = ConcurrentHashMap<String, SseSession>()

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false

    private class SseSession(val id: String, val out: OutputStream) {
        @Synchronized
        fun sendEvent(event: String, data: String): Boolean = runCatching {
            val payload = "event: $event\ndata: $data\n\n".toByteArray(StandardCharsets.UTF_8)
            out.write(payload)
            out.flush()
            true
        }.getOrDefault(false)
    }

    fun start(): Boolean {
        if (running) return true
        return runCatching {
            val bindHost = if (config.allowLan) "0.0.0.0" else "127.0.0.1"
            val ss = ServerSocket(config.port, 16, InetAddress.getByName(bindHost))
            serverSocket = ss
            running = true
            McpSyncBus.setServerState(true, "$bindHost:${config.port}")
            McpSyncBus.recordLog("MCP Server", "Listening on $bindHost:${config.port}", true)
            executor.execute {
                while (running && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    executor.execute { handleClient(client) }
                }
            }
            true
        }.onFailure { err ->
            McpSyncBus.setServerState(false, "127.0.0.1:${config.port}")
            McpSyncBus.recordLog("MCP Server", "Start failed: ${err.message}", false)
        }.getOrDefault(false)
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        sseSessions.values.forEach { runCatching { it.out.close() } }
        sseSessions.clear()
        McpSyncBus.setServerState(false, "${if (config.allowLan) "0.0.0.0" else "127.0.0.1"}:${config.port}")
        executor.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        var keepOpenForSse = false
        try {
            socket.soTimeout = 30_000
            val inp = BufferedInputStream(socket.getInputStream())
            val out = socket.getOutputStream()

            val headerLine = readAsciiLine(inp) ?: return
            val parts = headerLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore('?')
            val queryParams = parseQuery(rawTarget.substringAfter('?', ""))

            val headers = HashMap<String, String>()
            while (true) {
                val line = readAsciiLine(inp) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeHttp(out, 204, "text/plain", ByteArray(0))
                return
            }

            if (method == "GET" && path == "/health") {
                val body = JSONObject()
                    .put("ok", true)
                    .put("server", "seelut-mcp")
                    .put("authRequired", config.bearerToken.isNotBlank())
                    .toString()
                    .toByteArray(StandardCharsets.UTF_8)
                writeHttp(out, 200, "application/json", body)
                return
            }

            if (!isAuthorized(headers, queryParams)) {
                val err = JSONObject().put("error", "Unauthorized: missing or invalid Bearer token").toString()
                writeHttp(out, 401, "application/json", err.toByteArray(StandardCharsets.UTF_8))
                return
            }

            val contentLen = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLen > 0) readExactBytes(inp, contentLen) else ByteArray(0)
            val bodyText = String(bodyBytes, StandardCharsets.UTF_8)

            when {
                // Streamable HTTP MCP transport (/mcp)
                path == "/mcp" && method == "POST" -> {
                    val rpcResp = engine.handleJsonRpc(bodyText)
                    val sessionId = headers["mcp-session-id"]?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(12)
                    if (rpcResp == null) {
                        writeHttp(out, 202, "application/json", ByteArray(0), extraHeaders = mapOf("Mcp-Session-Id" to sessionId))
                    } else {
                        writeHttp(
                            out,
                            200,
                            "application/json",
                            rpcResp.toString().toByteArray(StandardCharsets.UTF_8),
                            extraHeaders = mapOf("Mcp-Session-Id" to sessionId)
                        )
                    }
                }

                path == "/mcp" && method == "GET" -> {
                    keepOpenForSse = true
                    socket.soTimeout = 0
                    openSseStream(socket, out, sendEndpointEvent = false)
                }

                path == "/mcp" && method == "DELETE" -> {
                    val sid = headers["mcp-session-id"]
                    if (sid != null) sseSessions.remove(sid)
                    writeHttp(out, 204, "text/plain", ByteArray(0))
                }

                // Legacy MCP HTTP+SSE transport (/sse + /messages)
                path == "/sse" && method == "GET" -> {
                    keepOpenForSse = true
                    socket.soTimeout = 0
                    openSseStream(socket, out, sendEndpointEvent = true)
                }

                path == "/messages" && method == "POST" -> {
                    val sid = queryParams["sessionId"].orEmpty()
                    val rpcResp = engine.handleJsonRpc(bodyText)
                    if (rpcResp != null) {
                        sseSessions[sid]?.sendEvent("message", rpcResp.toString())
                        writeHttp(out, 202, "application/json", rpcResp.toString().toByteArray(StandardCharsets.UTF_8))
                    } else {
                        writeHttp(out, 202, "application/json", ByteArray(0))
                    }
                }

                else -> {
                    val nf = JSONObject().put("error", "Unknown MCP endpoint $path").toString()
                    writeHttp(out, 404, "application/json", nf.toByteArray(StandardCharsets.UTF_8))
                }
            }
        } catch (_: Throwable) {
        } finally {
            if (!keepOpenForSse) runCatching { socket.close() }
        }
    }

    private fun openSseStream(socket: Socket, out: OutputStream, sendEndpointEvent: Boolean) {
        val sid = UUID.randomUUID().toString().take(12)
        val writer = BufferedWriter(OutputStreamWriter(out, StandardCharsets.US_ASCII))
        writer.write("HTTP/1.1 200 OK\r\n")
        writer.write("Content-Type: text/event-stream; charset=utf-8\r\n")
        writer.write("Cache-Control: no-cache\r\n")
        writer.write("Connection: keep-alive\r\n")
        writer.write("Mcp-Session-Id: $sid\r\n")
        writer.write("\r\n")
        writer.flush()

        val session = SseSession(sid, out)
        sseSessions[sid] = session
        if (sendEndpointEvent) {
            val tok = config.bearerToken
            val ep = if (tok.isNotBlank()) "/messages?sessionId=$sid&token=$tok" else "/messages?sessionId=$sid"
            session.sendEvent("endpoint", ep)
        }
        try {
            while (running && !socket.isClosed) {
                Thread.sleep(15_000L)
                if (!session.sendEvent("ping", "{}")) break
            }
        } catch (_: Throwable) {
        } finally {
            sseSessions.remove(sid)
            runCatching { socket.close() }
        }
    }

    private fun isAuthorized(headers: Map<String, String>, query: Map<String, String>): Boolean {
        val expected = config.bearerToken
        if (expected.isBlank()) return true
        val authHeader = headers["authorization"].orEmpty()
        val supplied = when {
            authHeader.startsWith("Bearer ", ignoreCase = true) -> authHeader.substring(7).trim()
            !query["token"].isNullOrBlank() -> query["token"]!!
            else -> ""
        }
        if (supplied.isEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            supplied.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun writeHttp(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val reason = when (code) {
            200 -> "OK"
            202 -> "Accepted"
            204 -> "No Content"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("; charset=utf-8\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
        extraHeaders.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.US_ASCII))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun readAsciiLine(inp: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = inp.read()
            if (b < 0) return if (baos.size() == 0) null else baos.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("US-ASCII")
    }

    private fun readExactBytes(inp: BufferedInputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = inp.read(buf, off, count - off)
            if (n < 0) break
            off += n
        }
        return if (off == count) buf else buf.copyOf(off)
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        return q.split("&").mapNotNull { pair ->
            val i = pair.indexOf('=')
            if (i <= 0) null else pair.substring(0, i) to pair.substring(i + 1)
        }.toMap()
    }
}

class McpStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == McpServerService.ACTION_STOP_MCP) {
            val cfg = McpSyncBus.loadOrCreateConfig(context)
            McpSyncBus.saveConfig(context, cfg.copy(enabled = false))
            context.stopService(Intent(context, McpServerService::class.java))
        }
    }
}

/** Foreground Service hosting SeeLUT's local MCP Server cleanly for external AI connections. */
class McpServerService : Service() {

    companion object {
        const val ACTION_START_MCP = "com.seelut.app.action.START_MCP"
        const val ACTION_STOP_MCP = "com.seelut.app.action.STOP_MCP"
        private const val CHANNEL_ID = "seelut_mcp_server"
        private const val NOTIF_ID = 7301

        fun start(context: Context) {
            val intent = Intent(context, McpServerService::class.java).apply { action = ACTION_START_MCP }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, McpServerService::class.java))
        }
    }

    private var server: SeeLutMcpHttpServer? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_MCP) {
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        val cfg = McpSyncBus.loadOrCreateConfig(applicationContext)
        val notif = buildNotification(cfg)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        server?.stop()
        server = SeeLutMcpHttpServer(applicationContext, cfg).also { it.start() }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    private fun buildNotification(cfg: McpConfig): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 200,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getBroadcast(
            this, 201,
            Intent(this, McpStopReceiver::class.java).apply { action = ACTION_STOP_MCP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val host = if (cfg.allowLan) "LAN :${cfg.port}" else "127.0.0.1:${cfg.port}"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nodes)
            .setContentTitle("SeeLUT AI MCP Server Active")
            .setContentText("Endpoint: http://$host/mcp (Token Protected)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop MCP", stopIntent)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Local AI MCP Server", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps the local Model Context Protocol server ready for AI assistants."
                }
            )
        }
    }
}
