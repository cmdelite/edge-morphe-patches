// Package-clone logic ported from beepboopmachine/brave-patches (GPL-3.0)
// Upstream: patches/src/main/kotlin/dev/brave/patches/clone/ClonePackageBrandingPatch.kt
// Copyright (C) 2026 beepboopmachine and contributors
// Modified for Edge Morphe Patches:
//  - Uses the DOM resource API available in this project instead of resourceXml().
//  - Normalises relative component names BEFORE rewriting the manifest package, so
//    `.MainActivity` keeps pointing at the original class instead of a nonexistent
//    class under the cloned package.
//  - Rewrites only identifiers that must follow the clone (authorities, custom
//    permissions, task affinities, process names, instrumentation target); component
//    class names stay in the original package, as in Brave's patch.
//  - Optional appLabel (default: leave label untouched).
// The earlier minimal package rewrite was based on quantavil/edge-morphe-patches
// ChangePackageNamePatch.kt (GPL-3.0).

package app.edge.patches.packagename

import app.edge.patches.shared.Constants
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.w3c.dom.Element
import java.util.logging.Logger

private val logger = Logger.getLogger("ChangePackageNamePatch")

private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

private val COMPONENT_TAGS = listOf(
    "application",
    "activity",
    "activity-alias",
    "service",
    "receiver",
    "provider",
    "instrumentation",
)

private val PERMISSION_TAGS = listOf(
    "application",
    "activity",
    "activity-alias",
    "service",
    "receiver",
    "provider",
)

private val PERMISSION_ATTRS = listOf(
    "android:permission",
    "android:readPermission",
    "android:writePermission",
)

private fun Element.elements(tag: String): List<Element> {
    val nodes = getElementsByTagName(tag)
    val result = ArrayList<Element>(nodes.length)
    for (index in 0 until nodes.length) {
        (nodes.item(index) as? Element)?.let { result += it }
    }
    return result
}

private fun Element.replaceInAttribute(attribute: String, oldValue: String, newValue: String): Boolean {
    if (!hasAttribute(attribute)) return false
    val current = getAttribute(attribute)
    // The cloned package starts with the original package (e.g. com.microsoft.emmx ->
    // com.microsoft.emmx.clone), so a second pass would turn .clone.foo into .clone.clone.foo.
    // Skip values that have already been claimed by the new package.
    if (current == newValue ||
        current.startsWith("$newValue.") ||
        current.startsWith("$newValue:")
    ) {
        return false
    }
    if (!current.contains(oldValue)) return false
    setAttribute(attribute, current.replace(oldValue, newValue))
    return true
}

/** Turns `.Foo` / `Foo` into `oldPackage.Foo`, leaving already-qualified names alone. */
private fun Element.qualifyComponentName(attribute: String, oldPackage: String) {
    if (!hasAttribute(attribute)) return
    val name = getAttribute(attribute)
    if (name.isEmpty()) return
    when {
        name.startsWith(".") -> setAttribute(attribute, "$oldPackage$name")
        !name.contains(".") -> setAttribute(attribute, "$oldPackage.$name")
    }
}

@Suppress("unused")
val changePackageNamePatch = resourcePatch(
    name = "Change package name",
    description = "Clones Microsoft Edge under a new package name so it can be installed " +
        "side by side with stock Edge. Rewrites the manifest package, provider " +
        "authorities, custom permissions, task affinities, process names and " +
        "instrumentation targets while keeping component class names in the original " +
        "package. Defaults to <original package>.morphe when no package name is supplied.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    val targetPackageName by stringOption(
        key = "packageName",
        default = null,
        title = "Package name",
        description = "New package name for Microsoft Edge (defaults to <originalPackage>.morphe)",
    )

    val targetAppLabel by stringOption(
        key = "appLabel",
        default = null,
        title = "Application label",
        description = "Optional launcher name for the cloned app (default leaves the Edge label unchanged)",
    )

    execute {
        document("AndroidManifest.xml").use { document ->
            val manifest = document.getElementsByTagName("manifest").item(0) as? Element
                ?: throw PatchException("AndroidManifest.xml has no <manifest> element")
            val oldPackage = manifest.getAttribute("package")
            if (oldPackage.isBlank()) {
                throw PatchException("AndroidManifest.xml has no package attribute")
            }

            val newPackage = targetPackageName?.trim()?.takeIf { it.isNotEmpty() } ?: "$oldPackage.morphe"
            if (!PACKAGE_REGEX.matches(newPackage)) {
                throw PatchException(
                    "Invalid package name '$newPackage'. Must match ${PACKAGE_REGEX.pattern}"
                )
            }

            val appLabel = targetAppLabel?.let { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) {
                    throw PatchException("Application label cannot be blank")
                }
                trimmed
            }

            logger.info("Cloning Microsoft Edge package '$oldPackage' -> '$newPackage'")

            // 1. Normalize relative component class names BEFORE changing the package.
            //    A relative name resolves against the manifest package at runtime, so it
            //    must be pinned to the original package where the classes actually live.
            for (tag in COMPONENT_TAGS) {
                for (element in manifest.elements(tag)) {
                    element.qualifyComponentName("android:name", oldPackage)
                    if (tag == "activity-alias") {
                        element.qualifyComponentName("android:targetActivity", oldPackage)
                    }
                }
            }

            // 2. Change the manifest package.
            manifest.setAttribute("package", newPackage)

            // 3. Application label, task affinity and process.
            manifest.elements("application").firstOrNull()?.let { application ->
                if (appLabel != null) application.setAttribute("android:label", appLabel)
                application.replaceInAttribute("android:taskAffinity", oldPackage, newPackage)
                application.replaceInAttribute("android:process", oldPackage, newPackage)
            }

            // 4. Launcher activities / activity-alias: label and task affinity.
            for (tag in listOf("activity", "activity-alias")) {
                for (component in manifest.elements(tag)) {
                    val isLauncher = component.elements("intent-filter").any { filter ->
                        val hasMain = filter.elements("action").any {
                            it.getAttribute("android:name") == "android.intent.action.MAIN"
                        }
                        val hasLauncher = filter.elements("category").any {
                            it.getAttribute("android:name") == "android.intent.category.LAUNCHER"
                        }
                        hasMain && hasLauncher
                    }
                    if (isLauncher && appLabel != null) {
                        component.setAttribute("android:label", appLabel)
                    }
                    component.replaceInAttribute("android:taskAffinity", oldPackage, newPackage)
                }
            }

            // 5. ContentProvider authorities (including semicolon-delimited lists) and
            //    nested <path-permission> declarations.
            for (provider in manifest.elements("provider")) {
                provider.replaceInAttribute("android:authorities", oldPackage, newPackage)
                for (pathPermission in provider.elements("path-permission")) {
                    for (attribute in PERMISSION_ATTRS) {
                        pathPermission.replaceInAttribute(attribute, oldPackage, newPackage)
                    }
                }
            }

            // 6. Custom signature permissions declared by Edge.
            for (permission in manifest.elements("permission")) {
                permission.replaceInAttribute("android:name", oldPackage, newPackage)
            }

            // 7. Requests for those custom permissions.
            for (tag in listOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")) {
                for (usesPermission in manifest.elements(tag)) {
                    usesPermission.replaceInAttribute("android:name", oldPackage, newPackage)
                }
            }

            // 8. Component/application permission, process and taskAffinity attributes.
            for (tag in PERMISSION_TAGS) {
                for (component in manifest.elements(tag)) {
                    for (attribute in PERMISSION_ATTRS) {
                        component.replaceInAttribute(attribute, oldPackage, newPackage)
                    }
                    component.replaceInAttribute("android:process", oldPackage, newPackage)
                    component.replaceInAttribute("android:taskAffinity", oldPackage, newPackage)
                }
            }

            // 9. Instrumentation target packages (test/automation tooling).
            for (instrumentation in manifest.elements("instrumentation")) {
                instrumentation.replaceInAttribute("android:targetPackage", oldPackage, newPackage)
            }
        }
    }
}
