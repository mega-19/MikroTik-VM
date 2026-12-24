package com.mikrotikvm.app

import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder

/**
 * خادم تحويل بوابة الهوتسبوت على الموبايل (منفذ 18080 المحلي).
 * سيرفلت RouterOS بيرد على طلبات كشف البوابة الخارجية بـ404 + Location،
 * وأندرويد ما بيعتبرش ده بوابة مكتملة فما بتظهرش صفحة الدخول تلقائيًا.
 * الخادم ده بيرد بتحويل 302 سليم لصفحة الدخول لأي طلب HTTP من عميل غير مسجل.
 *
 * طلبات عنوان البوابة نفسه (portal.local أو آي بي البوابة) بتعدي عليه برضه:
 * الصفحة الرئيسية "/" السيرفلت بيرد عليها بـ404 في الحالتين، فالخادم بيحوّلها
 * لصفحة الحالة لو العميل مسجل، ولصفحة الدخول لو مش مسجل. باقي المسارات بتتحول
 * لعنوان السيرفلت المباشر في الضيف (302 لـGET و307 لغيره عشان البوست يفضل زي ما هو).
 */
object PortalServer {
    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var authenticatedIps: Set<String> = emptySet()

    fun setAuthenticatedIps(ips: Set<String>) {
        authenticatedIps = ips
    }

    fun start() {
        if (running) return
        running = true
        Thread {
            try {
                val ss = ServerSocket(18080)
                serverSocket = ss
                while (running) {
                    try {
                        val client = ss.accept()
                        Thread { handle(client) }.start()
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 3000
            val header = readHeader(client)
            val lines = header.split("\r\n")
            val first = lines.firstOrNull() ?: ""
            val parts = first.split(" ")
            val method = parts.getOrElse(0) { "GET" }.uppercase()
            val rawPath = if (parts.size >= 2) parts[1] else "/"
            val path = rawPath.substringBefore("?")
            val query = rawPath.substringAfter("?", "")
            val hostLine = lines.firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            val host = hostLine?.substringAfter(":")?.trim()?.substringBefore(":")?.lowercase()
                ?.ifBlank { "example.com" } ?: "example.com"
            // تجاهل جسم الطلب (POST) عشان إقفال الوصلة يبقى نضيف؛ إعادة التوجيه 307
            // بتخلي المتصفح يبعت الجسم تاني زي ما هو لعنوان السيرفلت.
            val lenLine = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            val contentLength = lenLine?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
            if (contentLength > 0) discard(client, contentLength)

            val out = client.getOutputStream()
            fun respond(code: Int, reason: String, location: String) {
                val response = "HTTP/1.1 $code $reason\r\n" +
                    "Location: $location\r\n" +
                    "Content-Length: 0\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(response.toByteArray(Charsets.US_ASCII))
                out.flush()
            }

            val clientIp = client.inetAddress?.hostAddress ?: ""
            val auth = clientIp in authenticatedIps
            val isPortal = host == "portal.local" || host == "192.168.215.235"
            val servlet = "http://192.168.88.2:64873"
            fun toServlet() {
                if (method == "GET" || method == "HEAD") respond(302, "Found", servlet + rawPath)
                else respond(307, "Temporary Redirect", servlet + rawPath)
            }

            when {
                !isPortal -> {
                    // طلب خارجي من عميل غير مسجل (كشف بوابة أندرويد): لصفحة الدخول مع الوجهة الأصلية
                    val dst = URLEncoder.encode("http://$host$rawPath", "UTF-8")
                    respond(302, "Found", "http://portal.local/login?dst=$dst")
                }
                auth -> when (path) {
                    "/", "/index.html", "/login", "/login.html" ->
                        respond(302, "Found", "http://portal.local/status")
                    else -> toServlet()
                }
                else -> when (path) {
                    "/", "/index.html" -> {
                        val dst = URLEncoder.encode("http://portal.local/", "UTF-8")
                        respond(302, "Found", "http://portal.local/login?dst=$dst")
                    }
                    "/status", "/status.html" -> {
                        val dst = URLEncoder.encode("http://portal.local/status", "UTF-8")
                        respond(302, "Found", "http://portal.local/login?dst=$dst")
                    }
                    "/login", "/login.html" -> {
                        if (method == "POST") {
                            respond(307, "Temporary Redirect", "$servlet/login")
                        } else {
                            respond(302, "Found", "$servlet/login" + if (query.isNotEmpty()) "?$query" else "")
                        }
                    }
                    else -> toServlet()
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
        }
    }

    private fun discard(client: Socket, count: Int) {
        try {
            val input = client.getInputStream()
            val buf = ByteArray(4096)
            var left = count
            while (left > 0) {
                val read = input.read(buf, 0, minOf(buf.size, left))
                if (read < 0) break
                left -= read
            }
        } catch (_: Exception) {
        }
    }

    private fun readHeader(client: Socket): String {
        val input = client.getInputStream()
        val buf = ByteArrayOutputStream()
        var matched = 0
        val cr = '\r'.code
        val lf = '\n'.code
        while (buf.size() < 16384) {
            val b = input.read()
            if (b < 0) break
            buf.write(b)
            matched = when {
                matched == 0 && b == cr -> 1
                matched == 1 && b == lf -> 2
                matched == 2 && b == cr -> 3
                matched == 3 && b == lf -> 4
                b == cr -> 1
                b == lf -> 2
                else -> 0
            }
            if (matched == 4) break
        }
        return String(buf.toByteArray(), Charsets.ISO_8859_1)
    }
}
