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
}
