package app.edge.patches.privacy

import app.edge.patches.shared.Constants
import app.edge.patches.shared.requireClass
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import java.util.logging.Logger

private const val PREF_SERVICE_CLASS = "Lorg/chromium/components/prefs/PrefService;"

private val logger = Logger.getLogger("PrivacyDefaultsPatch")

/**
 * For a boolean preference read, ask EdgePolicy for an override and fall through to
 * the original implementation when the preference is unmanaged.
 */
private fun MutableMethod.hookBooleanRead() {
    addInstructionsWithLabels(
        0,
        """
            invoke-static {p1}, ${Constants.EDGE_POLICY_CLASS}->privacyBool(Ljava/lang/String;)I
            move-result t0
            if-ltz t0, :original
            return t0
        """.trimIndent(),
        ExternalLabel("original", implementation!!.instructions.first()),
    )
}

/**
 * For an integer preference read, ask EdgePolicy for an override and fall through to
 * the original implementation when the preference is unmanaged.
 */
private fun MutableMethod.hookIntegerRead() {
    addInstructionsWithLabels(
        0,
        """
            invoke-static {p1}, ${Constants.EDGE_POLICY_CLASS}->privacyInt(Ljava/lang/String;)I
            move-result t0
            if-ltz t0, :original
            return t0
        """.trimIndent(),
        ExternalLabel("original", implementation!!.instructions.first()),
    )
}

/** Rewrites a boolean preference write to the locked value before the native call. */
private fun MutableMethod.hookBooleanWrite() {
    addInstructions(
        0,
        """
            invoke-static {p1, p2}, ${Constants.EDGE_POLICY_CLASS}->privacyWrite(Ljava/lang/String;Z)Z
            move-result p2
        """.trimIndent(),
    )
}

/** Rewrites an integer preference write to the locked value before the native call. */
private fun MutableMethod.hookIntegerWrite() {
    addInstructions(
        0,
        """
            invoke-static {p2, p1}, ${Constants.EDGE_POLICY_CLASS}->privacyIntWrite(Ljava/lang/String;I)I
            move-result p1
        """.trimIndent(),
    )
}

private fun MutableClass.requirePrefMethod(
    name: String,
    returnType: String,
    parameters: List<String>,
): MutableMethod =
    methods.firstOrNull { method ->
        method.name == name &&
            method.returnType == returnType &&
            method.parameterTypes.map { it.toString() } == parameters &&
            method.implementation != null
    } ?: throw PatchException(
        "PrefService.$name(${parameters.joinToString()})$returnType was not found - " +
            "Edge preference plumbing may have changed"
    )

@Suppress("unused")
val privacyDefaultsPatch = bytecodePatch(
    name = "Privacy defaults",
    description = "Locks privacy-friendly preferences through Edge's PrefService: enables Do Not " +
        "Track, Global Privacy Control / Universal Opt-Out, tracking prevention and SmartScreen; " +
        "forces strict tracking prevention; disables acceptable ads and personalization " +
        "data consent; and restores those values whenever the browser tries to overwrite them.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val prefService = requireClass(PREF_SERVICE_CLASS)

        // boolean getBoolean(String): b(String)Z
        prefService.requirePrefMethod("b", "Z", listOf("Ljava/lang/String;"))
            .hookBooleanRead()

        // int getInteger(String): c(String)I
        prefService.requirePrefMethod("c", "I", listOf("Ljava/lang/String;"))
            .hookIntegerRead()

        // void setBoolean(String, boolean): g(String, boolean)V
        prefService.requirePrefMethod("g", "V", listOf("Ljava/lang/String;", "Z"))
            .hookBooleanWrite()

        // void setInteger(int, String): h(int, String)V
        // The parameter order is (value, key) in this Edge build.
        prefService.requirePrefMethod("h", "V", listOf("I", "Ljava/lang/String;"))
            .hookIntegerWrite()

        logger.info("Installed privacy preference policy on PrefService read/write methods")
    }
}
