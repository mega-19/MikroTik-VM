package com.mikrotikvm.app

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.atomic.AtomicBoolean

/**
 * مرحّل DHCP (RFC 2131): بيستقبل طلبات العملاء بث على بورت 67 (واجهة الواي فاي)
 * ويحوّلها لخادم DHCP بتاع المايكروتك جوه المحاكي مع تعيين giaddr لعنوان الموبايل على swlan0،
 * ويرجّع العروض والـ ACK بث من جديد. بيحتاج dnsmasq بتاع أندرويد يبقى واقف (VmManager بيقتله وقت التشغيل لو الميزة مفعّلة).
 * فلتر المصدر بيخليه يتعامل مع شبكة الهوتسبوت (192.168.215.0/24) بس.
 */
object DhcpRelay {
    private val running = AtomicBoolean(false)
    private var selector: Selector? = null
    private var clientChannel: DatagramChannel? = null
    private var serverChannel: DatagramChannel? = null
    private var thread: Thread? = null

    @Synchronized
    fun start(
        guestIp: String = "192.168.88.2",
        giaddrIp: String,
    ) {
        if (running.get()) return
        try {
            val sel = Selector.open()
            val clientCh = DatagramChannel.open().apply {
                socket().reuseAddress = true
                socket().broadcast = true
                socket().bind(InetSocketAddress(67))
                configureBlocking(false)
            }
            val serverCh = DatagramChannel.open().apply {
                socket().bind(null)
                configureBlocking(false)
            }
            clientCh.register(sel, SelectionKey.OP_READ, "client")
            serverCh.register(sel, SelectionKey.OP_READ, "server")
            selector = sel
            clientChannel = clientCh
            serverChannel = serverCh
            running.set(true)
            thread = Thread({ loop(sel, clientCh, serverCh, guestIp, giaddrIp) }, "dhcp-relay").apply {
                isDaemon = true; start()
            }
            Log.i("DhcpRelay", "started giaddr=$giaddrIp guest=$guestIp")
        } catch (e: Exception) {
            Log.e("DhcpRelay", "start failed: ${e.message}")
            running.set(false)
            stop()
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        runCatching { selector?.close() }
        runCatching { clientChannel?.close() }
        runCatching { serverChannel?.close() }
        selector = null
        clientChannel = null
        serverChannel = null
        thread = null
    }

    fun isRunning(): Boolean = running.get()

    private fun loop(
        sel: Selector,
        clientCh: DatagramChannel,
        serverCh: DatagramChannel,
        guestIp: String,
        giaddrIp: String,
    ) {
        val giaddr = InetAddress.getByName(giaddrIp).address
        val guestAddr = InetAddress.getByName(guestIp)
        val buf = ByteBuffer.allocate(1500)
        while (running.get()) {
            try {
                if (sel.select(1000) <= 0) continue
                val keys = sel.selectedKeys().toList()
                sel.selectedKeys().clear()
                for (key in keys) {
                    if (!key.isReadable) continue
                    buf.clear()
                    val from = (key.channel() as DatagramChannel).receive(buf) as? InetSocketAddress ?: continue
                    val len = buf.position()
                    if (len < 240) continue
                    val data = ByteArray(len)
                    buf.flip()
                    buf.get(data)
                    when (key.attachment()) {
                        "client" -> {
                            val srcIp = from.address?.hostAddress ?: ""
                            if (!srcIp.startsWith("192.168.215.")) continue
                            if (data[0].toInt() != 1) continue // BOOTREQUEST
                            System.arraycopy(giaddr, 0, data, 24, 4)
                            data[3] = (data[3] + 1).toByte() // hops
                            val out = DatagramPacket(data, data.size, guestAddr, 67)
                            serverCh.socket().send(out)
                        }
                        "server" -> {
                            if (data[0].toInt() != 2) continue // BOOTREPLY
                            val out = DatagramPacket(
                                data, data.size,
                                InetAddress.getByName("255.255.255.255"), 68,
                            )
                            (key.channel() as DatagramChannel).let { clientCh.socket().send(out) }
                        }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) Log.e("DhcpRelay", "loop error: ${e.message}")
            }
        }
    }
}
