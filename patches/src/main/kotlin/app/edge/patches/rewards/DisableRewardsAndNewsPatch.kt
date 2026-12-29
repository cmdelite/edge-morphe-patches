package app.edge.patches.rewards

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import java.util.logging.Logger

private val logger = Logger.getLogger("DisableRewardsAndNewsPatch")

private const val REWARDS_REFERRAL_FRAGMENT =
    "Lorg/chromium/chrome/browser/edge_rewards/referral/RewardsReferralFragment;"
private const val EDGE_NEWS_FEED_WEBVIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/news_feed/EdgeNewsFeedWebView;"
private const val NT_CARD_CAROUSEL_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/ntp_card/ui/NtpCardCarouselView;"

@Suppress("unused")
val disableRewardsAndNewsPatch = bytecodePatch(
    name = "Disable Rewards and MSN news feed",
    description = "Prevents the Microsoft Rewards referral page from being opened, blocks the " +
        "MSN news feed WebView from loading content on the New Tab Page, and hides the " +
        "personalized NTP card carousel.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        var rewardsPatched = 0
        var newsPatched = false
        var cardsPatched = false

        mutableClassDefByOrNull(REWARDS_REFERRAL_FRAGMENT)?.let { rewardClass ->
            // static void o1(FragmentActivity, int): opens the referral page.
            rewardClass.methods
                .filter {
                    it.name == "o1" &&
                        it.returnType == "V" &&
                        it.parameterTypes.size == 2 &&
                        it.implementation != null
                }
                .forEach { method ->
                    method.returnEarly()
                    rewardsPatched++
                }

            // boolean shouldShowCompletionNotification(): suppresses the referral completion UI.
            rewardClass.methods.firstOrNull {
                it.name == "shouldShowCompletionNotification" &&
                    it.returnType == "Z" &&
                    it.implementation != null
            }?.let { method ->
                method.returnEarly(false)
                rewardsPatched++
            }

            // void onNotificationTurnOnClicked(): never prompt for push notification permission.
            rewardClass.methods.firstOrNull {
                it.name == "onNotificationTurnOnClicked" &&
                    it.returnType == "V" &&
                    it.implementation != null
            }?.let { method ->
                method.returnEarly()
                rewardsPatched++
            }

            if (rewardsPatched > 0) {
                logger.info("Disabled Microsoft Rewards referral entry points ($rewardsPatched method(s))")
            }
        }

        mutableClassDefByOrNull(EDGE_NEWS_FEED_WEBVIEW)?.let { feedClass ->
            // void e(String, boolean, boolean): starts loading the MSN feed URL.
            feedClass.methods.firstOrNull { method ->
                method.name == "e" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } ==
                    listOf("Ljava/lang/String;", "Z", "Z") &&
                    method.implementation != null
            }?.let { method ->
                method.returnEarly()
                newsPatched = true
                logger.info("Blocked EdgeNewsFeedWebView feed loads")
            }
        }

        mutableClassDefByOrNull(NT_CARD_CAROUSEL_VIEW)?.let { carouselClass ->
            // onAttachedToWindow(): hide the entire card strip after inflation.
            carouselClass.methods.firstOrNull {
                it.name == "onAttachedToWindow" && it.returnType == "V" && it.implementation != null
            }?.let { method ->
                val insertIndex = method.implementation!!.instructions.count() - 1
                if (insertIndex >= 0) {
                    method.addInstructions(
                        insertIndex,
                        """
                            const/16 t0, 8
                            invoke-virtual {p0, t0}, Landroid/view/View;->setVisibility(I)V
                        """.trimIndent(),
                    )
                    cardsPatched = true
                    logger.info("Hidden NTP card carousel")
                }
            }
        }

        if (rewardsPatched == 0 && !newsPatched && !cardsPatched) {
            logger.warning("No Rewards/news/card targets found in this build - skipping optional surfaces")
        }
    }
}
