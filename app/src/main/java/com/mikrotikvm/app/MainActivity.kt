package com.mikrotikvm.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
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
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
    val tabClients: String,
    val tabUsers: String,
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
)

private val ArStrings = S(
    appTitle = "MikroTik VM",
    subtitle = "RouterOS جوه QEMU على الموبايل — التحكم عن طريق API المايكروتك",
    tabControl = "التحكم",
    tabStatus = "المايكروتك",
    tabClients = "العملاء",
    tabUsers = "المستخدمون",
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
)

private val EnStrings = S(
    appTitle = "MikroTik VM",
    subtitle = "RouterOS inside QEMU on the phone — control via the MikroTik API",
    tabControl = "Control",
    tabStatus = "MikroTik",
    tabClients = "Clients",
    tabUsers = "Users",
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
)

private enum class Tab(val icon: ImageVector) {
    CONTROL(Icons.Filled.PowerSettingsNew),
    STATUS(Icons.Filled.Router),
    CLIENTS(Icons.Filled.Group),
    USERS(Icons.Filled.Person),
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
    var logText by remember { mutableStateOf("") }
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
    var autoStart by remember { mutableStateOf(prefs.getBoolean("vm_autostart", false)) }
    var autoAp by remember { mutableStateOf(prefs.getBoolean("vm_autoap", true)) }

    var resource by remember { mutableStateOf<Map<String, String>?>(null) }
    var interfaces by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var clients by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var users by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var apiError by remember { mutableStateOf<String?>(null) }
    var apiBusy by remember { mutableStateOf(false) }

    // حالة إعدادات الهوتسبوت القابلة للتغيير
    var hsEnabled by remember { mutableStateOf(true) }
    var hsIdleMin by remember { mutableStateOf("5") }
    var loginChap by remember { mutableStateOf(true) }
    var loginPap by remember { mutableStateOf(true) }
    var dnsServers by remember { mutableStateOf("8.8.8.8") }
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
    var autoBattOn by remember { mutableStateOf(prefs.getBoolean("vm_autobatt", false)) }
    var autoThermalOn by remember { mutableStateOf(prefs.getBoolean("vm_autothermal", false)) }
    var battThreshold by remember { mutableStateOf(prefs.getInt("vm_battthresh", 20)) }
    var autoTriggered by remember { mutableStateOf(false) }
    var lastApTryMs by remember { mutableStateOf(0L) }

    var profiles by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var activeProfileName by remember { mutableStateOf<String?>(null) }
    var profName by remember { mutableStateOf("") }
    var profDns by remember { mutableStateOf("portal.local") }
    var profChap by remember { mutableStateOf(true) }
    var profPap by remember { mutableStateOf(true) }

    var currentSlot by remember { mutableStateOf(prefs.getString("hs_template", "hotspot") ?: "hotspot") }
    var templateMsg by remember { mutableStateOf<String?>(null) }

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
                } catch (e: Exception) {
                    settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                }
            }
        }
    }

    fun refreshLog() {
        scope.launch { logText = withContext(Dispatchers.IO) { VmManager.logTail() } }
    }

    fun refreshVmStatus() {
        scope.launch { vmRunning = withContext(Dispatchers.IO) { VmManager.isRunning() } }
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
                        Triple(
                            api.command("/system/resource/print").firstOrNull(),
                            api.command("/interface/print"),
                            api.command("/ip/hotspot/active/print"),
                        )
                    }
                }
                resource = data.first
                interfaces = data.second
                clients = data.third
                users = withContext(Dispatchers.IO) {
                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                        api.login()
                        api.command("/ip/hotspot/user/print")
                    }
                }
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
                        val hs = api.command("/ip/hotspot/print").firstOrNull()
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
                        val hs = api.command("/ip/hotspot/print").firstOrNull()
                        val profName = hs?.get("profile") ?: "hs-profile"
                        GuestFtp.uploadDir(pass = effectivePass(), remoteDir = "hs-$slot", files = files)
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
            } catch (e: Exception) {
                templateMsg = s.templateFailed + (e.message ?: "")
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
                        val hs = api.command("/ip/hotspot/print").firstOrNull()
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
                        val hs = api.command("/ip/hotspot/print").firstOrNull()
                        if (hs != null) {
                            hsEnabled = hs["disabled"] != "true"
                            hsIdleMin = parseIdleMinutes(hs["idle-timeout"]).toString()
                            val profileName = hs["profile"] ?: "default"
                            val prof = api.command("/ip/hotspot/profile/print")
                                .firstOrNull { it["name"] == profileName }
                            val methods = prof?.get("login-by")?.split(",") ?: emptyList()
                            loginChap = methods.contains("http-chap")
                            loginPap = methods.contains("http-pap")
                        }
                        val dns = api.command("/ip/dns/print").firstOrNull()
                        dns?.get("servers")?.let { dnsServers = it }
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
                val ok = withContext(Dispatchers.IO) {
                    val tmp = java.io.File(context.cacheDir, "picked.iso")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { inp.copyTo(it) }
                    }
                    val major = parseMajor(displayNameOf(context, uri))
                    VmManager.prepareIsoInstall(context, tmp, major)
                }
                busy = null
                diskReady = withContext(Dispatchers.IO) { VmManager.hasDisk(context) }
                setupMsg = if (ok) s.saved else s.apiErrorPrefix + "ISO"
            }
        }
    }

    val diskPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = s.pickDisk + "..."
                val ok = withContext(Dispatchers.IO) {
                    val tmp = java.io.File(context.cacheDir, "import-disk.bin")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { inp.copyTo(it) }
                    }
                    val major = parseMajor(displayNameOf(context, uri))
                    VmManager.importDisk(context, tmp, major)
                }
                busy = null
                diskReady = withContext(Dispatchers.IO) { VmManager.hasDisk(context) }
                setupMsg = if (ok) s.saved else s.apiErrorPrefix + "disk"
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
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    VmManager.startVm(
                        context, ssid, ramMb, autoAp,
                        adminUser.ifBlank { "admin" }, effectivePass(),
                    ) { msg -> busy = msg }
                }
            } catch (e: Exception) {
                logText = s.errorPrefix + (e.message ?: "")
                false
            }
            busy = null
            // لو التجهيز عيّن باسورد تلقائي (نسخ بتجبر باسورد)، حدّث الخانة من المحفوظ
            adminPass = prefs.getString("admin_pass", adminPass) ?: adminPass
            refreshVmStatus()
            refreshLog()
            if (!ok) logText = s.startFailed + "\n" + logText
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
        refreshLog()
        if (rootOk == true && autoStart) startVmAction()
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
                if (running && (autoBattOn || autoThermalOn) && !autoTriggered) {
                    val bi = batteryInfo(context)
                    val lowBatt = autoBattOn && bi.pct <= battThreshold && !bi.charging
                    val hot = autoThermalOn && bi.thermal >= PowerManager.THERMAL_STATUS_SEVERE
                    if (lowBatt || hot) {
                        autoTriggered = true
                        logText = if (lowBatt) "${s.autoStoppedBatt} ${bi.pct}%" else s.autoStoppedThermal
                        busy = s.safeStopping
                        scope.launch {
                            withContext(Dispatchers.IO) { VmManager.stopVmSafe(effectivePass(), context) }
                            busy = null
                            refreshVmStatus()
                            refreshLog()
                        }
                    }
                }
                if (running && tab == Tab.STATUS) {
                    deviceStats = withContext(Dispatchers.IO) { VmManager.deviceStats(context) }
                }
                if (running && autoAp && !apUp && busy == null) {
                    val now = System.currentTimeMillis()
                    if (now - lastApTryMs > 30_000) {
                        lastApTryMs = now
                        scope.launch {
                            withContext(Dispatchers.IO) { VmManager.ensureSoftAp(ssid) }
                        }
                    }
                }
            } else {
                guestReady = false
                bootStartMs = null
                bootElapsedSec = 0
                autoTriggered = false
            }
        }
    }

    LaunchedEffect(tab) {
        if (tab == Tab.SETTINGS && vmRunning && !hsLoaded) loadHotspotSettings()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.appTitle) },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = {
                            tab = t
                            if (t == Tab.STATUS || t == Tab.CLIENTS || t == Tab.USERS) fetchApi()
                            if (t == Tab.USERS) fetchProfiles()
                            if (t == Tab.CONTROL) refreshLog()
                        },
                        icon = { Icon(t.icon, contentDescription = tabLabel(s, t)) },
                        label = { Text(tabLabel(s, t), maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            when (tab) {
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
                    logText = logText,
                    onStart = { startVmAction() },
                    onStop = {
                        guestReady = false; bootStartMs = null; bootElapsedSec = 0
                        busy = s.safeStopping
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { VmManager.stopVmSafe(effectivePass(), context) } }
                            busy = null
                            refreshVmStatus()
                            refreshLog()
                        }
                    },
                    apUp = apUp,
                    showSetup = !diskReady,
                    adminUser = adminUser,
                    onAdminUser = { adminUser = it },
                    adminPassSetup = adminPass,
                    onAdminPassSetup = { adminPass = it },
                    setupMsg = setupMsg,
                    onPickIso = {
                        prefs.edit().putString("admin_user", adminUser).putString("admin_pass", adminPass).apply()
                        isoPicker.launch("*/*")
                    },
                    onPickDisk = {
                        prefs.edit().putString("admin_user", adminUser).putString("admin_pass", adminPass).apply()
                        diskPicker.launch("*/*")
                    },
                    onRefreshLog = { refreshLog(); refreshVmStatus() },
                )
                Tab.STATUS -> StatusTab(s, resource, interfaces, apiError, apiBusy, deviceStats) { fetchApi() }
                Tab.CLIENTS -> ClientsTab(s, clients, apiError, apiBusy) { fetchApi() }
                Tab.USERS -> UsersTab(
                    s = s, users = users, apiError = apiError, apiBusy = apiBusy,
                    newUserName = newUserName, onName = { newUserName = it },
                    newUserPass = newUserPass, onPass = { newUserPass = it },
                    newUserComment = newUserComment, onComment = { newUserComment = it },
                    usersMsg = usersMsg,
                    userToDelete = userToDelete,
                    onDeleteAsk = { userToDelete = it },
                    onDeleteCancel = { userToDelete = null },
                    onRefresh = { fetchApi() },
                    onAdd = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        val words = mutableListOf(
                                            "/ip/hotspot/user/add",
                                            "=name=$newUserName",
                                            "=password=$newUserPass",
                                            "=profile=default",
                                        )
                                        if (newUserComment.isNotBlank()) words.add("=comment=$newUserComment")
                                        api.command(*words.toTypedArray())
                                    }
                                }
                                usersMsg = s.userAdded
                                newUserName = ""; newUserPass = ""; newUserComment = ""
                                fetchApi()
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    onConfirmDelete = {
                        val row = userToDelete ?: return@UsersTab
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        api.command("/ip/hotspot/user/remove", "=.id=${row[".id"]}")
                                    }
                                }
                                usersMsg = s.userDeleted
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                            userToDelete = null
                            fetchApi()
                        }
                    },
                    onToggleEnabled = { row, enabled ->
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        api.command(
                                            "/ip/hotspot/user/set",
                                            "=.id=${row[".id"]}",
                                            "=disabled=${if (enabled) "no" else "yes"}",
                                        )
                                    }
                                }
                                fetchApi()
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    profiles = profiles,
                    activeProfileName = activeProfileName,
                    profName = profName, onProfName = { profName = it },
                    profDns = profDns, onProfDns = { profDns = it },
                    profChap = profChap, onProfChap = { profChap = it },
                    profPap = profPap, onProfPap = { profPap = it },
                    onAddProfile = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        val methods = mutableListOf<String>().apply {
                                            if (profChap) add("http-chap")
                                            if (profPap) add("http-pap")
                                        }.joinToString(",")
                                        api.command(
                                            "/ip/hotspot/profile/add",
                                            "=name=$profName",
                                            "=hotspot-address=192.168.215.235",
                                            "=dns-name=$profDns",
                                            "=login-by=$methods",
                                            "=use-radius=no",
                                        )
                                    }
                                }
                                usersMsg = s.applied
                                profName = ""
                                fetchProfiles()
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    onSetActiveProfile = { row ->
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        val hs = api.command("/ip/hotspot/print").firstOrNull()
                                        val hsId = hs?.get(".id") ?: "*0"
                                        api.command(
                                            "/ip/hotspot/set",
                                            "=.id=$hsId",
                                            "=profile=${row["name"]}",
                                        )
                                    }
                                }
                                usersMsg = s.applied
                                fetchProfiles()
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    onDeleteProfile = { row ->
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        api.command("/ip/hotspot/profile/remove", "=.id=${row[".id"]}")
                                    }
                                }
                                usersMsg = s.userDeleted
                            } catch (e: Exception) {
                                usersMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                            fetchProfiles()
                        }
                    },
                    currentSlot = currentSlot,
                    templateMsg = templateMsg,
                    vmRunning = vmRunning,
                    onApplyBuiltin = { asset, slot -> applyBuiltinTemplate(asset, slot) },
                    onRestoreDefault = { restoreDefaultTemplate() },
                    onUploadZip = { zipLauncher.launch("*/*") },
                )
                Tab.WEB -> WebTab(s)
                Tab.SETTINGS -> SettingsTab(
                    s = s,
                    lang = lang, onLang = setLang,
                    themeMode = themeMode, onThemeMode = setThemeMode,
                    dynamic = dynamic, onDynamic = setDynamic,
                    ramMb = ramMb,
                    onRam = { ramMb = it; prefs.edit().putInt("vm_ram", it).apply() },
                    autoStart = autoStart,
                    onAutoStart = { autoStart = it; prefs.edit().putBoolean("vm_autostart", it).apply() },
                    autoAp = autoAp,
                    onAutoAp = { autoAp = it; prefs.edit().putBoolean("vm_autoap", it).apply() },
                    autoBatt = autoBattOn,
                    onAutoBatt = { autoBattOn = it; prefs.edit().putBoolean("vm_autobatt", it).apply() },
                    battThreshold = battThreshold,
                    onBattThreshold = { battThreshold = it; prefs.edit().putInt("vm_battthresh", it).apply() },
                    autoThermal = autoThermalOn,
                    onAutoThermal = { autoThermalOn = it; prefs.edit().putBoolean("vm_autothermal", it).apply() },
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
                    hsEnabled = hsEnabled, onHsEnabled = { hsEnabled = it },
                    hsIdleMin = hsIdleMin, onHsIdleMin = { hsIdleMin = it },
                    loginChap = loginChap, onLoginChap = { loginChap = it },
                    loginPap = loginPap, onLoginPap = { loginPap = it },
                    dnsServers = dnsServers, onDnsServers = { dnsServers = it },
                    settingsMsg = settingsMsg,
                    vmRunning = vmRunning,
                    onExportBackup = { exportLauncher.launch("mikrotik-vm-backup.qcow2") },
                    onImportBackup = { importLauncher.launch("*/*") },
                    onLoadSettings = { loadHotspotSettings() },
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
                            } catch (e: Exception) {
                                settingsMsg = s.apiErrorPrefix + (e.message ?: "")
                            }
                        }
                    },
                    onApplyMikro = {
                        if (!loginChap && !loginPap) {
                            settingsMsg = s.needOneMethod
                            return@SettingsTab
                        }
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MikroApi(user = adminUser.ifBlank { "admin" }, password = effectivePass()).use { api ->
                                        api.login()
                                        val hs = api.command("/ip/hotspot/print").firstOrNull()
                                        val hsId = hs?.get(".id") ?: "*0"
                                        val profileName = hs?.get("profile") ?: "hs-profile"
                                        val prof = api.command("/ip/hotspot/profile/print")
                                            .firstOrNull { it["name"] == profileName }
                                        val profId = prof?.get(".id") ?: "*0"
                                        val methods = mutableListOf<String>().apply {
                                            if (loginChap) add("http-chap")
                                            if (loginPap) add("http-pap")
                                        }.joinToString(",")
                                        val idle = hsIdleMin.toIntOrNull()?.coerceIn(0, 14400) ?: 5
                                        api.command(
                                            "/ip/hotspot/set",
                                            "=.id=$hsId",
                                            "=disabled=${if (hsEnabled) "no" else "yes"}",
                                            "=idle-timeout=${idle}m",
                                        )
                                        api.command(
                                            "/ip/hotspot/profile/set",
                                            "=.id=$profId",
                                            "=login-by=$methods",
                                        )
                                        api.command("/ip/dns/set", "=servers=" + dnsServers.replace(" ", ""))
                                    }
                                }
                                settingsMsg = s.applied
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
    Tab.CLIENTS -> s.tabClients
    Tab.USERS -> s.tabUsers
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
private fun ControlTab(
    s: S,
    vmRunning: Boolean,
    guestReady: Boolean,
    bootElapsedSec: Int,
    steps: List<StepUi>,
    busy: String?,
    rootOk: Boolean?,
    logText: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    apUp: Boolean,
    showSetup: Boolean,
    adminUser: String,
    onAdminUser: (String) -> Unit,
    adminPassSetup: String,
    onAdminPassSetup: (String) -> Unit,
    setupMsg: String?,
    onPickIso: () -> Unit,
    onPickDisk: () -> Unit,
    onRefreshLog: () -> Unit,
) {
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
        if (showSetup) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.setupTitle, style = MaterialTheme.typography.titleSmall)
                    Text(s.setupHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = adminUser, onValueChange = onAdminUser,
                        label = { Text(s.adminUserLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    PasswordField(
                        s = s, value = adminPassSetup, onValueChange = onAdminPassSetup,
                        label = s.currentPassLabel,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onPickIso, enabled = busy == null) { Text(s.pickIso) }
                        OutlinedButton(onClick = onPickDisk, enabled = busy == null) { Text(s.pickDisk) }
                    }
                    setupMsg?.let {
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when {
                        guestReady -> Color(0xFF2E7D32)
                        vmRunning -> Color(0xFFF9A825)
                        else -> Color(0xFF9E9E9E)
                    }
                    Box(
                        Modifier.size(14.dp).clip(CircleShape).background(dotColor)
                    )
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Column {
                        Text(
                            when {
                                guestReady -> s.ready
                                vmRunning -> "${s.booting} ($bootElapsedSec)"
                                else -> s.stopped
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (guestReady) {
                            Text(
                                s.readyHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(10.dp).clip(CircleShape)
                                    .background(if (apUp) Color(0xFF2E7D32) else Color(0xFF9E9E9E))
                            )
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text(
                                if (apUp) s.apRunning else s.apStopped,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                busy?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 8.dp))
                        Text(msg)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !vmRunning && busy == null, onClick = onStart) { Text(s.startVm) }
                    Button(
                        enabled = vmRunning && busy == null,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        onClick = onStop,
                    ) { Text(s.stopVm) }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.vmLog, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefreshLog) { Icon(Icons.Filled.Refresh, contentDescription = s.refresh) }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(
                logText.ifBlank { "—" },
                Modifier.padding(10.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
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
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(
                    "${row["name"] ?: "?"} • ↓${row["rx-byte"] ?: "0"} • ↑${row["tx-byte"] ?: "0"}",
                    Modifier.padding(10.dp),
                )
            }
        }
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

@Composable
private fun WebTab(s: S) {
    Text(s.webHint, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(6.dp))
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                webViewClient = WebViewClient()
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                loadUrl("http://127.0.0.1:8080/")
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun SettingsTab(
    s: S,
    lang: String, onLang: (String) -> Unit,
    themeMode: String, onThemeMode: (String) -> Unit,
    dynamic: Boolean, onDynamic: (Boolean) -> Unit,
    ramMb: Int, onRam: (Int) -> Unit,
    autoStart: Boolean, onAutoStart: (Boolean) -> Unit,
    autoAp: Boolean, onAutoAp: (Boolean) -> Unit,
    autoBatt: Boolean, onAutoBatt: (Boolean) -> Unit,
    battThreshold: Int, onBattThreshold: (Int) -> Unit,
    autoThermal: Boolean, onAutoThermal: (Boolean) -> Unit,
    ssid: String, onSsid: (String) -> Unit,
    adminUser: String, onAdminUser: (String) -> Unit,
    adminPass: String, onAdminPass: (String) -> Unit,
    onSaveLocalPass: () -> Unit,
    newAdminPass: String, onNewAdminPass: (String) -> Unit,
    onChangeAdminPass: () -> Unit,
    hsEnabled: Boolean, onHsEnabled: (Boolean) -> Unit,
    hsIdleMin: String, onHsIdleMin: (String) -> Unit,
    loginChap: Boolean, onLoginChap: (Boolean) -> Unit,
    loginPap: Boolean, onLoginPap: (Boolean) -> Unit,
    dnsServers: String, onDnsServers: (String) -> Unit,
    settingsMsg: String?,
    vmRunning: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onLoadSettings: () -> Unit,
    onApplyMikro: () -> Unit,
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
        // المحاكي
        SettingsCard(s.vmSettings) {
            Text(s.ramLabel, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(256, 512, 1024).forEach { mb ->
                    FilterChip(selected = ramMb == mb, onClick = { onRam(mb) }, label = { Text("$mb MB") })
                }
            }
            Text(s.ramHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.autoStartLabel, Modifier.weight(1f))
                Switch(checked = autoStart, onCheckedChange = onAutoStart)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.autoApLabel, Modifier.weight(1f))
                Switch(checked = autoAp, onCheckedChange = onAutoAp)
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.autoBatt, Modifier.weight(1f))
                Switch(checked = autoBatt, onCheckedChange = onAutoBatt)
            }
            if (autoBatt) {
                Text(s.battThreshold, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 20, 30).forEach { pct ->
                        FilterChip(selected = battThreshold == pct, onClick = { onBattThreshold(pct) }, label = { Text("$pct%") })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.autoThermal, Modifier.weight(1f))
                Switch(checked = autoThermal, onCheckedChange = onAutoThermal)
            }
        }
        Spacer(Modifier.height(10.dp))
        // الواي فاي
        SettingsCard(s.wifiSettings) {
            OutlinedTextField(
                value = ssid, onValueChange = onSsid,
                label = { Text(s.ssidLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Text(s.ssidHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            settingsMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(10.dp))
        // النسخ الاحتياطي
        SettingsCard(s.backupTitle) {
            Text(s.backupHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExportBackup, enabled = !vmRunning) { Text(s.backupExport) }
                OutlinedButton(onClick = onImportBackup, enabled = !vmRunning) { Text(s.backupImport) }
            }
            settingsMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(10.dp))
        // الهوتسبوت و DNS
        SettingsCard(s.hotspotSettings) {
            if (vmRunning) {
                OutlinedButton(onClick = onLoadSettings) { Text(s.loadSettings) }
            }
            Text(s.appliedHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.hsEnabled, Modifier.weight(1f))
                Switch(checked = hsEnabled, onCheckedChange = onHsEnabled)
            }
            OutlinedTextField(
                value = hsIdleMin, onValueChange = { onHsIdleMin(it.filter(Char::isDigit)) },
                label = { Text(s.idleTimeoutLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Text(s.loginMethods, style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.methodChap, Modifier.weight(1f))
                Checkbox(checked = loginChap, onCheckedChange = onLoginChap)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.methodPap, Modifier.weight(1f))
                Checkbox(checked = loginPap, onCheckedChange = onLoginPap)
            }
            OutlinedTextField(
                value = dnsServers, onValueChange = onDnsServers,
                label = { Text(s.dnsServersLabel) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Button(onClick = onApplyMikro, enabled = vmRunning) { Text(s.applyMikro) }
            HorizontalDivider()
            Text(s.dhcpHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onEnableDhcp, enabled = vmRunning) { Text(s.dhcpEnable) }
            settingsMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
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

private fun mbOf(kib: String?): Long = (kib?.toLongOrNull() ?: 0L) / 1024
