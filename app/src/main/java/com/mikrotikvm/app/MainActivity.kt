package com.mikrotikvm.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContent {
            AppRoot()
        }
    }
}

private data class StepUi(val label: String, val done: Boolean, val current: Boolean)

private fun fmtBytes(v: String?): String {
    val n = v?.toLongOrNull() ?: 0L
    return when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> "${n / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0)
    }
}

private fun displayNameOf(ctx: Context, uri: Uri): String {
    var name = ""
    try {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) name = c.getString(i) ?: ""
            }
        }
    } catch (_: Exception) {
    }
    return name
}

/** يستخرج الإصدار الرئيسي (2,3,4,5,6...) من اسم الملف مثل mikrotik-4.17.iso */
private fun parseMajor(name: String): Int {
    val m = Regex("""(\d+)\.(\d+)""").find(name) ?: return 0
    return m.groupValues[1].toIntOrNull() ?: 0
}

/** يستخرج (الرئيسي.الفرعي) من اسم الملف مثل mikrotik-6.49.17.iso */
private fun parseVersion(name: String): Pair<Int, Int> {
    val m = Regex("""(\d+)\.(\d+)""").find(name) ?: return 0 to 0
    val major = m.groupValues[1].toIntOrNull() ?: 0
    val minor = m.groupValues[2].toIntOrNull() ?: 0
    return major to minor
}

/** تصنيف دعم النسخة: 1=قابلة للاختيار (أي x86 حتى 6.x)، 0=غير مدعومة (7+)، -1=غير معروفة من الاسم */
private fun versionSupport(major: Int, minor: Int): Int {
    if (major == 0) return -1
    val supported = major in 2..6
    return if (supported) 1 else 0
}

/** فحص محتوى ISO: نسخ مايكروتك بصمتها في الـ Volume Label هي "MikroTik" — أي ملف تاني مرفوض. */
private fun isMikroTikIso(file: java.io.File): Boolean {
    return try {
        file.inputStream().use { inp ->
            var skipped = 0L
            val target = 32768L + 40
            while (skipped < target) {
                val n = inp.skip(target - skipped)
                if (n <= 0L) break
                skipped += n
            }
            if (skipped < target) return false
            val buf = ByteArray(32)
            var read = 0
            while (read < buf.size) {
                val n = inp.read(buf, read, buf.size - read)
                if (n < 0) break
                read += n
            }
            read >= 8 && String(buf, 0, read, Charsets.US_ASCII).trim()
                .equals("MikroTik", ignoreCase = true)
        }
    } catch (_: Exception) {
        false
    }
}

/** فحص محتوى قرص جاهز: qcow2 أو VDI أو VMDK أو VHD/VHDX أو OVA (أرشيف tar). */
private fun isDiskImageContent(file: java.io.File): Boolean {
    return try {
        file.inputStream().use { inp ->
            val head = ByteArray(512)
            var read = 0
            while (read < head.size) {
                val n = inp.read(head, read, head.size - read)
                if (n < 0) break
                read += n
            }
            if (read < 4) return false
            val magic8 = String(head, 0, minOf(read, 8), Charsets.US_ASCII)
            when {
                head[0] == 0x51.toByte() && head[1] == 0x46.toByte() &&
                    head[2] == 0x49.toByte() && head[3] == 0xFB.toByte() -> true
                magic8.startsWith("KDMV") -> true
                magic8.startsWith("vhdxfile") -> true
                read >= 68 && head[64] == 0x7F.toByte() && head[65] == 0x10.toByte() &&
                    head[66] == 0xDA.toByte() && head[67] == 0xBE.toByte() -> true
                read >= 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar" -> true
                else -> {
                    val len = file.length()
                    if (len <= 512) {
                        false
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
                            r2 >= 8 && String(foot, 0, 8, Charsets.US_ASCII) == "conectix"
                        }
                    }
                }
            }
        }
    } catch (_: Exception) {
        false
    }
}

private data class BattInfo(val pct: Int, val charging: Boolean, val thermal: Int)

private fun batteryInfo(ctx: Context): BattInfo {
    val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = sticky?.getIntExtra("level", 0) ?: 0
    val scale = sticky?.getIntExtra("scale", 100) ?: 100
    val pct = if (scale > 0) level * 100 / scale else 0
    val status = sticky?.getIntExtra("status", 0) ?: 0
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val thermal = try {
        pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
    } catch (_: Exception) {
        0
    }
    return BattInfo(pct, charging, thermal)
}

private fun thermalLabel(s: S, code: Int): String = when (code) {
    PowerManager.THERMAL_STATUS_LIGHT -> s.thermalLight
    PowerManager.THERMAL_STATUS_MODERATE -> s.thermalModerate
    PowerManager.THERMAL_STATUS_SEVERE -> s.thermalSevere
    PowerManager.THERMAL_STATUS_CRITICAL, PowerManager.THERMAL_STATUS_EMERGENCY,
    PowerManager.THERMAL_STATUS_SHUTDOWN -> s.thermalCritical
    else -> s.thermalOk
}

/** فك ملف مضغوط لملفات مسطحة (بدون مجلدات) — لفك قوالب صفحة الدخول. */
private fun unzipFlat(input: java.io.InputStream, outDir: java.io.File): List<java.io.File> {
    val files = mutableListOf<java.io.File>()
    java.util.zip.ZipInputStream(input).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            if (!entry.isDirectory) {
                val name = java.io.File(entry.name).name
                if (name.isNotBlank()) {
                    val f = java.io.File(outDir, name)
                    f.outputStream().use { zip.copyTo(it) }
                    files.add(f)
                }
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }
    }
    return files
}

// ---------------- النصوص عربي / إنجليزي ----------------

private data class S(
    val appTitle: String,
    val subtitle: String,
    val tabControl: String,
    val tabStatus: String,
    val tabConsole: String,
    val tabWeb: String,
    val tabSettings: String,
    val stopped: String,
    val booting: String,
    val ready: String,
    val readyHint: String,
    val startVm: String,
    val stopVm: String,
    val startAp: String,
    val stopAp: String,
    val noteMiniHotspot: String,
    val vmLog: String,
    val refresh: String,
    val starting: String,
    val stopping: String,
    val startFailed: String,
    val errorPrefix: String,
    val rootNotAvailable: String,
    val appearance: String,
    val language: String,
    val themeMode: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val dynamicColors: String,
    val vmSettings: String,
    val ramLabel: String,
    val ramHint: String,
    val autoStartLabel: String,
    val autoApLabel: String,
    val wifiSettings: String,
    val ssidLabel: String,
    val ssidHint: String,
    val mikroSettings: String,
    val currentPassLabel: String,
    val newPassLabel: String,
    val saveLocal: String,
    val saved: String,
    val changePassOnMikro: String,
    val passChanged: String,
    val hotspotSettings: String,
    val hsEnabled: String,
    val idleTimeoutLabel: String,
    val loginMethods: String,
    val methodChap: String,
    val methodPap: String,
    val dnsServersLabel: String,
    val applyMikro: String,
    val applied: String,
    val appliedHint: String,
    val loadSettings: String,
    val loading: String,
    val addUserTitle: String,
    val userName: String,
    val userPass: String,
    val userComment: String,
    val addUser: String,
    val deleteUser: String,
    val confirmDelete: String,
    val cancel: String,
    val noUsers: String,
    val profile: String,
    val disabled: String,
    val enabled: String,
    val userAdded: String,
    val userDeleted: String,
    val noClients: String,
    val session: String,
    val version: String,
    val uptime: String,
    val processor: String,
    val memory: String,
    val disk: String,
    val board: String,
    val interfaces: String,
    val cores: String,
    val load: String,
    val freeOf: String,
    val refreshMikro: String,
    val refreshClients: String,
    val refreshUsers: String,
    val webHint: String,
    val apiErrorPrefix: String,
    val needOneMethod: String,
    val stepsTitle: String,
    val stepFiles: String,
    val stepVm: String,
    val stepApi: String,
    val stepReady: String,
    val backupTitle: String,
    val backupExport: String,
    val backupImport: String,
    val backupHint: String,
    val backupDone: String,
    val restoreDone: String,
    val download: String,
    val upload: String,
    val notifReadyTitle: String,
    val notifReadyText: String,
    val deviceStats: String,
    val batteryTemp: String,
    val cpuTemp: String,
    val thermalStatus: String,
    val thermalOk: String,
    val thermalLight: String,
    val thermalModerate: String,
    val thermalSevere: String,
    val thermalCritical: String,
    val qemuCpu: String,
    val qemuRam: String,
    val qemuRuntime: String,
    val autoBatt: String,
    val battThreshold: String,
    val autoThermal: String,
    val autoStoppedBatt: String,
    val autoStoppedThermal: String,
    val safeStopping: String,
    val profilesTitle: String,
    val addProfile: String,
    val profileName: String,
    val dnsNameLabel: String,
    val activeProfile: String,
    val setActiveProfile: String,
    val deleteProfile: String,
    val loginPageTitle: String,
    val tplDark: String,
    val tplLight: String,
    val tplGlass: String,
    val tplClassic: String,
    val applyTemplate: String,
    val restoreDefault: String,
    val uploadZip: String,
    val currentTemplate: String,
    val templateApplied: String,
    val templateRestored: String,
    val templateFailed: String,
    val dhcpEnable: String,
    val dhcpHint: String,
    val setupTitle: String,
    val setupHint: String,
    val pickIso: String,
    val pickDisk: String,
    val adminUserLabel: String,
    val apRunning: String,
    val apStopped: String,
    val showPass: String,
    val hidePass: String,
    val wizardTitle: String,
    val wizardHint: String,
    val supportedRange: String,
    val sourceIso: String,
    val sourceDisk: String,
    val chooseFile: String,
    val chosenFile: String,
    val versionTooNew: String,
    val versionTooOld: String,
    val versionOldWarn: String,
    val versionUnknown: String,
    val versionPickTitle: String,
    val versionPickHint: String,
    val versionAuto: String,
    val versionOther5: String,
    val versionOld3: String,
    val forceStopTitle: String,
    val forceStopMsg: String,
    val forceStopConfirm: String,
    val forceStopping: String,
    val importFailed: String,
    val diskSizeLabel: String,
    val credsTitle: String,
    val credsHint: String,
    val isoCredsHint: String,
    val startSetup: String,
    val changeVersion: String,
    val stopVmFirst: String,
    val cancelSetup: String,
    val netSourceTitle: String,
    val netAuto: String,
    val netWifi: String,
    val netData: String,
    val netSourceHint: String,
    val apBandTitle: String,
    val band24: String,
    val band5: String,
    val bandHint: String,
    val liveLogTitle: String,
    val clearLog: String,
    val webExternal: String,
    val webDesktop: String,
    val webMobile: String,
    val needFileFirst: String,
    val mustBeMikroTik: String,
    val wipeTitle: String,
    val wipeWarn: String,
    val wipeConfirm: String,
    val clientLoginLinkTitle: String,
    val clientLoginLinkHint: String,
    val linkCopied: String,
    val dhcpRestartTitle: String,
    val dhcpRestartWarn: String,
    val restartNow: String,
    val keyboardLabel: String,
    val sendCmd: String,
    val typeHint: String,
    val copyLog: String,
    val logCopied: String,
    val consoleCmd: String,
    val clientJoined: String,
    val clientLeft: String,
)

private val ArStrings = S(
    appTitle = "MikroTik VM",
    subtitle = "RouterOS جوه QEMU على الموبايل — التحكم عن طريق API المايكروتك",
    tabControl = "التحكم",
    tabStatus = "المايكروتك",
    tabConsole = "المحاكي",
    tabWeb = "الويب",
    tabSettings = "الإعدادات",
    stopped = "المحاكي متوقف",
    booting = "المايكروتك بيقلع...",
    ready = "المايكروتك جاهز ✅",
    readyHint = "التحكم وصفحة الدخول شغالين",
    startVm = "تشغيل المحاكي",
    stopVm = "إيقاف",
    startAp = "تشغيل الهوتسبوت",
    stopAp = "إيقاف الهوتسبوت",
    noteMiniHotspot = "ملحوظة: لو تطبيق MiniHotspot شغال على نفس الجهاز، وقّفه قبل ما تشغّل المحاكي هنا عشان الاتنين بيستخدموا نفس الهوتسبوت.",
    vmLog = "سجل المحاكي",
    refresh = "تحديث",
    starting = "تشغيل المحاكي...",
    stopping = "إيقاف المحاكي...",
    startFailed = "فشل التشغيل — بص على السجل تحت",
    errorPrefix = "خطأ في التشغيل: ",
    rootNotAvailable = "الروت مش متاح أو لسه ما اتوافقش عليه في Magisk — اسمح للتطبيق بالروت مرة واحدة.",
    appearance = "المظهر",
    language = "اللغة",
    themeMode = "الوضع الليلي",
    themeSystem = "النظام",
    themeLight = "نهاري",
    themeDark = "ليلي",
    dynamicColors = "ألوان Material You من خلفية الجهاز",
    vmSettings = "المحاكي",
    ramLabel = "حجم رامات المحاكي",
    ramHint = "يسري عند التشغيل القادم. 512MB متوازنة للجهاز ده؛ الأعلى أبطأ في الإقلاع.",
    autoStartLabel = "بدء المحاكي تلقائيًا عند فتح التطبيق",
    autoApLabel = "تشغيل هوتسبوت الواي فاي مع المحاكي",
    wifiSettings = "شبكة الواي فاي",
    ssidLabel = "اسم شبكة الهوتسبوت (SSID)",
    ssidHint = "بيتسجل ويستخدم عند تشغيل الهوتسبوت أو المحاكي",
    mikroSettings = "المايكروتك",
    currentPassLabel = "باسورد الأدمن الحالي (للاتصال بـ API)",
    newPassLabel = "باسورد أدمن جديد للمايكروتك",
    saveLocal = "حفظ محليًا",
    saved = "اتحفظ ✅",
    changePassOnMikro = "تغيير الباسورد على المايكروتك",
    passChanged = "اتغير على المايكروتك واتحفظ محليًا ✅",
    hotspotSettings = "الهوتسبوت والـ DNS",
    hsEnabled = "سيرفر الهوتسبوت مفعّل",
    idleTimeoutLabel = "زمن خمول العميل (بالدقائق)",
    loginMethods = "طرق تسجيل الدخول",
    methodChap = "HTTP-CHAP (مشفر)",
    methodPap = "HTTP-PAP (عادي)",
    dnsServersLabel = "خوادم DNS (افصل بينهم بفاصلة)",
    applyMikro = "تطبيق على المايكروتك",
    applied = "اتطبق على المايكروتك ✅",
    appliedHint = "القيم دي بتتقرأ من المايكروتك الحالي أول ما تفتح الإعدادات وهي شغالة.",
    loadSettings = "قراءة الإعدادات من المايكروتك",
    loading = "جارٍ التحميل...",
    addUserTitle = "إضافة مستخدم هوتسبوت",
    userName = "اسم المستخدم",
    userPass = "كلمة السر",
    userComment = "ملاحظة (اختياري)",
    addUser = "إضافة",
    deleteUser = "حذف المستخدم",
    confirmDelete = "متأكد إنك عايز تحذف المستخدم ده؟",
    cancel = "إلغاء",
    noUsers = "مفيش مستخدمين هوتسبوت.",
    profile = "البروفايل",
    disabled = "مقفول",
    enabled = "مفعّل",
    userAdded = "اتضاف ✅",
    userDeleted = "اتحذف ✅",
    noClients = "مفيش عملاء هوتسبوت نشطين دلوقتي.",
    session = "مدة الجلسة",
    version = "إصدار RouterOS",
    uptime = "وقت التشغيل",
    processor = "المعالج",
    memory = "الرامات",
    disk = "مساحة القرص",
    board = "اللوحة",
    interfaces = "الواجهات",
    cores = "نواة",
    load = "تحميل",
    freeOf = "فاضية من",
    refreshMikro = "تحديث من المايكروتك",
    refreshClients = "تحديث العملاء",
    refreshUsers = "تحديث المستخدمين",
    webHint = "صفحة ويب المايكروتك (WebFig) عن طريق تحويل المحاكي المحلي",
    apiErrorPrefix = "خطأ API: ",
    needOneMethod = "اختار طريقة دخول واحدة على الأقل",
    stepsTitle = "خطوات التشغيل",
    stepFiles = "ملفات المحاكي جاهزة",
    stepVm = "المحاكي شغال (QEMU)",
    stepApi = "المايكروتك بيرد على API",
    stepReady = "جاهز للعملاء (الهوتسبوت)",
    backupTitle = "نسخة احتياطية للقرص",
    backupExport = "تصدير نسخة احتياطية",
    backupImport = "استيراد قرص",
    backupHint = "التصدير والاستيراد والمحاكي واقف عشان النسخة تبقى سليمة",
    backupDone = "اتصدّرت النسخة الاحتياطية ✅",
    restoreDone = "اتستورد القرص — شغّل المحاكي عشان يبدأ بيه ✅",
    download = "تنزيل",
    upload = "رفع",
    notifReadyTitle = "المايكروتك جاهز ✅",
    notifReadyText = "التحكم وصفحة الدخول شغالين — جرّب WinBox أو اتصل بالهوتسبوت",
    deviceStats = "الجهاز والمحاكي",
    batteryTemp = "حرارة البطارية",
    cpuTemp = "حرارة المعالج",
    thermalStatus = "الحالة الحرارية",
    thermalOk = "طبيعية",
    thermalLight = "خفيفة",
    thermalModerate = "متوسطة",
    thermalSevere = "عالية",
    thermalCritical = "حرجة",
    qemuCpu = "معالج المحاكي (QEMU)",
    qemuRam = "رامات المحاكي",
    qemuRuntime = "مدة تشغيل المحاكي",
    autoBatt = "إيقاف آمن تلقائي عند انخفاض البطارية",
    battThreshold = "حد البطارية",
    autoThermal = "إيقاف آمن تلقائي عند السخونية الشديدة",
    autoStoppedBatt = "إيقاف آمن تلقائي: البطارية وصلت",
    autoStoppedThermal = "إيقاف آمن تلقائي: حرارة الجهاز عالية",
    safeStopping = "إيقاف آمن جارٍ...",
    profilesTitle = "بروفايلات الهوتسبوت",
    addProfile = "إضافة بروفايل",
    profileName = "اسم البروفايل",
    dnsNameLabel = "اسم صفحة الدخول (DNS)",
    activeProfile = "الحالي",
    setActiveProfile = "تعيين كنشط",
    deleteProfile = "حذف البروفايل",
    loginPageTitle = "صفحة الدخول",
    tplDark = "داكن عصري",
    tplLight = "فاتح بسيط",
    tplGlass = "زجاجي",
    tplClassic = "كلاسيكي",
    applyTemplate = "تطبيق",
    restoreDefault = "رجوع للأصلي",
    uploadZip = "رفع ملف مضغوط من جهازي",
    currentTemplate = "الحالي",
    templateApplied = "اتطبقت صفحة الدخول ✅",
    templateRestored = "رجعت للأصلية ✅",
    templateFailed = "فشل تطبيق صفحة الدخول: ",
    dhcpEnable = "تفعيل DHCP من المايكروتك",
    dhcpHint = "بيوزع العناوين من المايكروتك نفسه عن طريق المرحّل — dnsmasq بتاع أندرويد بيقف وقت التشغيل. محتاج باسورد الأدمن الصح في خانة الباسورد فوق.",
    setupTitle = "إعداد أول مرة — اختر نسخة المايكروتك",
    setupHint = "التطبيق من غير نسخة مايكروتك مدمجة. اختر ملف ISO للتثبيت التلقائي، أو قرص جاهز (qcow2/vdi)، واكتب بيانات الدخول — التطبيق هيجهّزها للتشغيل على طول.",
    pickIso = "اختيار ملف ISO",
    pickDisk = "اختيار قرص جاهز",
    adminUserLabel = "اسم مستخدم المايكروتك",
    apRunning = "الهوتسبوت شغال",
    apStopped = "الهوتسبوت واقف",
    showPass = "إظهار كلمة السر",
    hidePass = "إخفاء كلمة السر",
    wizardTitle = "إعداد نسخة المايكروتك",
    wizardHint = "اختر نسخة RouterOS نوع x86 وحدد مساحة القرص وحجم الرامات — والتطبيق هيثبتها ويجهزها للتشغيل على طول.",
    supportedRange = "اختر أي نسخة MikroTik x86 (ISO أو قرص VirtualBox جاهز). يُنصح بـ5.15 فأعلى — النسخ الأقدم مجربة وغير مضمونة لظهور تسجيل الدخول التلقائي. نسخ 7 غير مدعومة.",
    sourceIso = "ملف ISO — تثبيت جديد",
    sourceDisk = "قرص جاهز مفعّل / بإعداداتي في مكان تاني",
    chooseFile = "اختيار الملف",
    chosenFile = "الملف المختار",
    versionTooNew = "الإصدار ده 7 أو أحدث — نسخ 7 مش مدعومة في التطبيق. اختر نسخة x86 من 4.10 إلى 6.49+.",
    versionTooOld = "الإصدار ده غير مدعوم.",
    versionOldWarn = "نسخة قديمة: التطبيق هيجرب يشغلها، بس ظهور تسجيل الدخول التلقائي مش مضمون عليها (المختبر الناجح يبدأ من 5.15).",
    versionUnknown = "تعذر التعرف على إصدار مايكروتك من اسم الملف — يجب اختيار نسخة مايكروتك x86 مدعومة، وتأكد إن اسم الملف فيه رقم الإصدار مثل mikrotik-6.49.iso",
    versionPickTitle = "نسخة المايكروتك اللي هشتغل عليها",
    versionPickHint = "اختار النسخة الأقرب لملفك — دي بتحدد نوع الماكينة المناسب والتحذيرات. أو سيبها «تلقائي» وتتاخد من اسم الملف.",
    versionAuto = "تلقائي",
    versionOther5 = "5.x أقدم",
    versionOld3 = "3.x وأقدم",
    forceStopTitle = "إيقاف إجباري؟",
    forceStopMsg = "المحاكي هيتقفل فورًا من غير إطفاء نضيف من المايكروتك. ده مفيد لو لسه بيقلع وعايز تقفله في النص، بس ممكن يبوظ القرص لو كان شغال طبيعي. متأكد؟",
    forceStopConfirm = "إيقاف إجباري",
    forceStopping = "إيقاف إجباري جارٍ...",
    importFailed = "فشل استيراد/تثبيت النسخة — تأكد إن الملف قرص مايكروتك صالح (VDI/VMDK/VHD/qcow2/OVA).",
    diskSizeLabel = "مساحة القرص",
    credsTitle = "بيانات دخول النسخة الجاهزة",
    credsHint = "اكتب اسم المستخدم وكلمة السر بتوع النسخة اللي كنت شغال بيها — التطبيق هيدخل بيها ويعدّل إعداداتها عشان تشتغل على المحاكي والهوتسبوت.",
    isoCredsHint = "النسخة الجديدة هتبدأ من غير باسورد، والتطبيق هيظبط الشبكة والهوتسبوت والباسورد من الإعدادات.",
    startSetup = "ابدأ التثبيت والتجهيز",
    changeVersion = "تغيير نسخة المايكروتك",
    stopVmFirst = "أوقف المحاكي أولاً قبل ما تغيّر النسخة",
    cancelSetup = "رجوع",
    netSourceTitle = "مصدر النت للهوتسبوت",
    netAuto = "تلقائي",
    netWifi = "وايفاي",
    netData = "بيانات الموبايل",
    netSourceHint = "تلقائي = حسب اتصال الجهاز الحالي. اختيار وايفاي أو بيانات بيجبر المحاكي على الشبكة دي عند التشغيل وتقدر تغيره وانت شغال.",
    apBandTitle = "تردد نقطة الاتصال",
    band24 = "2.4 جيجا",
    band5 = "5 جيجا",
    bandHint = "بيتطبق عند تشغيل نقطة الاتصال — لو غيّرته وهي شغالة، النقطة هتت restart بالتردد الجديد. بعض الأجهزة لا تدعم 5 جيجا كنقطة اتصال.",
    liveLogTitle = "السجل المباشر",
    clearLog = "مسح السجل",
    webExternal = "فتح في المتصفح الخارجي",
    webDesktop = "وضع الكمبيوتر",
    webMobile = "وضع الموبايل",
    needFileFirst = "اختر الملف الأول",
    mustBeMikroTik = "الملف ده مش نسخة مايكروتك x86 صالحة — اختر ملف ISO ببصمة MikroTik أو قرص VirtualBox (qcow2/VDI/VMDK/VHD/OVA). نسخ 7 غير مدعومة.",
    wipeTitle = "حذف كامل لبيانات التطبيق",
    wipeWarn = "ده هيوقف المحاكي ويمسح قرص المايكروتك المحفوظ وكل الإعدادات والبيانات المؤقتة نهائيًا. مش هينفع يتراجع — خلي نسخة احتياطية الأول لو محتاجها.",
    wipeConfirm = "احذف نهائيًا",
    clientLoginLinkTitle = "رابط الويبفيج (من جهاز تاني)",
    clientLoginLinkHint = "افتحه من أي جهاز على الشبكة لفتح واجهة ويب المايكروتك (WebFig) مباشرة.",
    linkCopied = "اتنسخ الرابط ✅",
    dhcpRestartTitle = "تفعيل DHCP من المايكروتك",
    dhcpRestartWarn = "التفعيل محتاج إعادة تشغيل المحاكي عشان مرحّل DHCP يشتغل وdnsmasq الأندرويد يقف. نعيد التشغيل دلوقتي؟",
    restartNow = "إعادة التشغيل",
    keyboardLabel = "لوحة المفاتيح",
    sendCmd = "إرسال",
    typeHint = "اكتب أمر المايكروتك هنا...",
    copyLog = "نسخ السجل",
    logCopied = "اتنسخ السجل ✅",
    consoleCmd = "أمر كونسول",
    clientJoined = "دخل عميل الهوتسبوت",
    clientLeft = "خرج عميل الهوتسبوت",
)

private val EnStrings = S(
    appTitle = "MikroTik VM",
    subtitle = "RouterOS inside QEMU on the phone — control via the MikroTik API",
    tabControl = "Control",
    tabStatus = "MikroTik",
    tabConsole = "Emulator",
    tabWeb = "Web",
    tabSettings = "Settings",
    stopped = "Emulator stopped",
    booting = "MikroTik is booting...",
    ready = "MikroTik is ready ✅",
    readyHint = "Control and the login page are working",
    startVm = "Start emulator",
    stopVm = "Stop",
    startAp = "Start hotspot",
    stopAp = "Stop hotspot",
    noteMiniHotspot = "Note: if MiniHotspot is running on this device, stop it before starting the emulator here — both use the same hotspot.",
    vmLog = "Emulator log",
    refresh = "Refresh",
    starting = "Starting emulator...",
    stopping = "Stopping emulator...",
    startFailed = "Start failed — check the log below",
    errorPrefix = "Start error: ",
    rootNotAvailable = "Root is unavailable or not granted yet in Magisk — grant this app root once.",
    appearance = "Appearance",
    language = "Language",
    themeMode = "Theme",
    themeSystem = "System",
    themeLight = "Light",
    themeDark = "Dark",
    dynamicColors = "Material You colors from your wallpaper",
    vmSettings = "Emulator",
    ramLabel = "Emulator RAM size",
    ramHint = "Applies on the next start. 512MB is balanced for this device; higher boots slower.",
    autoStartLabel = "Start the emulator automatically when the app opens",
    autoApLabel = "Start the Wi-Fi hotspot together with the emulator",
    wifiSettings = "Wi-Fi network",
    ssidLabel = "Hotspot name (SSID)",
    ssidHint = "Saved and used when starting the hotspot or the emulator",
    mikroSettings = "MikroTik",
    currentPassLabel = "Current admin password (for API login)",
    newPassLabel = "New MikroTik admin password",
    saveLocal = "Save locally",
    saved = "Saved ✅",
    changePassOnMikro = "Change password on the MikroTik",
    passChanged = "Changed on the MikroTik and saved locally ✅",
    hotspotSettings = "Hotspot & DNS",
    hsEnabled = "Hotspot server enabled",
    idleTimeoutLabel = "Client idle timeout (minutes)",
    loginMethods = "Login methods",
    methodChap = "HTTP-CHAP (hashed)",
    methodPap = "HTTP-PAP (plain)",
    dnsServersLabel = "DNS servers (separated by commas)",
    applyMikro = "Apply to the MikroTik",
    applied = "Applied to the MikroTik ✅",
    appliedHint = "These values are read from the running MikroTik when you open Settings.",
    loadSettings = "Read settings from the MikroTik",
    loading = "Loading...",
    addUserTitle = "Add a hotspot user",
    userName = "Username",
    userPass = "Password",
    userComment = "Comment (optional)",
    addUser = "Add",
    deleteUser = "Delete user",
    confirmDelete = "Are you sure you want to delete this user?",
    cancel = "Cancel",
    noUsers = "No hotspot users.",
    profile = "Profile",
    disabled = "Disabled",
    enabled = "Enabled",
    userAdded = "Added ✅",
    userDeleted = "Deleted ✅",
    noClients = "No active hotspot clients right now.",
    session = "Session time",
    version = "RouterOS version",
    uptime = "Uptime",
    processor = "Processor",
    memory = "Memory",
    disk = "Disk space",
    board = "Board",
    interfaces = "Interfaces",
    cores = "cores",
    load = "load",
    freeOf = "free of",
    refreshMikro = "Refresh from MikroTik",
    refreshClients = "Refresh clients",
    refreshUsers = "Refresh users",
    webHint = "MikroTik web page (WebFig) via the local emulator forward",
    apiErrorPrefix = "API error: ",
    needOneMethod = "Select at least one login method",
    stepsTitle = "Startup steps",
    stepFiles = "Emulator files ready",
    stepVm = "Emulator running (QEMU)",
    stepApi = "MikroTik answers the API",
    stepReady = "Ready for clients (hotspot)",
    backupTitle = "Disk backup",
    backupExport = "Export backup",
    backupImport = "Import a disk",
    backupHint = "Export and import while the emulator is stopped so the copy stays intact",
    backupDone = "Backup exported ✅",
    restoreDone = "Disk imported — start the emulator to use it ✅",
    download = "Download",
    upload = "Upload",
    notifReadyTitle = "MikroTik is ready ✅",
    notifReadyText = "Control and the login page are working — try WinBox or join the hotspot",
    deviceStats = "Device & emulator",
    batteryTemp = "Battery temperature",
    cpuTemp = "CPU temperature",
    thermalStatus = "Thermal status",
    thermalOk = "Normal",
    thermalLight = "Light",
    thermalModerate = "Moderate",
    thermalSevere = "High",
    thermalCritical = "Critical",
    qemuCpu = "Emulator CPU (QEMU)",
    qemuRam = "Emulator RAM",
    qemuRuntime = "Emulator runtime",
    autoBatt = "Safe auto-shutdown on low battery",
    battThreshold = "Battery threshold",
    autoThermal = "Safe auto-shutdown on severe heat",
    autoStoppedBatt = "Safe auto-shutdown: battery reached",
    autoStoppedThermal = "Safe auto-shutdown: device overheating",
    safeStopping = "Safe shutdown in progress...",
    profilesTitle = "Hotspot profiles",
    addProfile = "Add profile",
    profileName = "Profile name",
    dnsNameLabel = "Login page name (DNS)",
    activeProfile = "Active",
    setActiveProfile = "Set active",
    deleteProfile = "Delete profile",
    loginPageTitle = "Login page",
    tplDark = "Modern dark",
    tplLight = "Simple light",
    tplGlass = "Glass",
    tplClassic = "Classic",
    applyTemplate = "Apply",
    restoreDefault = "Restore default",
    uploadZip = "Upload a zip from my device",
    currentTemplate = "Current",
    templateApplied = "Login page applied ✅",
    templateRestored = "Restored to default ✅",
    templateFailed = "Failed to apply the login page: ",
    dhcpEnable = "Enable DHCP on the MikroTik",
    dhcpHint = "Distributes addresses from the MikroTik itself via the relay — Android dnsmasq stops while running. Needs the correct admin password above.",
    setupTitle = "First-time setup — choose a MikroTik image",
    setupHint = "The app ships without a MikroTik image. Pick an ISO for automatic installation, or a ready disk (qcow2/vdi), and enter the login credentials — the app will prepare it to run right away.",
    pickIso = "Pick an ISO file",
    pickDisk = "Pick a ready disk",
    adminUserLabel = "MikroTik username",
    apRunning = "Hotspot is on",
    apStopped = "Hotspot is off",
    showPass = "Show password",
    hidePass = "Hide password",
    wizardTitle = "MikroTik image setup",
    wizardHint = "Pick an x86 RouterOS image, choose disk size and RAM — the app will install and prepare it for you.",
    supportedRange = "Pick any MikroTik x86 image (ISO or ready VirtualBox disk). 5.15 or newer is recommended — older versions are tested but automatic sign-in appearance is not guaranteed. Version 7 is not supported.",
    sourceIso = "ISO file — fresh install",
    sourceDisk = "Ready activated disk / my existing config elsewhere",
    chooseFile = "Choose file",
    chosenFile = "Selected file",
    versionTooNew = "This is version 7 or newer — version 7 is not supported. Pick an x86 image from 4.10 to 6.49+.",
    versionTooOld = "This version is not supported.",
    versionOldWarn = "Old version: the app will try to run it, but automatic sign-in appearance is not guaranteed (tested working from 5.15).",
    versionUnknown = "Could not identify a MikroTik version from the file name — you must pick a supported x86 MikroTik image, and make sure the file name contains the version like mikrotik-6.49.iso",
    versionPickTitle = "MikroTik version I'll use",
    versionPickHint = "Pick the closest version to your file — it sets the machine type and warnings. Or leave it on Auto from the file name.",
    versionAuto = "Auto",
    versionOther5 = "Older 5.x",
    versionOld3 = "3.x & older",
    forceStopTitle = "Force stop?",
    forceStopMsg = "The emulator will be killed immediately without a clean guest shutdown. This is useful mid-boot, but it can corrupt the disk if the guest was running normally. Continue?",
    forceStopConfirm = "Force stop",
    forceStopping = "Force stopping...",
    importFailed = "Import/install failed — make sure the file is a valid MikroTik disk (VDI/VMDK/VHD/qcow2/OVA).",
    diskSizeLabel = "Disk size",
    credsTitle = "Ready image login credentials",
    credsHint = "Enter the username and password of the image you were using — the app will log in with them and adapt its settings for the emulator and hotspot.",
    isoCredsHint = "A fresh image starts with no password; the app will set up the network, hotspot and password from Settings.",
    startSetup = "Start install & prepare",
    changeVersion = "Change MikroTik image",
    stopVmFirst = "Stop the emulator first before changing the image",
    cancelSetup = "Back",
    netSourceTitle = "Hotspot internet source",
    netAuto = "Auto",
    netWifi = "Wi-Fi",
    netData = "Mobile data",
    netSourceHint = "Auto = follows the device's current connection. Wi-Fi or Mobile data forces the emulator onto that network at start; you can also change it while running.",
    apBandTitle = "Hotspot band",
    band24 = "2.4 GHz",
    band5 = "5 GHz",
    bandHint = "Applied when the hotspot starts — if changed while running, the hotspot restarts on the new band. Some devices don't support 5 GHz hotspot.",
    liveLogTitle = "Live log",
    clearLog = "Clear log",
    webExternal = "Open in external browser",
    webDesktop = "Desktop mode",
    webMobile = "Mobile mode",
    needFileFirst = "Pick a file first",
    mustBeMikroTik = "This file is not a valid MikroTik x86 image — pick a MikroTik ISO (MikroTik volume label) or a VirtualBox disk (qcow2/VDI/VMDK/VHD/OVA). Version 7 is not supported.",
    wipeTitle = "Erase all app data",
    wipeWarn = "This stops the emulator and permanently deletes the saved MikroTik disk, all settings and temporary data. This cannot be undone — export a backup first if you need it.",
    wipeConfirm = "Erase permanently",
    clientLoginLinkTitle = "WebFig link (from other devices)",
    clientLoginLinkHint = "Open it from any device on the network to reach the MikroTik web interface (WebFig) directly.",
    linkCopied = "Link copied ✅",
    dhcpRestartTitle = "Enable DHCP on the MikroTik",
    dhcpRestartWarn = "Enabling needs an emulator restart so the DHCP relay starts and Android dnsmasq stops. Restart now?",
    restartNow = "Restart now",
    keyboardLabel = "Keyboard",
    sendCmd = "Send",
    typeHint = "Type a MikroTik command here...",
    copyLog = "Copy log",
    logCopied = "Log copied ✅",
    consoleCmd = "Console command",
    clientJoined = "Hotspot client joined",
    clientLeft = "Hotspot client left",
)

private enum class Tab(val icon: ImageVector) {
    CONTROL(Icons.Filled.PowerSettingsNew),
    STATUS(Icons.Filled.Router),
    CONSOLE(Icons.Filled.Terminal),
    WEB(Icons.Filled.Language),
    SETTINGS(Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE) }

    var lang by remember { mutableStateOf(prefs.getString("lang", "ar") ?: "ar") }
    var themeMode by remember { mutableStateOf(prefs.getString("theme_mode", "system") ?: "system") }
    var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic_color", true)) }

    val s = if (lang == "en") EnStrings else ArStrings
    val dark = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) {
        darkColorScheme(primary = Color(0xFF90CAF9))
    } else {
        lightColorScheme(primary = Color(0xFF0D47A1))
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (lang == "en") LayoutDirection.Ltr else LayoutDirection.Rtl
    ) {
        MaterialTheme(colorScheme = scheme, typography = Typography()) {
            App(s, lang, { v -> lang = v; prefs.edit().putString("lang", v).apply() },
                themeMode, { v -> themeMode = v; prefs.edit().putString("theme_mode", v).apply() },
                dynamic, { v -> dynamic = v; prefs.edit().putBoolean("dynamic_color", v).apply() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(
    s: S,
    lang: String,
    setLang: (String) -> Unit,
    themeMode: String,
    setThemeMode: (String) -> Unit,
    dynamic: Boolean,
    setDynamic: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("mikrotikvm", Context.MODE_PRIVATE) }

    var tab by remember { mutableStateOf(Tab.CONTROL) }
    var vmRunning by remember { mutableStateOf(false) }
    var guestReady by remember { mutableStateOf(false) }
    var bootStartMs by remember { mutableStateOf<Long?>(null) }
    var bootElapsedSec by remember { mutableStateOf(0) }
    var filesReady by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var ssid by remember { mutableStateOf(prefs.getString("ssid", "MiniTest")?.ifBlank { "MiniTest" } ?: "MiniTest") }
    var adminUser by remember { mutableStateOf(prefs.getString("admin_user", "admin")?.ifBlank { "admin" } ?: "admin") }
    var apUp by remember { mutableStateOf(false) }
    var diskReady by remember { mutableStateOf(false) }
    var setupMsg by remember { mutableStateOf<String?>(null) }
    var adminPass by remember {
        mutableStateOf(prefs.getString("admin_pass", "") ?: "")
    }
    var ramMb by remember { mutableStateOf(prefs.getInt("vm_ram", 512)) }
    var autoAp by remember { mutableStateOf(prefs.getBoolean("vm_autoap", true)) }
    var apBand by remember { mutableStateOf(prefs.getString("ap_band", "2") ?: "2") }
    var netSource by remember { mutableStateOf(prefs.getString("net_source", "auto") ?: "auto") }
    var diskSizeMb by remember { mutableStateOf(prefs.getInt("disk_size_mb", 512)) }
    var forceSetup by remember { mutableStateOf(false) }
    var wizardMode by remember { mutableStateOf("iso") }
    var wizardFileName by remember { mutableStateOf<String?>(null) }
    var wizardMajor by remember { mutableStateOf(0) }
    var wizardMinor by remember { mutableStateOf(0) }
    var wizardVersionChoice by remember { mutableStateOf("auto") }
    var wizardTmp by remember { mutableStateOf<java.io.File?>(null) }
    val eventLog = remember { mutableStateListOf<String>() }
    var prevRunning by remember { mutableStateOf(false) }
    var prevGuestReady by remember { mutableStateOf(false) }
    var prevApUp by remember { mutableStateOf(false) }

    var resource by remember { mutableStateOf<Map<String, String>?>(null) }
    var interfaces by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var clients by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var users by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var apiError by remember { mutableStateOf<String?>(null) }
    var apiBusy by remember { mutableStateOf(false) }

    // حالة إعدادات الهوتسبوت القابلة للتغيير
    var hsEnabled by remember { mutableStateOf(true) }

    var hsLoaded by remember { mutableStateOf(false) }
    var settingsMsg by remember { mutableStateOf<String?>(null) }
    var newAdminPass by remember { mutableStateOf("") }

    // نموذج إضافة مستخدم
    var newUserName by remember { mutableStateOf("") }
    var newUserPass by remember { mutableStateOf("") }
    var newUserComment by remember { mutableStateOf("") }
    var userToDelete by remember { mutableStateOf<Map<String, String>?>(null) }
    var usersMsg by remember { mutableStateOf<String?>(null) }

    var deviceStats by remember { mutableStateOf<DeviceStats?>(null) }
    var lastApTryMs by remember { mutableStateOf(0L) }
    var ifaceSpeeds by remember { mutableStateOf<Map<String, Pair<Double, Double>>>(emptyMap()) }
    var ifacePrev by remember { mutableStateOf<Map<String, Pair<Long, Long>>>(emptyMap()) }
    var ifacePrevMs by remember { mutableStateOf(0L) }
    var prevActiveUsers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastPollMs by remember { mutableStateOf(0L) }
    var snmpEnableTried by remember { mutableStateOf(false) }

    var profiles by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var activeProfileName by remember { mutableStateOf<String?>(null) }
    var profName by remember { mutableStateOf("") }
    var profDns by remember { mutableStateOf("portal.local") }
    var profChap by remember { mutableStateOf(true) }
    var profPap by remember { mutableStateOf(true) }

    var currentSlot by remember { mutableStateOf(prefs.getString("hs_template", "hotspot") ?: "hotspot") }
    var templateMsg by remember { mutableStateOf<String?>(null) }

    /** سطر واحد في السجل المباشر مع الوقت — بيتنده من أي خيط لأن قائمة compose snapshot بتتحدث بأمان. */
    fun logEvent(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "$time  $msg"
        if (eventLog.lastOrNull() == line) return
        eventLog.add(line)
        while (eventLog.size > 600) eventLog.removeAt(0)
    }

    fun effectivePass() = adminPass

    fun ensureNotifChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val mgr = context.getSystemService(NotificationManager::class.java)
            mgr?.createNotificationChannel(
                NotificationChannel("vm_status", "MikroTik VM", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    fun notifyReady() {
        try {
            val notification = NotificationCompat.Builder(context, "vm_status")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(s.notifReadyTitle)
                .setContentText(s.notifReadyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(s.notifReadyText))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(42, notification)
        } catch (_: Exception) {
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val src = withContext(Dispatchers.IO) { VmManager.backupDiskToFiles(context) }
                    if (src != null) {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                src.inputStream().use { inp -> inp.copyTo(out) }
                            }
                        }
                        settingsMsg = s.backupDone
                        logEvent(s.backupDone)
                    }
                } catch (e: Exception) {
                    settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val tmp = java.io.File(context.filesDir, "restore-tmp.qcow2")
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmp.outputStream().use { inp.copyTo(it) }
                        }
                        VmManager.restoreDiskFromFile(context, tmp)
                    }
                    settingsMsg = s.restoreDone
                    logEvent(s.restoreDone)
                } catch (e: Exception) {
                    settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                }
            }
        }
    }

    fun refreshVmStatus() {
        scope.launch { vmRunning = withContext(Dispatchers.IO) { VmManager.isRunning() } }
    }

    /** سرعة كل واجهة من فرق عدادات rx/tx بين قراءتين متتاليتين. */
    fun computeSpeeds(totals: Map<String, Pair<Long, Long>>) {
        if (totals.isEmpty()) return
        val now = System.currentTimeMillis()
        val prev = ifacePrev
        val prevT = ifacePrevMs
        val speeds = mutableMapOf<String, Pair<Double, Double>>()
        for ((name, tot) in totals) {
            val p = prev[name]
            if (p != null && prevT > 0 && now > prevT) {
                val dt = (now - prevT) / 1000.0
                val drx = (tot.first - p.first).coerceAtLeast(0L) / dt
                val dtx = (tot.second - p.second).coerceAtLeast(0L) / dt
                speeds[name] = drx to dtx
            }
        }
        ifacePrev = totals
        ifacePrevMs = now
        ifaceSpeeds = speeds
    }

    /** بيرجع true لو النسخة بترجع عدادات في الـ API (5.x/6.x) — القدامى بيحتاجوا SNMP. */
    fun updateSpeeds(rows: List<Map<String, String>>): Boolean {
        val totals = mutableMapOf<String, Pair<Long, Long>>()
        for (r in rows) {
            val name = r["name"] ?: continue
            val rx = r["rx-byte"]?.toLongOrNull() ?: continue
            val tx = r["tx-byte"]?.toLongOrNull() ?: continue
            totals[name] = rx to tx
        }
        if (totals.isEmpty()) return false
        computeSpeeds(totals)
        return true
    }

    fun fetchApi() {
        if (apiBusy) return
        apiBusy = true
        apiError = null
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        Pair(
                            api.command("/system/resource/print").firstOrNull(),
                            api.command("/interface/print"),
                        )
                    }
                }
                resource = data.first
                interfaces = data.second
                updateSpeeds(data.second)
                deviceStats = withContext(Dispatchers.IO) { VmManager.deviceStats(context) }
            } catch (e: Exception) {
                apiError = e.message ?: "API"
            } finally {
                apiBusy = false
            }
        }
    }

    fun fetchProfiles() {
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        val profs = api.command("/ip/hotspot/profile/print")
                        val hs = api.command("/ip/hotspot/print")
                            .let { list -> list.firstOrNull { it["name"] == "hs" } ?: list.firstOrNull() }
                        profs to hs?.get("profile")
                    }
                }
                profiles = data.first
                activeProfileName = data.second
            } catch (e: Exception) {
                usersMsg = s.apiErrorPrefix + (e.message ?: "")
            }
        }
    }

    fun applyTemplateFiles(files: List<java.io.File>, slot: String) {
        templateMsg = s.loading
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        try {
                            api.command("/ip/service/set", "=name=ftp", "=disabled=no")
                        } catch (_: Exception) {
                        }
                        val hs = api.command("/ip/hotspot/print")
                            .let { list -> list.firstOrNull { it["name"] == "hs" } ?: list.firstOrNull() }
                        val profName = hs?.get("profile") ?: "hs-profile"
                        GuestFtp.uploadDir(
                            user = adminUser.ifBlank { "admin" },
                            pass = effectivePass(),
                            remoteDir = "hs-$slot",
                            files = files,
                        )
                        val profs = api.command("/ip/hotspot/profile/print")
                        val profId = profs.firstOrNull { it["name"] == profName }?.get(".id") ?: "*0"
                        api.command(
                            "/ip/hotspot/profile/set",
                            "=.id=$profId",
                            "=html-directory=hs-$slot",
                        )
                    }
                }
                prefs.edit().putString("hs_template", slot).apply()
                currentSlot = slot
                templateMsg = s.templateApplied
                logEvent(s.templateApplied + " ($slot)")
            } catch (e: Exception) {
                templateMsg = s.templateFailed + (e.message ?: "")
                logEvent(s.templateFailed + (e.message ?: ""))
            }
        }
    }

    fun applyBuiltinTemplate(asset: String, slot: String) {
        scope.launch {
            templateMsg = s.loading
            try {
                val files = withContext(Dispatchers.IO) {
                    val dir = java.io.File(context.cacheDir, "tpl-$slot")
                    dir.deleteRecursively(); dir.mkdirs()
                    context.assets.open("templates/$asset").use { inp -> unzipFlat(inp, dir) }
                }
                applyTemplateFiles(files, slot)
            } catch (e: Exception) {
                templateMsg = s.templateFailed + (e.message ?: "")
            }
        }
    }

    fun restoreDefaultTemplate() {
        templateMsg = s.loading
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        val hs = api.command("/ip/hotspot/print")
                            .let { list -> list.firstOrNull { it["name"] == "hs" } ?: list.firstOrNull() }
                        val profName = hs?.get("profile") ?: "hs-profile"
                        val profs = api.command("/ip/hotspot/profile/print")
                        val profId = profs.firstOrNull { it["name"] == profName }?.get(".id") ?: "*0"
                        api.command(
                            "/ip/hotspot/profile/set",
                            "=.id=$profId",
                            "=html-directory=hotspot",
                        )
                    }
                }
                prefs.edit().putString("hs_template", "hotspot").apply()
                currentSlot = "hotspot"
                templateMsg = s.templateRestored
                logEvent(s.templateRestored)
            } catch (e: Exception) {
                templateMsg = s.templateFailed + (e.message ?: "")
            }
        }
    }

    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                templateMsg = s.loading
                try {
                    val files = withContext(Dispatchers.IO) {
                        val dir = java.io.File(context.cacheDir, "tpl-custom")
                        dir.deleteRecursively(); dir.mkdirs()
                        context.contentResolver.openInputStream(uri)!!.use { inp -> unzipFlat(inp, dir) }
                    }
                    if (files.any { it.name == "login.html" }) {
                        applyTemplateFiles(files, "custom")
                    } else {
                        templateMsg = s.templateFailed + "login.html"
                    }
                } catch (e: Exception) {
                    templateMsg = s.templateFailed + (e.message ?: "")
                }
            }
        }
    }

    fun loadHotspotSettings() {
        if (!vmRunning) return
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        val hs = api.command("/ip/hotspot/print")
                            .let { list -> list.firstOrNull { it["name"] == "hs" } ?: list.firstOrNull() }
                        if (hs != null) {
                            hsEnabled = hs["disabled"] != "true"
                        }
                    }
                }
                hsLoaded = true
            } catch (e: Exception) {
                settingsMsg = s.apiErrorPrefix + (e.message ?: "")
            }
        }
    }

    val isoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = s.pickIso + "..."
                val picked = withContext(Dispatchers.IO) {
                    val tmp = java.io.File(context.cacheDir, "picked.iso")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { inp.copyTo(it) }
                    }
                    tmp
                }
                val name = displayNameOf(context, uri)
                val isMikro = withContext(Dispatchers.IO) { isMikroTikIso(picked) }
                val (major, minor) = if (isMikro) parseVersion(name) else (0 to 0)
                wizardTmp = picked
                wizardFileName = name
                wizardMajor = major
                wizardMinor = minor
                setupMsg = if (isMikro) null else s.mustBeMikroTik
                busy = null
            }
        }
    }

    val diskPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = s.pickDisk + "..."
                val picked = withContext(Dispatchers.IO) {
                    val tmp = java.io.File(context.cacheDir, "import-disk.bin")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { inp.copyTo(it) }
                    }
                    tmp
                }
                val name = displayNameOf(context, uri)
                val isDisk = withContext(Dispatchers.IO) { isDiskImageContent(picked) }
                val (major, minor) = if (isDisk) parseVersion(name) else (0 to 0)
                wizardTmp = picked
                wizardFileName = name
                wizardMajor = major
                wizardMinor = minor
                setupMsg = if (isDisk) null else s.mustBeMikroTik
                busy = null
            }
        }
    }

    fun startVmAction() {
        if (busy != null || vmRunning) return
        prefs.edit().putString("ssid", ssid).putString("admin_pass", adminPass)
            .putString("admin_user", adminUser).apply()
        guestReady = false
        bootStartMs = System.currentTimeMillis()
        bootElapsedSec = 0
        busy = s.starting
        logEvent(s.starting)
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    VmManager.startVm(
                        context, ssid, ramMb, autoAp,
                        adminUser.ifBlank { "admin" }, effectivePass(),
                    ) { msg ->
                        busy = msg
                        logEvent(msg)
                    }
                }
            } catch (e: Exception) {
                logEvent(s.errorPrefix + (e.message ?: ""))
                false
            }
            busy = null
            // لو التجهيز عيّن باسورد تلقائي (نسخ بتجبر باسورد)، حدّث الخانة من المحفوظ
            adminPass = prefs.getString("admin_pass", adminPass) ?: adminPass
            refreshVmStatus()
            if (!ok) logEvent(s.startFailed)
        }
    }

    /** بدء معالج الإعداد: تثبيت/استيراد النسخة المختارة ثم تشغيل المحاكي من صفحة التحكم. */
    /** النسخة الفعالة: اختيار المستخدم الصريح من أزرار النسخة، أو المستخرجة من اسم الملف في وضع «تلقائي». */
    fun effectiveVersion(): Pair<Int, Int> = when (wizardVersionChoice) {
        "6.49" -> 6 to 49
        "5.26" -> 5 to 26
        "5.20" -> 5 to 20
        "5.15" -> 5 to 15
        "5x" -> 5 to 10
        "4x" -> 4 to 17
        "3x" -> 3 to 0
        else -> wizardMajor to wizardMinor
    }

    fun startWizard() {
        val tmp = wizardTmp ?: run {
            setupMsg = s.needFileFirst
            return
        }
        if (busy != null || vmRunning) return
        prefs.edit().putString("admin_user", adminUser).putString("admin_pass", adminPass)
            .putInt("vm_ram", ramMb).putInt("disk_size_mb", diskSizeMb).apply()
        busy = s.startSetup + "..."
        logEvent(s.startSetup)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (wizardMode == "iso") {
                    VmManager.prepareIsoInstall(context, tmp, effectiveVersion().first, diskSizeMb)
                } else {
                    VmManager.importDisk(context, tmp, effectiveVersion().first)
                }
            }
            busy = null
            if (ok) {
                diskReady = withContext(Dispatchers.IO) { VmManager.hasDisk(context) }
                forceSetup = false
                tab = Tab.CONTROL
                setupMsg = null
                startVmAction()
            } else {
                setupMsg = s.importFailed
                logEvent(s.importFailed)
            }
        }
    }

    /** حذف كامل لبيانات التطبيق: إيقاف آمن للمحاكي ثم مسح كل شيء وإعادة تشغيل الواجهة من الأول. */
    fun wipeAllAction() {
        if (busy != null) return
        busy = s.loading
        logEvent(s.wipeTitle)
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { VmManager.stopVmSafe(effectivePass(), context) }
                VmManager.wipeAllData(context)
            }
            busy = null
            (context as? android.app.Activity)?.recreate()
        }
    }

    // نبض السجل كل ثانية أثناء أي عملية طويلة عشان المستخدم يشوف إن الشغل ماشي وآخر مرحلة إيه
    LaunchedEffect(busy) {
        while (busy != null) {
            val current = busy ?: break
            val start = bootStartMs
            val sec = if (start != null) ((System.currentTimeMillis() - start) / 1000).toInt() else 0
            logEvent(if (lang == "en") "+${sec}s $current" else "+${sec}ث $current")
            delay(1000)
        }
    }

    LaunchedEffect(Unit) {
        ensureNotifChannel()
        diskReady = withContext(Dispatchers.IO) { VmManager.hasDisk(context) }
        apUp = withContext(Dispatchers.IO) { VmManager.softApUpDirect() }
        rootOk = withContext(Dispatchers.IO) { RootShell.isRoot() }
        filesReady = withContext(Dispatchers.IO) {
            java.io.File(context.filesDir, "vmroot/.extract-ok").exists()
        }
        refreshVmStatus()
        while (true) {
            delay(3000)
            val running = withContext(Dispatchers.IO) { VmManager.qmpStatus() ?: false }
            vmRunning = running
            filesReady = withContext(Dispatchers.IO) {
                java.io.File(context.filesDir, "vmroot/.extract-ok").exists()
            }
            apUp = withContext(Dispatchers.IO) { VmManager.softApUpDirect() }
            if (running) {
                if (bootStartMs == null) bootStartMs = System.currentTimeMillis()
                bootElapsedSec = ((System.currentTimeMillis() - (bootStartMs ?: System.currentTimeMillis())) / 1000).toInt()
                if (!guestReady) {
                    val ready = withContext(Dispatchers.IO) {
                        try {
                            MikroApi(
                                password = effectivePass(),
                                connectTimeoutMs = 3000,
                                readTimeoutMs = 5000,
                            ).use { it.probe() }
                        } catch (_: Exception) {
                            false
                        }
                    }
                    if (ready) {
                        guestReady = true
                        notifyReady()
                        fetchApi()
                    }
                }
                if (running != prevRunning) {
                    prevRunning = running
                    logEvent(if (running) s.stepVm else s.stopped)
                }
                if (running && tab == Tab.STATUS) {
                    deviceStats = withContext(Dispatchers.IO) { VmManager.deviceStats(context) }
                }
                // استطلاع دوري من الروتر: سرعات الواجهات + تنبيهات دخول/خروج عملاء الهوتسبوت في السجل
                if (running && guestReady) {
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastPollMs > 10_000) {
                        lastPollMs = nowMs
                        scope.launch {
                            try {
                                val polled = withContext(Dispatchers.IO) {
                                    MikroApi(
                                        user = adminUser.ifBlank { "admin" },
                                        password = effectivePass(),
                                        connectTimeoutMs = 3000,
                                        readTimeoutMs = 6000,
                                    ).use { api ->
                                        api.login()
                                        val ifs = runCatching { api.command("/interface/print") }
                                            .getOrDefault(emptyList())
                                        val act = runCatching { api.command("/ip/hotspot/active/print") }
                                            .getOrDefault(emptyList())
                                        val hosts = runCatching { api.command("/ip/hotspot/host/print") }
                                            .getOrDefault(emptyList())
                                        // تعلم منفذ سيرفلت الهوتسبوت الفعلي من قواعد NAT الضيف (local-dst)
                                        // — بس ما نكتبش فوق المنفذ المؤكد بالفحص الفعلي (ممكن يختلف عن القاعدة)
                                        runCatching {
                                            if (!PortalServer.servletPortConfirmed) {
                                                api.command("/ip/firewall/nat/print")
                                                    .firstOrNull {
                                                        it["chain"] == "hotspot" && it["hotspot"] == "local-dst" && it["dst-port"] == "80"
                                                    }?.get("to-ports")?.toIntOrNull()?.let { PortalServer.setServletPort(it) }
                                            }
                                        }
                                        Triple(ifs, act, hosts)
                                    }
                                }
                                interfaces = polled.first
                                if (!updateSpeeds(polled.first)) {
                                    val snmpTotals = withContext(Dispatchers.IO) { SnmpClient.fetchCounters() }
                                    if (snmpTotals.isNotEmpty()) {
                                        computeSpeeds(snmpTotals)
                                    } else if (!snmpEnableTried) {
                                        snmpEnableTried = true
                                        withContext(Dispatchers.IO) {
                                            runCatching {
                                                MikroApi(
                                                    user = adminUser.ifBlank { "admin" },
                                                    password = effectivePass(),
                                                    connectTimeoutMs = 3000,
                                                    readTimeoutMs = 6000,
                                                ).use { api ->
                                                    api.login()
                                                    runCatching { api.command("/snmp/set", "=enabled=yes") }
                                                    runCatching {
                                                        api.command(
                                                            "/snmp/community/add",
                                                            "=name=public",
                                                            "=address=0.0.0.0/0",
                                                            "=read-access=yes",
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                val nowSet = polled.second.mapNotNull { it["user"] }.toSet()
                                polled.second.forEach { row ->
                                    val u = row["user"] ?: return@forEach
                                    if (u !in prevActiveUsers) {
                                        logEvent("${s.clientJoined}: $u (${row["address"] ?: ""})")
                                    }
                                }
                                prevActiveUsers.forEach { u ->
                                    if (u !in nowSet) logEvent("${s.clientLeft}: $u")
                                }
                                prevActiveUsers = nowSet
                                // الجلسات النشطة + المضيفون المخولون في الضيف (عنوان الضيف الفعلي للمجال)
                                val activeIps = (
                                    polled.second.mapNotNull { it["address"] } +
                                        polled.third.filter { it["authorized"] == "true" }
                                            .mapNotNull { it["address"] }
                                    ).distinct()
                                withContext(Dispatchers.IO) { VmManager.updateHotspotExemptions(context, activeIps) }
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                if (running && autoAp && !apUp && busy == null) {
                    val now = System.currentTimeMillis()
                    if (now - lastApTryMs > 30_000) {
                        lastApTryMs = now
                        scope.launch {
                            withContext(Dispatchers.IO) { VmManager.ensureSoftAp(context, ssid) }
                        }
                    }
                }
                if (running) {
                    PortalServer.start()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            VmManager.ensureForwardAccepts()
                            VmManager.ensurePortalInput()
                            VmManager.ensurePortalJumps(context)
                            VmManager.ensureDhcpRelay(context)
                        }
                    }
                }
            } else {
                if (prevRunning) {
                    prevRunning = false
                    logEvent(s.stopped)
                }
                guestReady = false
                bootStartMs = null
                bootElapsedSec = 0
            }
            if (guestReady && !prevGuestReady) {
                prevGuestReady = true
                logEvent(s.ready)
            }
            if (!guestReady) prevGuestReady = false
            if (apUp != prevApUp) {
                prevApUp = apUp
                logEvent(if (apUp) s.apRunning else s.apStopped)
            }
        }
    }

    LaunchedEffect(tab) {
        if (tab == Tab.SETTINGS && vmRunning && !hsLoaded) loadHotspotSettings()
    }

    val showWizard = forceSetup || !diskReady

    Scaffold(
        bottomBar = {
            if (!showWizard) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = {
                                tab = t
                                if (t == Tab.STATUS) fetchApi()
                            },
                            icon = { Icon(t.icon, contentDescription = tabLabel(s, t)) },
                            label = { Text(tabLabel(s, t), maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (showWizard) {
                WizardScreen(
                    s = s,
                    rootOk = rootOk,
                    busy = busy,
                    mode = wizardMode,
                    onMode = {
                        wizardMode = it
                        wizardTmp = null
                        wizardFileName = null
                        wizardMajor = 0
                        wizardMinor = 0
                        setupMsg = null
                    },
                    fileName = wizardFileName,
                    major = effectiveVersion().first,
                    minor = effectiveVersion().second,
                    versionChoice = wizardVersionChoice,
                    onVersionChoice = { wizardVersionChoice = it },
                    diskSizeMb = diskSizeMb,
                    onDiskSize = { diskSizeMb = it },
                    ramMb = ramMb,
                    onRam = { ramMb = it },
                    adminUser = adminUser,
                    onAdminUser = { adminUser = it },
                    adminPass = adminPass,
                    onAdminPass = { adminPass = it },
                    setupMsg = setupMsg,
                    vmRunning = vmRunning,
                    canCancel = forceSetup && diskReady,
                    onCancel = { forceSetup = false },
                    onPickFile = {
                        if (wizardMode == "iso") isoPicker.launch("*/*") else diskPicker.launch("*/*")
                    },
                    onStart = { startWizard() },
                )
            } else when (tab) {
                Tab.CONTROL -> ControlTab(
                    s = s,
                    vmRunning = vmRunning,
                    guestReady = guestReady,
                    bootElapsedSec = bootElapsedSec,
                    steps = listOf(
                        StepUi(s.stepFiles, filesReady, busy != null && !filesReady),
                        StepUi(s.stepVm, vmRunning, busy != null && filesReady && !vmRunning),
                        StepUi(s.stepApi, guestReady, vmRunning && !guestReady),
                        StepUi(
                            s.stepReady,
                            guestReady && (resource != null || apiError != null),
                            guestReady && resource == null && apiError == null,
                        ),
                    ),
                    busy = busy,
                    rootOk = rootOk,
                    events = eventLog.toList(),
                    onClearEvents = { eventLog.clear() },
                    ssid = ssid,
                    infoPairs = listOf(
                        s.version to (resource?.get("version") ?: "—"),
                        s.ramLabel to "$ramMb MB",
                        s.diskSizeLabel to "$diskSizeMb MB",
                        s.apBandTitle to if (apBand == "5") s.band5 else s.band24,
                        s.netSourceTitle to when (netSource) {
                            "wifi" -> s.netWifi
                            "data" -> s.netData
                            else -> s.netAuto
                        },
                    ),
                    onStart = { startVmAction() },
                    onStop = {
                        guestReady = false; bootStartMs = null; bootElapsedSec = 0
                        busy = s.forceStopping
                        logEvent(s.forceStopping)
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { VmManager.forceStopVm(context) } }
                            busy = null
                            refreshVmStatus()
                            logEvent(s.stopped)
                        }
                    },
                    apUp = apUp,
                )
                Tab.STATUS -> StatusTab(
                    s, resource, interfaces, apiError, apiBusy, deviceStats,
                    speeds = ifaceSpeeds,
                    currentSlot = currentSlot,
                    templateMsg = templateMsg,
                    vmRunning = vmRunning,
                    onApplyBuiltin = { asset, slot -> applyBuiltinTemplate(asset, slot) },
                    onRestoreDefault = { restoreDefaultTemplate() },
                    onUploadZip = { zipLauncher.launch("*/*") },
                ) { fetchApi() }
                Tab.CONSOLE -> ConsoleTab(
                    s = s,
                    vmRunning = vmRunning,
                    onCommand = { txt ->
                        logEvent("${s.consoleCmd}: $txt")
                        scope.launch {
                            withContext(Dispatchers.IO) { VmManager.typeCommand(txt) }
                        }
                    },
                    onKey = { key ->
                        scope.launch {
                            withContext(Dispatchers.IO) { VmManager.sendKey(key) }
                        }
                    },
                )
                Tab.WEB -> WebTab(s)
                Tab.SETTINGS -> SettingsTab(
                    s = s,
                    lang = lang, onLang = setLang,
                    themeMode = themeMode, onThemeMode = setThemeMode,
                    dynamic = dynamic, onDynamic = setDynamic,
                    ramMb = ramMb,
                    onRam = { ramMb = it; prefs.edit().putInt("vm_ram", it).apply(); logEvent("${s.ramLabel}: $it MB") },
                    apBand = apBand,
                    onApBand = { band ->
                        apBand = band
                        prefs.edit().putString("ap_band", band).apply()
                        if (vmRunning) {
                            logEvent(s.apBandTitle + ": " + if (band == "5") s.band5 else s.band24)
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    VmManager.stopSoftApCmd()
                                    Thread.sleep(1500)
                                    VmManager.startSoftApCmd(context, ssid)
                                }
                            }
                        }
                    },
                    netSource = netSource,
                    onNetSource = { source ->
                        netSource = source
                        prefs.edit().putString("net_source", source).apply()
                        if (vmRunning) {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    VmManager.applyNetSource(context) { msg -> logEvent(msg) }
                                }
                            }
                        }
                    },
                    ssid = ssid,
                    onSsid = { ssid = it; prefs.edit().putString("ssid", it).apply() },
                    adminUser = adminUser,
                    onAdminUser = { adminUser = it },
                    adminPass = adminPass,
                    onAdminPass = { adminPass = it },
                    onSaveLocalPass = {
                        prefs.edit().putString("admin_pass", adminPass).putString("admin_user", adminUser).apply()
                        settingsMsg = s.saved
                    },
                    newAdminPass = newAdminPass,
                    onNewAdminPass = { newAdminPass = it },
                    onChangeAdminPass = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        val rows = api.command("/user/print")
                                        val admin = rows.firstOrNull { it["name"] == "admin" }
                                        val id = admin?.get(".id") ?: "*0"
                                        api.command("/user/set", "=.id=$id", "=password=$newAdminPass")
                                    }
                                }
                                adminPass = newAdminPass
                                prefs.edit().putString("admin_pass", newAdminPass).apply()
                                newAdminPass = ""
                                settingsMsg = s.passChanged
                            } catch (e: Exception) {
                                settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    settingsMsg = settingsMsg,
                    vmRunning = vmRunning,
                    onExportBackup = { exportLauncher.launch("mikrotik-vm-backup.qcow2") },
                    onImportBackup = { importLauncher.launch("*/*") },
                    onChangeVersion = {
                        forceSetup = true
                        wizardFileName = null
                        wizardTmp = null
                        setupMsg = null
                    },
                    onWipeAll = { wipeAllAction() },
                    onEnableDhcp = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        runCatching {
                                            api.command(
                                                "/ip/pool/add",
                                                "=name=dhcp-pool",
                                                "=ranges=192.168.215.100-192.168.215.200",
                                            )
                                        }
                                        runCatching {
                                            api.command(
                                                "/ip/dhcp-server/network/add",
                                                "=address=192.168.215.0/24",
                                                "=gateway=192.168.215.235",
                                                "=dns-server=192.168.88.2",
                                            )
                                        }
                                        runCatching {
                                            api.command(
                                                "/ip/dhcp-server/add",
                                                "=name=lan-dhcp",
                                                "=interface=ether1",
                                                "=address-pool=dhcp-pool",
                                                "=lease-time=12h",
                                                "=disabled=no",
                                            )
                                        }
                                    }
                                }
                                prefs.edit().putBoolean("vm_dhcp_mikro", true).apply()
                                settingsMsg = s.applied
                                logEvent(s.dhcpEnable)
                                withContext(Dispatchers.IO) {
                                    runCatching { VmManager.stopVmSafe(effectivePass(), context) }
                                }
                                guestReady = false
                                bootStartMs = null
                                bootElapsedSec = 0
                                vmRunning = false
                                startVmAction()
                            } catch (e: Exception) {
                                settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                )
            }
        }
    }
}

private fun tabLabel(s: S, t: Tab): String = when (t) {
    Tab.CONTROL -> s.tabControl
    Tab.STATUS -> s.tabStatus
    Tab.CONSOLE -> s.tabConsole
    Tab.WEB -> s.tabWeb
    Tab.SETTINGS -> s.tabSettings
}

private fun parseIdleMinutes(raw: String?): Int {
    if (raw.isNullOrBlank() || raw == "none") return 5
    return when {
        raw.endsWith("h") -> (raw.dropLast(1).toIntOrNull() ?: 0) * 60
        raw.endsWith("m") -> raw.dropLast(1).toIntOrNull() ?: 5
        raw.endsWith("s") -> ((raw.dropLast(1).toIntOrNull() ?: 300) / 60).coerceAtLeast(1)
        else -> raw.toIntOrNull() ?: 5
    }
}

// ---------------- التابات ----------------

@Composable
private fun WizardScreen(
    s: S,
    rootOk: Boolean?,
    busy: String?,
    mode: String,
    onMode: (String) -> Unit,
    fileName: String?,
    major: Int,
    minor: Int,
    versionChoice: String,
    onVersionChoice: (String) -> Unit,
    diskSizeMb: Int,
    onDiskSize: (Int) -> Unit,
    ramMb: Int,
    onRam: (Int) -> Unit,
    adminUser: String,
    onAdminUser: (String) -> Unit,
    adminPass: String,
    onAdminPass: (String) -> Unit,
    setupMsg: String?,
    vmRunning: Boolean,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onPickFile: () -> Unit,
    onStart: () -> Unit,
) {
    val support = versionSupport(major, minor)
    Column(
        Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (rootOk == false) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    s.rootNotAvailable, Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Text(s.wizardTitle, style = MaterialTheme.typography.titleLarge)
        Text(
            s.wizardHint, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Info, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.padding(horizontal = 5.dp))
                Text(
                    s.supportedRange,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == "iso", onClick = { onMode("iso") },
                label = { Text(s.sourceIso) }, modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = mode == "disk", onClick = { onMode("disk") },
                label = { Text(s.sourceDisk) }, modifier = Modifier.weight(1f),
            )
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.versionPickTitle, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("6.49.x" to "6.49", "5.26" to "5.26", "5.20" to "5.20", "5.15" to "5.15").forEach { (label, key) ->
                        FilterChip(
                            selected = versionChoice == key, onClick = { onVersionChoice(key) },
                            label = { Text(label) }, modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = versionChoice == "5x", onClick = { onVersionChoice("5x") },
                        label = { Text(s.versionOther5) }, modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = versionChoice == "4x", onClick = { onVersionChoice("4x") },
                        label = { Text("4.x") }, modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = versionChoice == "3x", onClick = { onVersionChoice("3x") },
                        label = { Text(s.versionOld3) }, modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = versionChoice == "auto", onClick = { onVersionChoice("auto") },
                        label = { Text(s.versionAuto) }, modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    s.versionPickHint, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Button(
            onClick = onPickFile, enabled = busy == null,
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) {
            Icon(Icons.Filled.Description, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(s.chooseFile)
        }
        if (fileName != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.CheckCircle, contentDescription = null,
                            tint = Color(0xFF2E7D32), modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            "${s.chosenFile}: $fileName",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    if (major > 0) {
                        Text("${s.version}: $major.$minor", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        when {
            fileName != null && support == 0 && major >= 7 -> Text(
                s.versionTooNew, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            fileName != null && support == 0 -> Text(
                s.versionTooOld, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            (major in 2..4 || (major == 5 && minor < 15)) -> Text(
                s.versionOldWarn, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            fileName != null && support == -1 -> Text(
                s.versionUnknown, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (mode == "iso") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.diskSizeLabel, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB").forEach { (mb, label) ->
                            FilterChip(
                                selected = diskSizeMb == mb, onClick = { onDiskSize(mb) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.ramLabel, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(256, 512, 1024).forEach { mb ->
                        FilterChip(
                            selected = ramMb == mb, onClick = { onRam(mb) },
                            label = { Text("$mb MB") },
                        )
                    }
                }
                Text(
                    s.ramHint, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (mode == "disk") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.credsTitle, style = MaterialTheme.typography.titleSmall)
                    Text(
                        s.credsHint, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = adminUser, onValueChange = onAdminUser,
                        label = { Text(s.adminUserLabel) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    PasswordField(
                        s = s, value = adminPass, onValueChange = onAdminPass,
                        label = s.currentPassLabel,
                    )
                }
            }
        } else {
            Text(
                s.isoCredsHint, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (vmRunning) {
            Text(
                s.stopVmFirst, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        setupMsg?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        }
        Button(
            onClick = onStart,
            enabled = fileName != null && support != 0 && busy == null && !vmRunning,
            modifier = Modifier.fillMaxWidth().height(58.dp),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(s.startSetup)
        }
        if (canCancel) {
            OutlinedButton(
                onClick = onCancel, enabled = busy == null,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text(s.cancelSetup) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ControlTab(
    s: S,
    vmRunning: Boolean,
    guestReady: Boolean,
    bootElapsedSec: Int,
    steps: List<StepUi>,
    busy: String?,
    rootOk: Boolean?,
    events: List<String>,
    onClearEvents: () -> Unit,
    ssid: String,
    infoPairs: List<Pair<String, String>>,
    onStart: () -> Unit,
    onStop: () -> Unit,
    apUp: Boolean,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var showForceStop by remember { mutableStateOf(false) }
    LaunchedEffect(events.size) {
        if (events.isNotEmpty()) listState.animateScrollToItem(events.size - 1)
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (rootOk == false) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    s.rootNotAvailable, Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(58.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            Icons.Filled.Router, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.align(Alignment.Center).size(32.dp),
                        )
                    }
                    Spacer(Modifier.padding(horizontal = 7.dp))
                    Column {
                        Text(
                            when {
                                guestReady -> s.ready
                                vmRunning -> "${s.booting} ($bootElapsedSec)"
                                else -> s.stopped
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (guestReady) {
                            Text(
                                s.readyHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(11.dp).clip(CircleShape)
                            .background(if (apUp) Color(0xFF2E7D32) else Color(0xFF9E9E9E))
                    )
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        if (apUp) "${s.apRunning} • $ssid" else s.apStopped,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                busy?.let { msg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            Modifier.padding(end = 8.dp).size(20.dp), strokeWidth = 2.dp,
                        )
                        Text(msg, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onStart, enabled = !vmRunning && busy == null,
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(s.startVm)
                    }
                    Button(
                        onClick = { showForceStop = true }, enabled = vmRunning,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(s.stopVm)
                    }
                }
            }
        }
        if (showForceStop) {
            AlertDialog(
                onDismissRequest = { showForceStop = false },
                title = { Text(s.forceStopTitle) },
                text = { Text(s.forceStopMsg) },
                confirmButton = {
                    TextButton(onClick = {
                        showForceStop = false
                        onStop()
                    }) { Text(s.forceStopConfirm) }
                },
                dismissButton = {
                    TextButton(onClick = { showForceStop = false }) { Text(s.cancel) }
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                infoPairs.forEach { (label, value) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label, Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.stepsTitle, style = MaterialTheme.typography.titleSmall)
                steps.forEach { step ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when {
                            step.done -> Icon(
                                Icons.Filled.CheckCircle, contentDescription = null,
                                tint = Color(0xFF2E7D32), modifier = Modifier.size(22.dp),
                            )
                            step.current -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else -> Icon(
                                Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            step.label,
                            color = if (step.done) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.liveLogTitle, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("vm-log", events.joinToString("\n")))
                        Toast.makeText(context, s.logCopied, Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = s.copyLog)
                    }
                    IconButton(onClick = onClearEvents) {
                        Icon(Icons.Filled.Clear, contentDescription = s.clearLog)
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                ) {
                    if (events.isEmpty()) {
                        item {
                            Text(
                                "—", Modifier.padding(6.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(events) { line ->
                        Text(
                            line, Modifier.padding(vertical = 1.dp),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}


@Composable
private fun StatusTab(
    s: S,
    resource: Map<String, String>?,
    interfaces: List<Map<String, String>>,
    apiError: String?,
    apiBusy: Boolean,
    stats: DeviceStats?,
    speeds: Map<String, Pair<Double, Double>>,
    currentSlot: String,
    templateMsg: String?,
    vmRunning: Boolean,
    onApplyBuiltin: (String, String) -> Unit,
    onRestoreDefault: () -> Unit,
    onUploadZip: () -> Unit,
    onRefresh: () -> Unit,
) {
    Button(onClick = onRefresh, enabled = !apiBusy) {
        Text(if (apiBusy) s.loading else s.refreshMikro)
    }
    Spacer(Modifier.height(8.dp))
    ApiError(s, apiError)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        stats?.let { st ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(s.deviceStats, style = MaterialTheme.typography.titleSmall)
                    Row {
                        Text(s.batteryTemp, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(st.batteryTempC?.let { "%.1f°C".format(it) } ?: "—")
                    }
                    Row {
                        Text(s.cpuTemp, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(st.cpuTempC?.let { "%.1f°C".format(it) } ?: "—")
                    }
                    Row {
                        Text(s.thermalStatus, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(thermalLabel(s, st.thermalStatus))
                    }
                    Row {
                        Text(s.qemuCpu, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(st.qemuCpuPercent?.let { "${it.toInt()}%" } ?: "—")
                    }
                    Row {
                        Text(s.qemuRam, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(st.qemuRssMb?.let { "$it MB" } ?: "—")
                    }
                    Row {
                        Text(s.qemuRuntime, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(st.qemuElapsed ?: "—")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        resource?.let { r ->
            KvCard(
                listOf(
                    s.version to (r["version"] ?: "—"),
                    s.uptime to (r["uptime"] ?: "—"),
                    s.processor to "${r["cpu"] ?: "—"} (${r["cpu-count"] ?: "?"} ${s.cores}، ${s.load} ${r["cpu-load"] ?: "?"}%)",
                    s.memory to "${mbOf(r["free-memory"])}MB ${s.freeOf} ${mbOf(r["total-memory"])}MB",
                    s.disk to "${mbOf(r["free-hdd-space"])}MB ${s.freeOf} ${mbOf(r["total-hdd-space"])}MB",
                    s.board to (r["board-name"] ?: "—"),
                )
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(s.interfaces, style = MaterialTheme.typography.titleSmall)
        interfaces.forEach { row ->
            val sp = speeds[row["name"]]
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(
                    "${row["name"] ?: "?"} • ↓${fmtSpeed(sp?.first)} • ↑${fmtSpeed(sp?.second)}",
                    Modifier.padding(10.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        // صفحة الدخول المخصصة
        Text(s.loginPageTitle, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        val builtins = listOf(
            Triple("dark.zip", "dark", s.tplDark),
            Triple("light.zip", "light", s.tplLight),
            Triple("glass.zip", "glass", s.tplGlass),
            Triple("classic.zip", "classic", s.tplClassic),
        )
        builtins.forEach { (asset, slot, label) ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        if (currentSlot == slot) {
                            Text(s.currentTemplate, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Button(onClick = { onApplyBuiltin(asset, slot) }, enabled = vmRunning) {
                        Text(s.applyTemplate)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRestoreDefault, enabled = vmRunning) { Text(s.restoreDefault) }
            OutlinedButton(onClick = onUploadZip, enabled = vmRunning) { Text(s.uploadZip) }
        }
        templateMsg?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ClientsTab(
    s: S,
    clients: List<Map<String, String>>,
    apiError: String?,
    apiBusy: Boolean,
    onRefresh: () -> Unit,
) {
    Button(onClick = onRefresh, enabled = !apiBusy) {
        Text(if (apiBusy) s.loading else s.refreshClients)
    }
    Spacer(Modifier.height(8.dp))
    ApiError(s, apiError)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (clients.isEmpty()) Text(s.noClients)
        clients.forEach { row ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text(row["user"] ?: "—", style = MaterialTheme.typography.titleSmall)
                    Text("IP: ${row["address"] ?: "—"} • MAC: ${row["mac-address"] ?: "—"}")
                    Text("${s.session}: ${row["uptime"] ?: "—"}")
                    Text("${s.download}: ${fmtBytes(row["bytes-out"])} • ${s.upload}: ${fmtBytes(row["bytes-in"])}")
                }
            }
        }
    }
}

@Composable
private fun UsersTab(
    s: S,
    users: List<Map<String, String>>,
    apiError: String?,
    apiBusy: Boolean,
    newUserName: String, onName: (String) -> Unit,
    newUserPass: String, onPass: (String) -> Unit,
    newUserComment: String, onComment: (String) -> Unit,
    usersMsg: String?,
    userToDelete: Map<String, String>?,
    onDeleteAsk: (Map<String, String>) -> Unit,
    onDeleteCancel: () -> Unit,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onConfirmDelete: () -> Unit,
    onToggleEnabled: (Map<String, String>, Boolean) -> Unit,
    profiles: List<Map<String, String>>,
    activeProfileName: String?,
    profName: String, onProfName: (String) -> Unit,
    profDns: String, onProfDns: (String) -> Unit,
    profChap: Boolean, onProfChap: (Boolean) -> Unit,
    profPap: Boolean, onProfPap: (Boolean) -> Unit,
    onAddProfile: () -> Unit,
    onSetActiveProfile: (Map<String, String>) -> Unit,
    onDeleteProfile: (Map<String, String>) -> Unit,
    currentSlot: String,
    templateMsg: String?,
    vmRunning: Boolean,
    onApplyBuiltin: (String, String) -> Unit,
    onRestoreDefault: () -> Unit,
    onUploadZip: () -> Unit,
) {
    var profileToDelete by remember { mutableStateOf<Map<String, String>?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Button(onClick = onRefresh, enabled = !apiBusy) {
            Text(if (apiBusy) s.loading else s.refreshUsers)
        }
        Spacer(Modifier.height(8.dp))
        ApiError(s, apiError)
        usersMsg?.let {
            Text(it, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.addUserTitle, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(newUserName, onName, label = { Text(s.userName) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                PasswordField(s = s, value = newUserPass, onValueChange = onPass, label = s.userPass)
                OutlinedTextField(newUserComment, onComment, label = { Text(s.userComment) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = onAdd, enabled = newUserName.isNotBlank()) { Text(s.addUser) }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (users.isEmpty()) Text(s.noUsers)
        users.forEach { row ->
            val isDisabled = row["disabled"] == "true"
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(row["name"] ?: "—", style = MaterialTheme.typography.titleSmall)
                        Text("${s.profile}: ${row["profile"] ?: "—"} • ${if (isDisabled) s.disabled else s.enabled}")
                        if (!row["comment"].isNullOrBlank()) Text(row["comment"]!!)
                    }
                    Switch(checked = !isDisabled, onCheckedChange = { onToggleEnabled(row, it) })
                    IconButton(onClick = { onDeleteAsk(row) }) {
                        Icon(Icons.Filled.Delete, contentDescription = s.deleteUser, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        // بروفايلات الهوتسبوت
        Text(s.profilesTitle, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        profiles.forEach { row ->
            val isActive = row["name"] == activeProfileName
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(row["name"] ?: "—", style = MaterialTheme.typography.titleSmall)
                        Text("${row["dns-name"] ?: ""} • ${row["login-by"] ?: ""}")
                        if (isActive) {
                            Text(s.activeProfile, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (!isActive) {
                        OutlinedButton(onClick = { onSetActiveProfile(row) }, enabled = vmRunning) {
                            Text(s.setActiveProfile)
                        }
                    }
                    if (row["name"] != "default") {
                        IconButton(onClick = { profileToDelete = row }) {
                            Icon(Icons.Filled.Delete, contentDescription = s.deleteProfile, tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.addProfile, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(profName, onProfName, label = { Text(s.profileName) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(profDns, onProfDns, label = { Text(s.dnsNameLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.methodChap, Modifier.weight(1f))
                    Checkbox(checked = profChap, onCheckedChange = onProfChap)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.methodPap, Modifier.weight(1f))
                    Checkbox(checked = profPap, onCheckedChange = onProfPap)
                }
                Button(onClick = onAddProfile, enabled = vmRunning && profName.isNotBlank()) { Text(s.addProfile) }
            }
        }
        Spacer(Modifier.height(14.dp))
        // صفحة الدخول المخصصة
        Text(s.loginPageTitle, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        val builtins = listOf(
            Triple("dark.zip", "dark", s.tplDark),
            Triple("light.zip", "light", s.tplLight),
            Triple("glass.zip", "glass", s.tplGlass),
            Triple("classic.zip", "classic", s.tplClassic),
        )
        builtins.forEach { (asset, slot, label) ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        if (currentSlot == slot) {
                            Text(s.currentTemplate, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Button(onClick = { onApplyBuiltin(asset, slot) }, enabled = vmRunning) {
                        Text(s.applyTemplate)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRestoreDefault, enabled = vmRunning) { Text(s.restoreDefault) }
            OutlinedButton(onClick = onUploadZip, enabled = vmRunning) { Text(s.uploadZip) }
        }
        templateMsg?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
    }
    userToDelete?.let { row ->
        AlertDialog(
            onDismissRequest = onDeleteCancel,
            title = { Text(s.deleteUser) },
            text = { Text("${s.confirmDelete} (${row["name"] ?: ""})") },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) { Text(s.deleteUser) }
            },
            dismissButton = {
                TextButton(onClick = onDeleteCancel) { Text(s.cancel) }
            },
        )
    }
    profileToDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = { Text(s.deleteProfile) },
            text = { Text("${s.confirmDelete} (${row["name"] ?: ""})") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteProfile(row)
                    profileToDelete = null
                }) { Text(s.deleteProfile) }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) { Text(s.cancel) }
            },
        )
    }
}

/** فك صورة PPM (سcreendump من QMP) إلى Bitmap لعرضها في صفحة المحاكي. */
private fun decodePpm(file: java.io.File): android.graphics.Bitmap? {
    return try {
        val bytes = file.readBytes()
        var idx = 0
        val toks = mutableListOf<String>()
        while (toks.size < 4 && idx < bytes.size) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == 35) {
                while (idx < bytes.size && bytes[idx] != 10.toByte()) idx++
                continue
            }
            if (b == 9 || b == 10 || b == 13 || b == 32) {
                idx++
                continue
            }
            val start = idx
            while (idx < bytes.size) {
                val c = bytes[idx].toInt() and 0xFF
                if (c == 9 || c == 10 || c == 13 || c == 32) break
                idx++
            }
            toks.add(String(bytes, start, idx - start, Charsets.US_ASCII))
        }
        if (toks.size < 4 || toks[0] != "P6") return null
        val w = toks[1].toInt()
        val h = toks[2].toInt()
        idx++ // مسافة واحدة بعد maxval
        val pixels = IntArray(w * h)
        var p = 0
        while (p < w * h) {
            val o = idx + p * 3
            if (o + 2 >= bytes.size) break
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            pixels[p] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            p++
        }
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        bmp
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun ConsoleTab(
    s: S,
    vmRunning: Boolean,
    onCommand: (String) -> Unit,
    onKey: (String) -> Unit,
) {
    val context = LocalContext.current
    var bmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var showKeyboard by remember { mutableStateOf(false) }
    var cmdText by remember { mutableStateOf("") }
    LaunchedEffect(vmRunning) {
        if (!vmRunning) {
            bmp = null
            return@LaunchedEffect
        }
        onKey("ret") // تصحية شاشة الكونسول بعد الخمول
        var tick = 0
        while (true) {
            val f = withContext(Dispatchers.IO) { VmManager.screendump(context) }
            if (f != null) {
                val b = withContext(Dispatchers.IO) { decodePpm(f) }
                if (b != null) bmp = b
            }
            tick++
            if (tick % 40 == 0) onKey("ret")
            delay(1500)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = bmp
            if (bitmap != null) {
                Image(
                    bitmap.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else if (vmRunning) {
                CircularProgressIndicator()
            } else {
                Text(s.stopped, color = Color.White)
            }
        }
        if (showKeyboard && vmRunning) {
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = cmdText, onValueChange = { cmdText = it },
                    label = { Text(s.typeHint) },
                    modifier = Modifier.weight(1f), singleLine = true,
                )
                Button(onClick = {
                    if (cmdText.isNotBlank()) {
                        onCommand(cmdText)
                        cmdText = ""
                    }
                }) { Text(s.sendCmd) }
            }
            Row(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(onClick = { onKey("ret") }) { Text("Enter") }
                OutlinedButton(onClick = { onKey("ctrl-c") }) { Text("Ctrl+C") }
                OutlinedButton(onClick = { onKey("tab") }) { Text("Tab") }
                OutlinedButton(onClick = { onKey("up") }) { Text("↑") }
                OutlinedButton(onClick = { onKey("down") }) { Text("↓") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { showKeyboard = !showKeyboard },
            enabled = vmRunning,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Icon(Icons.Filled.Keyboard, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(s.keyboardLabel)
        }
    }
}

@Composable
private fun WebTab(s: S) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf("http://127.0.0.1:8080/") }
    var desktopMode by remember { mutableStateOf(true) }

    fun applyMode(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = desktopMode
            loadWithOverviewMode = desktopMode
            userAgentString = if (desktopMode) {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            } else {
                WebSettings.getDefaultUserAgent(wv.context)
            }
        }
    }

    LaunchedEffect(desktopMode) {
        webViewRef?.let {
            applyMode(it)
            it.reload()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(s.webHint, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))
                context.startActivity(intent)
            }) {
                Icon(Icons.Filled.OpenInNew, contentDescription = s.webExternal)
            }
            Spacer(Modifier.weight(1f))
            FilterChip(
                selected = desktopMode, onClick = { desktopMode = true },
                label = { Text(s.webDesktop) },
                leadingIcon = {
                    Icon(
                        Icons.Filled.DesktopWindows, contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
            FilterChip(
                selected = !desktopMode, onClick = { desktopMode = false },
                label = { Text(s.webMobile) },
                leadingIcon = {
                    Icon(
                        Icons.Filled.PhoneAndroid, contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
            IconButton(onClick = { webViewRef?.reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = s.refresh)
            }
        }
        Text(
            currentUrl, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "http://192.168.215.235/webfig/",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            if (url != null) currentUrl = url
                        }
                    }
                    applyMode(this)
                    loadUrl("http://127.0.0.1:8080/")
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}


@Composable
private fun SettingsTab(
    s: S,
    lang: String, onLang: (String) -> Unit,
    themeMode: String, onThemeMode: (String) -> Unit,
    dynamic: Boolean, onDynamic: (Boolean) -> Unit,
    ramMb: Int, onRam: (Int) -> Unit,
    apBand: String, onApBand: (String) -> Unit,
    netSource: String, onNetSource: (String) -> Unit,
    ssid: String, onSsid: (String) -> Unit,
    adminUser: String, onAdminUser: (String) -> Unit,
    adminPass: String, onAdminPass: (String) -> Unit,
    onSaveLocalPass: () -> Unit,
    newAdminPass: String, onNewAdminPass: (String) -> Unit,
    onChangeAdminPass: () -> Unit,
    settingsMsg: String?,
    vmRunning: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onChangeVersion: () -> Unit,
    onWipeAll: () -> Unit,
    onEnableDhcp: () -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        settingsMsg?.let {
            Text(it, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
        }
        // المظهر
        SettingsCard(s.appearance) {
            Text(s.language, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = lang == "ar", onClick = { onLang("ar") }, label = { Text("العربية") })
                FilterChip(selected = lang == "en", onClick = { onLang("en") }, label = { Text("English") })
            }
            HorizontalDivider()
            Text(s.themeMode, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = themeMode == "system", onClick = { onThemeMode("system") }, label = { Text(s.themeSystem) })
                FilterChip(selected = themeMode == "light", onClick = { onThemeMode("light") }, label = { Text(s.themeLight) })
                FilterChip(selected = themeMode == "dark", onClick = { onThemeMode("dark") }, label = { Text(s.themeDark) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.dynamicColors, Modifier.weight(1f))
                Switch(checked = dynamic, onCheckedChange = onDynamic)
            }
        }
        Spacer(Modifier.height(10.dp))
        // المحاكي والشبكة
        SettingsCard(s.vmSettings) {
            Text(s.ramLabel, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(256, 512, 1024).forEach { mb ->
                    FilterChip(selected = ramMb == mb, onClick = { onRam(mb) }, label = { Text("$mb MB") })
                }
            }
            Text(s.ramHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            Text(s.netSourceTitle, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = netSource == "auto", onClick = { onNetSource("auto") }, label = { Text(s.netAuto) })
                FilterChip(selected = netSource == "wifi", onClick = { onNetSource("wifi") }, label = { Text(s.netWifi) })
                FilterChip(selected = netSource == "data", onClick = { onNetSource("data") }, label = { Text(s.netData) })
            }
            Text(s.netSourceHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        // الواي فاي ونقطة الاتصال
        SettingsCard(s.wifiSettings) {
            OutlinedTextField(
                value = ssid, onValueChange = onSsid,
                label = { Text(s.ssidLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Text(s.ssidHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            Text(s.apBandTitle, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = apBand == "2", onClick = { onApBand("2") }, label = { Text(s.band24) })
                FilterChip(selected = apBand == "5", onClick = { onApBand("5") }, label = { Text(s.band5) })
            }
            Text(s.bandHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        // المايكروتك
        SettingsCard(s.mikroSettings) {
            OutlinedTextField(
                value = adminUser, onValueChange = onAdminUser,
                label = { Text(s.adminUserLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            PasswordField(
                s = s, value = adminPass, onValueChange = onAdminPass,
                label = s.currentPassLabel,
            )
            OutlinedButton(onClick = onSaveLocalPass) { Text(s.saveLocal) }
            HorizontalDivider()
            PasswordField(
                s = s, value = newAdminPass, onValueChange = onNewAdminPass,
                label = s.newPassLabel,
            )
            Button(onClick = onChangeAdminPass, enabled = vmRunning && newAdminPass.isNotBlank()) {
                Text(s.changePassOnMikro)
            }
        }
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.height(10.dp))
        // النسخ الاحتياطي وتغيير النسخة
        SettingsCard(s.backupTitle) {
            Text(s.backupHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExportBackup, enabled = !vmRunning) { Text(s.backupExport) }
                OutlinedButton(onClick = onImportBackup, enabled = !vmRunning) { Text(s.backupImport) }
            }
            HorizontalDivider()
            OutlinedButton(
                onClick = onChangeVersion, enabled = !vmRunning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(s.changeVersion) }
            if (vmRunning) {
                Text(
                    s.stopVmFirst, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        var showWipeConfirm by remember { mutableStateOf(false) }
        SettingsCard(s.wipeTitle) {
            Text(
                s.wipeWarn, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { showWipeConfirm = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(s.wipeTitle) }
            if (showWipeConfirm) {
                AlertDialog(
                    onDismissRequest = { showWipeConfirm = false },
                    title = { Text(s.wipeTitle) },
                    text = { Text(s.wipeWarn) },
                    confirmButton = {
                        TextButton(onClick = {
                            showWipeConfirm = false
                            onWipeAll()
                        }) { Text(s.wipeConfirm, color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showWipeConfirm = false }) { Text(s.cancel) }
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}


@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun PasswordField(
    s: S,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) s.hidePass else s.showPass,
                )
            }
        },
    )
}

@Composable
private fun ApiError(s: S, error: String?) {
    if (error != null) {
        Card(Modifier.fillMaxWidth()) {
            Text("${s.apiErrorPrefix}$error", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun KvCard(pairs: List<Pair<String, String>>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            pairs.forEach { (k, v) ->
                Row {
                    Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v)
                }
            }
        }
    }
}

private fun fmtSpeed(bytesPerSec: Double?): String {
    val b = bytesPerSec ?: return "—"
    return when {
        b < 1024 -> "${b.toInt()} B/s"
        b < 1024 * 1024 -> "%.1f KB/s".format(b / 1024)
        else -> "%.2f MB/s".format(b / (1024 * 1024))
    }
}

private fun mbOf(kib: String?): Long = (kib?.toLongOrNull() ?: 0L) / 1024
