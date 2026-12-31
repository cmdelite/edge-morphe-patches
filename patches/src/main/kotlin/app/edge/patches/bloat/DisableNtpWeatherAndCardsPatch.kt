package app.edge.patches.bloat

import app.edge.patches.shared.Constants
import app.edge.patches.shared.hideViewAtStart
import app.edge.patches.shared.hookPrefBooleanRead
import app.edge.patches.shared.hookPrefBooleanWrite
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireClass
import app.edge.patches.shared.requireMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import java.util.logging.Logger

private const val EDGE_WEATHER_VIEW =
    "Lorg/chromium/chrome/browser/edge_weather/ntp_widget/EdgeNTPWeatherViewPhone;"
private const val NTP_CARD_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/ntp_card/ui/NtpCardView;"
private const val NTP_CARD_CAROUSEL_VIEW =
    "Lorg/chromium/chrome/browser/edge_ntp/ntp_card/ui/NtpCardCarouselView;"

private val logger = Logger.getLogger("DisableNtpWeatherAndCardsPatch")

@Suppress("unused")
val disableNtpWeatherAndCardsPatch = bytecodePatch(
    name = "Hide New Tab Weather and Cards",
    description = "Hides the weather widget, card strip and snippets on Edge's New Tab page, " +
        "along with their related settings. Other parts of the New Tab page stay available " +
        "unless you also turn them off with another patch.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val weather = requireClass(EDGE_WEATHER_VIEW)
        weather.requireMethod("e", "V").addInstructions(
            0,
            """
                const/16 t0, 8
                invoke-virtual {p0, t0}, Landroid/view/View;->setVisibility(I)V
                return-void
            """.trimIndent(),
        )

        val card = requireClass(NTP_CARD_VIEW)
        // Force every visibility request on NtpCardView to GONE before the original logic.
        card.requireMethod("setVisibility", "V", listOf("I")).addInstructions(0, "const/16 p1, 8")
        card.requireMethod("onAttachedToWindow", "V").hideViewAtStart()
        card.requireMethod("onFinishInflate", "V").hideViewAtStart()

        val carousel = requireClass(NTP_CARD_CAROUSEL_VIEW)
        carousel.requireMethod("onAttachedToWindow", "V").hideViewAtStart()

        hookPreferenceVisibility("hideNtpCardsPreference", "ntp_cards")
        hookPrefBooleanRead("ntpBool", "ntp_cards")
        hookPrefBooleanWrite("ntpWrite")

        logger.info("Disabled NTP weather, NtpCardView and NtpCardCarouselView surfaces")
    }
}
