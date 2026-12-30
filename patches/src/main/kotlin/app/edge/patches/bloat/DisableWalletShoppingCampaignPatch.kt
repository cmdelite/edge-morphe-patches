package app.edge.patches.bloat

import app.edge.patches.shared.Constants
import app.edge.patches.shared.disableManifestComponents
import app.edge.patches.shared.hookPrefBooleanRead
import app.edge.patches.shared.hookPrefBooleanWrite
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireClass
import app.edge.patches.shared.requireMethod
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import java.util.logging.Logger

private const val WIDGET_PIN_RECEIVER =
    "Lorg/chromium/chrome/browser/edge_campaign/EdgeWidgetPinResultReceiver;"
private const val PRICE_TRACKING_BRIDGE =
    "Lorg/chromium/chrome/browser/price_tracking/PriceTrackingNotificationBridge;"
private const val WALLET_NOTIFICATION_MANAGER =
    "Lorg/chromium/chrome/browser/edge_wallet_notification/EdgeWalletNotificationManager;"

private val logger = Logger.getLogger("DisableWalletShoppingCampaignPatch")

private val walletShoppingComponents = resourcePatch {
    execute {
        val disabled = disableManifestComponents(
            listOf(
                "Lorg/chromium/chrome/browser/edge_campaign/EdgeWidgetPinResultReceiver;",
                "Lorg/chromium/chrome/browser/price_tracking/PriceDropNotificationManagerImpl\$TrampolineActivity;",
                "Lorg/chromium/chrome/browser/price_tracking/PriceDropNotificationManagerImpl\$DismissNotificationChromeActivity;",
            )
        )
        logger.info("Disabled wallet/shopping/campaign manifest components: ${disabled.joinToString()}")
    }
}

@Suppress("unused")
val disableWalletShoppingCampaignPatch = bytecodePatch(
    name = "Disable Wallet, shopping and campaigns",
    description = "Aggressively removes Edge Wallet, shopping price-tracking and campaign " +
        "surfaces: stubs the widget-pin campaign receiver, wallet notification manager and " +
        "price-drop notification bridge, hides related settings entries, locks payment/card " +
        "and price-tracking preferences off through PrefService, and disables price-drop " +
        "activities and the campaign receiver in the manifest.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    dependsOn(walletShoppingComponents)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        requireClass(WIDGET_PIN_RECEIVER)
            .requireMethod("onMAMReceive", "V", listOf("Landroid/content/Context;", "Landroid/content/Intent;"))
            .returnEarly()

        requireClass(PRICE_TRACKING_BRIDGE)
            .requireMethod("showNotification", "V", listOf("[B"))
            .returnEarly()

        val wallet = requireClass(WALLET_NOTIFICATION_MANAGER)
        wallet.requireMethod("c", "V").returnEarly()
        wallet.requireMethod("onNotificationDataChanged", "V").returnEarly()

        hookPreferenceVisibility("hideWalletShoppingPreference", "wallet_shopping")
        hookPrefBooleanRead("walletBool", "wallet_shopping")
        hookPrefBooleanWrite("walletWrite")

        logger.info("Disabled Wallet/shopping/campaign receivers, notifications and preferences")
    }
}
