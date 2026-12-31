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

private const val SHARED_LINKS_UTILS =
    "Lorg/chromium/chrome/browser/edge_shared_links/utils/EdgeSharedLinksUtils;"
private const val READ_ALOUD_BRIDGE =
    "Lorg/chromium/chrome/browser/edge_read_aloud/EdgeReadAloudBridge;"
private const val READ_ALOUD_SERVICE =
    "Lorg/chromium/chrome/browser/edge_read_aloud/service/ReadAloudService;"

private val logger = Logger.getLogger("DisableSharedLinksAndReadAloudPatch")

private val sharedLinksComponents = resourcePatch {
    execute {
        val disabled = disableManifestComponents(
            listOf(
                "Lorg/chromium/chrome/browser/edge_shared_links/SharedLinksActivity;",
                "Lorg/chromium/chrome/browser/edge_read_aloud/service/ReadAloudService;",
            )
        )
        logger.info("Disabled shared-links/read-aloud manifest components: ${disabled.joinToString()}")
    }
}

@Suppress("unused")
val disableSharedLinksAndReadAloudPatch = bytecodePatch(
    name = "Hide Shared Links and Read Aloud",
    description = "Turns off Edge's shared links feature and the Read Aloud voice reader, " +
        "and hides their settings entries. Shared links and text-to-speech reading inside " +
        "Edge will not work.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    dependsOn(sharedLinksComponents)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val sharedLinks = requireClass(SHARED_LINKS_UTILS)
        sharedLinks.requireMethod("isSharedLinksFeatureEnable", "Z").returnEarly(false)
        sharedLinks.requireMethod("b", "V").returnEarly()

        val readAloud = requireClass(READ_ALOUD_BRIDGE)
        readAloud.requireMethod("b", "Z").returnEarly(false)
        readAloud.requireMethod("settingsStateChanged", "V").returnEarly()
        readAloud.requireMethod("uiStateChanged", "V").returnEarly()

        requireClass(READ_ALOUD_SERVICE)
            .requireMethod(
                "onStartCommand",
                "I",
                listOf("Landroid/content/Intent;", "I", "I"),
            )
            .returnEarly(2) // START_NOT_STICKY

        hookPreferenceVisibility("hideSharedLinksPreference", "shared_links")
        hookPrefBooleanRead("sharedLinksBool", "shared_links")
        hookPrefBooleanWrite("sharedLinksWrite")

        logger.info("Disabled shared links/Read Aloud feature gates, bridge, service and preferences")
    }
}
