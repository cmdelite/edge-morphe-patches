// Ported from beepboopmachine/brave-patches (GPL-3.0)
// Upstream: patches/src/main/kotlin/dev/brave/patches/perf/StopBackgroundWakeupsPatch.kt
// Copyright (C) 2026 beepboopmachine and contributors
// Modified for Edge Morphe Patches: targets Edge 159's Chromium package
// (org.chromium.chrome.browser.background_sync.BackgroundSyncBackgroundTaskScheduler),
// keeps Brave's cancelOneOffTask(0/1) + return false sequence inline instead of adding
// an extension helper, and treats a missing class as non-fatal on other Edge builds.

package app.edge.patches.privacy

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import java.util.logging.Logger

private const val SCHEDULER_CLASS =
    "Lorg/chromium/chrome/browser/background_sync/BackgroundSyncBackgroundTaskScheduler;"

private val logger = Logger.getLogger("DisableBackgroundSyncPatch")

@Suppress("unused")
val disableBackgroundSyncPatch = bytecodePatch(
    name = "Disable background sync wakeups",
    description = "Stops Chromium's BackgroundSyncBackgroundTaskScheduler from scheduling " +
        "one-off background-sync wakeups and cancels any already-scheduled tasks. Saves " +
        "battery and prevents background sync jobs; background sync in installed web apps " +
        "stops working.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        val scheduler = mutableClassDefByOrNull(SCHEDULER_CLASS)
        if (scheduler == null) {
            logger.warning("$SCHEDULER_CLASS not found - skipping background sync patch")
            return@execute
        }

        val scheduleMethod = scheduler.methods.firstOrNull { method ->
            method.name == "scheduleOneOffTask" &&
                method.returnType == "Z" &&
                method.parameterTypes.map { it.toString() } == listOf("I", "J") &&
                method.implementation != null
        } ?: throw PatchException("$SCHEDULER_CLASS->scheduleOneOffTask(IJ)Z not found")

        val hasCancel = scheduler.methods.any { method ->
            method.name == "cancelOneOffTask" &&
                method.returnType == "V" &&
                method.parameterTypes.map { it.toString() } == listOf("I")
        }

        // p1 is the int task type parameter; reusing it avoids depending on an extra local.
        val cancelExisting = if (hasCancel) {
            """
                const/4 p1, 0x0
                invoke-virtual {p0, p1}, $SCHEDULER_CLASS->cancelOneOffTask(I)V
                const/4 p1, 0x1
                invoke-virtual {p0, p1}, $SCHEDULER_CLASS->cancelOneOffTask(I)V
            """.trimIndent()
        } else {
            ""
        }

        scheduleMethod.addInstructions(
            0,
            listOfNotNull(
                cancelExisting.takeIf { it.isNotEmpty() },
                "const/4 p1, 0x0",
                "return p1",
            ).joinToString("\n")
        )

        logger.info(
            "Disabled BackgroundSyncBackgroundTaskScheduler.scheduleOneOffTask() " +
                "(cancelExisting=$hasCancel)"
        )
    }
}
