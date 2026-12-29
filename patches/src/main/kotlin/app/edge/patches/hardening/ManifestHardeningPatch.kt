// Network-security-config hardening ported from weird-aftertaste/quetta-privacy-patches
// (GPL-3.0-only) patches/src/main/kotlin/app/quetta/patches/ResourcePatches.kt
// Copyright (C) 2026 weird-aftertaste and contributors
// Modified for Edge Morphe Patches:
//  - also removes requestLegacyExternalStorage and forces usesCleartextTraffic="false"
//  - Edge 159 ships with obfuscated resource file names (the manifest points at resource
//    name `xml_0x7f180073`, stored as e.g. `res/8GD.xml`), so the network-security-config
//    is located by scanning decoded res XML roots instead of trusting the resource name.
//  - falls back to dropping the manifest attribute only if no network-security-config
//    resource exists in the APK.

package app.edge.patches.hardening

import app.edge.patches.shared.Constants
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.util.logging.Logger

private val logger = Logger.getLogger("ManifestHardeningPatch")

private const val CLEARTEXT = "cleartextTrafficPermitted"
private const val NETWORK_SECURITY_CONFIG = "network-security-config"
private const val NETWORK_SECURITY_CONFIG_ATTR = "android:networkSecurityConfig"

/** Resolve `android:networkSecurityConfig="@xml/name"` to the conventional `res/xml/name.xml`. */
private fun networkSecurityConfigPath(document: Document): String? {
    val application = document.getElementsByTagName("application").item(0) as? Element ?: return null
    val reference = application.getAttribute(NETWORK_SECURITY_CONFIG_ATTR)
    if (!reference.startsWith("@xml/")) return null
    return "res/xml/${reference.removePrefix("@xml/").removeSuffix(".xml")}.xml"
}

private fun ByteArray.containsBytes(needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > size) return false
    val limit = size - needle.size
    var i = 0
    outer@ while (i <= limit) {
        var j = 0
        while (j < needle.size) {
            if (this[i + j] != needle[j]) {
                i++
                continue@outer
            }
            j++
        }
        return true
    }
    return false
}

/** True when the decoded (text or binary AXML) file declares a network-security-config root. */
private fun ByteArray.looksLikeNetworkSecurityConfig(): Boolean =
    containsBytes(NETWORK_SECURITY_CONFIG.toByteArray(Charsets.UTF_8)) ||
        containsBytes(NETWORK_SECURITY_CONFIG.toByteArray(Charsets.UTF_16LE)) ||
        containsBytes(NETWORK_SECURITY_CONFIG.toByteArray(Charsets.UTF_16BE))

/** Flip every explicit cleartext permission below [tag], including domain overrides. */
private fun disableCleartext(document: Document, tag: String): Int {
    val nodes = document.getElementsByTagName(tag)
    var flipped = 0
    for (index in 0 until nodes.length) {
        val element = nodes.item(index) as? Element ?: continue
        if (element.getAttribute(CLEARTEXT).equals("true", ignoreCase = true)) {
            element.setAttribute(CLEARTEXT, "false")
            flipped++
        }
    }
    return flipped
}

/** Drop every trust anchor that accepts user-installed certificates, at any depth. */
private fun dropUserTrustAnchors(document: Document): Int {
    val nodes = document.getElementsByTagName("certificates")
    val targets = mutableListOf<Element>()
    for (index in 0 until nodes.length) {
        val anchor = nodes.item(index) as? Element ?: continue
        if (anchor.getAttribute("src").equals("user", ignoreCase = true)) targets += anchor
    }
    targets.forEach { it.parentNode?.removeChild(it) }
    return targets.size
}

/** Harden one decoded network-security-config document. Returns (cleartext, anchors). */
private fun hardenNetworkSecurityConfig(document: Document): Pair<Int, Int> {
    val root = document.documentElement ?: return 0 to 0
    if (root.localName != NETWORK_SECURITY_CONFIG && root.tagName != NETWORK_SECURITY_CONFIG) {
        return 0 to 0
    }
    val cleartext =
        disableCleartext(document, "base-config") + disableCleartext(document, "domain-config")
    val anchors = dropUserTrustAnchors(document)
    return cleartext to anchors
}

/**
 * Hardens application-level network and storage settings:
 *
 *  - removes `requestLegacyExternalStorage`
 *  - sets `usesCleartextTraffic=false`
 *  - edits the APK's `network-security-config` XML: disables cleartext in every
 *    `<base-config>` / `<domain-config>` and removes `<certificates src="user">` trust
 *    anchors. Resource file names are resolved through the manifest first and, for
 *    resource-obfuscated builds like Edge 159, by scanning XML entries under `res/`.
 *  - if no network-security-config resource exists, removes the manifest attribute so
 *    Android falls back to its secure API 28+ defaults.
 *
 * Opt-in because enterprise proxies or local debugging setups may rely on user CAs or
 * cleartext loopback traffic.
 */
@Suppress("unused")
val manifestHardeningPatch = resourcePatch(
    name = "Harden manifest network and storage settings",
    description = "Removes legacy external storage opt-in, disables cleartext traffic, and " +
        "hardens the manifest's networkSecurityConfig XML by disabling cleartext in base " +
        "and domain configs and dropping trust in user-installed CAs. May break enterprise " +
        "proxies that rely on user CAs.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        var configPath: String? = null
        val removed = ArrayList<String>()

        document("AndroidManifest.xml").use { document ->
            val application = document.getElementsByTagName("application").item(0) as? Element
                ?: error("AndroidManifest.xml has no <application> element")

            if (application.hasAttribute("android:requestLegacyExternalStorage")) {
                application.removeAttribute("android:requestLegacyExternalStorage")
                removed += "requestLegacyExternalStorage"
            }

            application.setAttribute("android:usesCleartextTraffic", "false")
            configPath = networkSecurityConfigPath(document)
        }

        val allResEntries = listApkEntries("res/")
        val candidates = LinkedHashSet<String>()

        // Conventional path first (non-obfuscated resources).
        val conventional = configPath
        if (conventional != null && allResEntries.contains(conventional)) {
            candidates += conventional
        }

        // Edge 159 obfuscates resource file names. Locate network-security-config entries by
        // decoding res/**.xml and checking the document root after a cheap byte pre-filter.
        if (candidates.isEmpty()) {
            for (entry in allResEntries.filter { it.endsWith(".xml") }) {
                val file = runCatching { get(entry) }.getOrNull() ?: continue
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
                if (bytes.looksLikeNetworkSecurityConfig()) candidates += entry
            }
        }

        var disabledCleartext = 0
        var droppedAnchors = 0
        var hardenedFiles = 0

        for (path in candidates) {
            runCatching {
                document(path).use { configDocument ->
                    val (cleartext, anchors) = hardenNetworkSecurityConfig(configDocument)
                    if (cleartext > 0 || anchors > 0) hardenedFiles++
                    disabledCleartext += cleartext
                    droppedAnchors += anchors
                    logger.info(
                        "Hardened $path: cleartextAttrsDisabled=$cleartext, " +
                            "userTrustAnchorsRemoved=$anchors"
                    )
                }
            }.onFailure { error ->
                logger.warning("Could not decode candidate $path: ${error.message}")
            }
        }

        if (candidates.isEmpty()) {
            // No network-security-config resource exists. Remove the attribute so Android
            // applies its secure API 28+ defaults instead of any permissive inherited value.
            document("AndroidManifest.xml").use { document ->
                val application = document.getElementsByTagName("application").item(0) as? Element
                if (application?.hasAttribute(NETWORK_SECURITY_CONFIG_ATTR) == true) {
                    application.removeAttribute(NETWORK_SECURITY_CONFIG_ATTR)
                    removed += "networkSecurityConfig (no resource found)"
                    logger.warning("No network-security-config XML found - removed manifest attribute")
                }
            }
        }

        logger.info(
            "Manifest hardening applied: removed=${removed.joinToString().ifEmpty { "none" }}, " +
                "usesCleartextTraffic=false, configFiles=$hardenedFiles, " +
                "cleartextAttrsDisabled=$disabledCleartext, " +
                "userTrustAnchorsRemoved=$droppedAnchors"
        )
    }
}
