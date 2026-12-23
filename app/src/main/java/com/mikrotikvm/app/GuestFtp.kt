package com.mikrotikvm.app

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * عميل FTP بسيط لرفع ملفات صفحة دخول الهوتسبوت المخصصة لمجلد على قرص المايكروتك.
 * المسار الافتراضي "hotspot" ما بيتمسحش أبدًا — القوالب المخصصة بتروح مجلدات منفصلة (hs-<slot>)
 * والرجوع للأصلي معناه توجيه البروفايل للمجلد الافتراضي تاني.
 */
object GuestFtp {
    private class FtpSession(
        private val host: String,
        port: Int,
        user: String,
        pass: String,
        private val bindIp: String,
        private val activeIp: String,
    ) : AutoCloseable {
        private val socket = Socket()
        private val reader: BufferedReader
        private val writer: java.io.BufferedWriter

        init {
            socket.connect(InetSocketAddress(host, port), 10_000)
            socket.soTimeout = 20_000
            reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.US_ASCII))
            writer = java.io.BufferedWriter(java.io.OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII))
            val greeting = readReply()
            if (greeting.code !in 200..299) throw IllegalStateException("FTP greeting: $greeting")
            val u = cmd("USER $user")
            if (u.code !in 200..399) throw IllegalStateException("FTP USER: ${u.lines}")
            val p = cmd("PASS $pass")
            if (p.code !in 200..299) throw IllegalStateException("FTP PASS: ${p.lines}")
            cmd("TYPE I")
        }

        override fun close() {
            runCatching { cmd("QUIT") }
            runCatching { socket.close() }
        }

        data class Reply(val code: Int, val lines: List<String>)

        fun readReply(): Reply {
            val lines = mutableListOf<String>()
            while (true) {
                val line = reader.readLine() ?: throw java.io.EOFException("FTP closed")
                lines.add(line)
                if (line.length >= 4 && line[3] == ' ' && line.take(3).toIntOrNull() != null) {
                    return Reply(line.take(3).toInt(), lines)
                }
                if (line.length < 4) return Reply(-1, lines)
            }
        }

        fun cmd(command: String): Reply {
            writer.write(command + "\r\n")
            writer.flush()
            return readReply()
        }

        fun mkdir(name: String): Reply = cmd("MKD $name")

        fun cwd(name: String): Reply = cmd("CWD $name")

        fun delete(name: String): Reply = cmd("DELE $name")

        // سيرفر FTP المايكروتك بيرد في PASV بعنوان كارت الـ WAN جوه المحاكي (غير قابل للوصول من الموبايل)،
        // فالأساسي نمط Active: الموبايل بيفتح منفذ استقبال على عنوان الـ TAP والضيف بيتصل بيه.
        // ولو PORT فشل بنرجع لـ PASV مع تجاهل العنوان المعلن والاتصال بنفس عنوان التحكم.
        private fun listenActive(): ServerSocket {
            val server = ServerSocket()
            server.bind(InetSocketAddress(InetAddress.getByName(bindIp), 0))
            server.soTimeout = 20_000
            val p = server.localPort
            val ip = activeIp.replace(".", ",")
            val reply = cmd("PORT $ip,${p / 256},${p % 256}")
            if (reply.code !in 200..299) {
                server.close()
                throw IllegalStateException("FTP PORT: ${reply.lines}")
            }
            return server
        }

        private fun openPassive(): Socket {
            val reply = cmd("PASV")
            val match = Regex("""\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)""").find(reply.lines.joinToString(" "))
                ?: throw IllegalStateException("PASV failed: ${reply.lines}")
            val g = match.groupValues
            val port = g[5].toInt() * 256 + g[6].toInt()
            val data = Socket()
            data.connect(InetSocketAddress(host, port), 10_000)
            data.soTimeout = 20_000
            return data
        }

        private fun acceptFrom(server: ServerSocket): Socket {
            val ds = server.accept()
            ds.soTimeout = 20_000
            return ds
        }

        fun listNames(): List<String> {
            var server: ServerSocket? = null
            try {
                val dataSocket: Socket = try {
                    server = listenActive()
                    val reply = cmd("NLST")
                    if (reply.code !in 100..299) {
                        server?.close()
                        return emptyList()
                    }
                    acceptFrom(server!!)
                } catch (e: Exception) {
                    server?.close()
                    server = null
                    val ds = openPassive()
                    val reply = cmd("NLST")
                    if (reply.code !in 100..299) {
                        ds.close()
                        return emptyList()
                    }
                    ds
                }
                val text = dataSocket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
                dataSocket.close()
                readReply() // 226
                return text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(".") }
            } finally {
                server?.close()
            }
        }

        fun store(name: String, file: File) {
            var server: ServerSocket? = null
            try {
                val dataSocket: Socket = try {
                    server = listenActive()
                    val reply = cmd("STOR $name")
                    if (reply.code !in 100..299) {
                        throw IllegalStateException("STOR $name failed: ${reply.lines}")
                    }
                    acceptFrom(server)
                } catch (e: Exception) {
                    if (e.message?.startsWith("STOR") == true) throw e
                    server?.close()
                    server = null
                    val ds = openPassive()
                    val reply = cmd("STOR $name")
                    if (reply.code !in 100..299) {
                        ds.close()
                        throw IllegalStateException("STOR $name failed: ${reply.lines}")
                    }
                    ds
                }
                file.inputStream().use { inp -> dataSocket.getOutputStream().use { out -> inp.copyTo(out) } }
                dataSocket.close()
                val done = readReply()
                if (done.code !in 200..299) throw IllegalStateException("STOR $name done failed: ${done.lines}")
            } finally {
                server?.close()
            }
        }
    }

    /** بيرفع ملفات مجلد كامل لمجلد على المايكروتك (بينضّف المجلد الأول). */
    fun uploadDir(
        host: String = "127.0.0.1",
        port: Int = 2121,
        user: String = "admin",
        pass: String,
        remoteDir: String,
        files: List<File>,
    ) {
        // التحكم عن طريق تحويل SLIRP المحلي (زي الـ API): خدمات الإدارة مش مربوطة على كارت الـ LAN جوه الضيف.
        // البيانات بنمط Active: الضيف بيتصل بالموبايل على عنوان المضيف بتاع SLIRP (10.0.2.2).
        FtpSession(host, port, user, pass, bindIp = "0.0.0.0", activeIp = "10.0.2.2").use { ftp ->
            ftp.mkdir(remoteDir)
            val cwd = ftp.cwd(remoteDir)
            if (cwd.code !in 200..299) throw IllegalStateException("CWD $remoteDir failed: ${cwd.lines}")
            for (name in ftp.listNames()) {
                ftp.delete(name)
            }
            for (file in files) {
                ftp.store(file.name, file)
            }
        }
    }
}
