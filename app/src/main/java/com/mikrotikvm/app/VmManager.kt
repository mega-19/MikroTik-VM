package com.mikrotikvm.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.system.Os
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket

/**
 * إدارة محاكي QEMU على الجهاز:
 * - فك vm.tar (QEMU + مكتباته) وديسك المايكروتك من الـ assets لمجلد التطبيق مرة واحدة.
 * - نسخ نسخة تشغيل لمسار /data/local/tmp/mikrotik-vm بالروت (تنفيذ مباشر من مجلد التطبيق
 *   ممنوع بأنظمة أندرويد الحديثة، لكن الروت يقدر ينفّذ من tmp زي ما اتجرّب يدويًا).
 * - تشغيل QEMU بواجهتين: ether1 على TAP (شبكة العملاء) وether2 على شبكة QEMU الداخلية SLIRP (WAN).
 * - ضبط قواعد توجيه أندرويد: العملاء على swlan0 بيروحوا للمايكروتك (جدول 2000)،
 *   وDNS البورت 53 وصفحة الدخول بورت 80 بتتحول للمايكروتك.
 */
data class DeviceStats(
    val batteryTempC: Float?,
    val cpuTempC: Float?,
    val thermalStatus: Int,
    val qemuCpuPercent: Float?,
    val qemuRssMb: Int?,
    val qemuElapsed: String?,
)

object VmManager {
    const val TMP_DIR = "/data/local/tmp/mikrotik-vm"
    private const val QMP_PORT = 4444

    private fun vmRoot(context: Context) = File(context.filesDir, "vmroot")
    private fun usrDir(context: Context) = File(vmRoot(context), "usr")
    private fun diskFile(context: Context) = File(context.filesDir, "disk.qcow2")
    private fun qemuBin(context: Context) = File(usrDir(context), "bin/qemu-system-i386")

    /** ترجمة رسائل التقدم حسب لغة التطبيق المحفوظة (عشان السجل الحي يبقى بلغة المستخدم). */
    private fun tr(context: Context, ar: String, en: String): String {
        val lang = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).getString("lang", "ar") ?: "ar"
        return if (lang == "en") en else ar
    }

    // ---------- فك الـ assets ----------

    fun ensureExtracted(context: Context, progress: (String) -> Unit) {
        val bin = qemuBin(context)
        val marker = File(vmRoot(context), ".extract-ok")
        if (!bin.exists() || !marker.exists()) {
            progress(tr(context, "فك ملفات المحاكي (أول مرة)...", "Extracting emulator files (first time)..."))
            val dest = vmRoot(context)
            dest.deleteRecursively()
            dest.mkdirs()
            context.assets.open("vm.tar").use { input ->
                TarExtractor.extract(BufferedInputStream(input), dest)
            }
            if (!bin.exists()) throw java.io.IOException(tr(context, "فشل فك ملفات المحاكي: bin/qemu-system-i386 مش موجود", "Emulator extraction failed: bin/qemu-system-i386 missing"))
            marker.writeText("ok")
        }
        val disk = diskFile(context)
        val pendingIso = File(context.filesDir, "input.iso").exists()
        val hasBundledDisk = try {
            context.assets.list("")?.contains("disk.qcow2") == true
        } catch (_: Exception) {
            false
        }
        if ((!disk.exists() || disk.length() == 0L) && !pendingIso && hasBundledDisk) {
            progress(tr(context, "نسخ قرص المايكروتك...", "Copying MikroTik disk..."))
            context.assets.open("disk.qcow2").use { input ->
                disk.outputStream().use { input.copyTo(it) }
            }
        }
    }

    /** نسخ نسخة التشغيل لـ /data/local/tmp بالروت لو مش موجودة/ناقصة. */
    fun ensureTmpRuntime(context: Context, progress: (String) -> Unit) {
        RootShell.runOk("mkdir -p ${RootShell.q(TMP_DIR)}")
        val tmpBin = "$TMP_DIR/usr/bin/qemu-system-i386"
        if (!RootShell.fileExists(tmpBin)) {
            progress(tr(context, "نسخ المحاكي لمجلد التشغيل (أول مرة)...", "Copying emulator to runtime folder (first time)..."))
            RootShell.runOk("cp -a ${RootShell.q(usrDir(context).absolutePath)} ${RootShell.q("$TMP_DIR/usr")}")
        }
        val tmpImg = "$TMP_DIR/usr/bin/qemu-img"
        val appImg = File(usrDir(context), "bin/qemu-img")
        if (!RootShell.fileExists(tmpImg) && appImg.exists()) {
            RootShell.runOk("cp ${RootShell.q(appImg.absolutePath)} ${RootShell.q(tmpImg)} && chmod 755 ${RootShell.q(tmpImg)}")
        }
        val tmpDisk = "$TMP_DIR/disk.qcow2"
        if (!RootShell.fileExists(tmpDisk)) {
            progress(tr(context, "نسخ قرص المايكروتك لمجلد التشغيل...", "Copying MikroTik disk to runtime folder..."))
            RootShell.runOk("cp ${RootShell.q(diskFile(context).absolutePath)} ${RootShell.q(tmpDisk)}")
        }
        RootShell.runOk("chmod 755 ${RootShell.q(tmpBin)}")
    }

    /** نسخ RouterOS القديمة (2.x–4.x) محتاجة ماكينة ومعالج من عصرها وإلا النواة بتقع. */
    private fun machineArgs(context: Context): String {
        val major = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).getInt("disk_major", 0)
        return if (major in 2..4) "-machine pc-i440fx-5.2 -cpu pentium3 " else ""
    }

    private fun writeRunScript(context: Context, ramMb: Int = 512) {
        val script = File(context.filesDir, "run.sh")
        script.writeText(
            """
            #!/system/bin/sh
            export LD_LIBRARY_PATH=$TMP_DIR/usr/lib
            export HOME=$TMP_DIR
            exec $TMP_DIR/usr/bin/qemu-system-i386 \
              -L $TMP_DIR/usr/share/qemu \
              ${machineArgs(context)}-m $ramMb \
              -drive file=$TMP_DIR/disk.qcow2,format=qcow2,if=ide,index=0 \
              -boot order=c \
              -netdev tap,id=lan,ifname=taplan0,script=no,downscript=no \
              -device rtl8139,netdev=lan,mac=08:00:27:CF:84:C0 \
              -netdev user,id=wan,hostfwd=tcp::8728-:8728,hostfwd=tcp::8291-:8291,hostfwd=tcp::8080-:80,hostfwd=tcp::2121-:21,hostfwd=udp::1616-:161 \
              -device rtl8139,netdev=wan,mac=52:54:00:12:34:57 \
              -display none \
              -qmp tcp:127.0.0.1:$QMP_PORT,server,nowait \
              -pidfile $TMP_DIR/qemu.pid
            """.trimIndent()
        )
        runCatching { Os.chmod(script.absolutePath, 493) }
        RootShell.runOk("cp ${RootShell.q(script.absolutePath)} ${RootShell.q("$TMP_DIR/run.sh")}")
        RootShell.runOk("chmod 755 ${RootShell.q("$TMP_DIR/run.sh")}")
    }

    // ---------- تشغيل / إيقاف ----------

    fun isRunning(): Boolean = qmpStatus() ?: pidAlive()

    fun startVm(
        context: Context,
        ssid: String,
        ramMb: Int = 512,
        autoAp: Boolean = true,
        user: String = "admin",
        pass: String = "",
        progress: (String) -> Unit,
    ): Boolean {
        if (qmpStatus() == true) return true
        val effectiveSsid = ssid.ifBlank { "MiniTest" }
        if (!hasDisk(context)) {
            progress(tr(context, "اختر نسخة مايكروتك أولاً من الأعلى", "Pick a MikroTik image first (above)"))
            return false
        }
        ensureExtracted(context, progress)
        ensureTmpRuntime(context, progress)
        val prefs = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("provisioned_v1", false)) {
            val iso = File(context.filesDir, "input.iso")
            val freshInstall = iso.exists()
            if (freshInstall) {
                installFromIso(context, ramMb, progress)
                iso.delete()
            }
            // نسخ ISO المثبتة حديثًا بتبدأ بباسورد فاضي؛ الأقراص المستوردة بتسجل بالباسورد المدخل
            provisionGuest(context, user, if (freshInstall) "" else pass, pass, ramMb, progress)
        }
        writeRunScript(context, ramMb)
        progress(tr(context, "تشغيل المحاكي...", "Starting emulator..."))
        val launched = RootShell.runBackground(
            "nohup sh ${RootShell.q("$TMP_DIR/run.sh")} > ${RootShell.q("$TMP_DIR/qemu.log")} 2>&1 &"
        )
        if (!launched) return false
        // انتظار QMP
        var qmpAttempts = 0
        while (qmpStatus() == null && qmpAttempts < 20) {
            Thread.sleep(1000); qmpAttempts++
        }
        if (qmpStatus() == null) return false
        progress(tr(context, "ضبط الشبكة...", "Configuring network..."))
        applyNetwork(context)
        applyNetSource(context, progress)
        runCatching {
            context.startForegroundService(Intent(context, PortalService::class.java))
        }
        PortalServer.start()
        if (autoAp) {
            progress(tr(context, "تشغيل الهوتسبوت...", "Starting hotspot..."))
            ensureSoftAp(context, effectiveSsid)
        }
        // DHCP من المايكروتك نفسه (اختياري من الإعدادات): مرحّل + إيقاف dnsmasq بتاع أندرويد
        val dhcpPrefs = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE)
        if (dhcpPrefs.getBoolean("vm_dhcp_mikro", false)) {
            ensureDhcpRelay(context)
        }
        return true
    }

    fun stopVm() {
        PortalServer.stop()
        stopSoftApCmd()
        runCatching { qmpCommand("quit") }
        val pid = pidNumber()
        var waited = 0
        while (pid != null && pidAlive() && waited < 15) {
            Thread.sleep(1000); waited++
        }
        if (pid != null && pidAlive()) {
            RootShell.runOk("kill $pid")
            Thread.sleep(2000)
        }
        removeNetworkRules()
    }

    /** إيقاف إجباري فوري: quit عبر QMP من غير انتظار، وقتل العملية على طول — للخروج أثناء الإقلاع. */
    fun forceStopVm(context: Context? = null) {
        PortalServer.stop()
        context?.let { runCatching { it.stopService(Intent(it, PortalService::class.java)) } }
        runCatching { qmpCommand("quit") }
        val pid = pidNumber()
        if (pid != null) {
            RootShell.runOk("kill $pid")
            Thread.sleep(1200)
            if (pidAlive()) RootShell.runOk("kill -9 $pid")
            Thread.sleep(600)
        }
        removeNetworkRules()
        stopSoftApCmd()
    }

    private fun pidNumber(): Int? {
        val out = RootShell.run("cat ${RootShell.q("$TMP_DIR/qemu.pid")} 2>/dev/null").second
        return out.trim().toIntOrNull()
    }

    private fun pidAlive(): Boolean {
        val pid = pidNumber() ?: return false
        return RootShell.runOk("kill -0 $pid 2>/dev/null")
    }

    fun logTail(): String = RootShell.tailFile("$TMP_DIR/qemu.log", 40)

    fun tapReady(): Boolean =
        RootShell.run("ip link show taplan0").second.contains("taplan0")

    // ---------- الشبكة ----------

    /** القواعد دي هي اللي اتجرّبت يدويًا في مرحلة 3 (كل أمر روت لوحده). */
    fun applyNetwork(context: Context) {
        RootShell.runOk("echo 1 > /proc/sys/net/ipv4/ip_forward")
        // انتظار ظهور taplan0 من QEMU
        var tapAttempts = 0
        while (!tapReady() && tapAttempts < 15) {
            Thread.sleep(1000); tapAttempts++
        }
        RootShell.runOk("ip addr add 192.168.88.1/24 dev taplan0")
        RootShell.runOk("ip link set taplan0 up")
        RootShell.runOk("ip route add 192.168.88.0/24 dev taplan0 table 1011")
        RootShell.runOk("ip route add 192.168.88.0/24 dev taplan0")
        RootShell.runOk("ip rule add iif swlan0 table 2000 priority 1000")
        // الشبكة المتصلة الأول في نفس الجدول، وإلا إضافة المسار الافتراضي بتفشل (Network is unreachable)
        RootShell.runOk("ip route add 192.168.88.0/24 dev taplan0 table 2000")
        // مسار مباشر من الموبايل لشبكة الضيف (الجدول الرئيسي عند أندرويد بيتمسح مع تغير الشبكات)
        RootShell.runOk("ip rule add to 192.168.88.0/24 lookup 2000 priority 800")
        RootShell.runOk("ip route add default via 192.168.88.2 dev taplan0 table 2000")
        RootShell.runOk(
            "iptables -C FORWARD -i swlan0 -o taplan0 -j ACCEPT 2>/dev/null || " +
                "iptables -I FORWARD 1 -i swlan0 -o taplan0 -j ACCEPT"
        )
        RootShell.runOk(
            "iptables -C FORWARD -i taplan0 -o swlan0 -j ACCEPT 2>/dev/null || " +
                "iptables -I FORWARD 1 -i taplan0 -o swlan0 -j ACCEPT"
        )
        RootShell.runOk(
            "iptables -t nat -C PREROUTING -i swlan0 -p udp --dport 53 -j DNAT --to-destination 192.168.88.2:53 2>/dev/null || " +
                "iptables -t nat -A PREROUTING -i swlan0 -p udp --dport 53 -j DNAT --to-destination 192.168.88.2:53"
        )
        // قاعدة التحويل المباشر القديمة لعنوان البوابة: الروت "/" لازم يعدي على خادم التحويل
        // عشان يحوّل لصفحة الحالة أو الدخول حسب حالة العميل، فبنحذفها لو موجودة من نسخة قديمة.
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp -d 192.168.215.235 --dport 80 -j DNAT --to-destination 192.168.88.2:64873")
        // كشف البوابة التلقائي: رفض فوري (RST) لطلبات HTTPS من غير المسجلين لكل النسخ،
        // لأن أندرويد الحديث بيجرّب HTTPS الأول وبيعّلق في تحويل الضيف المشفر فما بيكملش لطلب HTTP.
        // الرفض بيخليه يرجع لطلب HTTP فورًا فيظهر إشعار تسجيل الدخول.
        // تحويل HTTP نفسه من الموبايل (DNAT لخادم التحويل) لكل النسخ: رد تحويل الضيف
        // غير موثوق عبر النسخ/إصدارات أندرويد (4.x بيرد 404، وبعض الأجهزة ما بتلتقطش تحويله)،
        // بينما رد الموبايل 302 + Location ثابت وبيظهر الإشعار من أول اتصال.
        // لكن ده لنسخ 4.x بس (مش مدعومة في المعالج أصلًا دلوقتي وبتشتغل بس كأقراص مستوردة قديمة بالصدفة)؛
        // نسخ 5.26+ تحويل الضيف الأصلي بتاعها شغال من الأول فما بنتدخلش خالص.
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp --dport 80 -j VMHS")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp --dport 443 -j VMHS")
        RootShell.runOk("iptables -D FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF")
        RootShell.runOk("iptables -N VMHSF 2>/dev/null; true")
            RootShell.runOk(
                "iptables -C FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF 2>/dev/null || " +
                    "iptables -I FORWARD 1 -i swlan0 -p tcp --dport 443 -j VMHSF"
            )
            RootShell.runOk("iptables -F VMHSF")
            RootShell.runOk("iptables -A VMHSF -d 192.168.88.2 -j RETURN")
            RootShell.runOk("iptables -A VMHSF -d 192.168.215.235 -j RETURN")
            RootShell.runOk("iptables -A VMHSF -p tcp --dport 443 -j REJECT --reject-with tcp-reset")
            RootShell.runOk("iptables -t nat -N VMHS 2>/dev/null; true")
            RootShell.runOk(
                "iptables -t nat -C PREROUTING -i swlan0 -p tcp --dport 80 -j VMHS 2>/dev/null || " +
                    "iptables -t nat -I PREROUTING 2 -i swlan0 -p tcp --dport 80 -j VMHS"
            )
            RootShell.runOk("iptables -t nat -F VMHS")
            RootShell.runOk("iptables -t nat -A VMHS -d 192.168.88.2 -j RETURN")
            RootShell.runOk("iptables -t nat -A VMHS -d 192.168.215.235 -p tcp --dport 80 -j DNAT --to-destination 192.168.215.235:18080")
            RootShell.runOk("iptables -t nat -A VMHS -p tcp --dport 80 -j DNAT --to-destination 192.168.215.235:18080")
            ensurePortalInput()
    }

    /** تحديث استثناءات بوابة الهوتسبوت: عناوين العملاء المسجلين دخول بتعدي HTTP بتاعها من غير تحويل للبوابة. */
    fun updateHotspotExemptions(context: Context, activeIps: List<String>) {
        // فلتر HTTPS (كل النسخ): المسجلون مستثنون، الباقي رفض فوري
        RootShell.runOk("iptables -F VMHSF")
        for (ip in activeIps) {
            RootShell.runOk("iptables -A VMHSF -s $ip -j RETURN")
        }
        RootShell.runOk("iptables -A VMHSF -d 192.168.88.2 -j RETURN")
        RootShell.runOk("iptables -A VMHSF -d 192.168.215.235 -j RETURN")
        RootShell.runOk("iptables -A VMHSF -p tcp --dport 443 -j REJECT --reject-with tcp-reset")
        // NAT تحويل HTTP من الموبايل (كل النسخ): ترتيب السلسلة مهم —
        // عنوان البوابة نفسه بيروح لخادم التحويل في الحالتين (مسجل أو لا) عشان الروت "/" يتحول صح،
        // والمسجلون بيعدوا بعد كده لطلباتهم الخارجية من غير تحويل.
        RootShell.runOk("iptables -t nat -F VMHS")
        RootShell.runOk("iptables -t nat -A VMHS -d 192.168.88.2 -j RETURN")
        RootShell.runOk("iptables -t nat -A VMHS -d 192.168.215.235 -p tcp --dport 80 -j DNAT --to-destination 192.168.215.235:18080")
        for (ip in activeIps) {
            RootShell.runOk("iptables -t nat -A VMHS -s $ip -j RETURN")
        }
        RootShell.runOk("iptables -t nat -A VMHS -p tcp --dport 80 -j DNAT --to-destination 192.168.215.235:18080")
        PortalServer.setAuthenticatedIps(activeIps.toSet())
        if (!PortalServer.servletPortConfirmed) PortalServer.learnServletPortFromProbe()
    }

    /** سماح حزم نقطة الاتصال لخادم تحويل البوابة المحلي (فايروول أندرويد بيمنعها افتراضيًا). */
    fun ensurePortalInput() {
        if (!RootShell.runOk("iptables -C INPUT -i swlan0 -p tcp --dport 18080 -j ACCEPT 2>/dev/null")) {
            RootShell.runOk("iptables -I INPUT 1 -i swlan0 -p tcp --dport 18080 -j ACCEPT")
        }
        if (!RootShell.runOk("iptables -C INPUT -i swlan0 -p udp --dport 10067 -j ACCEPT 2>/dev/null")) {
            RootShell.runOk("iptables -I INPUT 1 -i swlan0 -p udp --dport 10067 -j ACCEPT")
        }
    }

    /** إعادة تأكيد قفزات سلطتي البوابة لو ضاعت (أندرويد ممكن يمسح قواعد مرجعية مع تغيير الشبكات). */
    fun ensurePortalJumps(context: Context) {
        if (!RootShell.runOk("iptables -t nat -C PREROUTING -i swlan0 -p tcp --dport 80 -j VMHS 2>/dev/null")) {
            RootShell.runOk("iptables -t nat -I PREROUTING 2 -i swlan0 -p tcp --dport 80 -j VMHS")
        }
        if (!RootShell.runOk("iptables -C FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF 2>/dev/null")) {
            RootShell.runOk("iptables -I FORWARD 1 -i swlan0 -p tcp --dport 443 -j VMHSF")
        }
    }

    /** حذف كامل لبيانات التطبيق: إيقاف خادم التحويل والشبكة ومسح الملفات والإعدادات ونسخة التشغيل المؤقتة. */
    fun wipeAllData(context: Context) {
        PortalServer.stop()
        runCatching { context.stopService(Intent(context, PortalService::class.java)) }
        stopSoftApCmd()
        removeNetworkRules()
        RootShell.runOk("rm -rf $TMP_DIR")
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** مصدر نت المحاكي: APII من الإعدادات (auto/wifi/data) — بيجبر سوكيتات QEMU (روت) على جدول شبكة معين. */
    fun applyNetSource(context: Context, progress: (String) -> Unit) {
        try {
            val mode = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE)
                .getString("net_source", "auto") ?: "auto"
            when (mode) {
                "wifi" -> {
                    RootShell.runOk("svc wifi enable")
                    RootShell.runOk("ip rule del priority 900")
                    if (RootShell.runOk("ip rule add uidrange 0-0 lookup wlan0 priority 900")) {
                        progress(tr(context, "مصدر النت: الواي فاي (تم تثبيت مسار المحاكي على كارت الوايفاي)", "Internet source: Wi-Fi (emulator route pinned to Wi-Fi adapter)"))
                    } else {
                        progress(tr(context, "مصدر النت: الواي فاي (تعذر تثبيت المسار — المسار الافتراضي)", "Internet source: Wi-Fi (could not pin route — using default route)"))
                    }
                }
                "data" -> {
                    RootShell.runOk("svc data enable")
                    progress(tr(context, "مصدر النت: بيانات الموبايل — البحث عن جدول شبكة البيانات...", "Internet source: Mobile data — looking for the mobile data table..."))
                    var table: String? = null
                    var tries = 0
                    while (table == null && tries < 6) {
                        table = findCellularTable()
                        if (table == null) {
                            Thread.sleep(3000); tries++
                        }
                    }
                    RootShell.runOk("ip rule del priority 900")
                    if (table != null) {
                        RootShell.runOk("ip rule add uidrange 0-0 lookup $table priority 900")
                        progress(tr(context, "مصدر النت: بيانات الموبايل (جدول $table)", "Internet source: Mobile data (table $table)"))
                    } else {
                        progress(tr(context, "تحذير: لم يتم العثور على شبكة بيانات موبايل — تأكد من شريحة البيانات، وسيكمل التشغيل على المسار الافتراضي", "Warning: no mobile data network found — check your SIM data, startup will continue on the default route"))
                    }
                }
            }
        } catch (e: Exception) {
            progress(tr(context, "تنبيه مصدر النت: ${e.message ?: ""}", "Internet source notice: ${e.message ?: ""}"))
        }
    }

    private fun findCellularTable(): String? {
        val rules = RootShell.run("ip rule show").second
        val names = Regex("lookup\\s+(\\S+)").findAll(rules).map { it.groupValues[1] }.distinct()
        for (n in names) {
            if (n in listOf("wlan0", "local_network", "legacy_system", "legacy_network", "local", "2000")) continue
            val routes = RootShell.run("ip route show table $n").second
            if (Regex("default[^\\n]*dev\\s+(rmnet\\w*|ccmni\\w*)").containsMatchIn(routes)) return n
        }
        val all = RootShell.run("ip route show table all").second
        return Regex("default[^\\n]*dev\\s+((?:rmnet|ccmni)\\w*)").find(all)?.groupValues?.get(1)
    }

    /**
     * أندرويد بيعيد إدخال قاعدة NFQUEUE فوق قواعدنا من وقت لآخر، وده بيجمّد ترافيك العملاء.
     * بنتأكد إن قاعدتي ACCEPT بتوعنا هما أول قاعدتين في FORWARD، وإلا نعيدهم فوق.
     */
    fun ensureForwardAccepts() {
        try {
            val out = RootShell.run("iptables -L FORWARD -n").second
            val lines = out.lines().filter { it.isNotBlank() }
            val firstThree = lines.drop(2).take(3)
            if (firstThree.any { it.startsWith("NFQUEUE") }) {
                val hadVmhsfJump = RootShell.runOk("iptables -C FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF 2>/dev/null")
                RootShell.runOk("iptables -D FORWARD -i swlan0 -o taplan0 -j ACCEPT")
                RootShell.runOk("iptables -D FORWARD -i taplan0 -o swlan0 -j ACCEPT")
                if (hadVmhsfJump) {
                    RootShell.runOk("iptables -D FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF")
                }
                RootShell.runOk("iptables -I FORWARD 1 -i taplan0 -o swlan0 -j ACCEPT")
                RootShell.runOk("iptables -I FORWARD 1 -i swlan0 -o taplan0 -j ACCEPT")
                if (hadVmhsfJump) {
                    RootShell.runOk("iptables -I FORWARD 1 -i swlan0 -p tcp --dport 443 -j VMHSF")
                }
            }
        } catch (_: Exception) {
        }
    }

    fun ensureDhcpRelay(context: Context) {
        try {
            if (!context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).getBoolean("vm_dhcp_mikro", false)) return
            if (DhcpRelay.isRunning()) return
            val out = RootShell.run("ip addr show swlan0").second
            var swIp: String? = null
            var tries = 0
            while (swIp == null && tries < 15) {
                swIp = Regex("""inet\s+(\d+\.\d+\.\d+\.\d+)""").find(RootShell.run("ip addr show swlan0").second)?.groupValues?.get(1)
                if (swIp == null) {
                    Thread.sleep(1000)
                    tries++
                }
            }
            val giaddrIp = swIp ?: return
            // منفذ 67 مشغول بخادم DHCP بتاع أندرويد: بنحوّل طلبات DHCP الواردة لمنفذ المرحّل 10067
            // قبل ما توصل لسوكتات النظام، وبنسمح ردود الضيف توصل لسوكت المرحّل على 68 (giaddr).
            RootShell.runOk("echo 1 > /proc/sys/net/ipv4/conf/swlan0/route_localnet")
            RootShell.runOk(
                "iptables -t nat -C PREROUTING -i swlan0 -p udp --dport 67 -j DNAT --to-destination 127.0.0.1:10067 2>/dev/null || " +
                    "iptables -t nat -A PREROUTING -i swlan0 -p udp --dport 67 -j DNAT --to-destination 127.0.0.1:10067"
            )
            RootShell.runOk(
                "iptables -C INPUT -i taplan0 -p udp --dport 68 -j ACCEPT 2>/dev/null || " +
                    "iptables -I INPUT 1 -i taplan0 -p udp --dport 68 -j ACCEPT"
            )
            RootShell.runOk("echo 1 > /proc/sys/net/ipv4/conf/taplan0/route_localnet")
            RootShell.runOk("iptables -t nat -D PREROUTING -i taplan0 -p udp --dport 68 -j DNAT --to-destination 127.0.0.1:10068")
            RootShell.runOk(
                "iptables -t nat -C PREROUTING -i taplan0 -p udp --dport 68 -j DNAT --to-destination 192.168.215.235:10068 2>/dev/null || " +
                    "iptables -t nat -A PREROUTING -i taplan0 -p udp --dport 68 -j DNAT --to-destination 192.168.215.235:10068"
            )
            RootShell.runOk(
                "iptables -C INPUT -i taplan0 -p udp --dport 10068 -j ACCEPT 2>/dev/null || " +
                    "iptables -I INPUT 1 -i taplan0 -p udp --dport 10068 -j ACCEPT"
            )
            DhcpRelay.start(giaddrIp = giaddrIp)
            val dnsPid = RootShell.run("pidof dnsmasq").second.trim().split(Regex("\\s+")).firstOrNull()
            if (!dnsPid.isNullOrBlank()) RootShell.runOk("kill $dnsPid")
        } catch (e: Exception) {
            Log.e("VmManager", "dhcp relay setup failed", e)
        }
    }

    fun removeNetworkRules() {
        DhcpRelay.stop()
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p udp --dport 67 -j DNAT --to-destination 127.0.0.1:10067")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p udp --dport 67 -j DNAT --to-destination 192.168.215.235:10067")
        RootShell.runOk("iptables -D INPUT -i taplan0 -p udp --dport 68 -j ACCEPT")
        RootShell.runOk("iptables -t nat -D PREROUTING -i taplan0 -p udp --dport 68 -j DNAT --to-destination 127.0.0.1:10068")
        RootShell.runOk("iptables -t nat -D PREROUTING -i taplan0 -p udp --dport 68 -j DNAT --to-destination 192.168.215.235:10068")
        RootShell.runOk("iptables -D INPUT -i taplan0 -p udp --dport 10068 -j ACCEPT")
        RootShell.runOk("echo 0 > /proc/sys/net/ipv4/conf/taplan0/route_localnet")
        RootShell.runOk("echo 0 > /proc/sys/net/ipv4/conf/swlan0/route_localnet")
        RootShell.runOk("ip rule del priority 800")
        RootShell.runOk("ip rule del priority 900")
        RootShell.runOk("ip rule del iif swlan0 table 2000")
        RootShell.runOk("ip route flush table 2000")
        RootShell.runOk("iptables -D FORWARD -i swlan0 -o taplan0 -j ACCEPT")
        RootShell.runOk("iptables -D FORWARD -i taplan0 -o swlan0 -j ACCEPT")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p udp --dport 53 -j DNAT --to-destination 192.168.88.2:53")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp -d 192.168.215.235 --dport 80 -j DNAT --to-destination 192.168.88.2:80")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp -d 192.168.215.235 --dport 80 -j DNAT --to-destination 192.168.88.2:64873")
        RootShell.runOk("iptables -D INPUT -i swlan0 -p tcp --dport 18080 -j ACCEPT")
        RootShell.runOk("iptables -D INPUT -i swlan0 -p udp --dport 10067 -j ACCEPT")
        RootShell.runOk("iptables -D FORWARD -i swlan0 -p tcp --dport 443 -j VMHSF")
        RootShell.runOk("iptables -F VMHSF")
        RootShell.runOk("iptables -X VMHSF")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp --dport 80 -j VMHS")
        RootShell.runOk("iptables -t nat -D PREROUTING -i swlan0 -p tcp --dport 443 -j VMHS")
        RootShell.runOk("iptables -t nat -F VMHS")
        RootShell.runOk("iptables -t nat -X VMHS")
    }

    fun softApUp(): Boolean =
        RootShell.run("ip link show swlan0").second.contains("state UP")

    /** حالة الهوتسبوت من ملف operstate مباشرة من غير روت (خفيف للفحص الدوري). */
    fun softApUpDirect(): Boolean {
        return try {
            File("/sys/class/net/swlan0/operstate").readText().trim() == "up"
        } catch (_: Exception) {
            softApUp()
        }
    }

    fun hasDisk(context: Context): Boolean {
        if (File(context.filesDir, "input.iso").exists()) return true
        if (diskFile(context).exists() && diskFile(context).length() > 0) return true
        return RootShell.fileExists("$TMP_DIR/disk.qcow2")
    }

    /** تجهيز تثبيت ISO: نسخ الـ ISO وحفظ إصدارها (التثبيت نفسه بيحصل على قرص raw — أنسب للنسخ القديمة). */
    fun prepareIsoInstall(context: Context, isoSrc: File, major: Int = 0, sizeMb: Int = 512): Boolean {
        return try {
            isoSrc.copyTo(File(context.filesDir, "input.iso"), overwrite = true)
            diskFile(context).delete()
            context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).edit()
                .putBoolean("provisioned_v1", false)
                .putInt("disk_major", major)
                .putInt("disk_size_mb", sizeMb.coerceIn(256, 8192))
                .apply()
            RootShell.runOk("rm -f ${RootShell.q("$TMP_DIR/disk.qcow2")} ${RootShell.q("$TMP_DIR/disk.raw")}")
            true
        } catch (e: Exception) {
            Log.e("VmManager", "prepareIsoInstall failed", e)
            false
        }
    }

    /** استيراد قرص جاهز: qcow2 بيتنسخ زي ما هو؛ وVDI/VMDK/VHD/VHDX وأرشيف OVA بتتحول لـ qcow2 بـ qemu-img. */
    fun importDisk(context: Context, src: File, major: Int = 0): Boolean {
        return try {
            val dest = diskFile(context)
            val format = detectDiskFormat(src)
            val ok = when (format) {
                "qcow2" -> {
                    src.copyTo(dest, overwrite = true)
                    dest.exists() && dest.length() > 0
                }
                "vdi", "vmdk", "vpc", "vhdx" -> convertToQcow2(context, src, format, dest)
                "ova" -> importOva(context, src, dest)
                else -> convertToQcow2(context, src, "vdi", dest)
            }
            if (ok) {
                context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).edit()
                    .putBoolean("provisioned_v1", false)
                    .putInt("disk_major", major)
                    .apply()
                RootShell.runOk("rm -f ${RootShell.q("$TMP_DIR/disk.qcow2")}")
            }
            ok && dest.exists() && dest.length() > 0
        } catch (e: Exception) {
            Log.e("VmManager", "importDisk failed", e)
            false
        }
    }

    /** نوع صورة القرص من محتواها: qcow2/vdi/vmdk/vpc(VHD)/vhdx/ova أو unknown. */
    private fun detectDiskFormat(file: File): String {
        return try {
            file.inputStream().use { inp ->
                val head = ByteArray(512)
                var read = 0
                while (read < head.size) {
                    val n = inp.read(head, read, head.size - read)
                    if (n < 0) break
                    read += n
                }
                if (read < 4) return "unknown"
                val magic8 = String(head, 0, minOf(read, 8), Charsets.US_ASCII)
                when {
                    head[0] == 0x51.toByte() && head[1] == 0x46.toByte() &&
                        head[2] == 0x49.toByte() && head[3] == 0xFB.toByte() -> "qcow2"
                    magic8.startsWith("KDMV") -> "vmdk"
                    magic8.startsWith("vhdxfile") -> "vhdx"
                    read >= 68 && head[64] == 0x7F.toByte() && head[65] == 0x10.toByte() &&
                        head[66] == 0xDA.toByte() && head[67] == 0xBE.toByte() -> "vdi"
                    read >= 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar" -> "ova"
                    else -> {
                        val len = file.length()
                        if (len <= 512) {
                            "unknown"
                        } else {
                            file.inputStream().use { tail ->
                                tail.skip(len - 512)
                                val foot = ByteArray(512)
                                var r2 = 0
                                while (r2 < foot.size) {
                                    val n2 = tail.read(foot, r2, foot.size - r2)
                                    if (n2 < 0) break
                                    r2 += n2
                                }
                                if (r2 >= 8 && String(foot, 0, 8, Charsets.US_ASCII) == "conectix") "vpc" else "unknown"
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            "unknown"
        }
    }

    private fun convertToQcow2(context: Context, src: File, format: String, dest: File): Boolean {
        // مهم: الاستيراد ممكن يحصل قبل أي تشغيل (بعد مسح البيانات مثلًا) — فك المحرك الأول
        val bin = qemuBin(context)
        val marker = File(vmRoot(context), ".extract-ok")
        if (!bin.exists() || !marker.exists()) {
            ensureExtracted(context) { }
        }
        ensureTmpRuntime(context) { }
        val tmpSrc = File(context.filesDir, "import-disk.$format")
        src.copyTo(tmpSrc, overwrite = true)
        val converted = RootShell.runOk(
            "LD_LIBRARY_PATH=$TMP_DIR/usr/lib $TMP_DIR/usr/bin/qemu-img convert -f $format -O qcow2 " +
                "${RootShell.q(tmpSrc.absolutePath)} ${RootShell.q(dest.absolutePath)}"
        )
        tmpSrc.delete()
        return converted
    }

    private fun importOva(context: Context, src: File, dest: File): Boolean {
        val outDir = File(context.filesDir, "ova-import")
        outDir.deleteRecursively()
        outDir.mkdirs()
        val result = try {
            FileInputStream(src).use { TarExtractor.extract(it, outDir) }
            val exts = listOf("vdi", "vmdk", "qcow2", "vhd", "vhdx", "img", "raw")
            val disk = outDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in exts }
                .maxByOrNull { it.length() }
            if (disk == null) {
                false
            } else {
                when (val fmt = detectDiskFormat(disk)) {
                    "qcow2" -> {
                        disk.copyTo(dest, overwrite = true)
                        dest.exists() && dest.length() > 0
                    }
                    "vdi", "vmdk", "vpc", "vhdx" -> convertToQcow2(context, disk, fmt, dest)
                    else -> convertToQcow2(context, disk, "vdi", dest)
                }
            }
        } catch (e: Exception) {
            Log.e("VmManager", "importOva failed", e)
            false
        }
        outDir.deleteRecursively()
        return result
    }

    fun ensureSoftAp(context: Context, ssid: String) {
        if (softApUp()) return
        startSoftApCmd(context, ssid)
    }

    fun startSoftApCmd(context: Context, ssid: String) {
        val band = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE)
            .getString("ap_band", "2") ?: "2"
        RootShell.run("cmd wifi start-softap ${RootShell.q(ssid)} open -b $band", 30_000)
        // بعض الأجهزة لا تدعم التردد المختار كنقطة اتصال (مثل 5G) — نرجع لـ 2.4 تلقائيًا بدل فشل صامت
        var tries = 0
        while (!softApUp() && tries < 4) {
            Thread.sleep(2000); tries++
        }
        if (!softApUp() && band != "2") {
            RootShell.run("cmd wifi start-softap ${RootShell.q(ssid)} open -b 2", 30_000)
        }
    }

    fun stopSoftApCmd() {
        RootShell.runOk("cmd wifi stop-softap")
    }

    // ---------- نسخ احتياطي للقرص ----------

    /** يرجّع ملف القرص الحالي جوه مجلد التطبيق (أو null لو مش موجود). يُفضّل والمحاكي واقف. */
    fun backupDiskToFiles(context: Context): File? {
        val tmpDisk = File(TMP_DIR, "disk.qcow2")
        if (RootShell.fileExists(tmpDisk.absolutePath)) {
            val dest = File(context.filesDir, "backup-tmp.qcow2")
            if (RootShell.runOk("cp ${RootShell.q(tmpDisk.absolutePath)} ${RootShell.q(dest.absolutePath)}")) {
                return dest
            }
        }
        val src = diskFile(context)
        return if (src.exists()) src else null
    }

    /** يستورد قرص: يتحط في مجلد التطبيق ويتمسح من نسخة التشغيل عشان تتنسخ من جديد عند التشغيل. */
    fun restoreDiskFromFile(context: Context, src: File): Boolean {
        if (!src.exists() || src.length() == 0L) return false
        src.copyTo(diskFile(context), overwrite = true)
        RootShell.runOk("rm -f ${RootShell.q("$TMP_DIR/disk.qcow2")}")
        return true
    }

    /** إحصائيات الجهاز والمحاكي: حرارة البطارية والمعالج وحالة الحرارة واستهلاك QEMU. */
    fun deviceStats(context: Context): DeviceStats {
        var battTemp: Float? = null
        try {
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val t = sticky?.getIntExtra("temperature", Int.MIN_VALUE) ?: Int.MIN_VALUE
            if (t != Int.MIN_VALUE) battTemp = t / 10f
        } catch (_: Exception) {
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermal = try {
            pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        } catch (_: Exception) {
            0
        }
        var cpuTemp: Float? = null
        try {
            val out = RootShell.run(
                "for d in /sys/class/thermal/thermal_zone*; do echo \$(cat \$d/type 2>/dev/null) \$(cat \$d/temp 2>/dev/null); done",
                20_000,
            ).second
            var best: Float? = null
            for (line in out.lines()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size < 2) continue
                val v = parts.last().toIntOrNull() ?: continue
                if (v < 10000) continue
                val type = parts.first().lowercase()
                if (type.contains("battery")) continue
                val c = v / 1000f
                if (type.contains("cpu") || type.contains("tsensor") || type.contains("cluster") || best == null) {
                    if (best == null || c > best) best = c
                }
            }
            cpuTemp = best
        } catch (_: Exception) {
        }
        var qemuCpu: Float? = null
        var qemuRss: Int? = null
        var qemuElapsed: String? = null
        val pid = pidNumber()
        if (pid != null) {
            val psOut = RootShell.run("ps -A -o PID,PCPU,RSS,ETIME,NAME").second
            for (line in psOut.lines()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 5 && parts[0] == pid.toString()) {
                    qemuCpu = parts[1].toFloatOrNull()
                    qemuRss = (parts[2].toIntOrNull() ?: 0) / 1024
                    qemuElapsed = parts[3]
                    break
                }
            }
        }
        return DeviceStats(battTemp, cpuTemp, thermal, qemuCpu, qemuRss, qemuElapsed)
    }

    /**
     * إيقاف آمن: الأول أمر إطفاء من جوه المايكروتك عن طريق API، وبعده زر طاقة ACPI عن طريق QMP،
     * وآخر حل QMP quit — عشان القرص ما يبوظش بسبب قطع مفاجئ.
     */
    fun stopVmSafe(password: String, context: Context? = null) {
        PortalServer.stop()
        context?.let { runCatching { it.stopService(Intent(it, PortalService::class.java)) } }
        try {
            MikroApi(password = password).use { api ->
                api.login()
                try {
                    api.command("/system/shutdown")
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        var waited = 0
        while (pidAlive() && waited < 20) {
            Thread.sleep(1000); waited++
        }
        if (pidAlive()) {
            runCatching { qmpCommand("system_powerdown") }
            waited = 0
            while (pidAlive() && waited < 15) {
                Thread.sleep(1000); waited++
            }
        }
        if (pidAlive()) {
            runCatching { qmpCommand("quit") }
            Thread.sleep(2000)
        }
        if (pidAlive()) {
            pidNumber()?.let { RootShell.runOk("kill $it") }
            Thread.sleep(1500)
        }
        removeNetworkRules()
        stopSoftApCmd()
    }

    // ---------- تثبيت ISO وتجهيز تلقائي ----------

    private fun launchScript(scriptName: String, logName: String): Boolean =
        RootShell.runBackground("nohup sh ${RootShell.q("$TMP_DIR/$scriptName")} > ${RootShell.q("$TMP_DIR/$logName")} 2>&1 &")

    private fun waitQmpUp(maxSec: Int): Boolean {
        var w = 0
        while (w < maxSec) {
            if (qmpStatus() != null) return true
            Thread.sleep(1000); w++
        }
        return qmpStatus() != null
    }

    private fun waitPidGone(maxSec: Int): Boolean {
        var w = 0
        while (w < maxSec) {
            if (!pidAlive()) return true
            Thread.sleep(1000); w++
        }
        return !pidAlive()
    }

    private fun qmpType(text: String) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", QMP_PORT), 5000)
                socket.soTimeout = 8000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = socket.getOutputStream()
                fun readReply() {
                    while (true) {
                        val line = reader.readLine() ?: return
                        if (line.contains("\"return\"") || line.contains("\"error\"")) return
                    }
                }
                reader.readLine()
                writer.write("{\"execute\":\"qmp_capabilities\"}\r\n".toByteArray(Charsets.UTF_8)); writer.flush()
                readReply()
                for (ch in text) {
                    val key = when (ch) {
                        '\n' -> "ret"
                        ' ' -> "spc"
                        '/' -> "slash"
                        '-' -> "minus"
                        '.' -> "dot"
                        ',' -> "comma"
                        '=' -> "equal"
                        '_' -> "shift-minus"
                        '@' -> "shift-2"
                        ':' -> "shift-semicolon"
                        '+' -> "shift-equal"
                        else -> if (ch.isUpperCase()) "shift-${ch.lowercase()}" else ch.toString()
                    }
                    val cmd = "{\"execute\":\"human-monitor-command\",\"arguments\":{\"command-line\":\"sendkey $key\"}}\r\n"
                    writer.write(cmd.toByteArray(Charsets.UTF_8)); writer.flush()
                    readReply()
                    Thread.sleep(220)
                }
            }
        } catch (e: Exception) {
            Log.d("VmManager", "qmpType failed: ${e.message}")
        }
    }

    private fun writeInstallScript(context: Context, ramMb: Int) {
        val script = File(context.filesDir, "run-install.sh")
        script.writeText(
            """
            #!/system/bin/sh
            export LD_LIBRARY_PATH=$TMP_DIR/usr/lib
            export HOME=$TMP_DIR
            exec $TMP_DIR/usr/bin/qemu-system-i386 \
              -L $TMP_DIR/usr/share/qemu \
              ${machineArgs(context)}-m $ramMb \
              -drive file=$TMP_DIR/disk.raw,format=raw,if=ide,index=0 \
              -drive file=$TMP_DIR/input.iso,format=raw,if=ide,index=2,media=cdrom,readonly=on \
              -boot order=d \
              -netdev user,id=lan \
              -device rtl8139,netdev=lan,mac=08:00:27:CF:84:C0 \
              -netdev user,id=wan \
              -device rtl8139,netdev=wan,mac=52:54:00:12:34:57 \
              -display none \
              -qmp tcp:127.0.0.1:$QMP_PORT,server,nowait \
              -pidfile $TMP_DIR/qemu.pid
            """.trimIndent()
        )
        runCatching { Os.chmod(script.absolutePath, 493) }
        RootShell.runOk("cp ${RootShell.q(script.absolutePath)} ${RootShell.q("$TMP_DIR/run-install.sh")}")
        RootShell.runOk("chmod 755 ${RootShell.q("$TMP_DIR/run-install.sh")}")
    }

    /** تثبيت RouterOS من ISO على القرص الفاضي بأتمتة مفاتيح المثبّت (نفس تسلسل التجربة اليدوية). */
    /** نوم متقطع مع تحديث تقدم كل 10 ثواني عشان السجل الحي يبين إن العملية لسه شغالة. */
    private fun sleepWithProgress(context: Context, totalSec: Int, label: String, progress: (String) -> Unit) {
        var done = 0
        while (done < totalSec) {
            val step = minOf(10, totalSec - done)
            Thread.sleep(step * 1000L)
            done += step
            progress(tr(context, "$label ${done}/${totalSec} ث", "$label ${done}/${totalSec}s"))
        }
    }

    private fun installFromIso(context: Context, ramMb: Int, progress: (String) -> Unit) {
        val isoSrc = File(context.filesDir, "input.iso")
        if (!isoSrc.exists()) return
        val isoTmp = File(TMP_DIR, "input.iso")
        if (!RootShell.fileExists(isoTmp.absolutePath)) {
            RootShell.runOk("cp ${RootShell.q(isoSrc.absolutePath)} ${RootShell.q(isoTmp.absolutePath)}")
        }
        // التثبيت على قرص raw الأول (مثبتات قديمة بتفشل في تقسيم qcow2) وبعدين يتحول
        val sizeMb = context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE)
            .getInt("disk_size_mb", 512).coerceIn(256, 8192)
        RootShell.runOk("rm -f ${RootShell.q("$TMP_DIR/disk.raw")}")
        RootShell.runOk("LD_LIBRARY_PATH=$TMP_DIR/usr/lib $TMP_DIR/usr/bin/qemu-img create -f raw ${RootShell.q("$TMP_DIR/disk.raw")} ${sizeMb}M")
        writeInstallScript(context, ramMb)
        progress(tr(context, "تثبيت المايكروتك من ISO (كام دقيقة)...", "Installing MikroTik from ISO (a few minutes)..."))
        if (!launchScript("run-install.sh", "install.log")) return
        if (!waitQmpUp(30)) return
        sleepWithProgress(context, 120, tr(context, "انتظار إقلاع مثبت النسخة من القرص المضغوط...", "Waiting for the installer to boot from CD..."), progress)
        qmpType("a"); Thread.sleep(2000)
        qmpType("i"); Thread.sleep(4000)
        qmpType("n"); Thread.sleep(4000)
        qmpType("y")
        progress(tr(context, "جارٍ تثبيت الحزم...", "Installing packages..."))
        sleepWithProgress(context, 300, tr(context, "تثبيت حزم RouterOS على القرص...", "Installing RouterOS packages to disk..."), progress)
        qmpType("\n")
        Thread.sleep(15_000)
        runCatching { qmpCommand("quit") }
        if (!waitPidGone(30)) {
            pidNumber()?.let { RootShell.runOk("kill $it") }
            waitPidGone(10)
        }
        RootShell.runOk(
            "LD_LIBRARY_PATH=$TMP_DIR/usr/lib $TMP_DIR/usr/bin/qemu-img convert -f raw -O qcow2 " +
                "${RootShell.q("$TMP_DIR/disk.raw")} ${RootShell.q("$TMP_DIR/disk.qcow2")}"
        )
        RootShell.runOk("cp ${RootShell.q("$TMP_DIR/disk.qcow2")} ${RootShell.q(diskFile(context).absolutePath)}")
    }

    /** لقطة شاشة كونسول المحاكي الحالية (لصفحة المحاكي في الواجهة). */
    fun screendump(context: Context): File? {
        val f = File(context.filesDir, "console.ppm")
        runCatching { f.delete() }
        return if (qmpHuman("screendump ${f.absolutePath}") && f.exists()) f else null
    }

    /** كتابة نص في كونسول المحاكي مع Enter (للأوامر من صفحة المحاكي). */
    fun typeCommand(text: String) {
        qmpType(text + "\n")
    }

    /** مفتاح خاص في الكونسول مثل ret أو ctrl-c أو up/down. */
    fun sendKey(key: String) {
        qmpHuman("sendkey $key")
    }

    /** تجهيز نسخة مايكروتك مضافة حديثًا للتشغيل: شبكة + هوتسبوت + API من الكونسول، وبعدين إقفال نضيف. */
    /** تنفيذ أمر HMP واحد عبر QMP (جلسة جديدة). */
    private fun qmpHuman(hmp: String): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", QMP_PORT), 5000)
                socket.soTimeout = 8000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = socket.getOutputStream()
                fun readReply() {
                    while (true) {
                        val line = reader.readLine() ?: return
                        if (line.contains("\"return\"") || line.contains("\"error\"")) return
                    }
                }
                reader.readLine()
                writer.write("{\"execute\":\"qmp_capabilities\"}\r\n".toByteArray(Charsets.UTF_8)); writer.flush()
                readReply()
                val escaped = hmp.replace("\\", "\\\\").replace("\"", "\\\"")
                writer.write(
                    "{\"execute\":\"human-monitor-command\",\"arguments\":{\"command-line\":\"$escaped\"}}\r\n"
                        .toByteArray(Charsets.UTF_8)
                )
                writer.flush()
                readReply()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** هاش الصورة + هل النص المضيء فوق بس (شاشة دخول) ولا فيه نص في النص/التحت (شاشات إقلاع وسيطة). */
    private fun ppmStats(file: File): Pair<Long, Boolean>? {
        return try {
            val bytes = file.readBytes()
            var idx = 0
            val toks = mutableListOf<String>()
            while (toks.size < 4 && idx < bytes.size) {
                val b = bytes[idx].toInt() and 0xFF
                if (b == 35) { // تعليق '#'
                    while (idx < bytes.size && bytes[idx] != 10.toByte()) idx++
                    continue
                }
                if (b == 9 || b == 10 || b == 13 || b == 32) { idx++; continue }
                val start = idx
                while (idx < bytes.size) {
                    val c = bytes[idx].toInt() and 0xFF
                    if (c == 9 || c == 10 || c == 13 || c == 32) break
                    idx++
                }
                toks.add(String(bytes, start, idx - start, Charsets.US_ASCII))
            }
            if (toks.size < 4) return null
            val w = toks[1].toIntOrNull() ?: return null
            val hgt = toks[2].toIntOrNull() ?: return null
            idx++ // مسافة واحدة بعد maxval
            var hash = 0L
            var topBright = 0
            var belowBright = 0
            var sampled = 0
            for (y in 0 until hgt) {
                val rowOff = idx + y * w * 3
                if (rowOff + 2 >= bytes.size) break
                for (x in 0 until w) {
                    val o = rowOff + x * 3
                    if (o + 2 >= bytes.size) break
                    val r = bytes[o].toInt() and 0xFF
                    val g = bytes[o + 1].toInt() and 0xFF
                    val bb = bytes[o + 2].toInt() and 0xFF
                    sampled++
                    if (sampled % 997 == 0) hash = hash * 31 + r + g * 256 + bb
                    if (maxOf(r, g, bb) > 200) {
                        if (y < 60) topBright++ else if (y >= 100) belowBright++
                    }
                }
            }
            hash to (topBright > 80 && belowBright < 30)
        } catch (_: Exception) {
            null
        }
    }

    /** يستنى لحد ما شاشة الكونسول تستقر على شكل شاشة الدخول (نص فوق بس) بدل وقت ثابت. */
    private fun waitForLoginPrompt(context: Context, maxSec: Int, progress: (String) -> Unit = {}): Boolean {
        val shot = File(context.filesDir, "prov-screen.ppm")
        var prevHash: Long? = null
        var stable = 0
        var lastTopOnly = false
        var waited = 0
        while (waited < maxSec) {
            Thread.sleep(5000); waited += 5
            progress(tr(context, "انتظار شاشة دخول المايكروتك... ${waited} ث", "Waiting for MikroTik login screen... ${waited}s"))
            runCatching { shot.delete() }
            if (!qmpHuman("screendump ${shot.absolutePath}")) continue
            if (!shot.exists()) continue
            val (hash, topOnly) = ppmStats(shot) ?: continue
            lastTopOnly = topOnly
            if (hash == prevHash) stable++ else stable = 0
            prevHash = hash
            if (stable >= 2 && topOnly) return true
            // شاشة ثابتة وقت طويل بعد إقلاع بطيء = شاشة دخول حتى لو توزيع النص مختلف (نسخ أحدث)
            if (stable >= 2 && waited >= 240) return true
        }
        return stable >= 1 && (lastTopOnly || waited >= 240)
    }

    private fun provisionGuest(
        context: Context,
        user: String,
        loginPass: String,
        setPass: String,
        ramMb: Int,
        progress: (String) -> Unit,
    ) {
        progress(tr(context, "تجهيز نسخة المايكروتك للتشغيل...", "Preparing MikroTik image for use..."))
        writeRunScript(context, ramMb)
        if (!launchScript("run.sh", "provision.log")) return
        if (!waitQmpUp(30)) return
        if (!waitForLoginPrompt(context, 420, progress)) {
            // ما لقيناش شاشة الدخول: ما نكمّلش كتابة على الفاضي وما نعلّمش التجهيز كمكتمل —
            // التشغيل الجاي هيعيد المحاولة من الأول.
            progress(tr(context, "تعذر الوصول لشاشة الدخول — ستتم إعادة التجهيز في التشغيل التالي", "Login screen not reached — provisioning will retry on next start"))
            runCatching { qmpCommand("quit") }
            waitPidGone(15)
            return
        }
        qmpType(user + "\n"); Thread.sleep(3000)
        qmpType(loginPass + "\n"); Thread.sleep(3000)
        if (loginPass.isBlank()) {
            // أول دخول بباسورد فاضي في النسخ الجديدة بيطلب تعيين باسورد جديد مرتين؛
            // لو المستخدم سابه فاضي نكتب باسورد افتراضي ونحفظه محليًا عشان الـ API يفضل شغال
            val effectiveSetPass = setPass.ifBlank { "test1234" }
            qmpType(effectiveSetPass + "\n"); Thread.sleep(2500)
            qmpType(effectiveSetPass + "\n"); Thread.sleep(2500)
            if (setPass.isBlank()) {
                context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).edit()
                    .putString("admin_pass", effectiveSetPass).apply()
            }
        }
        qmpType("\n"); Thread.sleep(2000)
        if (setPass.isNotBlank()) {
            qmpType("/user set $user password=$setPass\n"); Thread.sleep(2500)
        }
        val commands = listOf(
            // سيرفرات هوتسبوت موجودة من النسخة الأصلية (VirtualBox) بتتعارض مع سيرفر التطبيق
            // في المنافذ والإعدادات — بنشيلها ونعمل سيرفر التطبيق من جديد، من غير لمس
            // اليوزرات ولا البروفايلات (بتفضل زي ما هي).
            "/ip hotspot remove hs",
            "/ip hotspot remove hotspot1",
            "/ip hotspot remove hotspot",
            "/ip address add address=192.168.88.2/24 interface=ether1",
            "/ip address add address=192.168.215.235/24 interface=ether1",
            "/ip dhcp-client add interface=ether2 disabled=no",
            "/ip route add dst-address=192.168.215.0/24 gateway=192.168.88.1",
            "/ip firewall nat add chain=srcnat out-interface=ether2 action=masquerade",
            "/ip dns set servers=8.8.8.8 allow-remote-requests=yes",
            "/ip service enable api",
            "/ip pool add name=hotspot-pool ranges=192.168.215.100-192.168.215.200",
            "/ip hotspot profile add name=hs-profile hotspot-address=192.168.215.235 dns-name=portal.local login-by=http-chap,http-pap",
            "/ip hotspot user add name=testuser password=test1234",
            "/ip hotspot add name=hs interface=ether1 profile=hs-profile address-pool=hotspot-pool",
            "/ip hotspot enable hs",
            "/ip dns static add name=portal.local address=192.168.215.235",
        )
        for (cmd in commands) {
            progress(tr(context, "تنفيذ على المايكروتك: ${cmd.take(48)}", "Running on MikroTik: ${cmd.take(48)}"))
            qmpType(cmd + "\n")
            Thread.sleep(2500)
        }
        qmpType("/system shutdown\n"); Thread.sleep(3000)
        qmpType("y\n")
        if (!waitPidGone(60)) {
            runCatching { qmpCommand("quit") }
            waitPidGone(15)
        }
        RootShell.runOk("cp ${RootShell.q("$TMP_DIR/disk.qcow2")} ${RootShell.q(diskFile(context).absolutePath)}")
        context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE).edit()
            .putBoolean("provisioned_v1", true).apply()
    }

    // ---------- QMP ----------

    private fun qmpCommand(command: String): String? {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", QMP_PORT), 2500)
                socket.soTimeout = 4000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = socket.getOutputStream()
                reader.readLine() // greeting
                fun send(json: String) {
                    writer.write((json + "\r\n").toByteArray(Charsets.UTF_8))
                    writer.flush()
                }
                fun readReply(): String {
                    while (true) {
                        val line = reader.readLine() ?: return ""
                        if (line.contains("\"return\"") || line.contains("\"error\"")) return line
                    }
                }
                send("""{"execute":"qmp_capabilities"}""")
                readReply()
                send("""{"execute":"$command"}""")
                readReply()
            }
        } catch (e: Exception) {
            Log.d("VmManager", "qmp $command failed: ${e.message}")
            null
        }
    }

    /** true/false = حالة VM من QMP، null = QMP مش بيرد. */
    fun qmpStatus(): Boolean? {
        val reply = qmpCommand("query-status") ?: return null
        return when {
            reply.contains("\"running\": true") -> true
            reply.contains("\"running\": false") -> false
            else -> null
        }
    }
}

/** فاكك tar (ustar + GNU longname + pax) من الستريم لمجلد، مع الروابط الرمزية والصلاحيات. */
object TarExtractor {
    fun extract(input: InputStream, destDir: File) {
        destDir.mkdirs()
        // ملحوظة: canonicalPath بيحوّل /data/data لـ /data/user/0 فالمقارنة بالمسار المطلق الطبيعي هي اللي تنفع هنا.
        val destCanon = java.nio.file.Paths.get(destDir.absolutePath).normalize().toString()
        var nextName: String? = null
        var nextLink: String? = null
        val buffer = ByteArray(512)
        while (true) {
            if (!readFully(input, buffer)) break
            if (buffer.all { it == 0.toByte() }) break
            val header = buffer.copyOf()
            val rawName = field(header, 0, 100)
            val mode = field(header, 100, 108).trim().toIntOrNull(8) ?: 0
            val size = field(header, 124, 136).trim().toLongOrNull(8) ?: 0L
            val type = header[156].toInt().toChar()
            val rawLink = field(header, 157, 257)
            val prefix = field(header, 345, 500)
            var name = nextName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            var link = nextLink ?: rawLink
            nextName = null; nextLink = null

            when (type) {
                'L' -> {
                    val data = readBytes(input, size)
                    nextName = String(data, Charsets.UTF_8).trim('\u0000')
                    skipToBlock(input, size)
                    continue
                }
                'K' -> {
                    val data = readBytes(input, size)
                    nextLink = String(data, Charsets.UTF_8).trim('\u0000')
                    skipToBlock(input, size)
                    continue
                }
                'x', 'g' -> {
                    val data = readBytes(input, size)
                    parsePax(String(data, Charsets.UTF_8)).let { map ->
                        map["path"]?.let { name = it }
                        map["linkpath"]?.let { link = it }
                    }
                    skipToBlock(input, size)
                    continue
                }
            }

            val rel = name.trimStart('/', '\\')
            if (rel.isEmpty()) {
                skipToBlock(input, size)
                continue
            }
            val target = File(destDir, rel)
            val normalized = java.nio.file.Paths.get(target.absolutePath).normalize().toString()
            if (!normalized.startsWith(destCanon)) {
                skipToBlock(input, size)
                continue
            }
            when (type) {
                '5' -> {
                    target.mkdirs()
                    if (mode != 0) runCatching { Os.chmod(target.absolutePath, mode) }
                }
                '2' -> {
                    target.parentFile?.mkdirs()
                    deleteQuietly(target)
                    Os.symlink(link, target.absolutePath)
                }
                '1' -> {
                    target.parentFile?.mkdirs()
                    deleteQuietly(target)
                    val src = File(destDir, link.trimStart('/', '\\'))
                    try {
                        Os.link(src.absolutePath, target.absolutePath)
                    } catch (_: Exception) {
                        if (src.exists()) src.copyTo(target)
                    }
                }
                else -> {
                    target.parentFile?.mkdirs()
                    deleteQuietly(target)
                    target.outputStream().use { out ->
                        var remaining = size
                        val chunk = ByteArray(8192)
                        while (remaining > 0) {
                            val read = input.read(chunk, 0, minOf(chunk.size.toLong(), remaining).toInt())
                            if (read < 0) break
                            out.write(chunk, 0, read)
                            remaining -= read
                        }
                    }
                    if (mode != 0) runCatching { Os.chmod(target.absolutePath, mode) }
                    // تخطي بايتات المحاذاة (padding) لحد نهاية البلوك 512
                    val padding = (512 - (size % 512)) % 512
                    if (padding > 0) {
                        val padBuf = ByteArray(padding.toInt())
                        var readTotal = 0
                        while (readTotal < padBuf.size) {
                            val r = input.read(padBuf, readTotal, padBuf.size - readTotal)
                            if (r < 0) break
                            readTotal += r
                        }
                    }
                }
            }
            if (type == '5' || type == '2' || type == '1') {
                skipToBlock(input, size)
            }
        }
    }

    private fun field(header: ByteArray, offset: Int, endExclusive: Int): String {
        var len = endExclusive - offset
        while (len > 0 && header[offset + len - 1] == 0.toByte()) len--
        return String(header, offset, len, Charsets.UTF_8)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val read = input.read(buf, off, buf.size - off)
            if (read < 0) return false
            off += read
        }
        return true
    }

    private fun readBytes(input: InputStream, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(size, 1_000_000L).toInt())
        var remaining = size
        val chunk = ByteArray(8192)
        while (remaining > 0) {
            val read = input.read(chunk, 0, minOf(chunk.size.toLong(), remaining).toInt())
            if (read < 0) break
            out.write(chunk, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun skipToBlock(input: InputStream, size: Long) {
        val padded = ((size + 511) / 512) * 512
        var remaining = padded
        val chunk = ByteArray(8192)
        while (remaining > 0) {
            val read = input.read(chunk, 0, minOf(chunk.size.toLong(), remaining).toInt())
            if (read < 0) break
            remaining -= read
        }
    }

    private fun parsePax(data: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var i = 0
        while (i < data.length) {
            val space = data.indexOf(' ', i)
            if (space < 0) break
            val len = data.substring(i, space).toIntOrNull() ?: break
            if (len <= 0 || i + len > data.length) break
            val record = data.substring(space + 1, i + len).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) map[record.substring(0, eq)] = record.substring(eq + 1)
            i += len
        }
        return map
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists() || Os.lstat(file.absolutePath).st_mode != 0) {
                // lstat بيرمي لو الملف مش موجود؛ امسح على أي حال
            }
        } catch (_: Exception) {
        }
        runCatching {
            if (file.isDirectory && !java.nio.file.Files.isSymbolicLink(file.toPath())) file.deleteRecursively() else file.delete()
        }
    }
}
