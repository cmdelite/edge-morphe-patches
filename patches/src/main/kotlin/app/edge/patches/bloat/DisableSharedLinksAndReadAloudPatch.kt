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
    name = "Disable shared links and Read Aloud",
    description = "Aggressively removes Edge shared links and Read Aloud: disables shared-link " +
        "feature detection and preloads, stubs the Read Aloud bridge and service start, " +
        "hides related settings entries, locks Read Aloud preferences off through " +
        "PrefService, and disables the shared-links activity and Read Aloud service in " +
        "the manifest.",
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
