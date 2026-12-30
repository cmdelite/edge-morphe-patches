package app.edge.patches.rewards

import app.edge.patches.shared.Constants
import app.edge.patches.shared.hideViewAtStart
import app.edge.patches.shared.hideViewAtTail
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import java.util.logging.Logger

private val logger = Logger.getLogger("DisableRewardsAndNewsPatch")

private const val REWARDS_REFERRAL_FRAGMENT =
    "Lorg/chromium/chrome/browser/edge_rewards/referral/RewardsReferralFragment;"
private const val EDGE_NEWS_FEED_WEBVIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/news_feed/EdgeNewsFeedWebView;"
private const val EDGE_NEWS_FEED_THIN_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/news_feed/EdgeNtpFeedThinView;"
private const val EDGE_NEWS_FEED_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/news_feed/EdgeNtpFeedView;"
private const val NEWS_AND_MORE_TIP_BUTTON =
    "Lorg/chromium/chrome/browser/edge_ntp/revamp/NewsAndMoreTipButton;"
private const val NT_CARD_CAROUSEL_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/ntp_card/ui/NtpCardCarouselView;"
private const val NEW_TAB_PAGE_V2_LAYOUT =
    "Lorg/chromium/chrome/browser/edge_ntp/v2/NewTabPageV2Layout;"

@Suppress("unused")
val disableRewardsAndNewsPatch = bytecodePatch(
    name = "Disable Rewards and MSN news feed",
    description = "Prevents the Microsoft Rewards referral page from being opened, blocks the " +
        "MSN news feed WebView and thin/normal feed views from loading or showing content " +
        "on the New Tab Page, hides the \u201cNews and more\u201d tip button, and hides the " +
        "personalized NTP card carousel.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        var rewardsPatched = 0
        var newsPatched = false
        var feedSuppressed = 0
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

        mutableClassDefByOrNull(EDGE_NEWS_FEED_THIN_VIEW)?.let { thinClass ->
            // void e(String, boolean, boolean): thin feed loader.
            thinClass.methods.firstOrNull { method ->
                method.name == "e" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } ==
                    listOf("Ljava/lang/String;", "Z", "Z") &&
                    method.implementation != null
            }?.let { method ->
                method.returnEarly()
                feedSuppressed++
                logger.info("Blocked EdgeNtpFeedThinView feed loads")
            }

            // onAttachedToWindow(): hide the thin feed view.
            thinClass.methods.firstOrNull {
                it.name == "onAttachedToWindow" && it.returnType == "V" && it.implementation != null
            }?.let { method ->
                method.hideViewAtStart()
                feedSuppressed++
                logger.info("Hidden EdgeNtpFeedThinView")
            }
        }

        mutableClassDefByOrNull(EDGE_NEWS_FEED_VIEW)?.let { feedViewClass ->
            // void g(String, boolean): normal feed loader.
            feedViewClass.methods.firstOrNull { method ->
                method.name == "g" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Ljava/lang/String;", "Z") &&
                    method.implementation != null
            }?.let { method ->
                method.returnEarly()
                feedSuppressed++
                logger.info("Blocked EdgeNtpFeedView feed loads")
            }

            // onFinishInflate(): hide the normal feed view.
            feedViewClass.methods.firstOrNull {
                it.name == "onFinishInflate" && it.returnType == "V" && it.implementation != null
            }?.let { method ->
                // This method reuses p0 as a scratch register before returning, so hide
                // the root view at entry while p0 still points at EdgeNtpFeedView.
                method.hideViewAtStart()
                feedSuppressed++
                logger.info("Hidden EdgeNtpFeedView")
            }
        }

        mutableClassDefByOrNull(NEWS_AND_MORE_TIP_BUTTON)?.let { tipClass ->
            // (Context): hide the "News and more" tip button when constructed.
            tipClass.methods.firstOrNull { method ->
                method.name == "<init>" &&
                    method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/content/Context;") &&
                    method.implementation != null
            }?.let { method ->
                method.hideViewAtTail()
                feedSuppressed++
                logger.info("Hidden NewsAndMoreTipButton")
            }
        }

        mutableClassDefByOrNull(NEW_TAB_PAGE_V2_LAYOUT)?.let { layoutClass ->
            // The "News and more" tip TextView (field m) sits outside EdgeNtpFeedView,
            // so hiding the feed alone leaves the tip visible at the bottom of the NTP.
            val finishInflate = layoutClass.requireMethod("onFinishInflate", "V")
            val tipAssignment = finishInflate.implementation?.instructions?.indexOfFirst { instruction ->
                instruction.opcode == Opcode.IPUT_OBJECT &&
                    (instruction as? ReferenceInstruction)?.reference.let { reference ->
                        reference is FieldReference &&
                            reference.definingClass == NEW_TAB_PAGE_V2_LAYOUT &&
                            reference.name == "m"
                    }
            } ?: -1
            if (tipAssignment < 0) {
                throw PatchException("Could not locate news_and_more_tip assignment in NewTabPageV2Layout")
            }
            finishInflate.addInstructions(
                tipAssignment + 1,
                """
                    iget-object t0, p0, $NEW_TAB_PAGE_V2_LAYOUT->m:Landroid/widget/TextView;
                    const/16 t1, 8
                    invoke-virtual {t0, t1}, Landroid/view/View;->setVisibility(I)V
                """.trimIndent(),
            )
            // C() is the only method that makes the tip visible again while scrolling.
            layoutClass.requireMethod("C", "V").returnEarly()

            // E() sets EdgeNtpFeedView visible on the focused layout and also runs feed
            // styling. Hide the container and skip the method completely.
            val layoutUpdate = layoutClass.requireMethod("E", "V")
            val original = layoutUpdate.implementation?.instructions?.first()
                ?: throw PatchException("NewTabPageV2Layout.E has no implementation")
            layoutUpdate.addInstructionsWithLabels(
                0,
                """
                    iget-object t0, p0, $NEW_TAB_PAGE_V2_LAYOUT->l:Lorg/chromium/chrome/browser/edge_ntp/news_feed/EdgeNtpFeedView;
                    if-eqz t0, :orig_feed_hide
                    const/16 t1, 8
                    invoke-virtual {t0, t1}, Landroid/view/View;->setVisibility(I)V
                    return-void
                """.trimIndent(),
                ExternalLabel("orig_feed_hide", original),
            )
            feedSuppressed++
            logger.info("Hidden NTP news_and_more_tip and EdgeNtpFeedView container")
        }

        mutableClassDefByOrNull(NT_CARD_CAROUSEL_VIEW)?.let { carouselClass ->
            // onAttachedToWindow(): hide the entire card strip after inflation.
            carouselClass.methods.firstOrNull {
                it.name == "onAttachedToWindow" && it.returnType == "V" && it.implementation != null
            }?.let { method ->
                method.hideViewAtStart()
                cardsPatched = true
                logger.info("Hidden NTP card carousel")
            }
        }

        // Hide Microsoft Rewards rows on the Accounts/settings screens, including rows that
        // are visible by default and never receive an explicit setVisible(false) call.
        hookPreferenceVisibility("hideRewardsPreference", "rewards")

        if (rewardsPatched == 0 && !newsPatched && feedSuppressed == 0 && !cardsPatched) {
            logger.warning("No Rewards/news/card targets found in this build - skipping optional surfaces")
        }
    }
}
