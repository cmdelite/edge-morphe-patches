// Ported from weird-aftertaste/quetta-privacy-patches (GPL-3.0-only)
// Upstream: patches/src/main/kotlin/app/quetta/patches/ResourcePatches.kt
// Copyright (C) 2026 weird-aftertaste and contributors
// Modified for Edge Morphe Patches: package metadata and patch description only.

package app.edge.patches.hardening

import app.edge.patches.shared.Constants
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element
import java.util.logging.Logger

private const val QUERY_ALL_PACKAGES = "android.permission.QUERY_ALL_PACKAGES"
private val logger = Logger.getLogger("RemoveQueryAllPackagesPatch")

/**
 * Removes `android.permission.QUERY_ALL_PACKAGES` from the Edge manifest. Edge declares it
 * to enumerate installed apps (sharing, default-browser checks, Intune integration). The
 * patch is opt-in because installed-app detection and some enterprise features may degrade.
 */
@Suppress("unused")
val removeQueryAllPackagesPatch = resourcePatch(
    name = "Hide Installed Apps from Edge",
    description = "Stops Edge from asking Android for permission to see every app installed " +
        "on your device, which improves privacy. Installed-app detection, some sharing " +
        "suggestions and some work or school features may stop working properly.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)

    execute {
        document("AndroidManifest.xml").use { document ->
            val nodes = document.getElementsByTagName("uses-permission")
            val targets = mutableListOf<Element>()
            for (index in 0 until nodes.length) {
                val node = nodes.item(index) as? Element ?: continue
                if (node.getAttribute("android:name") == QUERY_ALL_PACKAGES) targets += node
            }
            if (targets.isEmpty()) {
                throw PatchException("$QUERY_ALL_PACKAGES not declared in AndroidManifest.xml")
            }
            targets.forEach { it.parentNode?.removeChild(it) }
            logger.info("Removed $QUERY_ALL_PACKAGES from AndroidManifest.xml")
        }
    }
}
