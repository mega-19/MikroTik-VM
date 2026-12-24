package com.mikrotikvm.app

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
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
 * لصفحة الحالة لو العميل مسجل، ولصفحة الدخول لو مش مسجل — زي راوتر مايكروتك حقيقي.
 * باقي طلبات البوابة بتتعدى (proxy) لسيرفلت الضيف بهوية آي بي العميل نفسه
 * (SNAT مؤقت على منفذ سوكت التعدية) عشان السيرفلت يتعرف على العميل الصح،
 * والعنوان في المتصفح يفضل portal.local أو آي بي البوابة من غير منفذ السيرفلت الداخلي.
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

    /** منفذ سيرفلت الهوتسبوت في الضيف — بيُتعلم من قواعد NAT الضيف (local-dst) لأن الرقم ممكن يختلف بين النسخ/الأقراص المستوردة. */
    @Volatile
    var currentServletPort: Int = 64873

    fun setServletPort(port: Int) {
        if (port in 1000..65535) currentServletPort = port
    }

    @Volatile
    var servletPortConfirmed: Boolean = false
        private set

    /**
     * فحص فعلي لمنفذ السيرفلت: على الأقراص اللي فيها سيرفر هوتسبوت تاني قاعدة local-dst
     * ممكن تشير لمنفذ السيرفر التاني، فبنجرب المنافذ المرشحة ونثبت اللي بيرد بصفحة الدخول (200).
     */
    fun learnServletPortFromProbe() {
        if (servletPortConfirmed) return
        val candidates = listOf(currentServletPort, 64873, 64874, 64875).distinct()
        // الفحص بهوية عميل وهمية من شبكة الهوتسبوت (SNAT زي البروكسي) —
        // السيرفلت مش بيخدم صفحة الدخول لطلبات جاية من آي بي التليفون نفسه (88.1).
        val probeIp = "192.168.215.222"
        for (port in candidates) {
            var snatRule: String? = null
            var sockRef: Socket? = null
            try {
                val sock = Socket()
                sockRef = sock
                sock.bind(InetSocketAddress("192.168.88.1", 0))
                val sport = sock.localPort
                val rule = "-o taplan0 -p tcp -s 192.168.88.1 --sport $sport --dport $port -j SNAT --to-source $probeIp"
                snatRule = rule
                var added = RootShell.runOk("iptables -t nat -A POSTROUTING $rule")
                var tries = 0
                while (!added && tries < 3) {
                    Thread.sleep(120)
                    tries++
                    added = RootShell.runOk("iptables -t nat -A POSTROUTING $rule")
                }
                if (added) {
                    sock.connect(InetSocketAddress("192.168.88.2", port), 2500)
                    sock.soTimeout = 3000
                    val req = "GET /login.html HTTP/1.1\r\nHost: portal.local\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(512)
                    var reads = 0
                    while (reads < 4) {
                        val n = sock.getInputStream().read(chunk)
                        if (n <= 0) break
                        buf.write(chunk, 0, n)
                        reads++
                        if (buf.toString("ISO-8859-1").contains("\r\n")) break
                    }
                    val firstLine = buf.toString("ISO-8859-1").lineSequence().firstOrNull() ?: ""
                    Log.d("PortalServer", "probe port $port -> $firstLine")
                    if (firstLine.contains("200")) {
                        setServletPort(port)
                        servletPortConfirmed = true
                        Log.d("PortalServer", "servlet port learned by probe: $port")
                        return
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { sockRef?.close() }
                snatRule?.let { RootShell.runOk("iptables -t nat -D POSTROUTING $it 2>/dev/null; true") }
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        servletPortConfirmed = false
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
            val header = readHeader(client.getInputStream())
            val lines = header.split("\r\n")
            val first = lines.firstOrNull() ?: ""
            val parts = first.split(" ")
            val method = parts.getOrElse(0) { "GET" }.uppercase()
            val rawPath = if (parts.size >= 2) parts[1] else "/"
            val path = rawPath.substringBefore("?")
            val hostLine = lines.firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            val host = hostLine?.substringAfter(":")?.trim()?.substringBefore(":")?.lowercase()
                ?.ifBlank { "example.com" } ?: "example.com"
            val lenLine = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            val contentLength = lenLine?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
            val body = if (contentLength > 0 && contentLength <= 1048576) {
                readExact(client.getInputStream(), contentLength)
            } else {
                ByteArray(0)
            }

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
            val servlet = "http://192.168.88.2:$currentServletPort"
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
                path.startsWith("/webfig") || path == "/jsproxy" || path.startsWith("/rest/") -> {
                    // الويبفيج من عنوان البوابة نفسه (portal.local/webfig): بيعدي لخدمة www في الضيف (بورت 80)
                    // عشان العميل مش محتاج يوصل لعنوان الضيف الداخلي 192.168.88.2 (ممكن يضيع في راوت تاني).
                    val base = if (host == "192.168.215.235") "http://192.168.215.235" else "http://portal.local"
                    if (auth) {
                        // جلسة الويبفيج مربوطة باتصال العميل (IP+port): بنثبت منفذ المصدر لطلبات الـAPI
                        val isApi = path == "/jsproxy" || path.startsWith("/rest/")
                        if (!proxy(client, clientIp, method, rawPath, lines, body, destPort = 80, fixedSport = if (isApi) fixedSportFor(clientIp) else null)) {
                            respond(302, "Found", "http://192.168.88.2$rawPath")
                        }
                    } else {
                        val dst = URLEncoder.encode("$base$rawPath", "UTF-8")
                        respond(302, "Found", "$base/login?dst=$dst")
                    }
                }
                path == "/" || path == "/index.html" -> {
                    // نفس العنوان اللي العميل كتبه: آي بي البوابة أو الاسم portal.local
                    val base = if (host == "192.168.215.235") "http://192.168.215.235" else "http://portal.local"
                    if (auth) {
                        respond(302, "Found", "$base/status")
                    } else {
                        val dst = URLEncoder.encode("$base/", "UTF-8")
                        respond(302, "Found", "$base/login?dst=$dst")
                    }
                }
                !auth && (path == "/status" || path == "/status.html") -> {
                    val base = if (host == "192.168.215.235") "http://192.168.215.235" else "http://portal.local"
                    val dst = URLEncoder.encode("$base/status", "UTF-8")
                    respond(302, "Found", "$base/login?dst=$dst")
                }
                else -> {
                    if (!proxy(client, clientIp, method, rawPath, lines, body)) toServlet()
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
        }
    }

    /** منفذ مصدر ثابت لكل عميل لطلبات جلسة الويبفيج (jsproxy/rest) — الجلسة مربوطة بـ(IP,port). */
    private fun fixedSportFor(ip: String): Int {
        var h = 0
        for (c in ip) h = h * 31 + c.code
        return 40000 + (h and 0x3FFF)
    }

    /**
     * تعدية الطلب لسيرفلت الضيف بهوية العميل: سوكت مرتبط بآي بي التليفون على TAP ومنفذ معلوم،
     * وقاعدة SNAT مؤقتة على نفس المنفذ بتغيّر المصدر لآي بي العميل قبل الخروج للضيف.
     * كده السيرفلت بيتعرف على العميل الصح، ورد العميل نفسه مش بيتأثر (مفيش عنوان محلي مضاف).
     * بيرجع false في أي فشل (والنداء بيبدل لتحويل مباشر).
     */
    private fun proxy(
        client: Socket,
        clientIp: String,
        method: String,
        rawPath: String,
        headerLines: List<String>,
        body: ByteArray,
        destPort: Int? = null,
        fixedSport: Int? = null,
    ): Boolean {
        if (clientIp.isBlank() || clientIp.contains(":")) return false
        var stage = "bind"
        var snatRule: String? = null
        var upstream: Socket? = null
        return try {
            val up = Socket()
            upstream = up
            if (fixedSport != null) {
                try {
                    up.bind(InetSocketAddress("192.168.88.1", fixedSport))
                } catch (_: Exception) {
                    up.bind(InetSocketAddress("192.168.88.1", 0))
                }
            } else {
                up.bind(InetSocketAddress("192.168.88.1", 0))
            }
            val sport = up.localPort
            val port = destPort ?: currentServletPort
            val rule = "-o taplan0 -p tcp -s 192.168.88.1 --sport $sport --dport $port -j SNAT --to-source $clientIp"
            snatRule = rule
            var snatOk = RootShell.runOk("iptables -t nat -A POSTROUTING $rule")
            var snatTries = 0
            while (!snatOk && snatTries < 3) {
                Thread.sleep(120)
                snatTries++
                snatOk = RootShell.runOk("iptables -t nat -A POSTROUTING $rule")
            }
            if (!snatOk) {
                Log.e("PortalServer", "proxy fail[snat]: $method $rawPath ip=$clientIp")
                return false
            }
            stage = "connect"
            up.connect(InetSocketAddress("192.168.88.2", port), 3000)
            up.soTimeout = 5000
            stage = "connect"
            val req = StringBuilder("$method $rawPath HTTP/1.1\r\n")
            for (line in headerLines.drop(1)) {
                if (line.isBlank()) continue
                val name = line.substringBefore(":").trim().lowercase()
                if (name.isEmpty() || name == "connection" || name == "content-length") continue
                req.append(line).append("\r\n")
            }
            req.append("Content-Length: ${body.size}\r\n")
            req.append("Connection: close\r\n\r\n")
            val upOut = up.getOutputStream()
            upOut.write(req.toString().toByteArray(Charsets.ISO_8859_1))
            if (body.isNotEmpty()) upOut.write(body)
            upOut.flush()

            stage = "readHeader"
            val upIn = up.getInputStream()
            val respHeader = readHeader(upIn)
            Log.d("PortalServer", "proxy header: ${respHeader.lineSequence().firstOrNull()}")
            stage = "readBody"
            val respLines = respHeader.split("\r\n")
            val statusLine = respLines.firstOrNull()?.ifBlank { "HTTP/1.1 502 Bad Gateway" }
                ?: "HTTP/1.1 502 Bad Gateway"
            var respBody = readBody(upIn, respLines)
            val pathOnly = rawPath.substringBefore("?")
            if (pathOnly == "/status" || pathOnly == "/status.html") {
                respBody = rewriteStatusIp(respBody, clientIp)
            }
            val resp = StringBuilder("$statusLine\r\n")
            for (line in respLines.drop(1)) {
                val name = line.substringBefore(":").trim().lowercase()
                if (name.isEmpty() || name == "connection" || name == "content-length" ||
                    name == "transfer-encoding"
                ) continue
                resp.append(line).append("\r\n")
            }
            resp.append("Content-Length: ${respBody.size}\r\n")
            resp.append("Connection: close\r\n\r\n")
            stage = "writeClient"
            val out = client.getOutputStream()
            out.write(resp.toString().toByteArray(Charsets.ISO_8859_1))
            out.write(respBody)
            out.flush()
            Log.d("PortalServer", "proxy ok: $method $rawPath -> $statusLine body=${respBody.size}")
            true
        } catch (e: Exception) {
            Log.e("PortalServer", "proxy fail[$stage]: $method $rawPath ip=$clientIp ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            runCatching { upstream?.close() }
            snatRule?.let { RootShell.runOk("iptables -t nat -D POSTROUTING $it 2>/dev/null; true") }
        }
    }

    /**
     * الضيف بيعرض في صفحة الحالة آي بي الجلسة المسجل عنده، وده ممكن يتأخر عن آي بي العميل
     * الحالي لو الآي بي اتغير بعد الدخول. بنعرض آي بي العميل الحالي (مصدر الطلب نفسه).
     */
    private fun rewriteStatusIp(body: ByteArray, ip: String): ByteArray {
        val text = String(body, Charsets.ISO_8859_1)
        val regex = Regex("(?i)(<td>\\s*IP address\\s*</td>\\s*<td>)[^<]*(</td>)")
        val replaced = regex.replace(text) { "${it.groupValues[1]}$ip${it.groupValues[2]}" }
        return if (replaced == text) body else replaced.toByteArray(Charsets.ISO_8859_1)
    }

    private fun readBody(input: InputStream, respLines: List<String>): ByteArray {
        val te = respLines.firstOrNull { it.startsWith("Transfer-Encoding:", ignoreCase = true) }
        if (te != null && te.contains("chunked", ignoreCase = true)) return readChunked(input)
        val cl = respLines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()?.toIntOrNull()
        if (cl != null && cl >= 0) return readExact(input, cl)
        val buf = ByteArrayOutputStream()
        val tmp = ByteArray(4096)
        while (true) {
            val read = input.read(tmp)
            if (read < 0) break
            buf.write(tmp, 0, read)
            if (buf.size() > 4194304) break
        }
        return buf.toByteArray()
    }

    private fun readChunked(input: InputStream): ByteArray {
        val buf = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLineRaw(input).trim().substringBefore(";")
            val size = sizeLine.toIntOrNull(16) ?: break
            if (size <= 0) {
                while (true) {
                    val trailer = readLineRaw(input)
                    if (trailer.isEmpty()) break
                }
                break
            }
            buf.write(readExact(input, size))
            readLineRaw(input) // CRLF بعد كل قطعة
            if (buf.size() > 4194304) break
        }
        return buf.toByteArray()
    }

    private fun readLineRaw(input: InputStream): String {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) break
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
        }
        return String(buf.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArrayOutputStream()
        val tmp = ByteArray(4096)
        var left = count
        while (left > 0) {
            val read = input.read(tmp, 0, minOf(tmp.size, left))
            if (read < 0) break
            buf.write(tmp, 0, read)
            left -= read
        }
        return buf.toByteArray()
    }

    private fun readHeader(input: InputStream): String {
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
