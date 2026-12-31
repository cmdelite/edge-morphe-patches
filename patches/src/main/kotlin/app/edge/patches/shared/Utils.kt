package app.edge.patches.shared

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.iface.ClassDef

private const val PREF_SERVICE_CLASS = "Lorg/chromium/components/prefs/PrefService;"
private const val PREFERENCE_CLASS = "Landroidx/preference/Preference;"

/**
 * Returns the mutable class for [descriptor] or fails the patch with a descriptive error.
 * Edge 159 obfuscated classes are addressed by their exact descriptors with structural
 * fallbacks where provided by the individual patch.
 */
fun BytecodePatchContext.requireClass(descriptor: String): MutableClass =
    mutableClassDefByOrNull(descriptor)
        ?: throw PatchException("Required class $descriptor was not found in the target APK")

/**
 * Returns every class descriptor currently loaded by the patcher.
 */
fun BytecodePatchContext.allClassDefs(): List<ClassDef> {
    val result = ArrayList<ClassDef>(52000)
    classDefForEach { result.add(it) }
    return result
}

/**
 * Returns the first method matching [name], [returnType] and (optionally) [parameters].
 */
fun MutableClass.requireMethod(
    name: String,
    returnType: String? = null,
    parameters: List<String>? = null,
): MutableMethod =
    methods.firstOrNull { method ->
        method.name == name &&
            (returnType == null || method.returnType == returnType) &&
            (parameters == null || method.matchesParameters(parameters))
    } ?: throw PatchException(
        "Required method $name in $type was not found (returnType=$returnType, parameters=$parameters)"
    )

/**
 * Compares parameter types without allocating a temporary list for every candidate method.
 */
private fun MutableMethod.matchesParameters(parameters: List<String>): Boolean {
    val actual = parameterTypes
    if (actual.size != parameters.size) return false
    for (index in parameters.indices) {
        if (actual[index].toString() != parameters[index]) return false
    }
    return true
}

/**
 * Returns the first method with [name] that also satisfies [predicate].
 */
fun MutableClass.requireMethod(
    name: String,
    predicate: (MutableMethod) -> Boolean,
): MutableMethod =
    methods.firstOrNull { it.name == name && predicate(it) }
        ?: throw PatchException("Required method $name in $type was not found")

/**
 * Hides the receiver at the very start of a non-constructor View method, while `p0` is
 * still guaranteed to be the view. Safe for methods that later reuse `p0` as a scratch
 * register (Chrome often does this in `onFinishInflate`/`onAttachedToWindow`).
 */
fun MutableMethod.hideViewAtStart() {
    addInstructions(
        0,
        """
            const/16 t0, 8
            invoke-virtual {p0, t0}, Landroid/view/View;->setVisibility(I)V
        """.trimIndent(),
    )
}

/**
 * Hides the receiver immediately before the final `return-void`. Only use this for
 * methods where `p0` is known to still hold the view at the tail (for example a
 * constructor that never reassigns `p0`). Prefer [hideViewAtStart] otherwise.
 */
fun MutableMethod.hideViewAtTail() {
    val insertIndex = implementation?.instructions?.count()?.minus(1) ?: -1
    if (insertIndex < 0) return
    addInstructions(
        insertIndex,
        """
            const/16 t0, 8
            invoke-virtual {p0, t0}, Landroid/view/View;->setVisibility(I)V
        """.trimIndent(),
    )
}

/**
 * Hooks `androidx.preference.Preference.setVisible(Z)` so preferences whose key matches
 * [policyMethod] in EdgePolicy are always hidden. Falls through to the original method
 * for every other preference.
 */
fun BytecodePatchContext.hookPreferenceVisibility(policyMethod: String, label: String) {
    val preference = requireClass(PREFERENCE_CLASS)
    val setVisible = preference.requireMethod("setVisible", "V", listOf("Z"))
    val keep = "keep_$label"
    val original = setVisible.implementation?.instructions?.first()
        ?: throw PatchException("Preference.setVisible has no implementation")
    setVisible.addInstructionsWithLabels(
        0,
        """
            invoke-virtual {p0}, Landroidx/preference/Preference;->getKey()Ljava/lang/String;
            move-result-object t0
            invoke-static {t0}, ${Constants.EDGE_POLICY_CLASS}->$policyMethod(Ljava/lang/String;)Z
            move-result t1
            if-eqz t1, :$keep
            const/4 p1, 0
        """.trimIndent(),
        ExternalLabel(keep, original),
    )

    // Preferences without an explicit android:visible attribute are visible by default and
    // never receive setVisible(...) during inflation. Force them hidden as soon as they are
    // attached to the hierarchy so settings rows cannot stay visible by default.
    val onAttached = preference.requireMethod(
        "onAttachedToHierarchy",
        predicate = { method -> method.parameterTypes.size == 1 && method.returnType == "V" },
    )
    val keepAttach = "keep_attach_$label"
    val attachOriginal = onAttached.implementation?.instructions?.first()
        ?: throw PatchException("Preference.onAttachedToHierarchy has no implementation")
    onAttached.addInstructionsWithLabels(
        0,
        """
            invoke-virtual {p0}, Landroidx/preference/Preference;->getKey()Ljava/lang/String;
            move-result-object t0
            invoke-static {t0}, ${Constants.EDGE_POLICY_CLASS}->$policyMethod(Ljava/lang/String;)Z
            move-result t0
            if-eqz t0, :$keepAttach
            const/4 t0, 0
            invoke-virtual {p0, t0}, Landroidx/preference/Preference;->setVisible(Z)V
        """.trimIndent(),
        ExternalLabel(keepAttach, attachOriginal),
    )
}

/**
 * Hooks `PrefService.getBoolean(String)` (`b(String)Z`) with a policy method returning
 * `-1` for unmanaged, `0` for false or `1` for true.
 */
fun BytecodePatchContext.hookPrefBooleanRead(policyMethod: String, label: String) {
    val prefService = requireClass(PREF_SERVICE_CLASS)
    val read = prefService.requireMethod("b", "Z", listOf("Ljava/lang/String;"))
    val original = read.implementation?.instructions?.first()
        ?: throw PatchException("PrefService.b has no implementation")
    read.addInstructionsWithLabels(
        0,
        """
            invoke-static {p1}, ${Constants.EDGE_POLICY_CLASS}->$policyMethod(Ljava/lang/String;)I
            move-result t0
            if-ltz t0, :original_$label
            return t0
        """.trimIndent(),
        ExternalLabel("original_$label", original),
    )
}

/**
 * Hooks `PrefService.setBoolean(String,boolean)` (`g(String,Z)V`) with a policy method
 * that rewrites the supplied value.
 */
fun BytecodePatchContext.hookPrefBooleanWrite(policyMethod: String) {
    val prefService = requireClass(PREF_SERVICE_CLASS)
    val write = prefService.requireMethod("g", "V", listOf("Ljava/lang/String;", "Z"))
    write.addInstructions(
        0,
        """
            invoke-static {p1, p2}, ${Constants.EDGE_POLICY_CLASS}->$policyMethod(Ljava/lang/String;Z)Z
            move-result p2
        """.trimIndent(),
    )
}
