// Adapted from weird-aftertaste/quetta-privacy-patches (GPL-3.0-only)
// Upstream: patches/src/main/kotlin/app/quetta/patches/NativeEndpoints.kt
// Copyright (C) 2026 weird-aftertaste and contributors
// Modified for Edge Morphe Patches: scans every `lib/**/*.so` entry in the Edge APK and
// rewrites the Edge telemetry/attribution host table using equal-length `.invalid`
// placeholders, preserving ELF string-table offsets.

package app.edge.patches.telemetry

import app.edge.patches.shared.Constants
import app.morphe.patcher.patch.rawResourcePatch
import java.util.logging.Logger

private val logger = Logger.getLogger("NativeTelemetryEndpointsPatch")

@Suppress("unused")
val nativeTelemetryEndpointsPatch = rawResourcePatch(
    name = "Strip telemetry endpoints from native libraries",
    description = "Rewrites telemetry, crash-reporting and attribution hostnames embedded in " +
        "lib*.so (which bytecode patches cannot reach) to equal-length non-resolvable " +
        "'.invalid' placeholders. Used by Telemetry elimination, and safe to select on its own. " +
        "libchrome.so is rewritten in place without changing its size.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        var changedLibraries = 0
        var replacedOccurrences = 0

        for (entry in listApkEntries("lib/").filter { it.endsWith(".so") }) {
            // copy = true (the default) extracts the library to the working directory.
            val file = get(entry)
            val content = String(file.readBytes(), Charsets.ISO_8859_1)
            var replaced = content
            var fileOccurrences = 0

            for ((from, to) in TELEMETRY_HOSTS) {
                if (!replaced.contains(from)) continue
                var count = 0
                var searchFrom = 0
                while (true) {
                    val hit = replaced.indexOf(from, searchFrom)
                    if (hit < 0) break
                    count++
                    searchFrom = hit + from.length
                }
                replaced = replaced.replace(from, to)
                fileOccurrences += count
            }

            if (replaced == content) continue
            file.writeBytes(replaced.toByteArray(Charsets.ISO_8859_1))
            changedLibraries++
            replacedOccurrences += fileOccurrences
            logger.info("Rewrote $fileOccurrences endpoint occurrence(s) in $entry")
        }

        if (changedLibraries == 0) {
            logger.info("No telemetry endpoints found in native libraries, nothing to change")
        } else {
            logger.info(
                "Native telemetry rewrite complete: libraries=$changedLibraries, " +
                    "occurrences=$replacedOccurrences"
            )
        }
    }
}
