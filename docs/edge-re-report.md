# Microsoft Edge for Android 159.0.4402.85 — Reverse-Engineering Report

Static analysis only. No device execution, TLS interception, or live-account testing was performed.

## 1. Artifacts in scope

| Artifact | Size (bytes) | SHA-256 | Notes |
| :--- | ---: | :--- | :--- |
| `com.microsoft.emmx_159.0.4402.85-440208505_minAPI29(arm64-v8a)(nodpi)_apkmirror.com.apk` | 244,546,325 | `03E8CF84CB02914C0EECAD1830729671F807F025A1E4E9971F8157A3FCE1BF9C` | Primary artifact. Single standalone APK, arm64-v8a, versionCode `440208505`, minSdk 29, target/compileSdk 37. |
| `com.microsoft.emmx_159.0.4402.85-440208523_24lang_3feat_ce81c742d0efcd5fd48a5703c1d17079_apkmirror.com.apkm` | 159,628,114 | `EB4B17C1A72571D1030C5B7E9A0778800C00E66FE9B66E31B4E2398639C63FE8` | Split bundle, versionCode `440208523`, minSdk 32, 24 languages, 3 features. More dex/split files than the standalone APK. |
| `Microsoft_Edge_159.0.4402.85_APKPure.apk` | 338,864,830 | `10EF81A6D2AFE383577803567F1E8F10ED3C122D9DC2F28D8DEE16A1609C1811` | Alternative packaged APK. |

The primary APK and the APKPure APK share the same `libchrome.so` SHA-256 (`87F7D13C...C2FCC`), confirming the same Chromium native core despite different packaging/version codes.

Decompilation output used for this report:

- jadx: `<work>/jadx_apkmirror_440208505` (51,599 Java files, 7,273 resources)
- apktool: `<work>/apktool_apkmirror_440208505`
- APKM extraction: `<work>/apkm_extract`

## 2. Package, manifest, and signing findings

- Package: `com.microsoft.emmx`; versionName `159.0.4402.85`; versionCode `440208505`; minSdk 29; target/compileSdk 37; native ABI `arm64-v8a`.
- APK Signature Scheme v2 is present; the primary certificate SHA-256 is `01e19997...1eac9`. The APKPure package uses a different certificate (`728b3d3a...eae74`), so cross-source patched/update scenarios must account for signature differences.
- `allowBackup=false`; `requestLegacyExternalStorage=true`; `usesCleartextTraffic=true`; network security config trusts `user` and `system` CAs and permits cleartext globally. `extractNativeLibs` is not set; the app is not debuggable.
- Component inventory: 152 activity entries (27 exported), 72 services (12 exported), 43 receivers (13 exported), 19 providers (3 exported).
- Exported surface includes browser entry points (`ChromeTabbedActivity`), push/Intune and provider components, `EdgeSmsReceiver`, `TokenSharingService`, and Microsoft launcher/alias activities.
- Deep-link / intent schemes observed in the manifest: `http`, `https`, `about`, `content`, `file`, `javascript`, `package`, `microsoft-edge`, `microsoft-edge-https`, `microsoft-edge-http`, `microsoft-edge-x`, `microsoft-edge-x-callback`, `edgenews`, `googlechrome`, `intunemam` variants, and `x-msauth-microsoft-edge-https`. Hosts include `krs.microsoft.com`, `edgemobile.go.link`, and wildcard hosts on web-intent entries.

## 3. High-level architecture

Edge is a Chromium Android browser with Microsoft-specific layers compiled into both Java/Kotlin and native code.

- **`com.microsoft.edge.*` (~98 files in the Edge namespace)** contains Microsoft UI/branding and bridge code: Dewey UI widgets, Free-form First Run (`com.microsoft.edge.fre`), extension APIs (`com.microsoft.edge.extensions`), Intune/MAM managed behavior (`com.microsoft.edge.managedbehavior`), family-safety preferences, E2E/Windows Information Protection (`com.microsoft.edge.wpd`), performance/ANR signals, WebView wrappers, and WebUI bridges.
- **Edge-prefixed Chromium classes (~394 files) under `org.chromium.chrome.browser`** are organized into 47 `edge_*` feature directories: `edge_ai_mode`, `edge_autofill`, `edge_bing_notification`, `edge_bingviz`, `edge_bottombar`, `edge_campaign`, `edge_continuity`, `edge_copilot`, `edge_darkmode`, `edge_feedback`, `edge_hub`, `edge_journeys`, `edge_newswidget`, `edge_ntp`, `edge_password_*`, `edge_passwords`, `edge_pdf`, `edge_read_aloud`, `edge_rewards`, `edge_settings`, `edge_signin`, `edge_starter`, `edge_sync`, `edge_tag_ads`, `edge_theme`/`edge_themes`, `edge_topsiteswidget`, `edge_translate`, `edge_typosquatting`, `edge_unified_consent`, `edge_wallet_notification`, `edge_weather`, `edge_web_protection_dashboard`, `edge_webview_pro`, and others.
- **Native core:** `libchrome.so` is 223,939,144 bytes, ELF64 AArch64, stripped, 391 dynamic exports, NX and RELRO enabled. It carries Chromium's browser engine plus Edge-specific native hooks, and is where many endpoint strings and native feature gates live.
- **Assets/config:** `Trust Protection Lists` (Microsoft tracking-protection list manifest `1.0.0.38`), `pdf_bundle`, `js-bridge.js`, `campaign_definitions_{debug,production}.json`, locales/pak resources, and numerous SDK configuration assets.
- **Bundled SDKs/components:** Adjust, Sentry (`d0dd8d6f...`), Microsoft Intune MAM 12.6.1, TokenShare 2, Play Billing 9.1.0, ARCore, Firebase, Huawei HMS/AGC (`app_id=105539209`), MiPush, Vivo push, OPPO push, plus SmartScreen and other Microsoft services.

## 4. First run, sign-in, and account model

### First-run flow (`com.microsoft.edge.fre`)

`MicrosoftFirstRunActivity` extends the Chromium first-run host and coordinates Microsoft's custom first-run flow. It marks `FirstRunStatus.a = true` during initialization and drives a state machine (`FSM$Event`, `FSM$State`) with page models (`FrePageType`, `FreLayoutType`, `FrePageItem`, `FreExperimentType`). The UI is WebUI2-backed through `FreWebUI2Bridge`, which exposes JS actions/identifiers such as:

- `edge-fre-privacy`
- `edge-fre-default-browser`
- `edge-fre-copilot-instruction`
- `Microsoft.Mobile.DefaultBrowser.FRE.ClickAction`
- `Microsoft.Mobile.AccountTransfer.DetectInstallReferAndFreLayOutStatus.`

So first-run is not just a local Chromium screen: it is a remote-configurable Microsoft onboarding funnel with experiments, account-transfer detection, default-browser prompting, privacy choices, and Copilot education.

### Sign-in (`org.chromium.chrome.browser.edge_signin`)

- `EdgeSignInManager` is the central coordinator. It uses Microsoft OneAuth (`com.microsoft.authentication.OneAuth`, `OneAuthProxy`, `OneAuthEdgeAuthenticationManager`), Intune MAM (`AllowedAccountInfo`, `AllowedAccounts`, `MAMAlertDialogBuilder`), ADAL/identity constants, and Chromium profile/pref services.
- It supports MSA/AAD and shared-device modes (`Edge.SignIn.SharedDeviceMode`), persists previous account IDs/names in shared preferences keyed by authentication mode, and bridges into Chromium sync via `enableMsnSync`.
- `EdgeAccountManager` is a singleton managing up to three account slots (primary/secondary/current) across `EdgeAccountInfo` objects, tracking MSA vs AAD account types and equality between active accounts.
- `EdgeSignInFlowActivity`, `EdgeSignInActivity`, `EdgeSignInFragment`, `EdgeImplicitSignInNewFreV2Fragment`, `EdgeSwagSignInFragment`, and `EdgeSharedDeviceModeFlowActivity` provide the visible auth flows. Apple Sign In is also supported: `EdgeSignInFragment` references `https://appleid.apple.com/auth/authorize` and the callback `https://edge.microsoft.com/identity/api/v3/auth/apple/callback`.
- Telemetry-specific auth code exists (`EdgeWeb2NativeEligibleUserTelemetry`), and sign-in events are logged through Microsoft telemetry channels.

## 5. Settings and privacy controls

### Main settings surface (`org.chromium.chrome.browser.edge_settings`)

Edge uses Chromium's preference framework with custom Dewey widgets and Edge-specific screens:

- `EdgeSettingsActivity`, `EdgeMainSettingsV2`, `EdgePrivacySettings`, `EdgeSettingsMicrosoftServicesFragment`, `EdgeSyncAndServicesSettings`, `EdgeClearBrowsingDataFragment`, `EdgeNotificationSettingsBaseFragment`, `EdgeThemeSettingsFragment`, and the default-browser settings package.
- **`EdgePrivacySettings` controls:** tracking prevention, ad blocking, Do Not Track, typosquatting protection, SmartScreen, incognito lock, password SSO, clear browsing data, and an optional "global privacy control" (`universal_optout.enabled`) gated by feature flags (`UniversalOptOut`, `UniversalOptOutSettings`).
- **Tracking prevention (`EdgeTrackingPreventionSettings`):** preference `enhanced_tracking_prevention.enabled` plus a mode mapped to three levels: Basic, Balanced, Strict. The selected mode is persisted through `enhanced_tracking_prevention.user_pref` and emits telemetry events such as `Microsoft.TrackingPrevention.UserPreferences`. It also supports an exception list (`EdgeTrackingPreventionException`, `tracking_prevention_exception`).
- **Microsoft services (`EdgeSettingsMicrosoftServicesFragment`):** SMS autofill, Discover/New Bing entry, top-sites quality improvement (`EdgeTopSitesManager`), personalization data consent (`personalization_data_consent`, with a policy link to `https://account.microsoft.com/account/privacy`), PDF reading-mode consent (`edge.pdf.readingmode.userconsent.enabled`), and continuity resume (`edge.continuity.resume_enabled`). Signed-in MSA users see personalization consent tied to the account (`edge_personalization_consent_content_aad_v2`).
- **Ad blocking (`EdgeAdBlockerSettingsFragment`, `EdgeAdBlockerAllowlistDomainFragment`, `EdgeAdBlockerUserBlockedAdsFragment`)** exposes allowlist and user-blocked-ad management; this is separate from Chromium's built-in ad filter and can be a target for patching defaults/allowlist behavior.
- **Data consent:** `EdgeDataConsentSettingsV2`, `EdgePersonalizationDataConsentSettings`, and `EdgeUnifiedConsentDrawerDialog`/`EdgeUnifiedConsentUma` handle first-run and ongoing consent choices, with Microsoft telemetry events and a `copilot_setting_consent_event` hook in Copilot settings.

## 6. Tracking protection and ad blocking

- Native/Java tracking-prevention state is keyed by Chromium profile preferences (`enhanced_tracking_prevention.enabled`, `enhanced_tracking_prevention.user_pref`), with mode values 1/2/3 internally (Basic/Balanced/Strict) and UI indices 0/1/2.
- Microsoft tracking-protection lists ship as the `Trust Protection Lists` asset, separate from Chromium's component updater lists. The manifest reports list version `1.0.0.38`.
- Edge-specific ad blocking is implemented with user-visible settings and allowlist/blocklist storage (`EdgeAdBlocker*` fragments), while the actual filtering is integrated into the Chromium network stack and native code.
- SmartScreen is controlled by `android.smartscreen.enabled`, with `EdgeSmartScreenObserver` mapping threat types (`Phishing`, `Malware`, `E5`, `Phish088`, `TechScam`, `MCAS`, `Others`). SmartScreen checks therefore go to Microsoft endpoints even when Chromium Safe Browsing is disabled.
- Enterprise policy can force/disable many of these features through Intune MAM policies under `com.microsoft.intune.mam.managedbrowser.*` (for example `SmartScreenEnabled`, `DefaultPopupsSetting`, `DownloadBlockedForFileTypes`).

## 7. Copilot and AI integration

- `edge_copilot` includes `EdgeCopilotSettings`, `EdgeCopilotUtils`, `CookieManagerBridge`, and mode logic in `org.chromium.chrome.browser.edge_copilot.a`.
- `EdgeCopilotSettings` controls the Copilot sidebar/chat switch (`edge_sydchat_copilot_mode_switch`), page context (`edge_copilot_page_context_switch`), video summary (`edge_copilot_video_summary_switch`), voice search, `unified_composer`, chat routing, and contextual upsell.
- Feature/pref keys observed: `edge_copilot_enabled`, `edge_mobile_cep_enabled`, `edge_mobile_cep_enrolled`, `msEdgeMobileCopilotMode`, `Edge.Copilot.VideoSummarySettings`, `Edge.UnifiedComposer.Settings`, `msEdgeMobileOmniboxChatAsDefaultIfPossible`, plus telemetry events `Microsoft.Mobile.Copilot.Settings.Copilot`, `Microsoft.Mobile.Copilot.Settings.Consent`, `Microsoft.Mobile.CopilotTransitionToCMCEvent`, and `Edge.Codex.Opened`.
- `EdgeCopilotModeSetting` and `EdgeAIInnovationsSetting` add a Copilot mode / Journeys education flow, with feature flags and enterprise policy (`com.microsoft.intune.mam.managedbrowser.Copilot*`, `Chat`).
- Copilot features are remote-controlled and account/region gated; local prefs alone may not disable network-side experimentation, but they are clear patch points for hiding entry points and preventing page-context/video-summary data sharing.

## 8. Rewards, news, notifications, and other Microsoft surfaces

- **Rewards:** `org.chromium.chrome.browser.edge_rewards.RewardsInfo` and `referral.RewardsReferralFragment`; values are remote-provided, with dialogs/links opening Microsoft Rewards/Bing surfaces. Rewards networking can be limited via the master blocklist's functional exceptions where needed.
- **Bing/Discover/news:** feature directories `edge_bing_notification`, `edge_bingviz`, `edge_newswidget`, `edge_ntp`, `edge_weather`, `edge_topsiteswidget`, `edge_wallet_notification`, and settings for Discover/New Bing and news sources (`EdgeRadioButtonGroupNewsSourcePreference`). These drive background feeds, widgets, and push notifications.
- **Notifications:** Edge notification settings have base classes and discovery controls; Bing/news/notification packages are separate from Chromium's notification stack.
- **Continuity/sync:** `edge_continuity`, `edge_sync`, `edge_shared_links`, `EdgeSyncAndServicesSettings`; sync is intertwined with Microsoft account auth and is gated by `msEdgeContinuity` / `msEdgeMobileContinuityResume`.
- **PDF/read-aloud/translate:** `edge_pdf`, `edge_read_aloud`, `edge_translate` are first-party feature packages with their own consent/preference flags (for example PDF reading-mode consent).
- **Extensions:** `com.microsoft.edge.extensions` provides Android extension APIs (`EdgeAndroidExtensionsAPI`, `EdgeAndroidExtensionsService`, `GlobalExtensionStateController`), MV2 deprecation flags, local extension install/config activities, and extension enable/engagement metrics. This is a separate extension runtime from desktop Edge.

## 9. Enterprise, identity, and managed-browser behavior

- Intune MAM is deeply integrated: `MAMEdgeManager`, `EdgeEnterpriseHelper`, `EdgeAppConfig`, `MAMAppConfig`, policy bridge classes, AppProxy (`AppProxyPreauthService`, `GetAppProxyRedirectJson`), and `MSTunnelVPNManager`.
- `EdgeAppConfig` merges MAM app config with MDM `Bundle` config, mapping MAM keys to MDM keys via `x9b.a`.
- `UrlBlockingChecker` enforces managed URL allow/block lists. It always treats Microsoft domains (`*.microsoft.com`, `*.windowsazure.com`, `*.microsoftonline.com`, `*.microsoftonline-p.com`) as an allowed baseline and has a special allowlist for `copilot.microsoft.com`; managed rules can additionally block localhost wildcard ports and custom URL trees.
- MAM policy keys observed include `com.microsoft.intune.mam.managedbrowser.*` for SmartScreen, popups, file upload allowed/blocked URLs, download blocked types, search provider settings, kiosk mode, brand color/logo, theme availability, MyApps, password import, usage-data sharing, and sync/account restrictions.
- `EdgeEnterpriseHelper` and policy bridge code use `msEdgeMobileBusiness*` flags for sovereign clouds (commercial, USGov, China), with endpoints such as `https://login.chinacloudapi.cn`.

## 10. Telemetry and network endpoints

Decompiled resources and native config show a broad Microsoft telemetry surface:

- `events.data.microsoft.com` / OneCollector (`OneCollector` upload paths), `bat.bing.com`, `api.msedgeservices.com`, `config.edge.skype.com`, `edge.microsoft.com`, `account.microsoft.com`, `login.microsoftonline.com`/`login.chinacloudapi.cn`, `copilot.microsoft.com`, `assets.msn.com`/Bing/Discover endpoints, and SmartScreen/typosquatting endpoints.
- Local telemetry instruments include `Microsoft.TrackingPrevention.UserPreferences`, `Microsoft.Mobile.Settings.PrivacySettings.PageShow`, `Microsoft.Mobile.Copilot.*`, `Microsoft.Mobile.DefaultBrowser.FRE.ClickAction`, `Microsoft.Mobile.Journeys.Action`, `Microsoft.Mobile.DataConsent.*`, `Microsoft.Mobile.AccountTransfer.*`, `Microsoft.Mobile.Extensions.*`, and `Edge.*` pref keys.
- `SystemInfoBridge` reads device/install attributes including `Edge_Huawei_Oversea_Preinstall` and `EdgeAccountTransferTrackerToken`, feeding Microsoft telemetry/config decisions.
- Native and Java code contain numerous First-Party Microsoft endpoints; static endpoint lists become stale as Edge uses remote config, so patch work should combine domain-level blocking with feature/preference gating rather than relying on a single URL.

## 11. Security observations relevant to patching

1. **Cleartext and user CAs are allowed globally** (`usesCleartextTraffic=true`, user + system trust anchors). This is permissive compared with a hardened browser and matters for any privacy/security patch review.
2. **Large exported surface:** 27 exported activities, 12 exported services, 13 exported receivers, and 3 exported providers. Several are Microsoft push/Intune/account components and some are launcher aliases. Any hardening patch should audit these individually rather than disabling all exports blindly.
3. **Deep-link surface** includes `microsoft-edge*`, `intunemam`, `edgenews`, and OAuth callback schemes. Intent redirection or untrusted deep-link handling is worth testing dynamically.
4. **WebView bridge exposure:** `js-bridge.js`, `ContentWebView`, `WebView` wrappers, `EdgeAndroidExtensionsAPI`, `ExtensionWebView`, and `FreWebUI2Bridge` expose Java-to-JS bridges. These are high-value areas for hooking if a patch needs to disable first-run/telemetry WebUI behavior.
5. **Certificate binding:** APKMirror and APKPure artifacts are signed by different certs; patching or mixing splits across sources can fail signature verification or update compatibility.
6. **Root/integrity checks:** no single obvious SafetyNet/Play Integrity wrapper was identified in `com.microsoft.edge`; integrity enforcement is likely in native `libchrome.so`, Play services, or remote server checks. Treat root-detection behavior as server/native-assisted rather than a single Java method.

## 12. Best patch points (for Morphe / Edge patches)

Highest-leverage, relatively stable targets:

1. **First-run funnel:** `MicrosoftFirstRunActivity`, `FreWebUI2Bridge` actions, and FSM events to skip onboarding/upsell/account prompts.
2. **Copilot/AI:** `EdgeCopilotSettings`, `EdgeCopilotModeSetting`, `EdgeAIInnovationsSetting`, `org.chromium.chrome.browser.edge_copilot.a` preference gates.
3. **Telemetry/consent:** Microsoft `Mobile.*` events, `Edge.*` pref keys, `SystemInfoBridge`, OneCollector/Bing domain flows; pair with the master blocklist.
4. **Tracking/ad defaults:** `EdgeTrackingPreventionSettings` profile prefs, `EdgePrivacySettings` defaults, `EdgeAdBlockerSettingsFragment` allowlist defaults.
5. **Rewards/news/notifications:** `edge_rewards`, `edge_bing_notification`, `edge_newswidget`, `edge_ntp`, `edge_topsiteswidget`.
6. **Sign-in prompts:** `EdgeAccountManager`/`EdgeSignInManager` entry points and FRE implicit sign-in fragments.
7. **Managed browser policy:** only if the goal is enterprise/locked-down builds; `EdgeAppConfig`, `MAMEdgeManager`, and `UrlBlockingChecker` show where policy is merged and enforced.

Avoid hard-coding only one version's obfuscated `defpackage.*` class names; Edge renames aggressively and keeps much logic in `libchrome.so` and server-side flags.

## 13. Limitations

- This is static analysis of the primary arm64 minSdk 29 APK plus metadata from the other two artifacts. Split-only dex/resources in the APKM bundle were not exhaustively diffed against the standalone APK.
- No runtime instrumentation (Frida/objection) was run, so dynamic integrity checks, root detection, account gating, and server-side feature behavior remain unverified.
- Native `libchrome.so` was inspected at metadata/strings level, not fully decompiled function-by-function.
- Endpoint/feature behavior can change via remote config; verify any patch against a live install and the exact target version.

## 14. Related deliverable

The merged Microsoft/Edge blocklist built from `microsoft-filterlists.txt` ships in [`../filterlist/`](../filterlist/):

- `microsoft-edge-master-blocklist.txt` - 3,775 minimal blocking suffix rules + 1,787 functional allow exceptions
- `microsoft-edge-master-domains.txt` - 32,912 effective blocked domains
- `microsoft-edge-master-hosts.txt` - hosts-file format
- `microsoft-edge-allowlist-domains.txt` - 18,459 allow domains
- `README.md` - source policy and validation notes
- `build_master.py` - offline rebuild from bundled raw source snapshots
