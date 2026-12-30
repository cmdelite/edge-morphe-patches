# Patches

> Generated from `patches-list.json` — **v1.1.0** (`main`) · **21 patches** across **1 app** · back to [README](README.md)

---

## Microsoft Edge (com.microsoft.emmx)

**Supported versions:** `159.0.4402.85`

| Patch | Details |
|---|---|
| **Allow screenshots in Incognito** | Prevents Edge from setting FLAG_SECURE in Incognito and from disabling recents thumbnails, so screenshots and the recents preview keep working in Incognito tabs. This weakens Incognito's screenshot protection - opt-in only. |
| **Block motion sensors** | Disables Chromium's PlatformSensorProvider so web pages cannot read accelerometer, gyroscope, magnetometer or orientation sensors. Sites that rely on motion controls or 360-degree video rotation will not work. |
| **Change package name** | Clones Microsoft Edge under a new package name so it can be installed side by side with stock Edge. Rewrites the manifest package, provider authorities, custom permissions, task affinities, process names and instrumentation targets while keeping component class names in the original package. Defaults to &lt;original package&gt;.morphe when no package name is supplied.<br><sub>Options: Package name, Application label</sub> |
| **Disable Copilot and AI features** | Aggressively removes Copilot and Edge AI surfaces: pins Edge's Copilot gate methods to unavailable, hides AI and Copilot settings entries, locks Copilot preferences off through PrefService, and disables Copilot activities, services, receivers and file providers in the manifest. |
| **Disable NTP weather and cards** | Aggressively removes New Tab Page widgets: forces the Edge weather widget GONE on every visibility update, forces NtpCardView and NtpCardCarouselView hidden, hides related settings entries, and locks ntp.show_cards / NTP snippet preferences off through PrefService. |
| **Disable Password Manager** | Aggressively removes Edge Password Manager and its autofill integration: stubs the password settings bridge, disables the autofill service and password activities in the manifest, hides password/autofill settings entries, and locks password-related preferences off through PrefService. |
| **Disable Play Store updates** | Disables Play Store updates by setting the manifest version code to the maximum allowed integer. The Play Store will no longer offer to update the app. This does not work reliably when the app is installed by mounting. |
| **Disable Rewards and MSN news feed** | Prevents the Microsoft Rewards referral page from being opened, blocks the MSN news feed WebView and thin/normal feed views from loading or showing content on the New Tab Page, hides the “News and more” tip button, and hides the personalized NTP card carousel. |
| **Disable Wallet, shopping and campaigns** | Aggressively removes Edge Wallet, shopping price-tracking and campaign surfaces: stubs the widget-pin campaign receiver, wallet notification manager and price-drop notification bridge, hides related settings entries, locks payment/card and price-tracking preferences off through PrefService, and disables price-drop activities and the campaign receiver in the manifest. |
| **Disable background sync wakeups** | Stops Chromium's BackgroundSyncBackgroundTaskScheduler from scheduling one-off background-sync wakeups and cancels any already-scheduled tasks. Saves battery and prevents background sync jobs; background sync in installed web apps stops working. |
| **Disable news notifications and widgets** | Stops Bing news/weather push notifications, news and top-sites home-screen widgets, and Edge Wallet notification updates. Push registration is completed with an empty token so Chromium's JNI callback lifetime checks stay satisfied. |
| **Disable shared links and Read Aloud** | Aggressively removes Edge shared links and Read Aloud: disables shared-link feature detection and preloads, stubs the Read Aloud bridge and service start, hides related settings entries, locks Read Aloud preferences off through PrefService, and disables the shared-links activity and Read Aloud service in the manifest. |
| **Disable sign-in promos** | Hides the New Tab Page personalized sign-in promo and the recent-tabs sign-in promo, and disables their click handlers. User-initiated sign-in from Settings and the profile menu is left intact. |
| **Edge feature flag policy** | Disables Copilot/AI surfaces, promotional nudge flags, Rewards/Wallet flags, news-feed flags and sign-in trigger flags using a curated policy instead of a blanket boolean override. Kill switches that disable a feature when true are handled correctly. Performance and functional flags are left untouched. |
| **Harden manifest network and storage settings** | Removes legacy external storage opt-in, disables cleartext traffic, and hardens the manifest's networkSecurityConfig XML by disabling cleartext in base and domain configs and dropping trust in user-installed CAs. May break enterprise proxies that rely on user CAs. |
| **Privacy defaults** | Locks privacy-friendly preferences through Edge's PrefService: enables Do Not Track, Global Privacy Control / Universal Opt-Out, tracking prevention and SmartScreen; forces strict tracking prevention; disables acceptable ads and personalization data consent; and restores those values whenever the browser tries to overwrite them. |
| **Remove QUERY_ALL_PACKAGES permission** | Drops android.permission.QUERY_ALL_PACKAGES from the manifest, reducing app visibility. May degrade installed-app detection, sharing targets or enterprise integration features. |
| **Skip first-run experience** | Skips the Edge first-run wizard, welcome page and sign-in onboarding by forcing the FRE decision helper to report that no first run is needed and marking first-run completion. |
| **Strip telemetry endpoints from native libraries and assets** | Rewrites telemetry, crash-reporting and attribution hostnames embedded in lib*.so files and assets (including the PDF bundle WebAssembly module) to equal-length non-resolvable '.invalid' placeholders. Used by Telemetry elimination, and safe to select on its own. Binary offsets and file sizes are preserved. |
| **Strip tracking parameters** | Removes marketing, analytics and advertising tracking parameters (utm_*, gclid, fbclid, msclkid, ...) from URLs copied to the clipboard or shared from Edge's share sheet. YouTube/Spotify 'si' parameters are stripped only on those media hosts. Other URLs and clipboard contents are left unchanged. |
| **Telemetry elimination** | Neutralises Edge telemetry and attribution: rewrites every dex string containing Adjust, OneCollector, Vortex, AppCenter and MSN telemetry hosts to non-resolvable '.invalid' placeholders (including full URL literals), disables Adjust initialisation and tracking entry points, short-circuits the UMA recorder, and strips the matching endpoints from native lib*.so files, assets (including the PDF WebAssembly module) and raw dex string pools. |

---
