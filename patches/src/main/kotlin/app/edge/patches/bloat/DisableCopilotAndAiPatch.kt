package app.edge.patches.bloat

import app.edge.patches.shared.Constants
import app.edge.patches.shared.disableManifestComponents
import app.edge.patches.shared.hookPrefBooleanRead
import app.edge.patches.shared.hookPrefBooleanWrite
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireClass
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import java.util.logging.Logger

private const val EDGE_COPILOT_GATE = "Lorg/chromium/chrome/browser/edge_copilot/a;"

private val logger = Logger.getLogger("DisableCopilotAndAiPatch")

private val copilotComponents = resourcePatch {
    execute {
        val disabled = disableManifestComponents(
            listOf(
                "Lorg/chromium/chrome/browser/edge_copilot/share/EdgeShareUserSelectedCallbackBroadcastReceiver;",
                "Lorg/chromium/chrome/browser/searchwidget/EdgeCopilotCameraActivity;",
                "Lcom/microsoft/copilot/chat/AgentShareFileProvider;",
                "Lcom/microsoft/copilot/edge/assembly/RealtimeAudioActivity;",
                "Lcom/microsoft/copilot/edge/base/EdgeRealtimeKeeperAndroidService;",
                "Lcom/microsoft/copilot/inputboxextensions/uploadimage/presentation/CameraFileProvider;",
            )
        )
        logger.info("Disabled Copilot/AI manifest components: ${disabled.joinToString()}")
    }
}

@Suppress("unused")
val disableCopilotAndAiPatch = bytecodePatch(
    name = "Disable Copilot and AI features",
    description = "Aggressively removes Copilot and Edge AI surfaces: pins Edge's Copilot " +
        "gate methods to unavailable, hides AI and Copilot settings entries, locks " +
        "Copilot preferences off through PrefService, and disables Copilot activities, " +
        "services, receivers and file providers in the manifest.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    dependsOn(copilotComponents)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val gate = requireClass(EDGE_COPILOT_GATE)
        val falseMethods = listOf("e", "f", "g", "h", "i", "k", "l", "o", "p", "q", "t")
        val voidMethods = listOf("r", "s", "u")
        var patched = 0

        for (name in falseMethods) {
            gate.methods.firstOrNull { method ->
                method.name == name && method.returnType == "Z" &&
                    method.parameterTypes.isEmpty() && method.implementation != null
            }?.let { method ->
                method.returnEarly(false)
                patched++
            }
        }
        for (name in voidMethods) {
            gate.methods.filter { method ->
                method.name == name && method.returnType == "V" && method.implementation != null
            }.forEach { method ->
                method.returnEarly()
                patched++
            }
        }
        check(patched >= falseMethods.size) {
            "Expected Copilot gate methods were not found; only patched $patched method(s)"
        }

        hookPreferenceVisibility("hideCopilotPreference", "copilot")
        hookPrefBooleanRead("copilotBool", "copilot")
        hookPrefBooleanWrite("copilotWrite")

        logger.info("Disabled Copilot/AI gate methods ($patched) and preferences")
    }
}
