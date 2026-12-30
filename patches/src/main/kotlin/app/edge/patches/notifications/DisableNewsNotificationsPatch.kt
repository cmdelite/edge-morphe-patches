package app.edge.patches.notifications

import app.edge.patches.shared.Constants
import app.edge.patches.shared.disableManifestComponents
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import java.util.logging.Logger

private const val BING_NOTIFICATION_SERVICE_CLASS =
    "Lorg/chromium/chrome/browser/edge_bing_notification/BingNotificationService;"
private const val BING_NOTIFICATION_RECEIVER_CLASS =
    "Lorg/chromium/chrome/browser/edge_bing_notification/BingNotificationReceiver;"
private const val NEWS_WIDGET_PROVIDER_CLASS =
    "Lorg/chromium/chrome/browser/edge_newswidget/NewsWidgetProvider;"
private const val NEWS_WIDGET_PROXY_CLASS =
    "Lorg/chromium/chrome/browser/edge_newswidget/NewsWidgetProxy;"
private const val TOP_SITES_WIDGET_PROVIDER_CLASS =
    "Lorg/chromium/chrome/browser/edge_topsiteswidget/TopSitesWidgetProvider;"
private const val TOP_SITES_WIDGET_PROXY_CLASS =
    "Lorg/chromium/chrome/browser/edge_topsiteswidget/TopSitesWidgetProxy;"
private const val WALLET_NOTIFICATION_MANAGER_CLASS =
    "Lorg/chromium/chrome/browser/edge_wallet_notification/EdgeWalletNotificationManager;"

private val logger = Logger.getLogger("DisableNewsNotificationsPatch")

private val newsNotificationComponents = resourcePatch {
    execute {
        val disabled = disableManifestComponents(
            listOf(
                "Lorg/chromium/chrome/browser/edge_bing_notification/BingNotificationReceiver;",
                "Lorg/chromium/chrome/browser/edge_bing_notification/NotificationIntentDispatcherActivity;",
                "Lorg/chromium/chrome/browser/edge_newswidget/NewsWidgetProvider;",
                "Lorg/chromium/chrome/browser/edge_newswidget/NewsWidgetProxy;",
                "Lorg/chromium/chrome/browser/edge_topsiteswidget/TopSitesWidgetProvider;",
                "Lorg/chromium/chrome/browser/edge_topsiteswidget/TopSitesWidgetProxy;",
            )
        )
        logger.info("Disabled news/notification manifest components: ${disabled.joinToString()}")
    }
}

private fun MutableClass.shortCircuitMethod(name: String, returnType: String = "V"): Boolean {
    val method: MutableMethod = methods.firstOrNull {
        it.name == name && it.returnType == returnType && it.implementation != null
    } ?: return false

    if (returnType == "V") {
        method.returnEarly()
    } else if (returnType == "Z") {
        method.returnEarly(false)
    } else {
        return false
    }
    return true
}

@Suppress("unused")
val disableNewsNotificationsPatch = bytecodePatch(
    name = "Disable news notifications and widgets",
    description = "Stops Bing news/weather push notifications, news and top-sites home-screen " +
        "widgets, and Edge Wallet notification updates. Push registration is completed " +
        "with an empty token so Chromium's JNI callback lifetime checks stay satisfied.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    dependsOn(newsNotificationComponents)

    execute {
        var servicePatched = false
        var receiverPatched = false
        var widgetPatched = 0
        var walletPatched = false

        mutableClassDefByOrNull(BING_NOTIFICATION_SERVICE_CLASS)?.let { serviceClass ->
            serviceClass.methods.forEach { method ->
                if (method.implementation == null) return@forEach

                when (method.name) {
                    "requestDeviceToken" -> {
                        if (method.returnType == "V" && method.parameterTypes.size == 1) {
                            // Chromium's JniOnceCallback enforces LifetimeAssert cleanup.
                            // Returning without invoking the callback leaves the native
                            // side waiting and can crash in debug builds, so hand back
                            // an empty token through the Callback interface.
                            method.addInstructions(
                                0,
                                """
                                    if-eqz p0, :skip_callback
                                    const-string t0, ""
                                    invoke-interface {p0, t0}, Lorg/chromium/base/Callback;->onResult(Ljava/lang/Object;)V
                                    :skip_callback
                                    return-void
                                """.trimIndent(),
                            )
                            servicePatched = true
                            logger.info("Short-circuited BingNotificationService.requestDeviceToken() with an empty token")
                        }
                    }

                    "onMessageReceived" -> {
                        if (method.returnType == "V") {
                            method.returnEarly()
                            servicePatched = true
                        }
                    }

                    "isNotificationWeatherAllowedInEdge",
                    "currentSignInAADAccountSupportNotification",
                    "isXiaomiPushEnabled" -> {
                        if (method.returnType == "Z") {
                            method.returnEarly(false)
                            servicePatched = true
                        }
                    }

                    "onAccountInfoUpdated",
                    "destroy" -> {
                        if (method.returnType == "V") {
                            method.returnEarly()
                            servicePatched = true
                        }
                    }
                }
            }
        }

        mutableClassDefByOrNull(BING_NOTIFICATION_RECEIVER_CLASS)?.let { receiverClass ->
            receiverPatched = receiverClass.shortCircuitMethod("onMAMReceive")
        }

        val optionalTargets = listOf(
            NEWS_WIDGET_PROVIDER_CLASS to listOf("onEnabled", "onReceive", "onAppWidgetOptionsChanged", "onDeleted"),
            NEWS_WIDGET_PROXY_CLASS to listOf("onMAMCreate"),
            TOP_SITES_WIDGET_PROVIDER_CLASS to listOf("onEnabled", "onReceive", "onDeleted"),
            TOP_SITES_WIDGET_PROXY_CLASS to listOf("onMAMCreate"),
        )

        for ((descriptor, methodNames) in optionalTargets) {
            val clazz = mutableClassDefByOrNull(descriptor) ?: continue
            for (name in methodNames) {
                if (clazz.shortCircuitMethod(name)) {
                    widgetPatched++
                }
            }
        }

        mutableClassDefByOrNull(WALLET_NOTIFICATION_MANAGER_CLASS)?.let { wallet ->
            val c = wallet.shortCircuitMethod("c")
            val onChanged = wallet.shortCircuitMethod("onNotificationDataChanged")
            walletPatched = c || onChanged
            if (walletPatched) {
                logger.info("Short-circuited EdgeWalletNotificationManager notification updates")
            }
        }

        if (!servicePatched && !receiverPatched) {
            throw PatchException("BingNotificationService/Receiver not found — notification implementation may have changed")
        }

        logger.info(
            "Disabled notification surfaces: service=$servicePatched, receiver=$receiverPatched, " +
                "widgetMethods=$widgetPatched, wallet=$walletPatched",
        )
    }
}
