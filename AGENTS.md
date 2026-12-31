# AGENTS.md - Edge Morphe Patches Guide

This file is the operating guide for coding agents working in this repository. Read it,
`PLAN.md`, and `docs/webapk-findings.md` before starting new work.

## Project facts

- Project: `edge-morphe-patches`, extension namespace `app.edge.extension`, author
  `cmdelite`, GPL-3.0, source <https://github.com/cmdelite/edge-morphe-patches>.
- Purpose: privacy, debloat, hardening and packaging patches for **Microsoft Edge Stable on
  Android**, plus a companion Microsoft/Edge network filterlist.
- Published release: `v1.1.0` (`gradle.properties`), 21 patches for Edge Stable
  `159.0.4402.85`. The unreleased working tree has 24 patches: it adds opt-in local WebAPK
  support (`Install Websites as Standalone Apps`), `Remove Accounts and Sign-In` and
  `Block Promotional Popups`, and renames every patch and description into plain language.
- Target package: `com.microsoft.emmx`, versionCode `440208505`, arm64-v8a standalone APK.
- Verified stock APK SHA-256:
  `03E8CF84CB02914C0EECAD1830729671F807F025A1E4E9971F8157A3FCE1BF9C`.
- Stock APK: `..\com.microsoft.emmx_159.0.4402.85-440208505_minAPI29(arm64-v8a)(nodpi)_apkmirror.com.apk`.
- Build output: `patches\build\libs\patches-<version>.mpp`.

## Non-negotiable rules

1. **Edge Stable `159.0.4402.85` only.** Do not add target definitions, compatibility
   claims, docs or README rows for any other Edge channel or version. Keep the single Stable
   compatibility row accurate.
2. **Never modify `repos/**`.** Those directories are read-only upstream/reference
   snapshots. Read them for porting ideas, but put all project changes under the repository
   root outside `repos/`.
3. **Use structural fingerprints and honest opt-in patches.** Prefer method signatures,
   call relationships, strings and resource structure over hard-coded obfuscated names.
   Optional targets may warn and skip, but an opt-in patch must genuinely modify the APK
   and its `description` must match what it does.
4. **Preserve attribution.** Credit quantavil, Quetta (`weird-aftertaste`), Brave
   (`beepboopmachine`), SBrowserX (`vortexnode`), Morphe template/patches, ReVanced lineage
   and the filterlist sources in code comments, `CREDITS.md`, `NOTICE` and README where
   relevant. Add credit for any new upstream reference before porting its code.
5. **Preserve the README warning and AI disclosure.** README must keep the prominent
   AI-generated/experimental/use-at-own-risk warning and the full AI disclosure at the top.
6. **Generated metadata must come from the tooling.** Run `generatePatchesList` after patch
   list changes, then the README generator. Keep APKMirror links for app/package links in
   generated README/PATCHES tables. Do not hand-edit between `PATCHES_START`/`PATCHES_END`.
7. **No secrets.** Never print, log or commit tokens, API keys, credentials or `.git`
   credential files. Never echo a token returned by `git credential fill` or used in a REST
   API call.
8. **Testing is emulator-only.** Use the existing Android 16 AVD (`edge36`) and
   `emulator-5554`; physical phone targets are out of scope. Do not claim live runtime
   verification when only static/build checks were done.
9. **Do not promise unverified features.** v1.1.0 did not implement true WebAPKs on
   Android 16 and older. The unreleased working tree adds it as the opt-in
   `Install Websites as Standalone Apps` patch; local build/install/launch/validation was
   verified on the emulator, but live web-page rendering remains blocked by the emulator
   renderer crash (see below). Any README/CHANGELOG/patch claim must stay truthful.
10. **Commit and push before wrapping up** when the user asks for changes. Do not rewrite
    published tags/releases or force-push shared branches.

## Repository layout

| Path | Role |
| :--- | :--- |
| `patches/src/main/kotlin/app/edge/patches/` | Kotlin Morphe patches grouped by domain: `accounts`, `ai`, `bloat`, `firstrun`, `hardening`, `manifest`, `misc`, `notifications`, `packagename`, `popups`, `privacy`, `promos`, `rewards`, `shared`, `telemetry`, `updates` |
| `patches/src/main/kotlin/app/edge/patches/shared/` | Shared fingerprints, hook/view helpers, manifest helpers, DEX/native host rewriting, constants |
| `extensions/extension/src/main/java/app/edge/extension/` | Java code packaged into the extension bundle injected by patches: `EdgePolicy.java`, `UrlStripper.java`, and the `webapk/` local WebAPK package |
| `filterlist/` | Offline Microsoft/Edge master filterlist builder, raw snapshots, generated outputs |
| `docs/` | Static reverse-engineering reports and WebAPK findings |
| `.github/` | Release workflow, issue templates, README/PATCHES generator |
| `repos/` | Read-only reference repositories; **never edit** |

### Patch / extension architecture

- Patch modules are Kotlin `bytecodePatch`/`resourcePatch` definitions. Multi-patch
  bundles are composed in the existing patch-set/entry point; opt-in patches use
  `default = false`. Current bloat patches are opt-in; `DisableNewsNotificationsPatch`
  remains default and disables its manifest components.
- Patches that need helper code call
  `extendWith(Constants.EXTENSION_BUNDLE)` and static helper methods in `EdgePolicy` or
  another extension class. Internal helper `resourcePatch` values are `private` so the
  patch loader does not auto-discover them; depend on them with `dependsOn(...)`.
- `EdgePolicy` enforces bloat/flag/preference policy by calling Edge's flag and preference
  services and by hiding settings rows. Preference hooks:
  - `androidx.preference.Preference.setVisible(Z)V`
  - `androidx.preference.Preference.onAttachedToHierarchy(Li3q;)V` (required for rows that
    are visible by default and for `EdgeMainSettingsV2.t1` early-return paths)
  - Never make a hooked settings preference return `null`; Edge's fallback assumes non-null.
- On Edge `159.0.4402.85`, hiding NTP category key `content_service_category` removes the
  Weather row. Known `EdgePolicy` preference keys include `clear_form_data_checkbox`,
  `mobile_notifications_text`, `send_email_switch`, `language_selector`, `voice_selector`,
  `user_category_speed`, `user_category_choose_language`,
  `user_category_choose_voice`, and `personality` (`natural`/`system` intentionally
  excluded).
- News-feed rendering uses both `EdgeNtpFeedThinView` and `EdgeNtpFeedView`; patch both
  and force the flag off. The default Rewards/news patch also hides Rewards rows, removes
  the "News and more" tip, and handles `msEdgeAndroidThinWebViewMigration`.
- Extra opt-in patches added in the unreleased working tree:
  - `accounts/RemoveAccountsPatch.kt` (`Remove Accounts and Sign-In`): forces
    `EdgeSignInManager.o()Z` true (the official `edge.block_signin.enabled` gate), stubs
    `EdgeSignInActivity.Q1(int,Context)`/`R1(Context,int,pon)`, finishes
    `EdgeSignInActivity`/`EdgeSignInFlowActivity` right after `super.onMAMCreate(Bundle)`,
    and hides account settings rows via `EdgePolicy.hideAccountPreference`.
  - `popups/DisablePopupsPatch.kt` (`Block Promotional Popups`): blocks only allowlisted
    `id9` promo subclasses through `EdgePolicy.isBlockedPromoPopup` and returns early from
    `EdgeUpsellBridge.showUpsell`; functional `id9` sheets such as Delete browsing data
    must keep working.
  - `misc/EnableLocalWebApkPatch.kt` (`Install Websites as Standalone Apps`): hooks the
    WebAPK validator, add-to-homescreen install flow and `WebappRegistry`; extension code
    lives in `extensions/extension/src/main/java/app/edge/extension/webapk/`. See
    `PLAN.md` section 8 for verified behavior and limitations.

### Morphe / smali conventions and traps

- Morphe hook branches use `if-ltz`/`if-nez` style: negative value = unmanaged, fall
  through to original code; managed `0`/`1` returned to caller.
- `addInstructionsWithLabels` takes its branch target via `ExternalLabel`. Do **not** also
  define that same label inline in smali. Temporary registers `t0`/`t1` are supported.
- `returnEarly()` inserts an early return but leaves the original dead bytecode after it.
  Stacked hooks work when each hook inserts at index `0` with unique external labels.
- For constructors, the catchall `throw p0` may sit at the end (for example
  `NtpCardCarouselView`). Never blindly insert at `count - 1`. Use `hideViewAtStart()` for
  non-constructor View methods and `hideViewAtTail()` only for constructors that never
  reassign `p0`.
- Rewriting raw `classes*.dex` inside `rawResourcePatch` does **not** survive
  `Patcher.compileDexFiles()`. Use reflective in-place mapped-buffer rewriting in
  `finalize`.
- DEX `string_ids` must remain sorted. Residual host replacement in `finalize` solves
  candidates against sorted neighbours and falls back to digit-suffixed host variants when
  an `.invalid` placeholder would break ordering.
- Manifest component disabling goes through `ManifestUtils`; bloat surfaces use
  `android:enabled="false"`, bytecode stubbing/hiding, and policy enforcement together.

## Build, patch and verification commands

Run from this repository root in PowerShell. Use `$env:JAVA_HOME\bin\java.exe` (the
system `java` on PATH is Java 11).

```powershell
# Build extension + patch bundle
.\gradlew.bat :patches:build --console=plain

# Regenerate patches-list.json / patches-bundle metadata
.\gradlew.bat generatePatchesList --console=plain

# Regenerate README and PATCHES tables
python .github/scripts/generate_patches_readme.py cmdelite/edge-morphe-patches main patches-list.json README.md PATCHES.md

# Compile/API verification used by the release workflow on non-release commits
.\gradlew.bat :patches:buildAndroid clean --no-daemon
```

Patch a stock APK with Morphe Desktop CLI (omit `--exclusive` unless you intentionally want
only the listed patches; CLI lives at `%TEMP%\opencode\morphe-desktop-2.9.0-all.jar`):

```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar "$env:TEMP\opencode\morphe-desktop-2.9.0-all.jar" `
  patch -p patches\build\libs\patches-1.1.0.mpp `
  -e "<Patch Name>" -e "<Another Patch Name>" `
  -o out.apk "<stock.apk>"
```

Emulator and evidence helpers:

- ADB: `<Android SDK>\platform-tools\adb.exe`; target
  `emulator-5554`, AVD `edge36` (Android 16 / SDK 36), active main activity
  `com.microsoft.ruby.Main`.
- `%TEMP%\opencode\scan_apk_hosts.ps1 -Apk <apk> -Detailed` scans APK strings for stale
  telemetry hosts; prior v1.1.0 result was `TOTAL_ENTRIES_WITH_HITS=0`.
- `%TEMP%\opencode\ui.ps1 -Action dump|tap -Text/-Id/-Desc ...` inspects/taps emulator UI.
- Emulator renderer caveat: start the AVD with `-gpu host`
  (`%TEMP%\opencode\emu-watch.ps1 -Gpu host -StartEdge`). `-gpu swiftshader_indirect`
  silently exits with code 1 shortly after Edge UI is foregrounded. With `-gpu host`, Edge
  UI/settings stay stable, but Chromium page rendering still crashes (`Renderer process
  crash detected (code -1)`, `libndk_translation.so berberis_HandleNoExec`), so live
  web-page rendering cannot be visually verified on this AVD. State this limitation in
  reports.
- Latest emulator-tested bloat build (v1.1.0, 21 patches):
  `%TEMP%\opencode\test-bloat-all7.apk`.
- Unreleased test builds in `%TEMP%\opencode\`: `edge-accounts3.apk` (accounts + first-run
  skip), `edge-popups2.apk` (popups + first-run skip), `edge-webapk-final.apk` (WebAPK +
  first-run skip, R8-processed extension); on-device WebAPK validation harness
  `app.edge.webapk.test` (source under `%TEMP%\opencode\webapk-testapp\`).

## WebAPK implementation notes

True local WebAPK support is implemented as the opt-in `Install Websites as Standalone Apps`
patch in the unreleased working tree; read `PLAN.md` section 8 and
`docs/webapk-findings.md` for the verified behavior, test matrix and remaining emulator
renderer limitation. Key background facts:

- Edge `WebApkInstaller.getWebApkServerUrl()` returns `""`; `installWebApkAsync(...)` only
  records pending registry state and reports success/error; `updateAsync(...)` always
  reports error `a(3)`.
- `TwaInstaller` and `WebappsUtils.isWebAppServiceEnabled()` are gated to SDK >= 37.
- Edge ships `assets/webapk8.dex` (12,652 bytes, SHA-256
  `4D49CC1BDC5A833D148B33C9F3226E99A5363664FD331ECB52EAC640D6722951`) and
  `assets/webapk_dex_version.txt` = `8`; this is the notification/runtime Binder library,
  not a full WebAPK shell template.
- Edge validator `j120` validates single APK, `org.chromium.webapk.shell_apk.startUrl`,
  package signature against `j120.a`/`j120.b` (injected from `fr5.a`/`fr5.b` in `er5`/`tmd`)
  and APK signatures via `n120`.
- Exported launch surface: `WebappLauncherActivity` with
  `com.google.android.apps.chrome.webapps.WebappManager.ACTION_START_WEBAPP` and
  `org.webapk.ACTION_START_WEBAPK`; alias `com.google.android.apps.chrome.webapps.WebappManager`.
- `repos/vortexnode__SBrowserX` is a read-only Samsung browser reference: it intercepts
  `Tab.addShortcut`, builds/signs a local shell APK, hooks Samsung signature validation
  (`TinApkSignatureChecker.validate`), and hooks launcher/update paths. Its Samsung shell
  metadata/classes are **not** Edge's Chromium shell contract. The Edge extension's APK
  signer, manifest writer and template layout are adapted from it with attribution in
  `CREDITS.md`/`NOTICE`; never edit `repos/**`.

## Git, CI and releases

- Branches: `main` is release branch; `dev` is kept in sync by the workflow backmerge job.
- Semantic release config `.releaserc`: `feat`/`fix`/`perf`/`bump`/build-Needs-bump produce
  releases; `docs`/`chore` do not. Release workflow verifies
  `:patches:buildAndroid clean --no-daemon` when no release is published, then backmerges
  `main` to `dev`.
- `gh` is not installed. For GitHub REST API calls, get credentials with
  `git credential fill` and keep the password in a private process variable; never print
  it. LF-to-CRLF warnings are harmless.
- Generated `patches-bundle.json` is updated by semantic-release; do not hand-edit it.
- Do not edit or delete existing release assets or tags. The current release is
  `https://github.com/cmdelite/edge-morphe-patches/releases/tag/v1.1.0`.

## Useful references

- `PLAN.md` - true local WebAPK implementation plan and next-session kickoff prompt.
- `docs/webapk-findings.md` - detailed Edge WebAPK/TWA/runtime/validator findings.
- `docs/edge-re-report.md` - static Edge 159 reverse-engineering report.
- `CREDITS.md`, `NOTICE`, `README.md` - attribution, warning/disclosure and credits.
