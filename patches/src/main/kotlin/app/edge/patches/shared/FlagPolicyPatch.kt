package app.edge.patches.shared

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import java.util.logging.Logger

private val logger = Logger.getLogger("EdgeFlagPolicyPatch")

/**
 * A boolean feature-flag evaluator in Edge.
 *
 * Edge 159 stores boolean features as `sz3`/`e9m`-style objects that extend a
 * shared base holding the flag name (`b`) and the compiled default (`c`).
 * Both classes are obfuscated and their names move between releases, so they
 * are discovered structurally:
 *
 *  - the class has a superclass with a `String` field and a reference field
 *  - the class itself declares a boolean field (the compiled default)
 *  - the class has a no-argument instance method returning `boolean`
 */
private data class FlagEvaluator(
    val method: MutableMethod,
    val nameFieldOwner: String,
    val nameFieldName: String,
    val defaultFieldOwner: String,
    val defaultFieldName: String,
)

private fun findFlagEvaluators(classDefs: List<Pair<ClassDef, ClassDef>>): List<PendingFlagEvaluator> {
    val result = ArrayList<PendingFlagEvaluator>()

    for ((classDef, superDef) in classDefs) {
        // The shared base is a tiny abstract holder: exactly two fields (the String flag
        // name and the feature service reference) and only a constructor.
        if (superDef.fields.count() != 2) continue
        if (superDef.methods.any { it.name != "<init>" }) continue

        val nameField: Field = superDef.fields.firstOrNull { field ->
            field.type == "Ljava/lang/String;"
        } ?: continue

        val companionObjectField = superDef.fields.firstOrNull { field ->
            field !== nameField && field.type.startsWith("L") && field.type != "Ljava/lang/String;"
        } ?: continue

        val defaultField = classDef.fields.firstOrNull { it.type == "Z" } ?: continue

        // The base must hold both the name and the object used to look up server
        // overrides. This excludes unrelated classes that happen to inherit a String.
        if (companionObjectField.type == "Ljava/lang/String;") continue

        // The evaluator class itself must expose a no-argument boolean method.
        if (classDef.methods.none { it.returnType == "Z" && it.parameterTypes.isEmpty() }) continue

        result += PendingFlagEvaluator(
            classDef = classDef,
            nameFieldOwner = superDef.type,
            nameFieldName = nameField.name,
            defaultFieldOwner = classDef.type,
            defaultFieldName = defaultField.name,
        )
    }

    return result
}

private data class PendingFlagEvaluator(
    val classDef: ClassDef,
    val nameFieldOwner: String,
    val nameFieldName: String,
    val defaultFieldOwner: String,
    val defaultFieldName: String,
)

@Suppress("unused")
val edgeFlagPolicyPatch = bytecodePatch(
    name = "Edge feature flag policy",
    description = "Disables Copilot/AI surfaces, promotional nudge flags, Rewards/Wallet flags, " +
        "news-feed flags and sign-in trigger flags using a curated policy instead of a " +
        "blanket boolean override. Kill switches that disable a feature when true are " +
        "handled correctly. Performance and functional flags are left untouched.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val classes = ArrayList<Pair<ClassDef, ClassDef>>()

        classDefForEach { classDef ->
            val superName = classDef.superclass ?: return@classDefForEach
            val superDef = classDefByOrNull(superName) ?: return@classDefForEach
            classes.add(classDef to superDef)
        }

        val pending = findFlagEvaluators(classes)
        if (pending.isEmpty()) {
            throw PatchException("No Edge boolean flag evaluators found — flag infrastructure may have changed")
        }

        var patched = 0
        for (candidate in pending) {
            val mutable = mutableClassDefByOrNull(candidate.classDef.type) ?: continue
            val method = mutable.methods.firstOrNull { method ->
                method.returnType == "Z" &&
                    method.parameterTypes.isEmpty() &&
                    method.implementation != null
            } ?: continue

            hookFlagEvaluator(
                evaluator = FlagEvaluator(
                    method = method,
                    nameFieldOwner = candidate.nameFieldOwner,
                    nameFieldName = candidate.nameFieldName,
                    defaultFieldOwner = candidate.defaultFieldOwner,
                    defaultFieldName = candidate.defaultFieldName,
                )
            )
            patched++
            logger.info("Hooked flag evaluator ${candidate.classDef.type}.${method.name}()")
        }

        if (patched == 0) {
            throw PatchException("No flag evaluator methods could be hooked")
        }

        logger.info("Installed Edge flag policy on $patched evaluator class(es)")
    }
}

private fun hookFlagEvaluator(evaluator: FlagEvaluator) {
    val method = evaluator.method
    val nameField = "${evaluator.nameFieldOwner}->${evaluator.nameFieldName}:Ljava/lang/String;"
    val defaultField = "${evaluator.defaultFieldOwner}->${evaluator.defaultFieldName}:Z"

    method.addInstructionsWithLabels(
        0,
        """
            iget-object t0, p0, $nameField
            iget-boolean t1, p0, $defaultField
            invoke-static {t0, t1}, ${Constants.EDGE_POLICY_CLASS}->resolveFlag(Ljava/lang/String;Z)I
            move-result t1
            if-ltz t1, :unmanaged
            return t1
        """.trimIndent(),
        ExternalLabel("unmanaged", method.implementation!!.instructions.first()),
    )
}
