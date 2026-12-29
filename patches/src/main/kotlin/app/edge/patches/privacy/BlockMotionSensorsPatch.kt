// Ported from beepboopmachine/brave-patches (GPL-3.0)
// Upstream: patches/src/main/kotlin/dev/brave/patches/privacy/BlockMotionSensorsPatch.kt
// Copyright (C) 2026 beepboopmachine and contributors
// Modified for Edge Morphe Patches: targets Edge 159's PlatformSensorProvider
// (same Chromium class), uses returnEarly(false) for hasSensorType, and treats a
// missing class on future builds as non-fatal.

package app.edge.patches.privacy

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import java.util.logging.Logger

private const val SENSOR_PROVIDER_CLASS =
    "Lorg/chromium/device/sensors/PlatformSensorProvider;"

private val logger = Logger.getLogger("BlockMotionSensorsPatch")

@Suppress("unused")
val blockMotionSensorsPatch = bytecodePatch(
    name = "Block motion sensors",
    description = "Disables Chromium's PlatformSensorProvider so web pages cannot read " +
        "accelerometer, gyroscope, magnetometer or orientation sensors. Sites that rely " +
        "on motion controls or 360-degree video rotation will not work.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        val provider = mutableClassDefByOrNull(SENSOR_PROVIDER_CLASS)
        if (provider == null) {
            logger.warning("$SENSOR_PROVIDER_CLASS not found - skipping motion sensor patch")
            return@execute
        }

        var patched = 0

        provider.methods.firstOrNull { method ->
            method.name == "hasSensorType" &&
                method.returnType == "Z" &&
                method.parameterTypes.map { it.toString() } == listOf("I") &&
                method.implementation != null
        }?.let { method ->
            method.returnEarly(false)
            patched++
        }

        if (provider.methods.any { it.name == "setSensorManagerToNullForTesting" }) {
            provider.methods.firstOrNull { method ->
                method.name == "create" &&
                    method.returnType == SENSOR_PROVIDER_CLASS &&
                    method.parameterTypes.isEmpty() &&
                    method.implementation != null
            }?.let { method ->
                val instructions = method.implementation!!.instructions
                val returnIndex = instructions.indices.lastOrNull {
                    instructions[it].opcode == Opcode.RETURN_OBJECT
                }
                if (returnIndex != null) {
                    val register = (instructions[returnIndex] as OneRegisterInstruction).registerA
                    method.addInstructions(
                        returnIndex,
                        "invoke-virtual {v$register}, $SENSOR_PROVIDER_CLASS->setSensorManagerToNullForTesting()V"
                    )
                    patched++
                }
            }
        }

        logger.info("Blocked web motion sensors ($patched PlatformSensorProvider method(s) patched)")
    }
}
