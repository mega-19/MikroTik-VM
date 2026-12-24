package com.mikrotikvm.app

import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder

/**
 * خادم تحويل بوابة الهوتسبوت على الموبايل (منفذ 8080 المحلي).
 * سيرفلت RouterOS بيرد على طلبات كشف البوابة الخارجية بـ404 + Location،
 * وأندرويد ما بيعتبرش ده بوابة مكتملة فما بتظهرش صفحة الدخول تلقائيًا.
 * الخادم ده بيرد بتحويل 302 سليم لصفحة الدخول لأي طلب HTTP من عميل غير مسجل.
 */
object PortalServer {
    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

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
            val path = if (parts.size >= 2) parts[1] else "/"
            val hostLine = lines.firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            val host = hostLine?.substringAfter(":")?.trim()?.ifBlank { "example.com" } ?: "example.com"
            val dst = "http://$host$path"
            val encoded = URLEncoder.encode(dst, "UTF-8")
            val response = "HTTP/1.1 302 Found\r\n" +
                "Location: http://portal.local/login?dst=$encoded\r\n" +
                "Content-Length: 0\r\n" +
                "Connection: close\r\n\r\n"
            val out = client.getOutputStream()
            out.write(response.toByteArray(Charsets.US_ASCII))
            out.flush()
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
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
