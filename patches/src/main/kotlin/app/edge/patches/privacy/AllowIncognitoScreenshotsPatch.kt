// Ported from beepboopmachine/brave-patches (GPL-3.0)
// Upstream: patches/src/main/kotlin/dev/brave/patches/privacy/AllowIncognitoScreenshotsPatch.kt
// Copyright (C) 2026 beepboopmachine and contributors
// Modified for Edge Morphe Patches: instead of hard-coded Brave obfuscated classes, it
// structurally locates Edge's screenshot-toggle helpers and FLAG_SECURE controllers.
// Edge 159.0.4402.85 routes Activity.setRecentsScreenshotEnabled through synthetic
// bridge methods (`Lpg5;->r/s`, `Luhn;->l`) and has three Incognito FLAG_SECURE
// controllers (`Llnh;->b()V`, `Ly1t;->h()V`, `Lec8;->g()V`) that combine a helper
// call with Window.addFlags(0x2000). The sign-in lifecycle
// callbacks in `Lsqb` are deliberately left alone.

package app.edge.patches.privacy

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private val logger = Logger.getLogger("AllowIncognitoScreenshotsPatch")

private data class MethodKey(
    val definingClass: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
) {
    companion object {
        fun of(method: Method) = MethodKey(
            definingClass = method.definingClass,
            name = method.name,
            parameters = method.parameterTypes.map { it.toString() },
            returnType = method.returnType,
        )

        fun of(reference: MethodReference) = MethodKey(
            definingClass = reference.definingClass,
            name = reference.name,
            parameters = reference.parameterTypes.map { it.toString() },
            returnType = reference.returnType,
        )
    }
}

@Suppress("unused")
val allowIncognitoScreenshotsPatch = bytecodePatch(
    name = "Allow screenshots in Incognito",
    description = "Prevents Edge from setting FLAG_SECURE in Incognito and from disabling " +
        "recents thumbnails, so screenshots and the recents preview keep working in " +
        "Incognito tabs. This weakens Incognito's screenshot protection - opt-in only.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        // First pass: find every method that calls Activity.setRecentsScreenshotEnabled.
        // Edge wraps the call in small synthetic bridge methods, which are what the real
        // controllers invoke.
        val screenshotToggleCallers = mutableSetOf<MethodKey>()

        classDefForEach { classDef ->
            for (method in classDef.methods) {
                val instructions = method.implementation?.instructions ?: continue
                var togglesRecentsScreenshot = false
                for (instruction in instructions) {
                    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                        ?: continue
                    if (reference.definingClass == "Landroid/app/Activity;" &&
                        reference.name == "setRecentsScreenshotEnabled"
                    ) {
                        togglesRecentsScreenshot = true
                    }
                }
                if (togglesRecentsScreenshot) {
                    screenshotToggleCallers += MethodKey.of(method)
                }
            }
        }

        if (screenshotToggleCallers.isEmpty()) {
            throw PatchException(
                "No Activity.setRecentsScreenshotEnabled callers found - screenshot protection layout may have changed"
            )
        }
        logger.info("Found ${screenshotToggleCallers.size} recents-screenshot toggle helper(s)")

        // Second pass: a FLAG_SECURE controller calls one of those helpers, references the
        // 0x2000 FLAG_SECURE literal, and adds/clears window flags. This selects only the
        // Incognito/tab security coordinators and not sign-in lifecycle callbacks that use
        // the same flag in unrelated methods.
        val controllers = mutableListOf<MethodKey>()

        classDefForEach { classDef ->
            for (method in classDef.methods) {
                if (method.returnType != "V") continue
                val instructions = method.implementation?.instructions ?: continue
                var invokesToggle = false
                var hasFlagSecureLiteral = false
                var touchesWindowFlags = false

                for (instruction in instructions) {
                    if ((instruction as? NarrowLiteralInstruction)?.narrowLiteral == 0x2000) {
                        hasFlagSecureLiteral = true
                    }
                    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                        ?: continue
                    if (MethodKey.of(reference) in screenshotToggleCallers) {
                        invokesToggle = true
                    }
                    val clearsOrAddsFlags =
                        (reference.definingClass == "Landroid/view/Window;" &&
                            (reference.name == "addFlags" || reference.name == "clearFlags")) ||
                            (reference.definingClass ==
                                "Lcom/microsoft/intune/mam/client/view/MAMWindowManagement;" &&
                                (reference.name == "addFlags" || reference.name == "clearFlags"))
                    if (clearsOrAddsFlags) {
                        touchesWindowFlags = true
                    }
                }

                if (invokesToggle && hasFlagSecureLiteral && touchesWindowFlags) {
                    controllers += MethodKey.of(method)
                }
            }
        }

        if (controllers.isEmpty()) {
            throw PatchException(
                "No Edge FLAG_SECURE controllers found - Incognito screenshot protection layout may have changed"
            )
        }

        for (controller in controllers) {
            val clazz = mutableClassDefByOrNull(controller.definingClass)
                ?: throw PatchException("Controller class ${controller.definingClass} could not be made mutable")
            val candidates = clazz.methods.filter { method ->
                method.name == controller.name &&
                    method.returnType == controller.returnType &&
                    method.parameterTypes.map { it.toString() } == controller.parameters &&
                    method.implementation != null
            }
            if (candidates.isEmpty()) {
                throw PatchException("Controller ${controller.definingClass}->${controller.name} disappeared")
            }
            for (method in candidates) {
                method.addInstructions(0, "return-void")
            }
            logger.info(
                "Short-circuited FLAG_SECURE controller ${controller.definingClass}->" +
                    "${controller.name}(${controller.parameters.joinToString("")})V"
            )
        }

        logger.info("Neutralised ${controllers.size} Incognito FLAG_SECURE controller(s)")
    }
}
