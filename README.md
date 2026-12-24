# MikroTik VM — a real MikroTik RouterOS running on your phone

**Run a genuine MikroTik RouterOS (x86) inside QEMU on Android, turn the phone into a
Wi‑Fi hotspot managed by that RouterOS, and control everything from a native app.**

The app embeds a QEMU engine for ARM64, boots your own RouterOS ISO/disk image in a
virtual machine, provisions it automatically (network, hotspot, NAT, DNS), and then
controls it over the MikroTik API. Clients connect to the phone hotspot, get redirected
to the MikroTik captive portal, sign in, and browse — exactly like on a physical
MikroTik device: `http://portal.local/` or `http://192.168.215.235/` take unauthenticated
clients to the login page and authenticated clients to the status page.

> **Bring your own RouterOS:** no MikroTik software, disk image, or license is included
> in this repository or in the release APK. You supply your own RouterOS x86 ISO or a
> ready-made VirtualBox/QEMU disk during the first-run wizard (the release APK contains
> only the open-source QEMU engine binaries, GPLv2).

<div align="center">
  <img src="docs/screenshots/control.png" width="32%" alt="Control tab">
  <img src="docs/screenshots/mikrotik-status.png" width="32%" alt="MikroTik status tab">
  <img src="docs/screenshots/web-webfig.png" width="32%" alt="WebFig in the in-app browser">
</div>

**Download:** [Latest release](https://github.com/mega-19/MikroTik-VM/releases/latest)
· **العربية:** ‏[الشرح بالعربية ↓](#الشرح-بالعربية)

---

## English

### Features

- **Real RouterOS in QEMU on the phone** — install from any RouterOS x86 ISO
  (2.x–6.x accepted by the wizard; ≥ 5.15 recommended) or import a ready-made disk
  (VDI/VMDK/VHD/VHDX/OVA/qcow2, converted internally with `qemu-img`).
- **Automatic provisioning** — network, hotspot server, NAT, DNS and client handling
  are configured on the guest by the app over the MikroTik API (LAN on TAP, WAN on
  QEMU user networking/SLIRP).
- **Captive portal like a real device** — Android captive detection gets a proper
  `302` redirect; typing `http://portal.local/` or `http://192.168.215.235/` sends
  signed-out clients to the login page and signed-in clients to the status page,
  keeping the address exactly as typed. The status page shows the client's current IP,
  session time and traffic.
- **Hotspot always starts/stops with the VM** — the phone hotspot is part of VM
  lifecycle; stopping the emulator (safe shutdown: API → ACPI → quit) also turns the
  access point off.
- **Four built-in login page templates** (dark, light, glass, classic) uploadable to
  separate guest folders (`hs-<slot>`) over FTP, plus upload your own hotspot folder
  as a ZIP, or restore the stock pages anytime. The default `hotspot` folder is never
  touched.
- **Console tab** — live QEMU screendump of the guest screen plus an on-screen
  keyboard (Enter/Ctrl+C/Tab/arrows) to type console commands.
- **Web tab** — in-app browser for WebFig (touch zoom, desktop/mobile UA, external
  browser button). From other devices on the hotspot, WebFig is reachable at
  `http://portal.local/webfig/` (or `http://192.168.215.235/webfig/`) **after** hotspot sign-in, just like a real router.
- **Live log, device/VM stats, interface speeds** (API counters with SNMP fallback),
  safe shutdown, low-battery/overheat auto-stop.
- **Disk backup/export & import, change RouterOS version, full data wipe** from settings.
- **Arabic/English UI (RTL/LTR), system/light/dark themes and Material You colors.**
- **No Termux needed** — QEMU is unpacked and run by the app itself (with root).

### How it works

```
Client phone/laptop ──Wi‑Fi──► Android SoftAP (192.168.215.235)
                                    │  Android rules: DNS → guest, captive redirect,
                                    │  portal proxy (SNAT, client-IP identity)
                                    ▼
                          TAP link (192.168.88.1 ⇄ 192.168.88.2)
                                    │
                       RouterOS guest ── hotspot, login/status pages,
                       │                DNS, NAT/masquerade
                       └── WAN (SLIRP) ──► phone internet (Wi‑Fi/mobile)
```

- The phone kernel has no bridge/MACVLAN on the tested device, so the design is
  **routed**: Android's dnsmasq still hands out DHCP leases, while the guest manages
  the hotspot, authentication, DNS answers and NAT for client traffic.
- The in-app portal server handles the root URL (`portal.local/` and the portal IP):
  signed-out → login, signed-in → status, then proxies the actual pages to the guest
  servlet with the client's own IP as source, so CHAP login and session accounting
  behave exactly as on hardware.

### Requirements

- Android 12+ on an **ARM64** device with **Magisk root** (the app asks for root on
  first run).
- Roughly 2 GB free space (APK + your RouterOS disk) and preferably ≥ 3–4 GB RAM.
- No `/dev/kvm` on typical phones: emulation is software (TCG), so boot takes about
  60–90 s and throughput is modest — fine for managing a hotspot, not a desktop
  replacement.

### Quick start

1. Install the release APK and grant root when asked.
2. First-run wizard: choose a RouterOS **ISO** or a **ready disk**; pick disk size
   and VM RAM. For ready disks enter that image's admin username/password once
   (saved in the app, editable later; eye-toggle on every password field).
   Defaults are `admin` with a blank password — RouterOS 6.49+ forces a password on
   first blank login, in which case the app sets `test1234` and saves it for you.
3. Wait for install/chap provisioning to finish and the **“MikroTik is ready”**
   notification (the Control tab shows live step-by-step progress).
4. Create hotspot users (MikroTik tab templates don't manage users — use WebFig
   at `http://127.0.0.1:8080/` inside the Web tab, or WinBox/WebFig from a client
   after sign-in at `http://portal.local/webfig/`).
5. Clients join the hotspot SSID, open/sign-in at `http://portal.local/` (or the
   captive notification), and land on the status page after login.

### Tested RouterOS versions

The wizard accepts any MikroTik x86 ISO/disk except 7.x; only non-MikroTik files and
7.x are hard-rejected. Results from our own device + a real client phone
(**5.15** was the first version with reliable automatic captive sign-in on a client phone):

| Version | Status |
|---|---|
| 2.3.15 / 2.4.7 / 2.5.11 | ❌ Stuck at the Software Key gate (per-install key required) |
| 2.9.51 | ⚠️ 24 h trial boot; no API/WinBox service in the default install, so app control won't work |
| 3.0 | ⚠️ Boots (24 h trial, no license) — automatic sign-in not guaranteed |
| 4.0 | ❌ Kernel panic on modern QEMU with every tested machine config |
| 4.10 / 4.17 | ⚠️ Works with auto-selected `pc-i440fx-5.2` + `pentium3`; manual sign-in works, automatic captive prompt unreliable |
| 5.0 / 5.1 / 5.2 / 5.10 | ❌ Tested on a real client phone: automatic sign-in did not appear |
| 5.15 | ✅ Works; automatic sign-in verified on a real client phone — **first fully reliable version** |
| 5.20 / 5.26 | ✅ Fully working, automatic sign-in from first connection |
| 6.49.x (6.49.17 tested) | ✅ Fully working |
| 7.x (CHR x86_64 / ARM64) | ❌ Unsupported — needs a 64-bit/ARM engine and virtio devices |

**Importing a ready VirtualBox disk:** supported inputs are a single standalone
VDI (dynamic or fixed), VMDK, VHD/VHDX, OVA containing one disk, or qcow2 —
snapshots/chained differencing disks are not supported (clone/merge them to one
file first). Name the file with its version (`mikrotik-5.26.vdi`, `disk-6.49.qcow2`)
so the app picks the right machine type; without a version in the name it uses
safe defaults with a warning.

### Building from source

The QEMU engine tree (`assets/vm.tar`, `usr/` tree from ARM64 Android QEMU packages)
is **not** in this repository (large binaries); place it under
`app/src/main/assets/` before building your own APK:

```powershell
cd C:\apk-builds\Projects\MikroTikVM
.\gradlew.bat assembleDebug --offline --no-daemon
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

RouterOS itself is never included: supply your own ISO or disk in the wizard
(tools/`qemu-img` conversion happens on-device).

### Troubleshooting

- **No automatic sign-in notification:** depends on the client's Android version;
  wait ~60 s after joining, then open `http://portal.local/` manually — it always works.
  Versions ≥ 5.15 (especially 5.20/5.26/6.49) are the most reliable.
- **Status/login pages fail (404-style errors):** make sure the VM is fully ready
  (Control tab green) and the client is connected to the phone hotspot, not another
  network.
- **Guest admin password unknown on imported disks:** enter the image's credentials
  in the wizard/import dialog; for 6.49+ blank-admin images the app creates and
  saves `test1234` automatically.

### Security & legal notes

- Root is required; only install the APK from this repository's releases.
- No MikroTik RouterOS software is distributed here — you are responsible for your
  own license/disk image. QEMU engine binaries in the APK are GPLv2 open source.
- The hotspot SSID is open by default for easy first setup; create users and
  consider WPA/custom settings in WebFig for production use.

### Code structure

- `MainActivity.kt` — Compose UI (wizard, tabs, settings, templates, live log).
- `VmManager.kt` — QEMU lifecycle (QMP), network rules, ISO install, provisioning,
  import/backup, safe shutdown.
- `PortalServer.kt` — captive-portal redirector + portal proxy (SNAT client identity).
- `PortalService.kt` — foreground service keeping the portal server alive.
- `MikroApi.kt` — MikroTik API client (legacy 5.x login).
- `GuestFtp.kt` — FTP upload of login templates (active mode via SLIRP).
- `SnmpClient.kt` — SNMP fallback for interface counters on old versions.

---

## الشرح بالعربية

تطبيق أندرويد أصلي بيشغّل **RouterOS x86 حقيقي** جوه محاكي **QEMU** على الموبايل،
وبيحوّل الموبايل لنقطة واي فاي هوتسبوت بيديرها المايكروتك نفسه (نفس تجربة الراوتر
الحقيقي): العميل يتصل بالشبكة ← يتحول لصفحة دخول المايكروتك ← يسجل دخول ← صفحة
حالة ← نت كامل (DNS وNAT من المايكروتك). التطبيق بيتحكم في الضيف عن طريق
MikroTik API وبيعرض الإحصائيات والتحكم من واجهة Material 3 بالعربي والإنجليزي.

> **ملحوظة مهمة:** لا الريبو ولا الـAPK بتاع الريليس فيهم أي نسخة مايكروتك أو
> ترخيص — المعالج الأول بيطلب منك ISO أو قرص RouterOS بتاعك (الـAPK فيه محرك QEMU
> مفتوح المصدر بس). اسم الحزمة `com.mikrotikvm.app`، وهو تطبيق مستقل منفصل تمامًا
> عن Mini MikroTik Hotspot.

### أهم المميزات

- تثبيت أي نسخة RouterOS x86 من ISO (المعالج بيقبل 2.x–6.x وبيوصي بـ5.15 فأعلى)
  أو استيراد قرص جاهز (VDI/VMDK/VHD/VHDX/OVA/qcow2 بيتحول داخليًا بـ `qemu-img`).
- تجهيز تلقائي كامل للضيف: شبكة وهوتسبوت وNAT وDNS وإدارة عملاء وتسجيل دخول
  (WAN على SLIRP وLAN على TAP) من غير أي إعداد يدوي.
- بوابة دخول زي الجهاز الحقيقي: كشف بوابة أندرويد بياخد تحويل 302 سليم، وكتابة
  `portal.local` أو آي بي البوابة `192.168.215.235` بتودي غير المسجل لصفحة الدخول
  والمسجل لصفحة الحالة — والعنوان بيفضل زي ما العميل كتبه، وصفحة الحالة بتعرض
  آي بي العميل الحالي ووقت الجلسة والاستهلاك.
- الهوتسبوت بيشتغل ويقفل مع المحاكي دايمًا: إيقاف المحاكي بيقفل نقطة الواي فاي
  معاه (إيقاف آمن: API ثم ACPI).
- 4 قوالب جاهزة لصفحة الدخول (داكن/فاتح/زجاجي/كلاسيكي) بتترفع FTP لمجلدات منفصلة
  جوه الضيف، أو ارفع مجلد هوتسبوت بتاعك ZIP، أو ارجع للأصلي في أي وقت.
- تبويب **المحاكي (Console)**: لقطة شاشة حية لشاشة الضيف + لوحة مفاتيح لكتابة
  أوامر الكونسول. وتبويب **الويب**: WebFig جوه التطبيق (تكبير باللمس ووضع كمبيوتر/موبايل).
  ومن أي جهاز تاني على الشبكة الويبفيج بيفتح على `http://portal.local/webfig/` **بعد**
  تسجيل دخول الهوتسبوت — زي الراوتر الحقيقي بالظبط.
- سجل مباشر مفصّل، إحصائيات جهاز ومحاكي وسرعات واجهات، إيقاف آمن تلقائي عند
  انخفاض البطارية أو السخونية، نسخ احتياطي واستيراد قرص، وتغيير النسخة، وحذف كامل.
- عربي/إنجليزي RTL/LTR، ثيمات نظام/نهاري/ليلي + ألوان Material You، وكل خانات
  الباسورد فيها عين إظهار/إخفاء. مش محتاج Termux — التطبيق بيفك ويشغل QEMU بنفسه بالروت.

### طريقة الشغل (الشبكة)

```
العميل ──واي فاي──► نقطة موبايل (192.168.215.235)
                       │  قواعد أندرويد: DNS للضيف + تحويل البوابة + بروكسي البوابة
                       ▼
                 TAP (192.168.88.1 ⇄ 192.168.88.2)
                       │
              RouterOS الضيف ── هوتسبوت ودخول وحالة وDNS وNAT
                       └── WAN (SLIRP) ──► نت الموبايل
```

نواة الروم مش بتدعم Bridge على الجهاز المجرب، فالتصميم **Routed**: أندرويد لسه
بيوزع DHCP، والمايكروتك هو مدير الهوتسبوت وتسجيل الدخول والـDNS والـNAT.
وخادم البوابة جوه التطبيق بيعالج كتابة الروت (`portal.local/` أو الآي بي) حسب
حالة العميل، وبيعدي صفحات الدخول والحالة للضيف بهوية آي بي العميل نفسه (SNAT)
عشان الدخول بالـCHAP والحسابات يشتغلوا زي الهاردوير بالظبط.

### المتطلبات

- أندرويد 12+ على جهاز **ARM64** مع **Magisk Root** (بيتطلب أول تشغيل).
- حوالي 2 جيجا مساحة فاضية (APK + قرص RouterOS) ويُفضل رامات 4 جيجا فأعلى.
- مفيش KVM على الموبايلات العادية: المحاكاة برمجية TCG، فالإقلاع حوالي 60–90 ثانية
  والأداء مناسب لإدارة هوتسبوت بسرعات بسيطة.

### خطوات البداية السريعة

1. ثبّت الـAPK من الريليس وامنح الروت لما يُطلب.
2. معالج الإعداد الأول: اختار **ISO** أو **قرص جاهز**، وحدد مساحة القرص وحجم رامات
   المحاكي. للأقراص الجاهزة اكتب اسم مستخدم وباسورد النسخة مرة واحدة (بيتحفظوا
   وقابلين للتعديل من الإعدادات). الافتراضي `admin` من غير باسورد — ونسخ 6.49+
   بتجبر باسورد عند أول دخول فاضي، فالتطبيق بيكتب `test1234` وبيحفظه تلقائيًا.
3. استنى التثبيت والتجهيز لحد إشعار «المايكروتك جاهز» (صفحة التحكم بتوريك الخطوات لحظة بلحظة).
4. اعمل مستخدمي هوتسبوت من WebFig (تبويب الويب جوه التطبيق على `127.0.0.1:8080`،
   أو من جهاز عميل بعد الدخول على `portal.local/webfig`).
5. العميل يتصل بالشبكة ويسجل من إشعار البوابة أو بكتابة `portal.local` — وبعد الدخول
   هيلاقي صفحة الحالة.

### استيراد قرص VirtualBox جاهز

الصيغ المدعومة بالضبط: VDI (Dynamic أو Fixed) وVMDK وVHD/VHDX وOVA بقرص واحد
وqcow2 — ملف واحد مستقل فيه نسخة مثبّتة، من غير snapshots متسلسلة (اعمل Clone أو
ادمج الأول). سمِّ الملف برقم النسخة (`mikrotik-5.26.vdi` / `disk-6.49.qcow2`) عشان
التطبيق يختار نوع الماكينة الصح. عند الاستيراد اكتب بيانات دخول النسخة الجاهزة
عشان التطبيق يدخل بيها ويكيّف الشبكة والهوتسبوت على وضع المحاكي.

### النسخ المختبرة

نفس قايمة الاختبارات فوق: **5.15** أول نسخة ظهر فيها تسجيل الدخول التلقائي على
تليفون عميل فعلي (موثق)، و5.20/5.26 و6.49.17 شغالين بالكامل، و4.x شغالة يدويًا
بماكينة قديمة، و7.x غير مدعومة (محتاجة 64-bit/virtio).

### البناء من السورس

```powershell
cd C:\apk-builds\Projects\MikroTikVM
.\gradlew.bat assembleDebug --offline --no-daemon
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

محرك QEMU (`assets/vm.tar`) مش موجود في الريبو (ثنائيات كبيرة) — حطه في
`app/src/main/assets/` قبل البناء الشخصي. والقرص/الترخيص بتاع RouterOS مش بيتبني
أبدًا جوه الـAPK؛ بتضيفه أنت من المعالج.

### حل المشاكل

- **إشعار تسجيل الدخول ما ظهرش:** بيعتمد على نسخة أندرويد العميل؛ استنى ~60 ثانية
  بعد الاتصال وبعدين افتح `portal.local` يدويًا — ديما شغالة. نسخ 5.15 فأعلى أموثق.
- **صفحة دخول/حالة مش شغالة:** اتأكد إن المحاكي «جاهز» من صفحة التحكم وإن العميل
  متصل بهوتسبوت الموبايل نفسه مش شبكة تانية.
- **باسورد أدمن قرص مستورد مش معروف:** اكتبه في خانات بيانات الدخول وقت الاستيراد.

### ملحوظات أمان وقانونية

الروت مطلوب — ثبّت من ريليسات الريبو ده بس. مفيش أي سوفت وير مايكروتك في التوزيعة
(القرص والترخيص مسؤوليتك)، ومحرك QEMU المضمّن مفتوح المصدر GPLv2. الشبكة مفتوحة
افتراضيًا لسهولة أول إعداد — اعمل مستخدمين وعدّل إعدادات الحماية من WebFig للإنتاج.

## Known limitations / قيود معروفة

- Software emulation (TCG) performance; not a replacement for a hardware router at high speeds.
- Automatic captive sign-in prompts depend on the client's Android version (manual `portal.local` always works).
- DHCP leases come from Android dnsmasq (routed design); the guest manages hotspot, DNS answers and NAT.
- الأداء محدود بالمحاكاة البرمجية، وظهور إشعار الدخول التلقائي بيعتمد على أندرويد العميل.
