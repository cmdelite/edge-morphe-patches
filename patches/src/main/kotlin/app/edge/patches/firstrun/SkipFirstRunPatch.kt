package app.edge.patches.firstrun

import app.edge.patches.shared.Constants
import app.edge.patches.shared.allClassDefs
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

private val logger = Logger.getLogger("SkipFirstRunPatch")

private fun ClassDef.containsString(value: String): Boolean =
    methods.any { method ->
        method.implementation?.instructions?.any { instruction ->
            val reference = (instruction as? ReferenceInstruction)?.reference
            reference is StringReference && reference.string == value
        } ?: false
    }

private fun ClassDef.hasBooleanMethod(name: String, parameters: List<String> = emptyList()): Boolean =
    methods.any { method ->
        method.name == name &&
            method.returnType == "Z" &&
            method.parameterTypes.map { it.toString() } == parameters &&
            method.implementation != null
    }

@Suppress("unused")
val skipFirstRunPatch = bytecodePatch(
    name = "Skip first-run experience",
    description = "Skips the Edge first-run wizard, welcome page and sign-in onboarding by " +
        "forcing the FRE decision helper to report that no first run is needed and marking " +
        "first-run completion.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)

    execute {
        val classes = allClassDefs()

        // FirstRunStatus: reads "Edge.FRE.TestFlag" and "first_run_flow" in its a()Z method.
        val firstRunStatus = classes.firstOrNull { classDef ->
            classDef.containsString("Edge.FRE.TestFlag") &&
                classDef.containsString("first_run_flow") &&
                classDef.hasBooleanMethod("a")
        } ?: throw PatchException("FirstRunStatus class was not found - first-run plumbing may have changed")

        val firstRunStatusMethod = mutableClassDefByOrNull(firstRunStatus.type)
            ?.methods
            ?.firstOrNull {
                it.name == "a" &&
                    it.returnType == "Z" &&
                    it.parameterTypes.isEmpty() &&
                    it.implementation != null
            }
            ?: throw PatchException("Unable to resolve FirstRunStatus.a()")
        firstRunStatusMethod.returnEarly(true)

        // fge.b(boolean, boolean): FRE gate that checks policy-skip and welcome-page prefs.
        val freGate = classes.firstOrNull { classDef ->
            classDef.containsString("Chrome.FirstRun.SkippedByPolicy") &&
                classDef.containsString("skip_welcome_page") &&
                classDef.hasBooleanMethod("b", listOf("Z", "Z"))
        } ?: throw PatchException("First-run gate class was not found - first-run plumbing may have changed")

        val freGateMethod = mutableClassDefByOrNull(freGate.type)
            ?.methods
            ?.firstOrNull {
                it.name == "b" &&
                    it.returnType == "Z" &&
                    it.parameterTypes.map { type -> type.toString() } == listOf("Z", "Z") &&
                    it.implementation != null
            }
            ?: throw PatchException("Unable to resolve the first-run gate method")
        freGateMethod.returnEarly(false)

        logger.info("Disabled first-run wizard via ${freGate.type}.b(ZZ) and ${firstRunStatus.type}.a()")
    }
}
