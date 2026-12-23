package com.mikrotikvm.app

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

/**
 * عميل FTP بسيط لرفع ملفات صفحة دخول الهوتسبوت المخصصة لمجلد على قرص المايكروتك.
 * المسار الافتراضي "hotspot" ما بيتمسحش أبدًا — القوالب المخصصة بتروح مجلدات منفصلة (hs-<slot>)
 * والرجوع للأصلي معناه توجيه البروفايل للمجلد الافتراضي تاني.
 */
object GuestFtp {
    private class FtpSession(host: String, port: Int, user: String, pass: String) : AutoCloseable {
        private val socket = Socket()
        private val reader: BufferedReader
        private val writer = java.io.BufferedWriter(java.io.OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII))

        init {
            socket.connect(InetSocketAddress(host, port), 10_000)
            socket.soTimeout = 20_000
            reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.US_ASCII))
            val greeting = readReply()
            if (greeting.code !in 200..299) throw IllegalStateException("FTP greeting: $greeting")
            cmd("USER $user")
            cmd("PASS $pass")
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

        fun listNames(): List<String> {
            val (dataSocket, _) = openData()
            val reply = cmd("NLST")
            if (reply.code !in 100..299) {
                dataSocket.close()
                return emptyList()
            }
            val text = dataSocket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
            dataSocket.close()
            readReply() // 226
            return text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(".") }
        }

        private fun openData(): Pair<Socket, Int> {
            val reply = cmd("PASV")
            val match = Regex("""\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)""").find(reply.lines.joinToString(" "))
                ?: throw IllegalStateException("PASV failed: ${reply.lines}")
            val g = match.groupValues
            val host = "${g[1]}.${g[2]}.${g[3]}.${g[4]}"
            val port = g[5].toInt() * 256 + g[6].toInt()
            val data = Socket()
            data.connect(InetSocketAddress(host, port), 10_000)
            data.soTimeout = 20_000
            return data to port
        }

        fun store(name: String, file: File) {
            val (dataSocket, _) = openData()
            val reply = cmd("STOR $name")
            if (reply.code !in 100..299) {
                dataSocket.close()
                throw IllegalStateException("STOR $name failed: ${reply.lines}")
            }
            file.inputStream().use { inp -> dataSocket.getOutputStream().use { out -> inp.copyTo(out) } }
            dataSocket.close()
            val done = readReply()
            if (done.code !in 200..299) throw IllegalStateException("STOR $name done failed: ${done.lines}")
        }
    }

    /** بيرفع ملفات مجلد كامل لمجلد على المايكروتك (بينضّف المجلد الأول). */
    fun uploadDir(
        host: String = "192.168.88.2",
        port: Int = 21,
        user: String = "admin",
        pass: String,
        remoteDir: String,
        files: List<File>,
    ) {
        FtpSession(host, port, user, pass).use { ftp ->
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
