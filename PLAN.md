# PLAN.md - True Local WebAPK Support for Edge on Android 16 and Older

Status: **implemented as an opt-in patch (unreleased working tree, 2026-12-31)**. The
`Install Websites as Standalone Apps` patch (`EnableLocalWebApkPatch`, `default = false`) and
the `app.edge.extension.webapk` extension implement local WebAPK minting, signing, install,
registry sync and launch validation for Edge Stable `159.0.4402.85`. See section 8 for what
was verified on the emulator and what remains blocked by the emulator renderer crash. The
original plan below is retained as the design record.

## 1. Objective

Add an opt-in Edge Morphe patch that lets Edge Stable `159.0.4402.85` (`com.microsoft.emmx`,
versionCode `440208505`) install a website as a genuine, locally minted, standalone Android
WebAPK on Android 16 (API 36) and older, without an Edge/Google WebAPK server and without
relying on Android 17's `WebAppManager` system service.

Definition of done:

- User taps the normal Edge install/add-to-home-screen action on a site and gets a real
  installed WebAPK package with its own launcher icon and label.
- Launching that icon opens the site in a dedicated standalone Edge Webapp task (no
  browser address bar/session UI), with back navigation and external links behaving
  sensibly.
- The WebAPK remains listed/launchable/uninstallable as a normal WebAPK on Edge restart.
- A clean stock Edge install with the patch applied is verified on the Android 16 emulator
  using `adb` and screenshots/logs.
- The patch is opt-in (`default = false`), modifies real APK code/resources, is structurally
  fingerprinted, credits SBrowserX's approach if adapted, and does not weaken unsigned or
  arbitrary-APK validation.
- Build, static checks, generated docs, changelog, and emulator test evidence are recorded;
  changes are committed and pushed.

Non-goals for the first implementation:

- No remote WebAPK minting server, no Play Store/Google server dependency, no cloud update
  service.
- No support claim for any Edge channel other than Stable `159.0.4402.85`.
- No physical-device target; emulator-only verification is acceptable.
- No broad "install any APK as WebAPK" bypass: only packages whose package name, signer,
  metadata, and launch URL pass the local validator.

## 2. What blocks WebAPK today

Full detail is in `docs/webapk-findings.md`; the short version:

- `WebApkInstaller.getWebApkServerUrl()` returns `""`; `installWebApkAsync(...)` records a
  pending registry entry and only checks whether the package is installed, returning success
  or error `a(3)` (metric `WebApk.Install.GooglePlayInstallResult`). `updateAsync(...)`
  always reports error `a(3)`.
- `TwaInstaller.start(...)` and `WebappsUtils.isWebAppServiceEnabled()` require SDK >= 37
  and the system `WebAppManager`/`tn5` service, so Android 16 cannot use that path.
- Edge ships only the runtime library `assets/webapk8.dex` (`webapk_dex_version.txt` = `8`),
  not a ready-made full Chromium WebAPK shell template.
- `WebappLauncherActivity` already exists and exports the standard launch actions, but it
  validates the WebAPK package through `j120`, which checks single-APK, metadata, package
  ownership and signatures. A locally signed shell APK will be rejected unless the patch
  teaches `j120` to accept the local signer under tight constraints.

## 3. Recommended architecture

Model the solution on SBrowserX's successful "build and sign locally, then install through
PackageInstaller and teach the browser validator to accept the local signer" approach, but
replace Samsung-specific classes/metadata with Edge/Chromium contracts.

### 3.1 New opt-in patch and extension code

- New patch: e.g. `patches/src/main/kotlin/app/edge/patches/webapk/EnableLocalWebApkPatch.kt`
  (`name = "Install local WebAPKs on Android 16 and older"` or concise equivalent,
  `default = false`, `dependsOn(Constants.EXTENSION_BUNDLE)` via `extendWith(Constants.EXTENSION_BUNDLE)`).
- New extension package: `extensions/extension/src/main/java/app/edge/extension/webapk/`:
  - manifest writer (binary AXML or build-time generated binary manifest bytes),
  - local APK signer (APK Signature Scheme v2; RSA/SHA-256 is known to work in SBrowserX),
  - shell/template provider with minimal shell DEX, resources, and icon handling,
  - installer/coordinator (fetch page metadata/icon, deterministic package name, build APK,
    PackageInstaller session, user confirmation handling, registry updates).
- Use `EdgePolicy` or a dedicated `WebApkPolicy` for opt-in flag/state; never run local
  minting unless the patch is applied and enabled.

### 3.2 Shell APK contract

- Determine the exact Chromium WebAPK shell manifest/class contract expected by Edge's
  `WebappLauncherActivity`, `WebappActivity`, `WebappRegistry` and `j120`.
- Required shell properties to establish from Edge code/source, not guessed:
  - applicationId = `com.microsoft.emmx.webapk.<deterministic hash>` (or standard
    `org.chromium.webapk.*` style if Edge/Chromium launch code requires it; inspect
    ownership checks),
  - metadata `org.chromium.webapk.shell_apk.startUrl` (confirmed required by `j120`),
  - shell version, scope, name/short name, display mode, orientation, theme/background
    colors, icon/splash resource IDs, runtime host package, and any required
    `shellApkVersion` metadata,
  - launcher `MainActivity`/intent filters that accept the site's URLs and route launch to
    Edge's exported `WebappLauncherActivity` with the exact extras Edge expects
    (`org.chromium.chrome.browser.webapk_package_name`, `org.chromium.chrome.browser.webapp_url`,
    `org.chromium.webapk.*`, etc. - confirm from `WebappLauncherActivity` and Chromium shell
    code),
  - optional runtime service (`org.chromium.webapk.shell_apk.WebApkService`) and whether the
    runtime library `webapk8.dex` must be bundled/loaded for icon/notification APIs.
- Use a minimal purpose-built shell rather than copying Samsung's shell DEX from SBrowserX.

### 3.3 Local signing and strict validator hook

- Create a local signing keypair for the extension (prefer generated-and-persisted in
  app-private storage; if embedded in source it is explicitly non-secret and documented).
  Track certificate DER/bytes and public key for the patched validator.
- Hook Edge's validator at the narrowest reliable point:
  - `j120`/`n120` path used by `WebApkHandlerDelegate.retrieveWebAPKs()`,
    `WebappLauncherActivity` (`j120.a`), and URL/package lookup;
  - accept a package only if:
    1. its package name is `<host>.webapk.*` or an approved local prefix,
    2. its APK is signed by the local WebAPK certificate (APK signature verified; do not
       blindly return true for arbitrary certs),
    3. `org.chromium.webapk.shell_apk.startUrl` is non-empty and URL/scope matches the
       launch intent,
    4. it is a single-APK package and metadata is well-formed.
  - Keep original validation as fallback for official/other WebAPKs.
- Remember `er5.c()` injects `fr5.a`/`fr5.b` into `j120.a`/`j120.b`; hooking or replacing
  expected signer state must happen after `er5.c()` or be checked alongside it.
- Also inspect and, if needed, hook `WebApkInstaller` (`installWebApkAsync`/`updateAsync`)
  or the Add-to-Home-Screen coordinator so the normal install UI invokes the local flow
  instead of the stubbed server flow.
- Avoid bypassing the validator globally. Keep certificate comparison and URL/scope checks
  in Java extension code with unit-testable helpers.

### 3.4 Install and launch flow

1. Intercept the normal "Install app"/"Add to Home screen" flow for HTTP(S) pages (find
   the Edge `AddToHomescreenCoordinator` / `PwaUniversalInstallBottomSheetCoordinator` hook
   point structurally; see findings for current classes).
2. Fetch page URL/title + manifest (`name`, `short_name`, `start_url`, `scope`, `display`,
   `orientation`, `theme_color`, `background_color`, `icons`) and icon; sanitize/validate
   URLs and sizes (no file://, no huge downloads, HTTPS preferred).
3. Build deterministic package name from manifest URL + start URL (hash), build manifest,
   shell dex/resources, icon PNG; sign v2 APK.
4. Install with `PackageInstaller` (`MODE_FULL_INSTALL`, internal location) and handle
   `STATUS_PENDING_USER_ACTION` confirmation activity properly. Verify whether Edge holds
   `REQUEST_INSTALL_PACKAGES`; if not, rely on the system confirmation intent and document
   the user prompt.
5. After install, update Edge's WebappRegistry metadata (`webapk_package_name`,
   `webapp_manifest_id`, scope, icon/splash if required, source) and clear
   `pending_placeholder` state. Check `WebappRegistry`, `jb20`, and `zz10` storage keys.
6. Disable/neutralize background WebAPK update requests for locally minted packages so Edge
   does not show nightly update failures (Edge `updateAsync` already returns error; consider
   guarding the JNI/update path similarly to SBrowserX).
7. Verify launch via installed shell icon -> `WebappLauncherActivity` -> `WebappActivity`
   path. Confirm `WebappActivity` handles splash/theme, back button, external links, and
   process death/relaunch.

## 4. Milestones

### M0 - Reproduce baseline and map exact hooks (no behavior change)

- Build stock and patched v1.1.0 APKs; install stock/patch on `emulator-5554`.
- Dump Edge manifest, verify `WebappLauncherActivity` exported actions with `adb shell cmd
  package query-activities` or `dumpsys package`.
- Trace Add-to-Home-Screen/WebAPK flow in jadx (`AddToHomescreenCoordinator`,
  `PwaUniversalInstallBottomSheetCoordinator`, `WebApkInstaller`, `WebappLauncherActivity`,
  `WebappActivity`, `WebappRegistry`, `j120`, `n120`) and write exact fingerprints for the
  patch. Record accepted metadata keys and intent extras.
- Inspect `assets/webapk8.dex`, shell/service requirements, and whether a minimal shell can
  launch Edge with the existing exported action.

### M1 - Standalone shell proof

- Create a minimal shell APK (manifest + minimal DEX + icon) signed with the local key.
- Build/install it with `adb install` on the emulator and test direct intents to the shell
  and to Edge `WebappLauncherActivity`; capture logcat and `dumpsys activity` evidence.
- Implement the narrow validator hook and verify Edge recognizes/launches the local package.
- Deliverable: one manually built test WebAPK launches in standalone `WebappActivity`.

### M2 - Local minting extension

- Add manifest writer, v2 signer, resource/icon handling, deterministic package name, and
  PackageInstaller session flow in `app.edge.extension.webapk`.
- Add tests for URL/scope validation, package-name restriction, manifest serialization,
  signer round-trip, and clean certificate mismatch rejection.
- Deliverable: extension can mint and install a working local WebAPK from a supplied URL
  on the emulator.

### M3 - Edge UI integration and registry

- Hook the real install action in Edge with structural fingerprints and route into the
  extension; preserve a normal fallback if the page is unsupported or the user cancels.
- Update WebappRegistry and clear pending placeholder; verify list/uninstall/relaunch.
- Handle background update suppression for local packages.
- Deliverable: end-to-end user-visible install from Edge UI.

### M4 - Emulator validation and edge cases

- Test install, launch, back, relaunch after force-stop, uninstall, package replacement,
  invalid/missing manifest, offline page, redirects, multiple WebAPKs, and icon/theme
  fallback.
- Verify stock validator still rejects wrong signatures, split APKs, missing startUrl, and
  packages outside the local prefix.
- Check logs for crashes/security exceptions; capture screenshots/UI dumps.
- Work around or explicitly document the emulator renderer crash (`libndk_translation.so
  berberis_HandleNoExec`). If live rendering cannot be fixed on this AVD, use `about:blank`
  or known static/offline pages if they avoid the crash and record exactly what was and was
  not visually verified.

### M5 - Docs, versioning, release

- Add patch description/comments and credit SBrowserX (and any Chromium template source)
  in `CREDITS.md`, `NOTICE`/README as appropriate.
- Run build, `generatePatchesList`, README generator, Android API check, host-string scan.
- Update docs to describe the implemented behavior honestly; do not leave "planned" claims
  in README.
- Commit/push, verify release workflow and `main`/`dev` sync. Use a `feat` commit only when
  the feature is genuinely ready and emulator-verified.

## 5. Verification matrix

| Case | Expected |
| :--- | :--- |
| Normal HTTPS site with valid manifest | Installed WebAPK appears in launcher; launches standalone Edge task; site loads or emulator limitation documented |
| Site without manifest | Fallback title/URL/icon; install succeeds only if UI supports it |
| Cancel PackageInstaller prompt | No broken registry entry, no crash, retry works |
| Stock Edge / unpatched validator | Rejects local test APK with wrong signer |
| Tampered APK / wrong cert | Rejected by local validator |
| Split APK / missing `startUrl` / foreign package prefix | Rejected |
| Redirect within scope | Opens in WebAPK; out-of-scope host opens browser or is rejected per Edge behavior |
| Force-stop Edge then launch WebAPK | Relaunches; task/standalone behavior sane |
| Uninstall WebAPK | Removed cleanly; Edge registry no stale crash |
| Background update path | No nightly "download failed" notification for local WebAPKs |
| Existing patches | Still build, apply, and pass prior bloat/NTP/settings checks (24 patches in the working tree, including accounts, popups and local WebAPK) |

## 6. Risks and open questions

- **Shell contract uncertainty:** exact Chromium shell metadata keys, class names, service
  binding, and `WebappActivity` intent extras must be confirmed from Edge 159 bytecode and
  Chromium shell source. Do not assume Samsung metadata (`com.sec.terrace.*`) works.
- **Runtime library:** whether `assets/webapk8.dex` must be embedded in the shell APK,
  loaded by Edge, or is optional for first launch (notification APIs only). Inspect
  `WebappActivity`/`WebappLauncherActivity` and shell service handshake.
- **Renderer crash:** emulator lacks working Chromium rendering due NDK translation crash;
  visual page verification may require an alternate emulator image/settings or may remain
  limited to task/container checks. Report honestly.
- **Installer permission:** Edge may or may not hold `REQUEST_INSTALL_PACKAGES`; the system
  PackageInstaller confirmation UI is expected on a normal app.
- **Signing key lifecycle:** embedded key is not a security secret; generated key stored in
  app data avoids shipping private key but is lost on app data clear/reinstall and can
  orphan old WebAPKs. Choose and document one approach before implementation.
- **Edge obfuscation:** `j120`, `n120`, `fr5`, `er5`, `tmd`, `zz10`, `jb20`, `ac20`, `o7i`
  and coordinator classes are obfuscated and may shift even in updates. Fingerprint
  structurally and keep patch version-scoped.
- **Security scope:** accept only local-cert-signed packages with valid start URL/scope and
  host package prefix; never add a global signature-verification bypass. Consider malicious
  manifest URLs, huge icons, intent redirection, and exported shell components.
- **Do not touch `repos/**`:** SBrowserX remains read-only reference material.

## 7. Historical next-session kickoff prompt (completed; kept for reference)

Use this prompt to start the new session:

> Work in the `edge-morphe-patches` repository root. Read `AGENTS.md`,
> `PLAN.md` and `docs/webapk-findings.md` first. Implement true local WebAPK support for
> Microsoft Edge Stable `159.0.4402.85` (`com.microsoft.emmx`, versionCode `440208505`) on
> Android 16/API 36 and older, following the milestones in `PLAN.md`. Keep the feature
> opt-in, do not modify `repos/**`, keep the single Stable compatibility target, preserve
> credits (`CREDITS.md`/`NOTICE`/README, including SBrowserX as reference), do not leak
> credentials, and test on `emulator-5554` (AVD `edge36`). Start with M0: inspect the exact
> Edge 159 WebAPK shell/manifest/launcher contract and validator (`j120`/`n120`/`WebappLauncherActivity`/
> `WebappActivity`/`WebappRegistry`), then build a minimal locally signed shell proof (M1)
> before wiring the extension and UI. Report any blocker, especially the emulator Chromium
> renderer crash, honestly. Commit and push the finished implementation and docs before
> wrapping up.

## 8. Implementation status (updated 2027-01-01)

### Delivered

- Opt-in patch `Install Websites as Standalone Apps`
  (`patches/src/main/kotlin/app/edge/patches/misc/EnableLocalWebApkPatch.kt`, `default = false`,
  depends on the extension bundle):
  - hooks Edge's WebAPK package validator (`j120.d(Context, String)`) through
    `WebApkHook.validateLocalPackage(...)`: valid locally minted packages return `3` (accepted,
    skips the shell-version deprecation branch), invalid packages under the local prefix
    return `0`, and non-local packages return `-1` so Edge's original validator handles them;
  - hooks the add-to-homescreen dispatcher (`su0.a`), `AddToHomescreenCoordinator.a` and the
    coordinator's app-banner entry (`initMvcAndReturnMediator(WebContents)`) through
    `WebApkUiHook`; `rememberAppBannerWebContents(...)` records the page's `WebContents` for
    the dialog flow, the coordinator hook takes over install flow type `2`, and shortcut flow
    type `1` falls through to Edge;
  - intercepts site-triggered PWA installs: the PWA bottom-sheet install button
    (`PwaBottomSheetController.onClick`'s `J.N.VJO(0x11f, ...)` call) via
    `WebApkUiHook.handlePwaBottomSheetInstall(...)` and the app-banner add-to-homescreen dialog
    action (`qt.m(PropertyModel, int)`'s `J.N.VJO(0x11e, ...)` call) via
    `WebApkUiHook.handleMediatorAdd(...)`. The dialog hook reads the WebAPK app type structurally
    from the `PropertyModel` map's single `Integer` value and only takes over WebAPK (`1`) and
    WebAPK_DIY (`3`); other app types, unsafe URLs, unresolved contexts or missing WebContents
    fall back to the stock native call via reflection on `J.N`. The bottom-sheet hook takes
    over safe http(s) pages and falls back the same way;
  - resolves the page-selected manifest link before installing: when a real `WebContents` is
    available, `WebApkUiHook` reflectively calls `WebContents.I1(String, JavaScriptCallback)`
    with a script reading `document.querySelector('link[rel="manifest"]').href`, delivers the
    result through a dynamic proxy `JavaScriptCallback`, and waits up to 1200 ms on daemon
    thread `EdgeLocalWebApkManifest`; the resolved href is passed to the 4-arg
    `WebApkInstaller.installFromUrl(context, canonicalUrl, title, href)`. If evaluation fails,
    times out, or the WebContents argument is absent/not a real Edge WebContents, it falls back
    to the 3-arg install from the page URL;
  - hooks `WebappRegistry.g(String)` through `WebApkRegistry.syncAfterRegistryUpdate(...)` to
    write `webapp_registry`/`webapp_set` and per-ID `webapp_<id>` metadata for locally minted
    packages;
  - leaves WebAPK update/background paths on Edge's stock behaviour; local packages are not
    registered with a remote WebAPK server.
- Extension package `extensions/extension/src/main/java/app/edge/extension/webapk/`:
  - `WebApkFetcher` / `WebApkSiteInfo` - page, manifest and icon fetching with sanitisation,
    URL resolution, strict same-origin/redirect/JSON checks, icon downscaling and fallback
    letter icon, CSS color parsing. `fetch(pageUrl, title, manifestUrlOverride)` tries the
    page-selected manifest override first, then falls back to extracting
    `<link rel="manifest">` from the raw HTML. `display_override` resolution matches
    Chromium's Android WebAPK supported set (`browser`, `minimal-ui`, `standalone`,
    `fullscreen`), skipping `window-controls-overlay`/unknown entries, then `display`, else
    `standalone`; `WebApkManifestWriter` normalizes the `displayMode` metadata the same way.
  - `WebApkBuilder` / `WebApkManifestWriter` / `WebApkTemplate` - deterministic package name
    (`com.microsoft.emmx.webapk.w<12 hex>`), binary AXML manifest with Chromium/Edge
    `org.chromium.webapk.shell_apk.*` metadata and scope attributes, purpose-built minimal
    `app.edge.webapk.shell` DEX, resource table and embedded local signing identity.
  - `WebApkSigner` - APK Signature Scheme v2 signing with stored-entry ZIP alignment.
  - `WebApkInstaller` - `PackageInstaller` session, per-install random callback action,
    confirmation intent handling and registry update after success; synchronized in-flight
    deduplication keyed by canonical page URL + normalized manifest override skips duplicate
    concurrent taps and clears entries in `finally` so failed attempts can be retried.
  - `WebApkPackageValidator` - strict local validation: package prefix, single APK, local
    signer certificate, non-empty valid http(s) `startUrl`, URL/scope resolution, metadata and
    package-name hash consistency.
  - `WebApkRegistry` / `WebApkUiHook` / `WebApkHook` - registry sync, UI-flow interception and
    bytecode entry points.
  - Local signing certificate SHA-256:
    `5a28f966423e53f8240bcbc38de87f4de2a81493f135b48cdddb4058c5cac573`
    (`CN=Edge Morphe Local WebAPK`, RSA-2048, 36500 days). The private key is embedded in
    `WebApkTemplate.java` and is explicitly non-secret/documented; it only identifies packages
    minted by this local extension.

### Verified on emulator (`edge36`, Android 16 / API 36, `emulator-5554`, `-gpu host`)

- Host unit checks (`PureTests`, `TestBuild`): URL/scope/package-name/CSS-color validation and
  v2 APK build/sign round-trip pass; `zipalign -c` and `apksigner verify` pass; manifest
  metadata and scope attributes confirmed with `aapt2 dump xmltree`.
- M1 / manual shell proof: `com.microsoft.emmx.webapk.w9ba188e11868` accepted by patched Edge
  (`validateLocalPackage(...) = 3`), and launching the shell intent opens Edge
  `WebappLauncherActivity` -> `WebappActivity` in a standalone `webapp://` task.
- PackageInstaller flow: a local WebAPK for `https://comix.li/install-pwa` was built and
  installed end-to-end on the emulator through the test harness (system confirmation UI showed
  the site name, package `com.microsoft.emmx.webapk.w9ba188e11868` installed); an
  `https://atsu.moe/pwa` sample APK was also built successfully.
- Registry sync: the `WebappRegistry.g(String)` hook wrote the expected
  `webapp_registry`/`webapp_set` and `webapp_<id>` preferences for the installed local package.
- Validator matrix on device (`app.edge.webapk.test` harness):
  - valid local package `com.microsoft.emmx.webapk.w9ba188e11868` -> `3`;
  - non-local package `app.edge.webapk.test` -> `-1` (falls back to stock validation);
  - invalid `startUrl` (`http://127.0.0.1/` with non-matching scope) -> `0`;
  - start URL outside scope -> `0`;
  - package-name hash mismatch -> `0`;
  - wrong signer -> `0`;
  - split APK (`install-multiple` with `config.matrix`) -> `0` ("not a single APK");
  - Edge's own launcher launched against the wrong-signer package logged
    `Rejected local WebAPK: signer mismatch` and stayed in the browser.
- Release R8 build: WebAPK, accounts and popup hooks survive minification and were verified in
  the release extension classes (`dexdump`) and by installing/launching the R8-built patched
  Edge (`edge-webapk-final.apk`).
- Site-triggered hook verification (emulator, 2027-01-01, custom in-process instrumentation
  harness signed with the Morphe key and running in Edge's process):
  - `:patches:build` compiled extension + patch bundle and the existing `PureTests` passed; a
    patched stock APK (`edge-webapk-sitehooks2.apk`) was built and contains the new
    manifest-query path (`Using page-selected manifest`) in `classes7.dex`.
  - harness `preflight` PASS: `handlePwaBottomSheetInstall`, `handleMediatorAdd`,
    `rememberAppBannerWebContents` present; native bridge `J.N.VJO` present.
  - `remember`, `pwa`, `pwaWc`, `mediator1` (appType `1`), `mediator3` (appType `3`) all PASS
    (`pass=6 fail=0 skip=0` including preflight): each takeover returned true, `EdgeWebApkBuild`
    built an APK, pending prefs updated, and a fresh `PackageInstaller` session for the expected
    package appeared (`w9ba188e11868`, `w9f664fe2f326`, etc.).
  - `pwaManifest` PASS: `WebContents.I1` was invoked with the manifest script, the proxy
    callback received `{"href":"https://comix.li/pwa/manifest.fullscreen.json?v3"}`, the hook
    logged `Using page-selected manifest ...`, pending changed to
    `com.microsoft.emmx.webapk.w88bae376036c@1798820820092`, and a new `PackageInstaller`
    session (id `1658082947`) for `com.microsoft.emmx.webapk.w88bae376036c` was observed
    (`expectedPackageObserved=true`).
  - interactive system confirmation: tapping **Update** on the subsequent package confirmation
    dialog completed a real local package update.
  - manifest/display checks: temporary AXML checks confirmed `displayMode=fullscreen` and
    `standalone`; Comix package hashes do not collide across standalone
    (`com.microsoft.emmx.webapk.wb1a0d0a00249`), fullscreen
    (`com.microsoft.emmx.webapk.w88bae376036c`) and root
    (`com.microsoft.emmx.webapk.w9ba188e11868`) manifests.
  - unknown-sources re-verification with the patched Edge: denying `REQUEST_INSTALL_PACKAGES`
    produced the system `PackageInstallerActivity` security message with Cancel/Settings;
    Settings opened `com.android.settings/.spa.SpaActivity` showing "Allow from this source"
    for Edge; Cancel returned without install; the appop was restored to `allow` afterward.

### Not verified / blocked

- Live web-page rendering and visual verification of standalone WebAPK page content remain
  blocked by the documented arm64-v8a Edge renderer crash on this x86_64 AVD
  (`libndk_translation.so berberis_HandleNoExec`, `Renderer process crash detected (code -1)`).
  Because a live page cannot render, the full Edge UI flow ("Add to Home screen" -> "Install")
  could not be tapped through to completion on a rendered page; the UI-flow hooks were verified
  statically, in built DEX, and through the in-process instrumentation harness.
- The site-triggered hooks were exercised through that harness (JDK proxy implementing
  `WebContents` to simulate the `I1` JavaScript callback), not by tapping live rendered pages;
  real `WebContents.I1` JS evaluation against a live page and post-redirect effective manifest
  resolution remain unverified.
- Page JS completion is not implemented: the hooks bypass stock native install calls
  (`J.N.VJO(0x11f)`/`0x11e`), so the page's `prompt()`/`userChoice` promise remains pending and
  `appinstalled` is not dispatched on intercepted paths. Upstream Chromium 159 resolves the
  promise only on `SendBannerAccepted`/`SendBannerDismissed` and dispatches `appinstalled`
  from `AppBannerManagerAndroid::OnInstallEvent`/`InstallationService::OnInstall`; no clean
  Java-callable completion method was found. Calling stock native VJO in addition would invoke
  stock `WebApkInstallService`/`WebApkInstaller` with an empty server URL (likely failure
  notification, pending placeholder and console error) and was not adopted.
- `chrome://webapks` does not list local WebAPKs coherently: `WebApkHandlerDelegate` lists
  local packages through patched `j120.d() == 3` but then binds
  `org.webapk.IDENTITY_SERVICE_API`; the local shell has no identity service and its
  `shellApkVersion=146` skips the legacy metadata fallback in `vz10`, leaving `runtimeHost`
  null. Not fixed; local packages still launch/uninstall normally.
- Unknown-sources confirmation remains the stock system `PackageInstallerActivity`/Settings
  flow; the patch does not replace it (deny/Settings/Cancel verified as above).
- Package naming hashes manifest URL + start URL (`manifestId = sha256(manifestUrl + "\n" +
  startUrl)`, package = hostPackage + `.webapk.w` + first 12 hex of
  `sha256(manifestId + "\n" + startUrl)`); declared `manifest.id` is ignored. Comix's multiple
  manifests therefore coexist, but moving the same app to a new manifest URL yields a new
  package instead of updating the old one.
- Source of the reported Play Store minting remains unconfirmed: Edge 159's `WebApkInstaller`
  stub contains no Play Store launch intent (`getWebApkServerUrl()` returns `""`;
  `installWebApkAsync` only records pending registry state and reports success/error;
  `updateAsync` always reports error `a(3)`; `WebApk.Install.GooglePlayInstallResult` is
  telemetry only). Stock Chromium's Play Store handoff is a downstream
  `GooglePlayWebApkInstallDelegate`; its concrete implementation is not in the open-source
  Chromium reference tree and is not present in Edge 159's Java stub.
- Direct runtime launch of `EdgeSignInActivity`/`EdgeSignInFlowActivity` (accounts patch) is
  not possible from `adb shell` because both are `exported="false"`; the inserted safe
  `finish()` hook was verified with `dexdump` in both activities.
- No physical-device testing; verification is emulator-only.
