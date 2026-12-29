// Adapted from weird-aftertaste/quetta-privacy-patches (GPL-3.0-only)
// Upstream: patches/src/main/kotlin/app/quetta/patches/NativeEndpoints.kt
// Copyright (C) 2026 weird-aftertaste and contributors
// Modified for Edge Morphe Patches: scans every `lib/**/*.so` and every `assets/**` file
// (including the PDF bundle WebAssembly module) and rewrites the Edge telemetry/attribution
// host table using equal-length `.invalid` placeholders, preserving ELF/WebAssembly offsets.
// Dex string pools are neutralised by Telemetry elimination after bytecode rewriting.

package app.edge.patches.telemetry

import app.edge.patches.shared.Constants
import app.morphe.patcher.patch.rawResourcePatch
import java.util.logging.Logger

private val logger = Logger.getLogger("NativeTelemetryEndpointsPatch")

/** Rewrites every host occurrence in one APK entry in place, equal-length. */
private fun countOccurrences(haystack: String, needle: String): Int {
    var count = 0
    var searchFrom = 0
    while (true) {
        val hit = haystack.indexOf(needle, searchFrom)
        if (hit < 0) return count
        count++
        searchFrom = hit + needle.length
    }
}

@Suppress("unused")
val nativeTelemetryEndpointsPatch = rawResourcePatch(
    name = "Strip telemetry endpoints from native libraries and assets",
    description = "Rewrites telemetry, crash-reporting and attribution hostnames embedded in " +
        "lib*.so files and assets (including the PDF bundle WebAssembly module) to " +
        "equal-length non-resolvable '.invalid' placeholders. Used by Telemetry " +
        "elimination, and safe to select on its own. Binary offsets and file sizes are " +
        "preserved.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        var changedFiles = 0
        var replacedOccurrences = 0

        val targets = ArrayList<String>()
        targets += listApkEntries("lib/").filter { it.endsWith(".so") }
        targets += listApkEntries("assets/")

        for (entry in targets) {
            // copy = true (the default) extracts the entry to the working directory.
            val file = get(entry)
            if (!file.isFile || file.length() == 0L) continue
            val content = String(file.readBytes(), Charsets.ISO_8859_1)
            var replaced = content
            var fileOccurrences = 0

            for ((from, to) in TELEMETRY_HOSTS) {
                val count = countOccurrences(replaced, from)
                if (count == 0) continue
                replaced = replaced.replace(from, to)
                fileOccurrences += count
            }

            if (replaced == content) continue
            file.writeBytes(replaced.toByteArray(Charsets.ISO_8859_1))
            changedFiles++
            replacedOccurrences += fileOccurrences
            logger.info("Rewrote $fileOccurrences endpoint occurrence(s) in $entry")
        }

        if (changedFiles == 0) {
            logger.info("No telemetry endpoints found in native libraries or assets, nothing to change")
        } else {
            logger.info(
                "Raw telemetry rewrite complete: files=$changedFiles, " +
                    "occurrences=$replacedOccurrences"
            )
        }
    }
}
