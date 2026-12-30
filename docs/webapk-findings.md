# Edge 159 WebAPK and TWA Static Findings

Target: Microsoft Edge Stable `159.0.4402.85`, `com.microsoft.emmx`, versionCode
`440208505`, arm64-v8a standalone APK. Static analysis only plus the emulator limitation
noted below. This file records the evidence behind `PLAN.md`; true local WebAPKs are **not**
implemented in v1.1.0.

Analysis inputs (paths are local work directories, not repository content):

- Stock APK: `..\com.microsoft.emmx_159.0.4402.85-440208505_minAPI29(arm64-v8a)(nodpi)_apkmirror.com.apk`
  (SHA-256 `03E8CF84CB02914C0EECAD1830729671F807F025A1E4E9971F8157A3FCE1BF9C`).
- jadx output: `%TEMP%\opencode\re\edge\jadx_apkmirror_440208505\sources`
- apktool output: `%TEMP%\opencode\re\edge\apktool_apkmirror_440208505`
- `webapk8.dex` baksmali output: `%TEMP%\opencode\webapk8_smali`
- Reference only, read-only: `repos\vortexnode__SBrowserX`

## 1. Installer behavior is stubbed

### `org.chromium.chrome.browser.webapps.WebApkInstaller`

Decompiled findings:

- `getWebApkServerUrl()` unconditionally returns `""`. There is no WebAPK server URL.
- `installWebApkAsync(String str, int i, String str2, String str3, int i2, String str4)`
  stores the callback (`this.b = str4`), records the request in `WebappRegistry` as pending
  (`registerPending`, using `"pending_placeholder"`), and only checks whether the target
  package is already installed (`z7o.f(str)`). It reports success `a(0)` or error `a(3)`
  with metric `WebApk.Install.GooglePlayInstallResult`. It does not mint or download an APK.
- `updateAsync(String str, int i, String str2, String str3)` immediately calls `a(3)`
  (error). There is no update path.
- Callback bridge: `yz10` is a synthetic callback wrapper holding a `WebApkInstaller`.

### `org.chromium.components.webapps.TwaInstaller`

- `a(String)` returns `false` when `Build.VERSION.SDK_INT < 37`.
- `start(long j, String str, String str2)` creates a `TwaInstaller`, validates a non-empty
  manifest URL, and on SDK >= 37 uses `WebAppManager.install(WebAppInstallRequest)` through
  `tn5`. Otherwise it logs `cr_TwaInstaller` errors (`"Invalid manifest URL"`,
  `"Failed to get WebAppManager"`, `"Failed to call installTwa()"`) and invokes callback
  `b(1)`.
- `org.chromium.components.webapps.WebappsUtils.isWebAppServiceEnabled()` is:
  `Build.VERSION.SDK_INT >= 37 && tn5.d(c77.a.getSystemService(tn5.i())) != null`.
- Callers include `z120` (`TwaInstaller.a(str).j(...)`) and the PWA/Add-to-Home-Screen flow.

Conclusion: Android 16 (API 36) cannot use Edge's stock WebAPK/TWA install path. A local
minting implementation must bypass the stubbed server path and satisfy the launcher's
existing WebAPK validation/launch contract.

## 2. Manifest and launch surface

Confirmed in `apktool` `AndroidManifest.xml` around lines 792-855:

- `org.chromium.chrome.browser.webapps.WebappLauncherActivity` is exported, `taskAffinity=""`,
  with two intent filters:
  - `com.google.android.apps.chrome.webapps.WebappManager.ACTION_START_WEBAPP`
  - `org.webapk.ACTION_START_WEBAPK`
  both with `android.intent.category.DEFAULT`.
- Activity alias `com.google.android.apps.chrome.webapps.WebappManager` targets
  `WebappLauncherActivity` (not exported explicitly).
- Non-exported alias `org.chromium.chrome.browser.webapps.SecureWebAppLauncher` targets
  `WebappLauncherActivity` with action
  `org.chromium.chrome.browser.webapps.WebappManager.ACTION_START_SECURE_WEBAPP`.
- Non-exported `org.chromium.chrome.browser.webapps.WebappActivity` (alias
  `com.google.android.apps.chrome.webapps.WebappActivity`) with `singleTop`,
  `documentLaunchMode="intoExisting"`, and theme `APKTOOL_RENAMED_0x7f150887`.
- Non-exported `org.chromium.chrome.browser.webapps.SameTaskWebApkActivity` with theme
  `APKTOOL_RENAMED_0x7f150888`.
- Exported `org.chromium.chrome.browser.webapps.ActivateWebApkActivity` with action
  `org.chromium.chrome.browser.webapps.ActivateWebApkActivity.ACTIVATE`; exported
  `org.chromium.chrome.browser.browserservices.InstalledWebappBroadcastReceiver` listens for
  `PACKAGE_FULLY_REMOVED`, `PACKAGE_DATA_CLEARED`, `PACKAGE_REMOVED` on scheme `package`;
  non-exported `org.chromium.chrome.browser.webapps.WebApkInstallBroadcastReceiver`.
- Exported `ManageTrustedWebActivityDataActivity` with
  `android.support.customtabs.action.ACTION_MANAGE_TRUSTED_WEB_ACTIVITY_DATA`.
- Manifest includes category `androidx.browser.trusted.category.LaunchWebApkSiteSettings` and
  `TrustedWebActivitySplashScreensV1`.

### `WebappLauncherActivity` flow (`onMAMCreate`)

Decompiled in `org.chromium.chrome.browser.webapps.WebappLauncherActivity` (extends Intune
`MAMActivity`):

1. Normalizes incoming intent via `o7i.z(getIntent())`; finishes if null. Adds startup
   timing extras `org.chromium.chrome.browser.startup.realtime` and `.uptime`.
2. Handles notification action intents (`NOTIFICATION_ACTION_SHARE`,
   `NOTIFICATION_ACTION_OPEN_IN_CHROME`, `NOTIFICATION_ACTION_FOCUS`) and finishes.
3. Calls `er5.c()` to initialize WebAPK validation state.
4. Reads `org.chromium.chrome.browser.webapp_url` (`o7i.v`). If present, reads
   `org.chromium.chrome.browser.webapk_package_name` and
   `org.chromium.chrome.browser.webapk.splash_provided_by_webapk`. Creates `dc20` metadata:
   - WebAPK package: `ac20.e(package)`, URL, package name, splash flag.
   - Otherwise: `webapp_id` from `org.chromium.chrome.browser.webapp_id`.
5. For WebAPK metadata (`dc20Var.c` true), calls
   `j120.a(context, mk5.Q5.d(), packageName, url)`; if that fails, logs via `avj.a("webapps",
   package, url)` and strips the WebAPK package extra, making it open as a non-WebAPK.
6. For non-WebAPK shortcuts, verifies `org.chromium.chrome.browser.webapp_mac` against icon
   bytes (`gb20`), etc.; this path is not the WebAPK path.
7. If `org.chromium.webapk.relaunch` is true and metadata is WebAPK, relaunches
   `ACTION_VIEW` at the WebAPK package and calls `finishAndRemoveTask()`.
8. Calls `fge.c(...)`; then if metadata is null, opens the URL in `ChromeLauncherActivity`
   with `REUSE_URL_MATCHING_TAB_ELSE_NEW_TAB` and logs `cr_webapps: Shortcut (...) opened in
   Chrome.`
9. Chooses `SameTaskWebApkActivity` when `dc20Var.e` (same-task mode) else `WebappActivity`.
   Builds an explicit `android.intent.action.VIEW` intent with data `webapp://<id>`, copies
   known WebAPK extras from `ac20.e` (7 keys) and edge/shortcut extras via `ac20.a/b/c`,
   handles stream/URI share data, reparenting token, share target data, and launches with
   `o7i.y(this, null, intent3)`. Then finishes/removes task based on flags.
10. Records `yy10.b().f(dc20Var.b)`.

Implication: a locally installed WebAPK shell must reach `WebappLauncherActivity` with a
valid WebAPK package, URL and extras, and must pass `j120.a(...)`. Inspect `ac20.e`/`ac20.a-c`
before implementing extras.

### Entry-point helpers

- `defpackage.b020.a(String pkg, String url, boolean force)` creates
  `Intent(ACTION_VIEW, Uri.parse(url))`, `setPackage(pkg)`, `FLAG_ACTIVITY_NEW_TASK
  (0x10000000)` and extra `org.chromium.chrome.browser.webapk_force_navigation`.
- `defpackage.j020.a()` exposes category `android.intent.category.WEBAPK_API` via `q020`.

## 3. WebAPK validator (`j120`, `n120`, `er5`, `tmd`)

### Initialization

- `fr5.a` is a DER X.509 certificate (Google/Chromium WebAPK CA; subject fields include
  `Google`, `Chrome WebAPK`, `CA`), and `fr5.b` is an EC public key encoding.
- `er5.c()` (called from `WebappLauncherActivity`) and `tmd` initialize:
  - if `j120.a == null`, `j120.a = fr5.a` (expected cert DER),
  - if `j120.b == null`, `j120.b = fr5.b` (expected EC public key),
  - and set `j120.d = true`.
- `WebApkHandlerDelegate.retrieveWebAPKs()` iterates installed packages through
  `MAMPackageManagement.getInstalledPackages(context.getPackageManager(), 0)` and accepts a
  package when `j120.d(context, packageName) != 0`, then fills a `sz10` record.

### `j120` methods

- `a(Context, int, String pkg, String url)`: iterates `queryIntentActivities` results via
  `j120.e(context, url, pkg)`. For a matching package, calls `j120.d(context, pkg)`; if
  result is `1`, reads `ApplicationInfo.metaData` and checks
  `org.chromium.webapk.shell_apk.shellApkVersion` (`o7i.n(bundle, 0, key)`). If version > 0
  and < requested version, shows `webapk_deprecation_warning` and returns false; otherwise
  returns true. Result `3` also returns true.
- `b(Context, List)`: returns first `ResolveInfo` package whose `j120.d(...) != 0`.
- `c(PackageInfo)`: returns true if package has split names/split source dirs (not a single
  APK).
- `d(Context, String)` returns `1`, `3`, or `0`:
  - requires `j120.a`/`j120.b` set; otherwise logs
    `cr_WebApkValidator` "expected signature not set - missing call to WebApkValidator.init"
    and returns `0`.
  - gets `PackageInfo` with flags `192` (includes signatures/metadata) and rejects missing
    `applicationInfo`/metaData or split APKs.
  - requires non-empty metadata `org.chromium.webapk.shell_apk.startUrl`; otherwise rejects
    with message about START_URL metadata.
  - if `!j120.d` or `j120.f(packageInfo, pkg)` true, returns `1` (special-case path).
  - otherwise verifies APK signatures: opens `applicationInfo.sourceDir` with
    `RandomAccessFile`/`FileChannel`, maps read-only, constructs `n120`, calls
    `n120.f()`, checks `n120.b(n120.e) != null`, `n120.e()`, then verifies expected public
    key with `n120.j(publicKey)`; success returns `3`, failure logs package/signature
    validation rejection and returns `0`.
- `e(Context, String intentUri, String pkg)`: parses intent URI, adds `BROWSABLE`, clears
  component/selector, sets package if given, returns `queryIntentActivities(intent, 192)`.
- `f(PackageInfo, String pkg)`: special case only if package has exactly two signatures and
  `pkg.startsWith("org.chromium.webapk")`; loops signatures comparing against `j120.a`.
  (Inspect full tail in the next session before relying on this path.)

### `n120`

APK signature parsing/verification helper used by the validator. Constants include pattern
`webapk:\d+:([a-fA-F0-9]+)` and methods:
`a(Signature)`, `b(String)`, `c()`, `d()`, `e()`, `f()`, `g(int)`, `h(int)`, `i(int)`,
`j(PublicKey)`. `j120.d` calls `f()` to parse/validate the APK signing block, `e()` for
v2/v3 checks, and `j(publicKey)` for signer-key matching. This is the core validator that a
local-signer hook must integrate with narrowly.

## 4. Webapp registry and update state

- `WebappRegistry` (`org.chromium.chrome.browser.webapps.WebappRegistry`) stores WebAPK
  registry state through per-webapp `SharedPreferences` wrappers:
  - `defpackage.jb20`: stores `webapp_<id>` prefs; fields/methods include
    `webapk_package_name`, `pending_update_file_path`, `webapk_uninstall_timestamp`, update-file
    cleanup on `a()`.
  - `defpackage.zz10`: WebAPK record/storage helper; `ac20`, `xxi`, `gb20` also participate
    in webapp storage/icon/splash handling.
  - `WebappRegistry` checks `"pending_placeholder"` specially; a pending WebAPK entry with
    that value is not treated as installed. On uninstall/data-clear (`InstalledWebappBroadcastReceiver`)
    or unregister, it clears prefs and can set `webapk_uninstall_timestamp`.
- If a local WebAPK is installed, the extension likely needs to populate/update registry
  prefs (package name, manifest id, scope, icon/splash if needed) and remove the pending
  placeholder. Confirm exact keys by tracing `WebAppInstaller`/`WebappRegistry` methods in
  the next session.
- Stock `WebApkInstaller.updateAsync` already returns error `a(3)`, but pending-update file
  cleanup and background update attempts may still cause user-visible failures. Consider
  suppressing update requests for locally signed WebAPKs (SBrowserX stubs
  `TerraceWebApkUpdateManagerJni.storeWebApkUpdateRequestToFile` for this reason).

## 5. Runtime DEX and shell needs

- Edge APK assets:
  - `assets/webapk8.dex`: 12,652 bytes, SHA-256
    `4D49CC1BDC5A833D148B33C9F3226E99A5363664FD331ECB52EAC640D6722951`.
  - `assets/webapk_dex_version.txt`: `8`.
- `webapk8.dex` classes (baksmali output in `%TEMP%\opencode\webapk8_smali`):
  - `org.chromium.webapk.lib.runtime_library.IWebApkApi` (Binder interface),
    `IWebApkApi$Stub`, `$Stub$Proxy`, `$Default`, `$_Parcel`,
  - `org.chromium.webapk.lib.runtime_library.WebApkServiceImpl` (service implementation;
    validates `Binder.getCallingUid() == mHostUid`; reads constructor Bundle extras
    `host_browser_uid`, `small_icon_id`; notification channels `default_channel_id`,
    `default_channel_id_high`).
  - API methods are notification/runtime-only: `cancelNotification`,
    `checkNotificationPermission`, `finishAndRemoveTaskSdk23`, `getSmallIconId`,
    `notificationPermissionEnabled`, `notifyNotification`,
    `notifyNotificationWithChannel`, `requestNotificationPermission`.
- This dex is **not** a complete WebAPK shell APK. It contains the host-shell Binder
  notification API, not the launcher activity. A local shell still needs a minimal
  `classes.dex` with a launcher activity (and service only if required) plus manifest,
  resources, and icon.
- Native `libchrome.so` contains literal `webapk-server-url` (one occurrence) and
  86 `webapk`/`WebApk` string matches. Treat native code as mostly stock Chromium behavior;
  no native patch has been made for WebAPK.

## 6. SBrowserX reference (read-only, unported)

Repository: `repos\vortexnode__SBrowserX` (Samsung Internet patch project; GPL-3.0 reference).
It demonstrates a complete local WebAPK flow for Samsung's browser and is the closest
working architecture reference, but its Samsung classes/metadata must not be copied blindly
into Edge.

Key files:

- `patches/src/main/kotlin/dev/vortexnode/sbrowserx/patches/webapk/UnlockWebApkPatch.kt`
- `extensions/extension/src/main/java/dev/vortexnode/sbrowserx/extension/webapk/`:
  - `SBrowserXWebApkInstaller.java`
  - `SBrowserXWebApkManifestWriter.java`
  - `SBrowserXWebApkSigner.java`
  - `SBrowserXWebApkTemplate.java`
- `extensions/extension/src/main/java/dev/vortexnode/sbrowserx/extension/SBrowserXHooks.java`
  (WebAPK hooks around lines 10324-10500).

### What its patch hooks (Samsung-specific names)

`UnlockWebApkPatch` is a default `bytecodePatch` depending on `sbrowserXCorePatch`:

1. `WebApkHelper.isSupported(Context)Z` -> always `true`.
2. `TinApkSignatureChecker.validate(Context, byte[])Z` -> calls
   `SBrowserXHooks.isSBrowserXWebApkSignature([B)Z`, accepts the template cert.
3. `TabEventHandler.addShortcut(IILandroid/view/View;Z)V` -> stores active handler.
4. `Tab.addShortcut(II)V` -> calls `SBrowserXHooks.tryInstallLocalWebApk(tab, type, source)Z`;
   if handled, returns before original.
5. `WebappActivity.onCreate(Bundle)` -> `applyWebappDarkWindowBackground(Activity)`.
6. `WebappSplashController.buildSplashScreen(...)` -> adjusts `getOpaqueColor` result for
   dark/AMOLED splash.
7. `AddToMenu.getAddToAvailable()` -> hooks `getPwaType` via `forceAddToMenuWebApk(int)` so
   "Install app" appears for non-PWA sites too.
8. `BitmapHelper.getByteCount(Bitmap)` -> null guard for WebAPK updates.
9. `TerraceWebApkUpdateManagerJni.storeWebApkUpdateRequestToFile(...)` -> `return-void`
   (suppress nightly update download requests for local WebAPKs).
10. `WebappManager.onCreate(Bundle)` -> logs launch/validation state.
11. `TerraceWebApkValidator.canWebApkHandleUrl(Context, String, String)Z` -> replaces the
    `TinWebApkValidator.canWebApkHandleUrl` call with
    `SBrowserXHooks.canWebApkHandleUrlOrSameHost(...)`.

### Installer/template/signer mechanics to adapt

- `SBrowserXWebApkInstaller.installFromTab(...)` runs JS in the page to read title, URL,
  theme color, manifest URL and icon links, then on a single-thread executor calls
  `buildAndInstall`.
- `buildAndInstall`:
  - parses the site Web App Manifest (`name`, `short_name`, `start_url`, `scope`, `display`,
    `orientation`, `theme_color`, `background_color`, `icons`), with DOM/favicon fallback;
  - derives default scope from start URL, downloads best icon, scales to 192x192 PNG, and
    creates a fallback letter icon if needed;
  - deterministic package name: `<hostPackage>.webapk.w<first 12 hex of sha256(manifestUrl|startUrl)>`;
  - builds `AndroidManifest.xml`, `classes.dex` (embedded base64 shell dex),
    `resources.arsc` (embedded base64 arsc), `res/mipmap-xxxhdpi-v4/ic_launcher.png`;
  - signs a ZIP/APK with APK Signature Scheme v2 (`0x7109871a`; RSA PKCS#1 v1.5 SHA-256
    algorithm ID `0x0103`; 1 MiB digest chunks; deterministic block size because RSA-2048
    signature is 256 bytes) and writes it to app cache;
  - installs via `PackageInstaller` `MODE_FULL_INSTALL` / `INTERNAL_ONLY`, broadcast receiver
    for `STATUS_PENDING_USER_ACTION`, launches the system confirmation `EXTRA_INTENT`, then
    on success registers WebappStorage state and notifies callback; cleans up cache.
- `SBrowserXWebApkManifestWriter` builds binary AXML from scratch with SDK min 26/target 34,
  versionCode 1, versionName `1.0`, resource ID `0x7f010000` for the icon, and Samsung
  metadata keys under `com.sec.terrace.browser.webapk.shell_apk.*` (`shellApkVersion`,
  `runtimeHost`, `startUrl`, `scope`, `name`, `shortName`, `displayMode`, `webManifestUrl`,
  `themeColor`, `backgroundColor`, `iconId`, `splashId`), plus
  `org.chromium.content_public.common.orientation`. Its activities/services are Samsung
  shell classes (`org.chromium.webapk.shell_apk.MainActivity`, `IdentityService`,
  `WebApkService` with `org.webapk.IDENTITY_SERVICE_API`).
- `SBrowserXWebApkTemplate` embeds:
  - `SHELL_DEX_B64`: Samsung shell DEX (contains `WebApkService`, `MainActivity`,
    `IdentityService`, Samsung launch actions such as `com.sec.terrace.browser.webapp.
    WebappManager.ACTION_START_WEBAPP` and `org.chromium.webapk.*` constants);
  - `RESOURCES_ARSC_B64`: minimal `resources.arsc` with icon resource `ic_launcher`;
  - `CERT_DER_B64`: local self-signed RSA cert (CN `SBrowserX WebAPK`, valid 2026-2054) and
    matching private PKCS#8 key in the template.
- `SBrowserXHooks`:
  - `isSBrowserXWebApkSignature(byte[] certBytes)` compares cert DER against template cert;
  - `forceCanWebApkHandleUrl` verifies package starts with host package + `.webapk`, is
    installed, signed by template cert, metadata Samsung startUrl matches URL/scope
    (exact code in lines 10349-10392);
  - `canWebApkHandleUrlOrSameHost` returns true for local cert package, else calls
    `TinWebApkValidator.canWebApkHandleUrl` reflectively;
  - `tryInstallLocalWebApk` obtains active Tab/Context/URL/title and requires add-shortcut
    type matching WebAPK (exact `type` check in code).
- SBrowserX's approach proves local signing + PackageInstaller + validator acceptance is
  viable, but its Samsung shell DEX/manifest metadata/actions do not match Edge's Chromium
  launcher contract. For Edge, use Chromium shell metadata (`org.chromium.webapk.shell_apk.*`)
  and Edge's `WebappLauncherActivity` action/extras, and validate against Edge `j120`/`n120`.

## 7. Emulator status and limitation

- AVD: `edge36`, Android 16 / SDK 36, `emulator-5554`, `sdk_gphone64_x86_64`.
- v1.1.0 bloat patches were exercised successfully on this emulator for NTP, Settings,
  Accounts, Privacy and security, Accessibility, Microsoft services and NTP Page settings.
- Chromium renderer crashes on this AVD: `Renderer process crash detected (code -1)` and
  `libndk_translation.so berberis_HandleNoExec`. This prevents reliable visual verification
  of live web-page rendering in Edge on this emulator. WebAPK container/launcher/activity
  checks may still be testable; work around or document this limitation honestly.
- No physical-device testing is in scope.

## 8. Open questions for the implementation session

1. Exact Chromium WebAPK shell manifest metadata keys, activity/service class names, intent
   filters, and `shellApkVersion` expected by Edge 159 `j120`/`WebappLauncherActivity`.
2. Exact `WebappLauncherActivity` extras copied through `ac20.e`/`ac20.a-c` and required for
   `WebappActivity` to show standalone UI without crashing.
3. Whether the shell APK must embed `assets/webapk8.dex` (or a service class) for first
   launch, or whether notification/IPC APIs are optional for initial installation.
4. Exact `WebappRegistry` / `zz10` / `jb20` keys needed after local PackageInstaller success,
   and how to clear pending state safely.
5. Whether Edge declares `REQUEST_INSTALL_PACKAGES` and how PackageInstaller confirmation
   behaves on Android 16 for Edge as installer.
6. Best hook point in Edge's Add-to-Home-Screen UI (`AddToHomescreenCoordinator`,
   `PwaUniversalInstallBottomSheetCoordinator`, or `WebApkInstaller.installWebApkAsync`) for
   the opt-in local minting flow without breaking normal PWA/shortcut behavior.
7. Signer strategy: persisted generated keypair in app-private storage vs embedded local key
   (trade-offs: orphaned packages on data clear vs fixed certificate), and how updates or
   reinstalls are handled.
8. How to suppress or safely handle background WebAPK update checks for locally minted
   packages without breaking official WebAPKs.
9. Emulator workaround for the renderer crash (alternate AVD image/renderer flags) or a
   documented test protocol limited to WebAPK install/launch/task container checks.
