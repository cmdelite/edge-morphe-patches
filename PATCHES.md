# Patches

> Generated from `patches-list.json` — **v1.1.0** (`main`) · **24 patches** across **1 app** · back to [README](README.md)

---

## Microsoft Edge (com.microsoft.emmx)

**Supported versions:** `159.0.4402.85`

| Patch | Details |
|---|---|
| **Allow Incognito Screenshots** | Lets you take screenshots in Incognito tabs and shows Incognito tabs in the recent-apps preview. This removes Edge's screenshot protection for Incognito, so the app switcher and other apps can capture those tabs too. |
| **Block Insecure Network Connections** | Stops Edge from making unencrypted web connections and from trusting security certificates you installed yourself, and removes the old broad external-storage option. Workplace or home proxies that rely on your own certificates or local HTTP connections may stop working. |
| **Block Motion Sensors for Websites** | Stops websites from reading your device's motion and orientation sensors, including the accelerometer, gyroscope and compass. Sites that rely on tilt controls, motion gestures or 360-degree video rotation will not work properly. |
| **Block Promotional Popups** | Blocks Edge's promotional and upsell popups, including rewards and widget campaign sheets, Edge upsell overlays and Microsoft Autofill upsell prompts. Normal screens, permission prompts, downloads and autofill features still work. |
| **Clean Tracking Addresses from Built-In Files** | Replaces usage-data, crash-reporting and advertising server addresses inside Edge's built-in libraries and bundled files with harmless unreachable addresses. It works together with Stop Edge from Sending Usage Data and can also be used on its own. |
| **Hide Installed Apps from Edge** | Stops Edge from asking Android for permission to see every app installed on your device, which improves privacy. Installed-app detection, some sharing suggestions and some work or school features may stop working properly. |
| **Hide New Tab Weather and Cards** | Hides the weather widget, card strip and snippets on Edge's New Tab page, along with their related settings. Other parts of the New Tab page stay available unless you also turn them off with another patch. |
| **Hide Shared Links and Read Aloud** | Turns off Edge's shared links feature and the Read Aloud voice reader, and hides their settings entries. Shared links and text-to-speech reading inside Edge will not work. |
| **Hide Sign-In Promotions** | Hides the sign-in suggestions on the New Tab page, including the personalized sign-in card and the recent-tabs prompt, and stops them from responding to taps. Signing in yourself from Settings or the profile menu still works. |
| **Install Websites as Standalone Apps** | Lets you install a website from Edge as its own app, with a home screen icon and a standalone window that opens without the address bar. The app is built and signed on your device; regular shortcuts and other Edge install flows still work as before. |
| **Install a Second Copy of Edge** | Installs this patched Edge as a separate app so it can sit side by side with regular Edge. You can choose the app's internal package name and the name shown in your app list; by default the package name is the normal Edge one with .morphe added.<br><sub>Options: Package name, Application label</sub> |
| **Protect Your Privacy by Default** | Turns on Do Not Track, Global Privacy Control, strict tracking prevention and SmartScreen, and turns off acceptable ads and personalized data consent. Edge cannot switch these protections back off behind your back. |
| **Remove Accounts and Sign-In** | Blocks Microsoft account sign-in throughout Edge, hides account and sync settings, and closes sign-in pages as soon as they open. Browsing, profiles and Android system sign-in dialogs still work, and account data already on the device is not deleted. |
| **Remove Tracking from Shared Links** | Removes tracking tags such as utm_ codes, gclid and fbclid from links you copy or share from Edge, and removes YouTube and Spotify si codes on those sites. Other links and clipboard text are left unchanged. |
| **Skip First-Time Setup** | Skips Edge's first-time welcome screens, setup wizard and sign-in introduction so the browser opens straight to browsing. You can still sign in later from Settings. |
| **Stop Background Sync Wake-Ups** | Stops Edge from scheduling background wake-ups to sync data and cancels sync jobs that were already scheduled. This saves battery, but background sync inside installed web apps will stop working. |
| **Stop Edge from Sending Usage Data** | Stops Edge from sending usage, diagnostic and advertising data by turning off the related tracking code and replacing its data-collection addresses with unreachable ones. It also cleans matching addresses out of the browser's built-in files. |
| **Stop Play Store from Updating Edge** | Stops the Play Store from offering or installing updates for Edge by making the app report the highest possible version number. This may not work if Edge was installed by mounting it into the system rather than as a normal app. |
| **Turn Off Built-In Promotions and AI** | Switches off a curated set of Edge features related to Copilot and AI, Rewards and Wallet, news feeds, sign-in nudges and promotional prompts. Normal browser features and settings that pages depend on are left alone. |
| **Turn Off Copilot and AI Features** | Turns off Copilot and other AI features in Edge, hides their settings, and disables the related screens and background services. Other browser features are left alone. |
| **Turn Off News Alerts and Widgets** | Stops Bing news and weather notifications, the news and top-sites home screen widgets, and Edge Wallet notification updates. Other notifications and widgets are not affected. |
| **Turn Off Password Manager** | Turns off Edge's built-in password manager and its autofill service, and hides the password and autofill settings. Passwords already saved on your device are not deleted. |
| **Turn Off Rewards and MSN News** | Blocks Microsoft Rewards referral pages and hides Rewards entries, and stops the MSN news feed, its News and more tip and the personalized card strip from showing on the New Tab page. Other Edge features keep working. |
| **Turn Off Wallet, Shopping and Offers** | Turns off Edge Wallet, shopping price tracking and promotional campaign prompts, hides their settings, and blocks related notifications. Payment cards already saved on your device are not deleted. |

---
