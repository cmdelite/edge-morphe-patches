# Edge Morphe Patches

Community [Morphe](https://morphe.software) patches for **Microsoft Edge on Android**.

A hard debloat, privacy and hardening pack for Edge: removes or neutralises telemetry and
attribution, Copilot/AI and promotional surfaces, Rewards/MSN feed content, first-run and
sign-in nagging, and several background or capability leaks. It also ships a companion
Microsoft/Edge master filterlist for network-wide blocking.

<a href="https://morphe.software/add-source?github=cmdelite/edge-morphe-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

Add this source in Morphe Manager:

```text
https://github.com/cmdelite/edge-morphe-patches
```

## Compatibility

| App | Package | Supported version | Status |
| :--- | :--- | :--- | :--- |
| Microsoft Edge (Stable) | `com.microsoft.emmx` | `159.0.4402.85` (versionCode `440208505`, arm64-v8a) | Verified by building the bundle and applying all patches to the stock APK with Morphe Desktop CLI 2.9.0. |
| Microsoft Edge Canary | `com.microsoft.emmx.canary` | `159.0.4399.0` | Experimental compatibility declaration; not verified against a Canary APK. |

The verified Stable APK has SHA-256
`03E8CF84CB02914C0EECAD1830729671F807F025A1E4E9971F8157A3FCE1BF9C`.

Edge 159 is heavily obfuscated and Microsoft reshuffles classes between releases. The
patches prefer structural fingerprints over hard-coded obfuscated names, and optional targets
degrade to warnings instead of failing the whole patch. A future Edge release may still
require fingerprint updates.

## What it does

- **Telemetry and attribution** - rewrites telemetry, crash-reporting, attribution and
  analytics endpoints embedded in dex strings and native libraries (`libchrome.so`,
  `libmip_core_gn.so`, `liboneds.so`) to non-resolvable `.invalid` placeholders, disables
  Adjust initialisation/tracking entry points, and short-circuits the UMA recorder.
- **AI and promotions** - disables Copilot/AI surfaces, Rewards/Wallet flags, news-feed
  and sign-in trigger flags through a curated feature-flag policy; hides sign-in promos,
  blocks Rewards referrals and stops the MSN news-feed WebView.
- **Notifications and clutter** - stops Bing news/weather notifications, news/top-sites
  widgets and Edge Wallet notification updates; skips the first-run wizard.
- **Privacy defaults** - forces Do Not Track, Global Privacy Control, strict tracking
  prevention and SmartScreen; disables acceptable ads and personalisation consent; resists
  preference overwrites through Edge's `PrefService`.
- **Hardening (opt-in)** - removes legacy external-storage opt-in, disables cleartext
  traffic and user-CA trust, drops `QUERY_ALL_PACKAGES`, blocks motion sensors, stops
  background-sync wakeups, allows Incognito screenshots, and strips tracking parameters
  from copied/shared URLs.
- **Package cloning (opt-in)** - installs a side-by-side copy under a custom package name
  and app label, and optionally pins the version code so the Play Store stops offering
  updates.

## Patches

<!-- PATCHES_START -->
> **[v1.0.0](https://github.com/cmdelite/edge-morphe-patches/releases/tag/v1.0.0)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`main`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**32 patches** across **2 apps**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Microsoft Edge**](PATCHES.md#microsoft-edge-commicrosoftemmx) | 16 | `159.0.4402.85` | [`com.microsoft.emmx`](https://www.apkmirror.com/apk/microsoft-corporation/microsoft-edge/) |
| 2 | [**Microsoft Edge Canary**](PATCHES.md#microsoft-edge-canary-commicrosoftemmxcanary) | 16 | `experimental 159.0.4399.0` | [`com.microsoft.emmx.canary`](https://www.apkmirror.com/apk/microsoft-corporation/microsoft-edge-canary/) |
<!-- PATCHES_END -->

- [PATCHES.md](PATCHES.md) contains the generated full list with descriptions and options.
- **Default-enabled (8):** Telemetry elimination, Edge feature flag policy, Privacy defaults,
  Skip first-run experience, Disable sign-in promos, Disable news notifications and widgets,
  Disable Rewards and MSN news feed, Disable background sync wakeups.
- **Opt-in (8):** Strip telemetry endpoints from native libraries (dependency of Telemetry
  elimination), Harden manifest network and storage settings, Remove QUERY_ALL_PACKAGES
  permission, Change package name, Allow screenshots in Incognito, Block motion sensors,
  Strip tracking parameters, Disable Play Store updates.
- **`Change package name` options:** `packageName` (default `<original>.morphe`) and
  `appLabel` (optional display name).

Read each patch description before enabling it: several opt-in patches deliberately trade a
feature for privacy or compatibility (for example motion controls, enterprise user-CA
proxies, background sync in installed web apps, or Incognito screenshot protection).

## Build locally

Requirements: JDK 21+ and the Android SDK. The Gradle wrapper and Morphe toolchain are
included.

```sh
./gradlew :patches:checkAndroidApi :patches:buildAndroid :extensions:extension:assembleDebug :patches:generatePatchesList
```

The patch bundle is written to `patches/build/libs/patches-*.mpp`. Load it in
[Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) or Morphe Manager like any
other patch source. `:patches:buildAndroid` also runs the Android API compatibility check.

## Companion network filterlist

The [`filterlist/`](filterlist/) folder contains a reproducible Microsoft/Edge master
blocklist for DNS blockers, AdGuard/AdGuard Home, uBlock Origin and Brave Shields. It merges
the privacyfilters Microsoft lists, HaGeZi Microsoft trackers and several Windows telemetry
lists, adds an explicit 22-domain Edge telemetry/attribution/rewards hard-deny set, and
keeps functional allow exceptions for Edge core endpoints and mainstream Microsoft services.

- [filterlist/README.md](filterlist/README.md) - file formats, source coverage and caveats
- [filterlist/microsoft-edge-master-blocklist.txt](filterlist/microsoft-edge-master-blocklist.txt) - main Adblock syntax output
- [filterlist/build_master.py](filterlist/build_master.py) - offline rebuild from the bundled source snapshots

The patches and the filterlist are complementary: the patches remove in-app telemetry and
surfaces on the device, while the filterlist blocks matching hostnames at the DNS/adblock
layer without modifying the APK.

## Reverse-engineering report

[docs/edge-re-report.md](docs/edge-re-report.md) documents the static analysis of Edge
159.0.4402.85 that drove the patch targets and endpoints: package metadata, obfuscated
class roles, telemetry hosts, native libraries, preferences, flags and manifest hardening
opportunities. Static analysis only - no live accounts, TLS interception or device
execution were used for the report.

## Repository layout

| Path | Purpose |
| :--- | :--- |
| `patches/` | Kotlin patch implementations, shared helpers and patch-list generator |
| `extensions/` | Java extension classes injected by patches (`EdgePolicy`, `UrlStripper`) |
| `filterlist/` | Master filterlist, builder, raw source snapshots and generated outputs |
| `docs/` | Static reverse-engineering report |
| `.github/` | Release and issue workflows, issue templates, README generator |
| `CREDITS.md` | Upstream projects, licenses and what was ported or referenced |
| `NOTICE` | Morphe project naming and attribution notice |

## Credits and license

Edge Morphe Patches is an independent community project. It is not affiliated with,
endorsed by, or authored by Microsoft or the Morphe project. Microsoft Edge and Microsoft
are trademarks of Microsoft Corporation.

Significant portions are adapted from other browser-patch projects with thanks:

- [quantavil/edge-morphe-patches](https://github.com/quantavil/edge-morphe-patches)
- [weird-aftertaste/quetta-privacy-patches](https://github.com/weird-aftertaste/quetta-privacy-patches)
- [beepboopmachine/brave-patches](https://github.com/beepboopmachine/brave-patches)
- [MorpheApp/morphe-patches-template](https://github.com/MorpheApp/morphe-patches-template) and [MorpheApp/morphe-patches](https://github.com/MorpheApp/morphe-patches)
- the filterlist authors listed in [filterlist/README.md](filterlist/README.md)

See [CREDITS.md](CREDITS.md) for the detailed file-level mapping and licenses.

Licensed under the [GNU General Public License v3.0](LICENSE). See [NOTICE](NOTICE) for the
Morphe name restriction.
