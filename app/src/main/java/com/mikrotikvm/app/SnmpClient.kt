package com.mikrotikvm.app

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress

/**
 * عميل SNMPv2c أقل ما يمكن: بيقرأ ifDescr وifInOctets/ifOutOctets من المايكروتك.
 * نسخ RouterOS القديمة (4.x) ما بترجعش عدادات في رد الـ API العادي، فالسرعات بتتاخد من هنا.
 * الاتصال بيمر بتحويل SLIRP المحلي udp 1616 -> الضيف 161 زي باقي خدمات الإدارة.
 */
object SnmpClient {
    private var reqId = 0

    fun fetchCounters(
        host: String = "127.0.0.1",
        port: Int = 1616,
        community: String = "public",
        timeoutMs: Int = 2500,
    ): Map<String, Pair<Long, Long>> {
        return try {
            val names = LinkedHashMap<Int, String>()
            var oid = intArrayOf(1, 3, 6, 1, 2, 1, 2, 2, 1, 2)
            var steps = 0
            while (steps < 24) {
                steps++
                val res = request(host, port, community, timeoutMs, 0xA1, listOf(oid)) ?: break
                val (nextOid, value) = res.firstOrNull() ?: break
                if (!isPrefix(intArrayOf(1, 3, 6, 1, 2, 1, 2, 2, 1, 2), nextOid)) break
                val name = value as? String ?: break
                names[nextOid.last()] = name
                oid = nextOid
            }
            if (names.isEmpty()) return emptyMap()
            val out = mutableMapOf<String, Pair<Long, Long>>()
            for ((idx, name) in names) {
                val inOid = intArrayOf(1, 3, 6, 1, 2, 1, 2, 2, 1, 10, idx)
                val outOid = intArrayOf(1, 3, 6, 1, 2, 1, 2, 2, 1, 16, idx)
                val res = request(host, port, community, timeoutMs, 0xA0, listOf(inOid, outOid)) ?: continue
                var rx = 0L
                var tx = 0L
                for ((o, v) in res) {
                    when {
                        o.contentEquals(inOid) -> rx = (v as? Long) ?: 0L
                        o.contentEquals(outOid) -> tx = (v as? Long) ?: 0L
                    }
                }
                out[name] = rx to tx
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun isPrefix(prefix: IntArray, oid: IntArray): Boolean {
        if (oid.size <= prefix.size) return false
        for (i in prefix.indices) if (oid[i] != prefix[i]) return false
        return true
    }

    private fun request(
        host: String,
        port: Int,
        community: String,
        timeoutMs: Int,
        pduType: Int,
        oids: List<IntArray>,
    ): List<Pair<IntArray, Any?>>? {
        val socket = DatagramSocket()
        try {
            socket.soTimeout = timeoutMs
            reqId++
            val packet = buildPacket(community, pduType, reqId, oids)
            val sendPacket = DatagramPacket(packet, packet.size, InetSocketAddress(host, port))
            socket.send(sendPacket)
            val buf = ByteArray(65536)
            val recvPacket = DatagramPacket(buf, buf.size)
            socket.receive(recvPacket)
            val data = recvPacket.data.copyOf(recvPacket.length)
            return parseResponse(data)
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun buildPacket(community: String, pduType: Int, req: Int, oids: List<IntArray>): ByteArray {
        var vbs = byteArrayOf()
        for (oid in oids) {
            vbs += tlv(0x30, tlv(0x06, encOid(oid)) + tlv(0x05, byteArrayOf()))
        }
        val pduBody = encInt(req) + encInt(0) + encInt(0) + tlv(0x30, vbs)
        val pdu = tlv(pduType, pduBody)
        val communityBytes = community.toByteArray(Charsets.US_ASCII)
        return tlv(0x30, encInt(1) + tlv(0x04, communityBytes) + pdu)
    }

    private fun parseResponse(data: ByteArray): List<Pair<IntArray, Any?>> {
        val outer = readTlv(data, 0) ?: return emptyList()
        var pos = 0
        val content = outer.content
        // version, community, pdu
        val v = readTlv(content, pos) ?: return emptyList(); pos = v.next
        val c = readTlv(content, pos) ?: return emptyList(); pos = c.next
        val pdu = readTlv(content, pos) ?: return emptyList()
        var p = 0
        val pduContent = pdu.content
        repeat(3) {
            val t = readTlv(pduContent, p) ?: return emptyList()
            p = t.next
        }
        val vbList = readTlv(pduContent, p) ?: return emptyList()
        val out = mutableListOf<Pair<IntArray, Any?>>()
        var q = 0
        while (q < vbList.content.size) {
            val vb = readTlv(vbList.content, q) ?: break
            q = vb.next
            val oidTlv = readTlv(vb.content, 0) ?: continue
            val valTlv = readTlv(vb.content, oidTlv.next) ?: continue
            val oid = decOid(oidTlv.content)
            val value: Any? = when (valTlv.tag) {
                0x04 -> String(valTlv.content, Charsets.US_ASCII)
                0x02, 0x41, 0x42, 0x43 -> {
                    var n = 0L
                    for (b in valTlv.content) n = (n shl 8) or (b.toLong() and 0xFF)
                    n
                }
                0x06 -> decOid(valTlv.content).joinToString(".")
                0x05 -> null
                else -> valTlv.content.joinToString("") { "%02x".format(it) }
            }
            out.add(oid to value)
        }
        return out
    }

    private data class Tlv(val tag: Int, val content: ByteArray, val next: Int)

    private fun readTlv(data: ByteArray, pos: Int): Tlv? {
        if (pos + 2 > data.size) return null
        val tag = data[pos].toInt() and 0xFF
        var p = pos + 1
        var len = data[p].toInt() and 0xFF
        p++
        if (len and 0x80 != 0) {
            val nBytes = len and 0x7F
            if (nBytes == 0 || p + nBytes > data.size) return null
            len = 0
            for (i in 0 until nBytes) {
                len = (len shl 8) or (data[p].toInt() and 0xFF)
                p++
            }
        }
        if (p + len > data.size) return null
        return Tlv(tag, data.copyOfRange(p, p + len), p + len)
    }

    private fun encLen(n: Int): ByteArray {
        if (n < 128) return byteArrayOf(n.toByte())
        var tmp = n
        val bytes = mutableListOf<Byte>()
        while (tmp > 0) {
            bytes.add(0, (tmp and 0xFF).toByte())
            tmp = tmp shr 8
        }
        return byteArrayOf((0x80 or bytes.size).toByte()) + bytes.toByteArray()
    }

    private fun tlv(tag: Int, content: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + encLen(content.size) + content

    private fun encInt(v: Int): ByteArray {
        var tmp = v
        val bytes = mutableListOf<Byte>()
        if (tmp == 0) {
            bytes.add(0)
        } else {
            while (tmp != 0) {
                bytes.add(0, (tmp and 0xFF).toByte())
                tmp = tmp ushr 8
            }
            if (bytes[0].toInt() and 0x80 != 0) bytes.add(0, 0)
        }
        return tlv(0x02, bytes.toByteArray())
    }

    private fun encOid(arcs: IntArray): ByteArray {
        val out = mutableListOf<Byte>()
        out.add((40 * arcs[0] + arcs[1]).toByte())
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            if (v == 0) {
                out.add(0)
                continue
            }
            val parts = mutableListOf<Byte>()
            while (v > 0) {
                parts.add(0, (v and 0x7F).toByte())
                v = v shr 7
            }
            for (j in parts.indices) {
                val b = parts[j].toInt() and 0xFF
                out.add((if (j < parts.size - 1) b or 0x80 else b).toByte())
            }
        }
        return out.toByteArray()
    }

    private fun decOid(data: ByteArray): IntArray {
        if (data.isEmpty()) return intArrayOf()
        val arcs = mutableListOf<Int>()
        val first = data[0].toInt() and 0xFF
        arcs.add(first / 40)
        arcs.add(first % 40)
        var valAcc = 0
        for (i in 1 until data.size) {
            val b = data[i].toInt() and 0xFF
            valAcc = (valAcc shl 7) or (b and 0x7F)
            if (b and 0x80 == 0) {
                arcs.add(valAcc)
                valAcc = 0
            }
        }
        return arcs.toIntArray()
    }
}
