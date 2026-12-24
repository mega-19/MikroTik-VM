package com.mikrotikvm.app

import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

/**
 * عميل MikroTik API (بورت 8728) — تسجيل دخول قديم (legacy) شغال على RouterOS 5.20:
 *   1) ابعت /login + =name=<user> فيرجع =ret=<challenge>
 *   2) الرد: /login + =name=<user> + =response=00 + MD5(0x00 + password + challengeBytes)
 * الصيغة دي اتأكدت عمليًا على 5.20 (غيرها بيرجع cannot log in).
 */
class MikroApi(
    private val host: String = "127.0.0.1",
    private val port: Int = 8728,
    private val user: String = "admin",
    private val password: String = "",
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) : AutoCloseable {
    private var socket = Socket()
    private lateinit var input: InputStream

    init {
        socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
        socket.soTimeout = readTimeoutMs
        input = socket.getInputStream()
    }

    override fun close() {
        runCatching { socket.close() }
    }

    private fun sendWords(words: List<String>) {
        val out = socket.getOutputStream()
        for (word in words) {
            val b = word.toByteArray(Charsets.UTF_8)
            when {
                b.size < 128 -> out.write(b.size)
                b.size < 16384 -> {
                    out.write(0x80 or (b.size shr 8)); out.write(b.size and 0xFF)
                }
                else -> {
                    out.write(0xC0 or (b.size shr 16)); out.write((b.size shr 8) and 0xFF); out.write(b.size and 0xFF)
                }
            }
            out.write(b)
        }
        out.write(0)
        out.flush()
    }

    private fun readN(n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val read = input.read(buf, off, n - off)
            if (read < 0) throw java.io.EOFException("connection closed")
            off += read
        }
        return buf
    }

    private fun readWord(): String? {
        val first = readN(1)[0].toInt() and 0xFF
        val length = when {
            first < 0x80 -> first
            first < 0xC0 -> ((first and 0x3F) shl 8) or (readN(1)[0].toInt() and 0xFF)
            first < 0xE0 -> {
                val r = readN(2)
                ((first and 0x1F) shl 16) or ((r[0].toInt() and 0xFF) shl 8) or (r[1].toInt() and 0xFF)
            }
            first == 0xF0 -> {
                val r = readN(3)
                ((r[0].toInt() and 0xFF) shl 16) or ((r[1].toInt() and 0xFF) shl 8) or (r[2].toInt() and 0xFF)
            }
            else -> return null
        }
        if (length == 0) return ""
        return String(readN(length), Charsets.UTF_8)
    }

    /** يقرأ جملة واحدة (لحد الكلمة الفاضية). */
    private fun readSentence(): List<String> {
        val words = mutableListOf<String>()
        while (true) {
            val w = readWord() ?: continue
            if (w.isEmpty()) return words
            words.add(w)
        }
    }

    /**
     * فحص جاهزية: يكفي إن السيرفر يرد على خطوة الدخول الأولى (challenge أو حتى trap)
     * عشان نعرف إن خدمة الـ API قامت — من غير ما يعتمد على صحة الباسورد.
     */
    fun probe(): Boolean {
        return try {
            sendWords(listOf("/login", "=name=$user"))
            readSentence().isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun login() {
        try {
            legacyLogin()
        } catch (e: Exception) {
            // كلمات السر المتعملة بالطريقة الحديثة (RouterOS 6.43+) الـ MD5 القديم مش بيتحقق منها —
            // بنعيد الاتصال وبنجرب الدخول الصريح (name+password) زي الطريقة الجديدة.
            runCatching { socket.close() }
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            input = socket.getInputStream()
            sendWords(listOf("/login", "=name=$user", "=password=$password"))
            val resp = readSentence()
            if (resp.firstOrNull() != "!done") {
                throw IllegalStateException("login failed: $resp (legacy: ${e.message})")
            }
        }
    }

    private fun legacyLogin() {
        sendWords(listOf("/login", "=name=$user"))
        val first = readSentence()
        val ret = first.firstOrNull { it.startsWith("=ret=") }?.removePrefix("=ret=")
        if (ret == null) {
            if (first.firstOrNull() == "!done") return
            throw IllegalStateException("login failed: $first")
        }
        val challenge = hexToBytes(ret)
        val md = MessageDigest.getInstance("MD5")
        md.update(byteArrayOf(0))
        md.update(password.toByteArray(Charsets.UTF_8))
        md.update(challenge)
        val response = "00" + md.digest().joinToString("") { "%02x".format(it) }
        sendWords(listOf("/login", "=name=$user", "=response=$response"))
        val second = readSentence()
        if (second.firstOrNull() != "!done") {
            throw IllegalStateException("login failed: $second")
        }
    }

    /**
     * ينفّذ أمر ويرجع صفوف !re كخرائط (key->value).
     * بيرمي استثناء برسالة السيرفر لو حصل !trap/!fatal.
     */
    fun command(vararg words: String): List<Map<String, String>> {
        sendWords(words.toList())
        val rows = mutableListOf<Map<String, String>>()
        var trapMessage: String? = null
        while (true) {
            val sentence = readSentence()
            when (sentence.firstOrNull()) {
                "!re" -> {
                    val row = mutableMapOf<String, String>()
                    for (w in sentence.drop(1)) {
                        if (w.startsWith("=")) {
                            val eq = w.indexOf('=', 1)
                            if (eq > 1) row[w.substring(1, eq)] = w.substring(eq + 1)
                        }
                    }
                    rows.add(row)
                }
                "!trap" -> {
                    trapMessage = sentence.firstOrNull { it.startsWith("=message=") }?.removePrefix("=message=")
                        ?: sentence.joinToString(" ")
                }
                "!done" -> {
                    if (trapMessage != null) throw IllegalStateException(trapMessage)
                    return rows
                }
                "!fatal" -> throw IllegalStateException(sentence.joinToString(" "))
                else -> {
                    // جمل وسطية (events) تتجاهل
                }
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i ->
            ((Character.digit(hex[i * 2], 16) shl 4) + Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
}
