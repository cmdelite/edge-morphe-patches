> [!CAUTION]
> **AI-generated, experimental project — use at your own risk.**
>
> **Full AI disclosure:** This entire project — including the Morphe patches, extension
> code, filterlist builder, generated filterlist, reverse-engineering report,
> documentation, and Git history — was created end-to-end by an AI coding agent
> (DeepSeek V4.1 Flash running in the OpenCode harness) under the direction of
> `cmdelite`. It was not written by a human software engineer and has not received a
> professional security audit. AI-generated code and analysis can contain mistakes,
> omissions, or hallucinations even when the build and tests pass.
>
> **Experimental status:** The patches and filterlist are experimental and provided
> **as-is, without any warranty**. Applying them modifies Microsoft Edge and can break
> functionality, cause crashes or data loss, block updates, weaken security protections,
> or violate terms of service or laws in your jurisdiction. You are solely responsible
> for reviewing the code, testing on a backup or non-critical device, and for any use or
> consequences. If you do not accept this risk, do not use this project.

# Edge Morphe Patches

Community [Morphe](https://morphe.software) patches for **Microsoft Edge on Android**.

A hard debloat, privacy and hardening pack for Edge: removes or neutralises telemetry and
attribution, Copilot/AI and promotional surfaces, Rewards/MSN feed content, first-run and
sign-in nagging, and several background or capability leaks. Optional patches also remove
account sign-in, block promotional popups and let Edge install websites as standalone WebAPK
apps without Microsoft's server. It also ships a companion Microsoft/Edge master filterlist
for network-wide blocking.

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
| Microsoft Edge (Stable) | `com.microsoft.emmx` | `159.0.4402.85` (versionCode `440208505`, arm64-v8a) | Verified by building the bundle, applying default patches plus the new opt-in WebAPK, accounts and popups patches to the stock APK with Morphe Desktop CLI 2.9.0, and emulator checks on Android 16 (see [PLAN.md](PLAN.md) section 8 for the remaining renderer limitation). |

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
- **AI, Rewards and promotions** - disables Copilot/AI surfaces, Rewards/Wallet flags,
  news-feed and sign-in trigger flags through a curated feature-flag policy; hides
  Microsoft Rewards settings rows, hides sign-in promos, blocks Rewards referrals and stops
  the MSN news-feed WebView.
- **Aggressive bloat removal (opt-in)** - five optional patches remove Copilot/AI
  surfaces, New Tab Page weather/news/cards, Password Manager and autofill, Wallet,
  shopping and price-tracking campaigns, and shared links/Read Aloud. Each hides the
  related settings rows and orphans, locks the matching preferences through `PrefService`,
  and disables associated manifest components or hooks the relevant UI/bytecode.
- **Sign-in removal and popup control (opt-in)** - *Remove Accounts and Sign-In* blocks Edge
  sign-in, closes the sign-in screens and hides account settings rows; *Block Promotional
  Popups* blocks Edge's promotional and upsell popups (rewards/widget campaigns, Edge upsell
  overlays and Microsoft Autofill upsells) while keeping normal browser prompts such as
  Delete browsing data. Both are opt-in.
- **Standalone website apps (opt-in WebAPK)** - *Install Websites as Standalone Apps* lets
  Edge build, locally sign and install a real WebAPK from the normal add-to-home-screen
  install flow without Microsoft's WebAPK server, with a strict local-package validator,
  registry metadata sync and the WebappLauncherActivity hand-off for Android 16 and older.
  Android asks you to allow Edge to install unknown apps. Local build, install, launch and
  validation were verified on the Android 16 emulator; live page rendering could not be
  visually verified because of the AVD's renderer crash (see [PLAN.md](PLAN.md) section 8).
- **Notifications and clutter** - stops Bing news/weather notifications, news/top-sites
  widgets and Edge Wallet notification updates; skips the first-run wizard; stops
  background-sync wakeups.
- **Protect Your Privacy by Default** - forces Do Not Track, Global Privacy Control, strict tracking
  prevention and SmartScreen; disables acceptable ads and personalisation consent; resists
  preference overwrites through Edge's `PrefService`.
- **Hardening** - removes legacy external-storage opt-in, disables cleartext traffic and
  user-CA trust, drops `QUERY_ALL_PACKAGES`, blocks motion sensors, allows Incognito
  screenshots, and strips tracking parameters from copied/shared URLs (several of these are
  opt-in; see the patch list).
- **Package cloning (opt-in)** - installs a side-by-side copy under a custom package name
  and app label, and optionally pins the version code so the Play Store stops offering
  updates.

## Patches

<!-- PATCHES_START -->
> **[v1.2.0](https://github.com/cmdelite/edge-morphe-patches/releases/tag/v1.2.0)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`main`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**24 patches** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Microsoft Edge**](PATCHES.md#microsoft-edge-commicrosoftemmx) | 24 | `159.0.4402.85` | [`com.microsoft.emmx`](https://www.apkmirror.com/apk/microsoft-corporation/microsoft-edge/) |
<!-- PATCHES_END -->

- [PATCHES.md](PATCHES.md) contains the generated full list with descriptions and options.
- **Default-enabled (8):** Stop Edge from Sending Usage Data, Turn Off Built-In Promotions
  and AI, Protect Your Privacy by Default, Skip First-Time Setup, Hide Sign-In Promotions,
  Turn Off News Alerts and Widgets, Turn Off Rewards and MSN News, Stop Background Sync
  Wake-Ups.
- **Opt-in (16):** Clean Tracking Addresses from Built-In Files (dependency of Stop Edge
  from Sending Usage Data), Block Promotional Popups, Remove Accounts and Sign-In, Block
  Insecure Network Connections, Hide Installed Apps from Edge, Install a Second Copy of
  Edge, Allow Incognito Screenshots, Block Motion Sensors for Websites, Remove Tracking
  from Shared Links, Stop Play Store from Updating Edge, Install Websites as Standalone
  Apps, Turn Off Copilot and AI Features, Hide New Tab Weather and Cards, Turn Off Password
  Manager, Hide Shared Links and Read Aloud, Turn Off Wallet, Shopping and Offers.
- **`Install a Second Copy of Edge` options:** `packageName` (default `<original>.morphe`) and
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

WebAPK/TWA findings for Edge 159 (including why Edge's stock installer has no WebAPK server
on Android 16 and how the opt-in local WebAPK patch replaces that path) are recorded in
[docs/webapk-findings.md](docs/webapk-findings.md), with implementation status and
verification limits in [PLAN.md](PLAN.md) section 8 and agent operating notes in
[AGENTS.md](AGENTS.md).

## Repository layout

| Path | Purpose |
| :--- | :--- |
| `patches/` | Kotlin patch implementations, shared helpers and patch-list generator |
| `extensions/` | Java extension classes injected by patches (`EdgePolicy`, `UrlStripper`, and the `webapk/` local WebAPK builder/validator) |
| `filterlist/` | Master filterlist, builder, raw source snapshots and generated outputs |
| `docs/` | Static reverse-engineering report and WebAPK/TWA findings |
| `AGENTS.md`, `PLAN.md` | Agent operating guide and WebAPK design/implementation record |
| `.github/` | Release and issue workflows, issue templates, README generator |
| `CREDITS.md` | Upstream projects, licenses and what was ported or referenced |
| `NOTICE` | Morphe project naming and attribution notice |

## Credits and license

Edge Morphe Patches is an independent community project. It is not affiliated with,
endorsed by, or authorized by Microsoft or the Morphe project. Microsoft Edge and Microsoft
are trademarks of Microsoft Corporation.

This project would not exist without the following upstream authors and communities.
Thank you to everyone who published browser patches, build tooling, research, and
filterlists under free or open terms.

### Upstream code and patch projects

- [quantavil/edge-morphe-patches](https://github.com/quantavil/edge-morphe-patches) — original Edge Morphe patch scaffold and compatibility model; starting points for telemetry elimination, notification blocking, package renaming, and Play Store update pinning.
- [weird-aftertaste/quetta-privacy-patches](https://github.com/weird-aftertaste/quetta-privacy-patches) — substring host rewriting to `.invalid` placeholders, native-library endpoint rewriting, resource-level manifest hardening, and `QUERY_ALL_PACKAGES` removal.
- [beepboopmachine/brave-patches](https://github.com/beepboopmachine/brave-patches) — Brave-style package/branding cloning, background-wakeup suppression, motion-sensor blocking, Incognito screenshot support, and URL tracking-parameter stripping (`UrlStripper`).
- [vortexnode/SBrowserX](https://github.com/vortexnode/SBrowserX) — local WebAPK architecture (build and sign locally, install through PackageInstaller, narrow validator hook) and the basis for the adapted APK v2 signer, binary AXML manifest writer and shell template layout in `app.edge.extension.webapk`; the Samsung-specific shell was replaced with an Edge/Chromium-contract shell.
- [MorpheApp/morphe-patches-template](https://github.com/MorpheApp/morphe-patches-template) and [MorpheApp/morphe-patches](https://github.com/MorpheApp/morphe-patches) — project scaffold, Gradle build logic, extension bundling, `PatchListGenerator`, release workflow, README/patches-list generator, issue templates, and the Morphe NOTICE terms.
- [ReVanced/revanced-patches](https://github.com/ReVanced/revanced-patches) — original ReVanced lineage recorded by the Morphe/ReVanced notices preserved in this repository.

### Filterlist sources

- [privacyfilters/Microsoft-Blocker](https://codeberg.org/privacyfilters/Microsoft-Blocker) ([GitHub mirror](https://github.com/privacyfilters/Microsoft-Blocker)) — Microsoft No-Microsoft, Proper, and Lite blocklists and whitelists.
- [HaGeZi DNS blocklists](https://github.com/hagezi/dns-blocklists) — Microsoft native tracker rules and reference material.
- [winkler-winsen/microsoft-telemetry-blocklist-BSI-](https://github.com/winkler-winsen/microsoft-telemetry-blocklist-BSI-) — BSI Windows 10 telemetry blocklist.
- [pschneider1968/pihole-bl-msft-telemetry-bsi](https://github.com/pschneider1968/pihole-bl-msft-telemetry-bsi) — BSI Microsoft telemetry list.
- [crazy-max/WindowsSpyBlocker](https://github.com/crazy-max/WindowsSpyBlocker) — Windows telemetry hosts (`hosts/spy` and `hosts/extra`; `hosts/update` intentionally excluded).
- [kevle1/windows-telemetry-blocklist](https://github.com/kevle1/windows-telemetry-blocklist) — Windows telemetry domains.
- [tildebyte gist: Microsoft tracking domains blocklist](https://gist.github.com/tildebyte/b70ea62e38832197c07ac046899f25c8) — additional tracking domains.
- [Microsoft Edge security endpoints](https://learn.microsoft.com/en-us/deployedge/microsoft-edge-security-endpoints) and [Microsoft Windows privacy endpoints](https://learn.microsoft.com/en-us/windows/privacy/manage-windows-endpoints) — documentation captures used for functional allow exceptions and architecture reference.
- The 22-domain Edge telemetry/attribution/rewards hard-deny set was compiled from this repository's static analysis of Edge 159 and the Adjust SDK endpoints documented in [docs/edge-re-report.md](docs/edge-re-report.md).

### Research and design references (no code copied)

- [prasetyodedy/android-browser-debloat](https://github.com/prasetyodedy/android-browser-debloat) — Edge/Copilot MDM debloat notes and browser-bloat methodology.
- [matthewclso/chrome-morphe](https://github.com/matthewclso/chrome-morphe) — Chromium patch design and behavior-contract approach.
- [Eziscar/Firefox-Enhanced](https://github.com/Eziscar/Firefox-Enhanced) — browser patch organization and debloat ideas.
- [RainbowGravity/firefox-accent-patches](https://github.com/RainbowGravity/firefox-accent-patches) — patch-structure and documentation reference.
- [Chromium WebAPK shell metadata contract](https://source.chromium.org/chromium/chromium/src/+/main:chrome/android/webapk/) — BSD-3-Clause reference for the `org.chromium.webapk.shell_apk.*` metadata keys and host-launcher contract; no Chromium code was copied and the minimal `app.edge.webapk.shell` DEX was written for this project.

### Verification tools

- [Morphe Patcher / Morphe Desktop CLI](https://github.com/MorpheApp/morphe-desktop), [jadx](https://github.com/skylot/jadx), [apktool](https://apktool.org/), Android SDK `aapt2`, and the Morphe SDK verification step were used to build, analyse, and validate the patches. Their code is not bundled in this repository.

See [CREDITS.md](CREDITS.md) for the detailed file-level mapping, license notes, and each
source's treatment in the filterlist.

Licensed under the [GNU General Public License v3.0](LICENSE). See [NOTICE](NOTICE) for the
Morphe name restriction.
