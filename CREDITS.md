# Credits and Upstream Attribution

Edge Morphe Patches exists because other browser-patch maintainers published their work
under free licenses and documented how Chromium, Brave, Quetta and Edge are put together.
This file records what was used, where it came from, and how it was changed. All upstream
projects remain the work of their own authors; see [NOTICE](NOTICE) for the Morphe naming
and notice terms.

This project as a whole is licensed under GPL-3.0. The adapted files below keep their
upstream license terms, which are GPL-3.0-compatible.

## Code and patch ports

### quantavil/edge-morphe-patches

- Repository: <https://github.com/quantavil/edge-morphe-patches>
- License: GNU General Public License v3.0
- Used for: the original Edge patch scaffold and Edge Stable compatibility model;
  starting points for telemetry elimination, notification blocking, package-name changes and
  Play Store update pinning.
- Files or areas influenced:
  - `patches/src/main/kotlin/app/edge/patches/shared/Constants.kt` - Edge package/version
    compatibility structure, updated for Edge Stable `159.0.4402.85`.
  - `patches/src/main/kotlin/app/edge/patches/telemetry/TelemetryEliminationPatch.kt` -
    started from quantavil's Edge telemetry patch, then rewritten around Quetta's host-rewrite
    helpers and additional Adjust/UMA/native targets.
  - `patches/src/main/kotlin/app/edge/patches/notifications/DisableNewsNotificationsPatch.kt` -
    expanded from the Bing push-notification hook to also disable news/top-sites widgets and
    Wallet notification updates.
  - `patches/src/main/kotlin/app/edge/patches/packagename/ChangePackageNamePatch.kt` -
    earlier minimal manifest rewrite replaced by the Brave-style clone implementation.
  - `patches/src/main/kotlin/app/edge/patches/updates/DisablePlayStoreUpdatesPatch.kt` -
    adapted to the local compatibility constants; its upstream Morphe/ReVanced notice is
    preserved in the file.

### weird-aftertaste/quetta-privacy-patches

- Repository: <https://github.com/weird-aftertaste/quetta-privacy-patches>
- License: GNU General Public License v3.0 only (per upstream file headers)
- Used for: substring host rewriting to equal-length `.invalid` placeholders, native-library
  endpoint rewriting, resource-level manifest hardening and permission removal.
- Ported or adapted files:
  - `patches/src/main/kotlin/app/edge/patches/shared/DexHosts.kt` - adapted from
    `DexHosts.kt` / `Hosts.kt`; longest-first replacement and idempotent DEX string rewriting.
  - `patches/src/main/kotlin/app/edge/patches/telemetry/TelemetryHosts.kt` - host pattern
    adapted from Quetta `Hosts.kt` for Edge 159 telemetry/attribution endpoints.
  - `patches/src/main/kotlin/app/edge/patches/telemetry/NativeTelemetryEndpointsPatch.kt` -
    adapted from `NativeEndpoints.kt`; scans every `lib/**/*.so` entry in the Edge APK and
    rewrites target hosts in ISO-8859-1 preserving file size.
  - `patches/src/main/kotlin/app/edge/patches/telemetry/TelemetryEliminationPatch.kt` -
    uses the adapted DEX/native helpers and adds Edge-specific Adjust/UMA hooks.
  - `patches/src/main/kotlin/app/edge/patches/hardening/ManifestHardeningPatch.kt` - adapted
    from `ResourcePatches.kt`; resolves Edge's obfuscated network-security-config XML
    structurally, disables cleartext and removes user-CA trust.
  - `patches/src/main/kotlin/app/edge/patches/hardening/RemoveQueryAllPackagesPatch.kt` -
    adapted from `ResourcePatches.kt`; removes `QUERY_ALL_PACKAGES`.

### beepboopmachine/brave-patches

- Repository: <https://github.com/beepboopmachine/brave-patches>
- License: GNU General Public License v3.0
- Used for: package/branding cloning, background-wakeup suppression, sensor blocking,
  Incognito screenshot support and URL tracking-parameter stripping.
- Ported or adapted files:
  - `patches/src/main/kotlin/app/edge/patches/packagename/ChangePackageNamePatch.kt` - adapted
    from `clone/ClonePackageBrandingPatch.kt`: normalises relative component names before
    changing the package, rewrites authorities/permissions/process names/task affinities,
    validates the package regex, supports an optional app label, and never rewrites component
    class names.
  - `patches/src/main/kotlin/app/edge/patches/privacy/DisableBackgroundSyncPatch.kt` - adapted
    from `perf/StopBackgroundWakeupsPatch.kt`.
  - `patches/src/main/kotlin/app/edge/patches/privacy/BlockMotionSensorsPatch.kt` - adapted
    from `privacy/BlockMotionSensorsPatch.kt`.
  - `patches/src/main/kotlin/app/edge/patches/privacy/AllowIncognitoScreenshotsPatch.kt` -
    adapted from `privacy/AllowIncognitoScreenshotsPatch.kt`; uses structural matching for
    Edge's obfuscated classes instead of Brave class names.
  - `patches/src/main/kotlin/app/edge/patches/privacy/StripTrackingParamsPatch.kt` - adapted
    from `privacy/StripTrackingParamsPatch.kt`; hooks Edge's share-text getter and Chromium
    clipboard writer structurally.
  - `extensions/extension/src/main/java/app/edge/extension/UrlStripper.java` - adapted from
    `extensions/brave/.../privacy/UrlStripper.java`; package renamed and extended with
    `sanitizeClip(ClipData)` for the clipboard hook.

### vortexnode/SBrowserX

- Repository: <https://github.com/vortexnode/SBrowserX>
- License: GNU General Public License v3.0
- Used for: the local WebAPK architecture (build and sign locally, install through
  `PackageInstaller`, teach the browser validator to accept the local package) and the APK v2
  signer, binary AXML manifest writer and shell template layout adapted below. SBrowserX's
  Samsung-specific shell DEX, metadata keys, launcher actions and class names were not carried
  over.
- Ported or adapted files:
  - `extensions/extension/src/main/java/app/edge/extension/webapk/WebApkSigner.java` - adapted
    from `SBrowserXWebApkSigner.java`; uses the Edge local WebAPK signing identity and
    ZIP-aligns stored entries.
  - `extensions/extension/src/main/java/app/edge/extension/webapk/WebApkManifestWriter.java` -
    adapted from `SBrowserXWebApkManifestWriter.java`; emits Chromium/Edge WebAPK shell
    metadata, scope attributes, URL scope matching and local manifest fields.
  - `extensions/extension/src/main/java/app/edge/extension/webapk/WebApkTemplate.java` - layout
    adapted from `SBrowserXWebApkTemplate.java`; embeds a purpose-built minimal
    `app.edge.webapk.shell` DEX, an Edge resource table and a documented non-secret local
    keypair.
  - `patches/src/main/kotlin/app/edge/patches/misc/EnableLocalWebApkPatch.kt` and the remaining
    `app/edge/extension/webapk/` classes (`WebApkFetcher`, `WebApkBuilder`, `WebApkInstaller`,
    `WebApkPackageValidator`, `WebApkRegistry`, `WebApkUiHook`, `WebApkHook`,
    `WebApkSiteInfo`) are Edge-specific additions; their PackageInstaller install flow follows
    the approach demonstrated by SBrowserX.

### MorpheApp/morphe-patches and MorpheApp/morphe-patches-template

- Repositories: <https://github.com/MorpheApp/morphe-patches> and
  <https://github.com/MorpheApp/morphe-patches-template>
- License: GNU General Public License v3.0 with the Morphe NOTICE terms
- Used for:
  - Project scaffold, Gradle build logic, extension bundling, `PatchListGenerator.kt`,
    release configuration, README/patches-list generator and issue templates from the
    template.
  - `DisablePlayStoreUpdatesPatch.kt` follows the `ChangeVersionCodePatch` technique
    (setting `android:versionCode` to `2147483647`) via quantavil's Edge adaptation. The
    original Morphe/ReVanced file notice is preserved in that file and the Morphe NOTICE is
    retained in [NOTICE](NOTICE).
- Original ReVanced lineage recorded by the upstream notice:
  <https://github.com/ReVanced/revanced-patches>.

### Research and design references (no direct code copied)

These projects were reviewed for browser debloat, privacy-default and patch-design patterns.
No source code was copied from them into this repository, but their maintainers' public work
helped shape the patch selection and priorities:

- [prasetyodedy/android-browser-debloat](https://github.com/prasetyodedy/android-browser-debloat) -
  Edge/Copilot MDM debloat notes and browser-bloat methodology. No license file was found in
  the reviewed snapshot; only ideas were referenced.
- [matthewclso/chrome-morphe](https://github.com/matthewclso/chrome-morphe) - MIT-licensed
  Chromium patch design and behavior-contract approach.
- [Eziscar/Firefox-Enhanced](https://github.com/Eziscar/Firefox-Enhanced) - GPL-3.0 Firefox
  patch organization and browser debloat ideas.
- [RainbowGravity/firefox-accent-patches](https://github.com/RainbowGravity/firefox-accent-patches) -
  GPL-3.0 patch-structure and documentation reference.
- [Chromium WebAPK shell metadata contract](https://source.chromium.org/chromium/chromium/src/+/main:chrome/android/webapk/)
  - BSD-3-Clause; referenced for the `org.chromium.webapk.shell_apk.*` metadata keys, scope
  metadata and host-launcher contract used by Edge 159. No Chromium source code was copied;
  the minimal `app.edge.webapk.shell` DEX was written specifically for this project.

## Filterlist sources

The combined list in `filterlist/` is derived from the following upstream sources. Raw
snapshots are kept under `filterlist/raw/` and `filterlist/docs/` for audit and offline
rebuilds; each source keeps its own terms. See [filterlist/README.md](filterlist/README.md)
for the exact treatment of every source.

| Source | URL | License / attribution |
| :--- | :--- | :--- |
| privacyfilters/Microsoft-Blocker | <https://codeberg.org/privacyfilters/Microsoft-Blocker> (mirror: <https://github.com/privacyfilters/Microsoft-Blocker>) | License reference is embedded in each upstream file header; see upstream LICENSE. |
| HaGeZi DNS blocklists | <https://github.com/hagezi/dns-blocklists> | GPL-3.0. |
| winkler-winsen/microsoft-telemetry-blocklist-BSI- | <https://github.com/winkler-winsen/microsoft-telemetry-blocklist-BSI-> | No explicit license found in the reviewed snapshot; attributed to upstream. |
| pschneider1968/pihole-bl-msft-telemetry-bsi | <https://github.com/pschneider1968/pihole-bl-msft-telemetry-bsi> | MIT (per upstream README). Only `msft_telemetry_bsi.txt` is used. |
| crazy-max/WindowsSpyBlocker | <https://github.com/crazy-max/WindowsSpyBlocker> | MIT; `hosts/spy` and `hosts/extra` included, `hosts/update` intentionally excluded. |
| kevle1/windows-telemetry-blocklist | <https://github.com/kevle1/windows-telemetry-blocklist> | No explicit license found in the reviewed snapshot; attributed to upstream. |
| tildebyte gist "Microsoft tracking domains blocklist" | <https://gist.github.com/tildebyte/b70ea62e38832197c07ac046899f25c8> | No explicit license found in the reviewed snapshot; attributed to the gist author. |
| Microsoft Edge security endpoints | <https://learn.microsoft.com/en-us/deployedge/microsoft-edge-security-endpoints> | Microsoft Learn documentation capture used to derive functional allow exceptions. |
| Microsoft Windows privacy endpoints | <https://learn.microsoft.com/en-us/windows/privacy/manage-windows-endpoints> | Microsoft Learn documentation capture used as architectural reference. |

The 22-domain Edge telemetry/attribution/rewards hard-deny set in
`filterlist/build_master.py` was compiled from this repository's static analysis of Edge
159 and the Adjust SDK endpoints documented in [docs/edge-re-report.md](docs/edge-re-report.md).

## Tools used for verification

- Morphe Patcher / Morphe Desktop CLI, jadx, apktool, Android SDK `aapt2`, and the Morphe
  SDK verification step. These tools were used to build, analyse and validate the patches;
  no tool code is bundled in this repository.
