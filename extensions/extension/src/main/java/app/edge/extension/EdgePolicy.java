package app.edge.extension;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Runtime policy injected into Microsoft Edge by the Edge Morphe patches.
 *
 * <p>This class is intentionally pure Java with no Android dependencies so it can be
 * merged into the patched application's dex files as an extension.</p>
 */
@SuppressWarnings("unused")
public final class EdgePolicy {
    private static final int UNMANAGED = -1;
    private static final int FORCE_FALSE = 0;
    private static final int FORCE_TRUE = 1;

    /** Flags that must report {@code false}, regardless of their compiled default. */
    private static final Set<String> FLAGS_FORCED_FALSE = unmodifiableSet(
            // First-run, onboarding, promos and in-product messaging.
            "AndroidAppRatingPrompt",
            "AndroidTipsNotifications",
            "AndroidTipsNotificationsV2",
            "ContextualTasksSidePanel",
            "CrossDeviceTabPaneAndroid",
            "DefaultBrowserPromoEntryPoint",
            "msEdgeBadgeTypeRedPoint",
            "msEdgeInAppNotificationAndroid",
            "msEdgeMenuDeleteDataOnboard",
            "msEdgeMobileDefaultBrowserPromoOnStartup",
            "msEdgeMobileNTPCardDefaultBrowserEnabled",
            "msEdgeMobileNTPCardEnabled",
            "msEdgeMobileWhatsNew",
            "msEdgeNewTabPageTriggerOnAndroid",
            "msEdgeNTPImpressionTriggerMobile",

            // Copilot, Bing Chat, AI composer and contextual upsell surfaces.
            "msEdgeCopilotHalfScreen",
            "msEdgeCopilotMultiTabsV2",
            "msEdgeCopilotPDFContextual",
            "msEdgeCopilotWidget",
            "msEdgeHalfScreenPageSummary",
            "msEdgeMobileBusinessCopilot",
            "msEdgeMobileCEPSettings",
            "msEdgeMobileCEPUpsell",
            "msEdgeMobileContextualMenuAiChat",
            "msEdgeMobileCopilotContextualNudgeForTablet",
            "msEdgeMobileCopilotContextualUpsell",
            "msEdgeMobileCopilotContextualUpsellPersistent",
            "msEdgeMobileCopilotContextualUpsellV2",
            "msEdgeMobileCopilotMode",
            "msEdgeMobileCopilotNonContextualSuggestionChips",
            "msEdgeMobileCopilotNudgeQuality",
            "msEdgeMobileCopilotQueryFormulationForMSA",
            "msEdgeMobileCopilotSerpQueryAutofill",
            "msEdgeMobileCopilotSerpQueryAutofillOnTablet",
            "msEdgeMobileCopilotUsedInPast14DaysTrigger",
            "msEdgeMobileOmniboxAutoSuggestionQFTrigger",
            "msEdgeMobileOmniboxChatAsDefaultIfPossible",
            "msEdgeMobileOmniboxChatIntentDetection",
            "msEdgeMobileOmniboxNudgeSerpExceptBing",
            "msEdgeMobileOmniboxUnifiedComposer",
            "msEdgeMobileOmniboxUnifiedComposerAttachments",
            "msEdgeMobileOmniboxUnifiedComposerTablet",
            "msEdgeNotificationCopilotNews",
            "msEdgeVideoSummarizationV2",

            // Feeds, news and promotional notifications.
            "msEdgeAndroidThinWebViewMigration",
            "msEdgeFeedClientRedirectionMobile",
            "msEdgeFeedImpressionTriggerMobile",
            "msEdgeFeedSSRMobileForNonSigninUser",

            // Rewards, push messaging, crash reporting and continuity surfaces.
            "msEdgeGCMBackgroundTaskEnabled",
            "msEdgeMobileHmsPush",
            "msEdgeMobileOppoPush",
            "msEdgeMobileSentryBackgroundInit",
            "msEdgeMobileVivoPush",
            "msEdgeMobileXiaoMiPush",
            "msEdgeResumeToNTPAndroid",
            "msEdgeSendTabToSelf",
            "msEdgeSharedLinks",
            "msEdgeSharedLinksOverflowMenu",
            "msEdgeSignInButtonTrigger",
            "msEdgeSignInPageTrigger",
            "msEdgeStartAnrMonitor",
            "msEdgeSupportMultiplePushOriginTrigger",
            "msEdgeSyncSettingsPageTrigger"
    );

    /**
     * Kill switches whose feature is disabled by returning {@code true}.
     *
     * <p>Kill-switch flags invert the usual meaning: {@code false} keeps the feature on,
     * so these must be forced to {@code true} to actually turn the feature off.</p>
     */
    private static final Set<String> FLAGS_FORCED_TRUE = unmodifiableSet(
            "EdgeOmniboxFuseboxConvergenceKillSwitch",
            "msEdgeCopilotConvergenceKillSwitch",
            "msEdgeMobileRewardsReferralKillSwitch",
            "msEdgeMobileSpringFestivalNTPBannerKillSwitch"
    );

    /**
     * Lower-case name fragments used to catch new or renamed Edge promotional/AI flags.
     *
     * <p>Only clearly promotional/tracking feature families are listed. Performance and
     * functional flags (async native library loading, frozen-frame handling, memory
     * detection, Fast NTP, PDF, autofill, passkeys, themes, downloads, tabs, etc.) are
     * deliberately excluded.</p>
     */
    private static final String[] FLAG_FALSE_FRAGMENTS = {
            "copilot",
            "bingchat",
            "aichat",
            "omniboxchat",
            "unifiedcomposer",
            "contextualupsell",
            "contextualnudge",
            "upsell",
            "cepu",
            "cepupsell",
            "cepsettings",
            "feedclientredirection",
            "feedimpressiontrigger",
            "feedssr",
            "thinwebviewmigration",
            "ntpcard",
            "ntpimpressiontrigger",
            "defaultbrowserpromo",
            "notificationcopilot",
            "inappnotification",
            "rewards",
            "wallet",
            "springfestivalntpbanner",
            "signinbutton",
            "signinpage",
            "syncsettingspagetrigger",
            "whatsnew",
            "tipsnotification",
            "contextualtaskssidepanel",
            "crossdevicetabpane",
            "appratingprompt",
            "sharedlink",
            "sendtabtoself",
            "continuity"
    };

    private static final Set<String> PREF_FORCED_TRUE = unmodifiableSet(
            "enable_do_not_track",
            "global_privacy_control",
            "universal_optout.enabled",
            "enhanced_tracking_prevention.enabled",
            "ad_blocking.enabled",
            "android.typosquatting.enabled",
            "android.smartscreen.enabled"
    );

    private static final Set<String> PREF_FORCED_FALSE = unmodifiableSet(
            "ad_blocking.acceptable_ads.enabled",
            "user_experience_metrics.personalization_data_consent_enabled",
            "edge.continuity.resume_enabled"
    );

    private static final String ETP_USER_PREF = "enhanced_tracking_prevention.user_pref";
    /** Strict tracking prevention mode in Edge's ETP preference scale (1 basic, 2 balanced, 3 strict). */
    private static final int ETP_STRICT = 3;

    private EdgePolicy() {
    }

    private static Set<String> unmodifiableSet(String... values) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(values)));
    }

    /**
     * Resolves the effective value of an Edge feature flag.
     *
     * @param name           flag name (the value passed to Edge's flag evaluator)
     * @param compiledDefault default value compiled into the flag evaluator
     * @return {@code -1} when the flag is not managed by the policy, {@code 0} to force
     * the flag off, or {@code 1} to force it on
     */
    public static int resolveFlag(String name, boolean compiledDefault) {
        if (name == null || name.isEmpty()) {
            return UNMANAGED;
        }

        // Edge's flags all use the msEdge... / Edge... naming families. Ignore unrelated
        // Chromium flags that happen to share the same evaluator class.
        if (!name.startsWith("msEdge") && !name.startsWith("Edge") && !name.startsWith("Android")) {
            return UNMANAGED;
        }

        if (FLAGS_FORCED_TRUE.contains(name)) {
            return FORCE_TRUE;
        }
        if (FLAGS_FORCED_FALSE.contains(name)) {
            return FORCE_FALSE;
        }

        String lower = name.toLowerCase(Locale.ROOT);
        for (String fragment : FLAG_FALSE_FRAGMENTS) {
            if (lower.contains(fragment)) {
                return FORCE_FALSE;
            }
        }

        return UNMANAGED;
    }

    /**
     * Resolves a boolean preference value for Java callers of {@code PrefService}.
     *
     * @return {@code -1} when unmanaged, {@code 0} for false, {@code 1} for true
     */
    public static int privacyBool(String key) {
        if (key == null) {
            return UNMANAGED;
        }
        if (PREF_FORCED_TRUE.contains(key)) {
            return FORCE_TRUE;
        }
        if (PREF_FORCED_FALSE.contains(key)) {
            return FORCE_FALSE;
        }
        return UNMANAGED;
    }

    /**
     * Resolves a boolean preference value being written through {@code PrefService}.
     *
     * <p>Managed privacy preferences are locked to their privacy-friendly value so the
     * browser's own UI or remote configuration cannot silently turn them back off.</p>
     */
    public static boolean privacyWrite(String key, boolean value) {
        int resolved = privacyBool(key);
        if (resolved == FORCE_FALSE) {
            return false;
        }
        if (resolved == FORCE_TRUE) {
            return true;
        }
        return value;
    }

    /**
     * Resolves an integer preference read. Only the tracking-prevention mode is managed.
     *
     * @return {@code -1} when unmanaged, otherwise the forced integer value
     */
    public static int privacyInt(String key) {
        if (ETP_USER_PREF.equals(key)) {
            return ETP_STRICT;
        }
        return UNMANAGED;
    }

    /**
     * Resolves an integer preference write. Only the tracking-prevention mode is managed.
     */
    public static int privacyIntWrite(String key, int value) {
        if (ETP_USER_PREF.equals(key)) {
            return ETP_STRICT;
        }
        return value;
    }

    // ---------------------------------------------------------------------
    // Opt-in bloat removal helpers. Each helper is only called from the
    // bytecode hook installed by its matching opt-in patch, so leaving the
    // patch unselected keeps these surfaces untouched.
    // ---------------------------------------------------------------------

    private static boolean inSet(Set<String> set, String key) {
        return key != null && set.contains(key);
    }

    private static final Set<String> NTP_CARDS_HIDDEN_PREFERENCES = unmodifiableSet(
            "weather",
            "weather_widget",
            "ntp_weather",
            "news",
            "news_feed",
            "feed",
            "ntp_cards",
            "ntp_card",
            "msn_news",
            "news_feed_toggle",
            "news_feed_category",
            "news_source_perf",
            "news_interest_perf",
            "news_feed_footer",
            "weather_widget_toggle",
            "weather_gps_detection_toggle",
            "temperature_pref",
            "region_and_language",
            "ntp_news_srouce_pref",
            "content_service_category",
            "weather_widget_toggle_category"
    );

    private static final Set<String> PASSWORD_HIDDEN_PREFERENCES = unmodifiableSet(
            "passwords",
            "password_leak_detection",
            "autofill_and_passwords_gpm",
            "password_manager_link_out",
            "save_passwords",
            "password_saving",
            "password_import",
            "import_passwords",
            "password_generation",
            "password_manager",
            "address_and_more",
            "autofill_and_passwords",
            "autofill_and_passwords_addresses",
            "autofill_and_passwords_identity_docs",
            "autofill_and_passwords_travel",
            "autofill_and_passwords_personal_context",
            "autofill_and_passwords_settings",
            "autofill_and_passwords_signin_promo",
            "autofill_service_provider_category",
            "autofill_third_party_filling",
            "autofill_ai_category",
            "autofill_ai_switch",
            "autofill_ai_authentication_switch",
            "autofill_personal_context_switch",
            "autofill_personal_context_manage_connected_apps",
            "personal_context_notice_preference",
            "password_sso_switch",
            "password_sso_switch_managed",
            "password_sso_switch_text",
            "leaked_passwords",
            "reused_passwords",
            "passwords_account",
            "passwords_local",
            "passwords_unified",
            "sync_autofills",
            "sync_passwords",
            "sms_autofill",
            "sms_autofill_divider",
            "account_section_passwords_toggle",
            "account_section_addresses_toggle",
            "saved_info",
            "clear_passwords_checkbox",
            "clear_form_data_checkbox"
    );

    private static final Set<String> COPILOT_HIDDEN_PREFERENCES = unmodifiableSet(
            "ai_innovations",
            "copilot_mode",
            "copilot_settings",
            "copilot_switch_divider",
            "copilot_in_edge_section",
            "edge_sydchat_copilot_mode_switch",
            "edge_copilot_page_context_switch",
            "edge_copilot_video_summary_switch",
            "edge_copilot_voice_search_switch",
            "unified_composer",
            "unified_composer_chat_routing",
            "contextual_upsell",
            "cep_section",
            "cep_toggle",
            "commercial_copilot",
            "commercial_copilot_mode",
            "commercial_copilot.page_context",
            "commercial_copilot.video_transcript",
            "commercial_copilot.nudge_switch",
            "edge_commercial_copilot_mode_switch",
            "edge_commercial_copilot_ntp_card_switch",
            "edge_copilot_journeys_switch",
            "edge_copilot_journeys_footer",
            "edge_copilot_mode_switch",
            "new_bing_discover",
            "new_bing_discover_divider",
            "search_ai_mode_connected_apps"
    );

    private static final Set<String> WALLET_HIDDEN_PREFERENCES = unmodifiableSet(
            "payment_info",
            "price_tracking_annotations",
            "price_notifications_section",
            "price_notifications_description",
            "autofill_and_passwords_payments",
            "autofill_and_passwords_shopping",
            "sync_payments",
            "sync_wallet",
            "can_make_payment",
            "card_benefits",
            "shopping",
            "account_section_payments_toggle",
            "saved_info",
            "mobile_notifications_text",
            "send_email_switch"
    );

    private static final Set<String> REWARDS_HIDDEN_PREFERENCES = unmodifiableSet(
            "rewards",
            "rewards_referral",
            "rewards_settings",
            "rewards_referral_kill_switch",
            "microsoft_rewards"
    );

    private static final Set<String> SHARED_LINKS_HIDDEN_PREFERENCES = unmodifiableSet(
            "shared_links",
            "shared_links_overflow",
            "read_aloud",
            "read_aloud_settings",
            "read_aloud_voice",
            "read_aloud_language",
            "read_aloud_switch",
            "read_aloud_speed_setter",
            "readaloud",
            "sharedlink",
            "language_selector",
            "voice_selector",
            "user_category_speed",
            "user_category_choose_language",
            "user_category_choose_voice",
            "personality"
    );

    private static final Set<String> NTP_CARDS_DISABLED_PREFS = unmodifiableSet(
            "ntp.show_cards",
            "ntp_snippets.list_visible",
            "ntp_snippets_by_dse.enable"
    );

    private static final Set<String> PASSWORD_DISABLED_PREFS = unmodifiableSet(
            "credentials_enable_service",
            "profile.password_manager_enabled",
            "profile.password_manager_leak_detection"
    );

    private static final Set<String> COPILOT_DISABLED_PREFS = unmodifiableSet(
            "edge_copilot_enabled",
            "edge_copilot_new_tab_page_enabled_aad"
    );

    private static final Set<String> WALLET_DISABLED_PREFS = unmodifiableSet(
            "facilitated_payments.ewallet",
            "facilitated_payments.pix",
            "payments.can_make_payment_enabled",
            "autofill.credit_card_enabled",
            "autofill.mspay_credit_card_enabled",
            "autofill.payment_card_benefits",
            "autofill.payment_cvc_storage",
            "price_tracking.email_notifications_enabled",
            "shopping_price_drop_alerts_default"
    );

    private static final Set<String> SHARED_LINKS_DISABLED_PREFS = unmodifiableSet(
            "readaloud.listen_to_this_page_enabled"
    );

    private static final Set<String> SHARED_LINKS_FORCED_TRUE_PREFS = unmodifiableSet(
            "Edge.ReadAloud.Disabled",
            "Edge.ReadAloud.DisabledInSPM"
    );

    private static final Set<String> ACCOUNT_HIDDEN_PREFERENCES = unmodifiableSet(
            "sign_in",
            "account_switcher",
            "account_adder",
            "account_adder_blue",
            "manage_account",
            "sign_out_and_turn_off_sync",
            "delete_account",
            "verify_account",
            "user_category",
            "account_settings_category",
            "profile_switch",
            "notify_child_under_protect_msa",
            "sync_settings",
            "sync_switch"
    );

    private static final Set<String> BLOCKED_PROMO_POPUP_CLASSES = unmodifiableSet(
            // Obfuscated classes live in the root package, so Class.getName() has no prefix.
            // Edge rewards/widget campaign bottom sheets (DeweyBottomSheet subclasses).
            "nqa",
            "iu6",
            "y9s",
            // Personalization data-consent upsell dialog.
            "glb",
            // Cross-app upsell modal dialog.
            "i38",
            // Forced sign-in / out-of-box sign-in sheet.
            "kfb",
            // Commercial Copilot consent sheets and Copilot opt-in/tips sheets.
            "aa6",
            "la6",
            "ro7",
            "hr7",
            // Bottom omnibox opt-in upsell.
            "vpa",
            // Sync resync/reset prompts and feedback prompt.
            "qmb",
            "wwb",
            "jlq",
            // First-run card roaming upsell.
            "p4x",
            // Microsoft Autofill upsell popup and landing bottom sheet.
            "org.chromium.chrome.browser.edge_passwords.autofill_provider.ui.EdgeAutofillUpsellPopUp",
            "org.chromium.chrome.browser.edge_passwords.autofill_provider.ui.AutofillLandingPageBottomSheet"
    );

    /** Hide Microsoft account/sign-in entries when the accounts patch is selected. */
    public static boolean hideAccountPreference(String key) {
        return inSet(ACCOUNT_HIDDEN_PREFERENCES, key);
    }

    /** Identifies Edge promotional bottom sheets blocked by the popups patch. */
    public static boolean isBlockedPromoPopup(String className) {
        return inSet(BLOCKED_PROMO_POPUP_CLASSES, className);
    }

    /** Hide Microsoft Rewards entries when the Rewards/news patch is selected. */
    public static boolean hideRewardsPreference(String key) {
        return inSet(REWARDS_HIDDEN_PREFERENCES, key);
    }

    /** Hide NTP weather/card/news entries when the NTP bloat patch is selected. */
    public static boolean hideNtpCardsPreference(String key) {
        return inSet(NTP_CARDS_HIDDEN_PREFERENCES, key);
    }

    /** Hide password-manager entries when the Password Manager patch is selected. */
    public static boolean hidePasswordManagerPreference(String key) {
        return inSet(PASSWORD_HIDDEN_PREFERENCES, key);
    }

    /** Hide Copilot/AI entries when the Copilot/AI patch is selected. */
    public static boolean hideCopilotPreference(String key) {
        return inSet(COPILOT_HIDDEN_PREFERENCES, key);
    }

    /** Hide wallet/shopping/campaign entries when the Wallet patch is selected. */
    public static boolean hideWalletShoppingPreference(String key) {
        return inSet(WALLET_HIDDEN_PREFERENCES, key);
    }

    /** Hide shared-links/read-aloud entries when that patch is selected. */
    public static boolean hideSharedLinksPreference(String key) {
        return inSet(SHARED_LINKS_HIDDEN_PREFERENCES, key);
    }

    public static int ntpBool(String key) {
        return inSet(NTP_CARDS_DISABLED_PREFS, key) ? FORCE_FALSE : UNMANAGED;
    }

    public static boolean ntpWrite(String key, boolean value) {
        return inSet(NTP_CARDS_DISABLED_PREFS, key) ? false : value;
    }

    public static int sharedLinksBool(String key) {
        if (inSet(SHARED_LINKS_FORCED_TRUE_PREFS, key)) {
            return FORCE_TRUE;
        }
        return inSet(SHARED_LINKS_DISABLED_PREFS, key) ? FORCE_FALSE : UNMANAGED;
    }

    public static boolean sharedLinksWrite(String key, boolean value) {
        if (inSet(SHARED_LINKS_FORCED_TRUE_PREFS, key)) {
            return true;
        }
        if (inSet(SHARED_LINKS_DISABLED_PREFS, key)) {
            return false;
        }
        return value;
    }

    public static int passwordBool(String key) {
        return inSet(PASSWORD_DISABLED_PREFS, key) ? FORCE_FALSE : UNMANAGED;
    }

    public static boolean passwordWrite(String key, boolean value) {
        return inSet(PASSWORD_DISABLED_PREFS, key) ? false : value;
    }

    public static int copilotBool(String key) {
        return inSet(COPILOT_DISABLED_PREFS, key) ? FORCE_FALSE : UNMANAGED;
    }

    public static boolean copilotWrite(String key, boolean value) {
        return inSet(COPILOT_DISABLED_PREFS, key) ? false : value;
    }

    public static int walletBool(String key) {
        return inSet(WALLET_DISABLED_PREFS, key) ? FORCE_FALSE : UNMANAGED;
    }

    public static boolean walletWrite(String key, boolean value) {
        return inSet(WALLET_DISABLED_PREFS, key) ? false : value;
    }
}
