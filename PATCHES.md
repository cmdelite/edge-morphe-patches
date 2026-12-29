# Patches

> Generated from `patches-list.json` — **v1.0.0** (`main`) · **32 patches** across **2 apps** · back to [README](README.md)

---

## Microsoft Edge (com.microsoft.emmx)

**Supported versions:** `159.0.4402.85`

| Patch | Details |
|---|---|
| **Allow screenshots in Incognito** | Prevents Edge from setting FLAG_SECURE in Incognito and from disabling recents thumbnails, so screenshots and the recents preview keep working in Incognito tabs. This weakens Incognito's screenshot protection - opt-in only. |
| **Block motion sensors** | Disables Chromium's PlatformSensorProvider so web pages cannot read accelerometer, gyroscope, magnetometer or orientation sensors. Sites that rely on motion controls or 360-degree video rotation will not work. |
| **Change package name** | Clones Microsoft Edge under a new package name so it can be installed side by side with stock Edge. Rewrites the manifest package, provider authorities, custom permissions, task affinities, process names and instrumentation targets while keeping component class names in the original package. Defaults to &lt;original package&gt;.morphe when no package name is supplied.<br><sub>Options: Package name, Application label</sub> |
| **Disable Play Store updates** | Disables Play Store updates by setting the manifest version code to the maximum allowed integer. The Play Store will no longer offer to update the app. This does not work reliably when the app is installed by mounting. |
| **Disable Rewards and MSN news feed** | Prevents the Microsoft Rewards referral page from being opened, blocks the MSN news feed WebView from loading content on the New Tab Page, and hides the personalized NTP card carousel. |
| **Disable background sync wakeups** | Stops Chromium's BackgroundSyncBackgroundTaskScheduler from scheduling one-off background-sync wakeups and cancels any already-scheduled tasks. Saves battery and prevents background sync jobs; background sync in installed web apps stops working. |
| **Disable news notifications and widgets** | Stops Bing news/weather push notifications, news and top-sites home-screen widgets, and Edge Wallet notification updates. Push registration is completed with an empty token so Chromium's JNI callback lifetime checks stay satisfied. |
| **Disable sign-in promos** | Hides the New Tab Page personalized sign-in promo and the recent-tabs sign-in promo, and disables their click handlers. User-initiated sign-in from Settings and the profile menu is left intact. |
| **Edge feature flag policy** | Disables Copilot/AI surfaces, promotional nudge flags, Rewards/Wallet flags, news-feed flags and sign-in trigger flags using a curated policy instead of a blanket boolean override. Kill switches that disable a feature when true are handled correctly. Performance and functional flags are left untouched. |
| **Harden manifest network and storage settings** | Removes legacy external storage opt-in, disables cleartext traffic, and hardens the manifest's networkSecurityConfig XML by disabling cleartext in base and domain configs and dropping trust in user-installed CAs. May break enterprise proxies that rely on user CAs. |
| **Privacy defaults** | Locks privacy-friendly preferences through Edge's PrefService: enables Do Not Track, Global Privacy Control / Universal Opt-Out, tracking prevention and SmartScreen; forces strict tracking prevention; disables acceptable ads and personalization data consent; and restores those values whenever the browser tries to overwrite them. |
| **Remove QUERY_ALL_PACKAGES permission** | Drops android.permission.QUERY_ALL_PACKAGES from the manifest, reducing app visibility. May degrade installed-app detection, sharing targets or enterprise integration features. |
| **Skip first-run experience** | Skips the Edge first-run wizard, welcome page and sign-in onboarding by forcing the FRE decision helper to report that no first run is needed and marking first-run completion. |
| **Strip telemetry endpoints from native libraries** | Rewrites telemetry, crash-reporting and attribution hostnames embedded in lib*.so (which bytecode patches cannot reach) to equal-length non-resolvable '.invalid' placeholders. Used by Telemetry elimination, and safe to select on its own. libchrome.so is rewritten in place without changing its size. |
| **Strip tracking parameters** | Removes marketing, analytics and advertising tracking parameters (utm_*, gclid, fbclid, msclkid, ...) from URLs copied to the clipboard or shared from Edge's share sheet. YouTube/Spotify 'si' parameters are stripped only on those media hosts. Other URLs and clipboard contents are left unchanged. |
| **Telemetry elimination** | Neutralises Edge telemetry and attribution: rewrites every dex string containing Adjust, OneCollector, Vortex, AppCenter and MSN telemetry hosts to non-resolvable '.invalid' placeholders (including full URL literals), disables Adjust initialisation and tracking entry points, short-circuits the UMA recorder, and strips the matching endpoints from native lib*.so files. |

---

## Microsoft Edge Canary (com.microsoft.emmx.canary)

**Supported versions:** `experimental 159.0.4399.0`

| Patch | Details |
|---|---|
| **Allow screenshots in Incognito** | Prevents Edge from setting FLAG_SECURE in Incognito and from disabling recents thumbnails, so screenshots and the recents preview keep working in Incognito tabs. This weakens Incognito's screenshot protection - opt-in only. |
| **Block motion sensors** | Disables Chromium's PlatformSensorProvider so web pages cannot read accelerometer, gyroscope, magnetometer or orientation sensors. Sites that rely on motion controls or 360-degree video rotation will not work. |
| **Change package name** | Clones Microsoft Edge under a new package name so it can be installed side by side with stock Edge. Rewrites the manifest package, provider authorities, custom permissions, task affinities, process names and instrumentation targets while keeping component class names in the original package. Defaults to &lt;original package&gt;.morphe when no package name is supplied.<br><sub>Options: Package name, Application label</sub> |
| **Disable Play Store updates** | Disables Play Store updates by setting the manifest version code to the maximum allowed integer. The Play Store will no longer offer to update the app. This does not work reliably when the app is installed by mounting. |
| **Disable Rewards and MSN news feed** | Prevents the Microsoft Rewards referral page from being opened, blocks the MSN news feed WebView from loading content on the New Tab Page, and hides the personalized NTP card carousel. |
| **Disable background sync wakeups** | Stops Chromium's BackgroundSyncBackgroundTaskScheduler from scheduling one-off background-sync wakeups and cancels any already-scheduled tasks. Saves battery and prevents background sync jobs; background sync in installed web apps stops working. |
| **Disable news notifications and widgets** | Stops Bing news/weather push notifications, news and top-sites home-screen widgets, and Edge Wallet notification updates. Push registration is completed with an empty token so Chromium's JNI callback lifetime checks stay satisfied. |
| **Disable sign-in promos** | Hides the New Tab Page personalized sign-in promo and the recent-tabs sign-in promo, and disables their click handlers. User-initiated sign-in from Settings and the profile menu is left intact. |
| **Edge feature flag policy** | Disables Copilot/AI surfaces, promotional nudge flags, Rewards/Wallet flags, news-feed flags and sign-in trigger flags using a curated policy instead of a blanket boolean override. Kill switches that disable a feature when true are handled correctly. Performance and functional flags are left untouched. |
| **Harden manifest network and storage settings** | Removes legacy external storage opt-in, disables cleartext traffic, and hardens the manifest's networkSecurityConfig XML by disabling cleartext in base and domain configs and dropping trust in user-installed CAs. May break enterprise proxies that rely on user CAs. |
| **Privacy defaults** | Locks privacy-friendly preferences through Edge's PrefService: enables Do Not Track, Global Privacy Control / Universal Opt-Out, tracking prevention and SmartScreen; forces strict tracking prevention; disables acceptable ads and personalization data consent; and restores those values whenever the browser tries to overwrite them. |
| **Remove QUERY_ALL_PACKAGES permission** | Drops android.permission.QUERY_ALL_PACKAGES from the manifest, reducing app visibility. May degrade installed-app detection, sharing targets or enterprise integration features. |
| **Skip first-run experience** | Skips the Edge first-run wizard, welcome page and sign-in onboarding by forcing the FRE decision helper to report that no first run is needed and marking first-run completion. |
| **Strip telemetry endpoints from native libraries** | Rewrites telemetry, crash-reporting and attribution hostnames embedded in lib*.so (which bytecode patches cannot reach) to equal-length non-resolvable '.invalid' placeholders. Used by Telemetry elimination, and safe to select on its own. libchrome.so is rewritten in place without changing its size. |
| **Strip tracking parameters** | Removes marketing, analytics and advertising tracking parameters (utm_*, gclid, fbclid, msclkid, ...) from URLs copied to the clipboard or shared from Edge's share sheet. YouTube/Spotify 'si' parameters are stripped only on those media hosts. Other URLs and clipboard contents are left unchanged. |
| **Telemetry elimination** | Neutralises Edge telemetry and attribution: rewrites every dex string containing Adjust, OneCollector, Vortex, AppCenter and MSN telemetry hosts to non-resolvable '.invalid' placeholders (including full URL literals), disables Adjust initialisation and tracking entry points, short-circuits the UMA recorder, and strips the matching endpoints from native lib*.so files. |

---
