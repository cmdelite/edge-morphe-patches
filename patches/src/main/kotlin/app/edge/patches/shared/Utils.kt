package app.edge.patches.shared

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.ClassDef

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
            (parameters == null || method.parameterTypes.map { it.toString() } == parameters)
    } ?: throw PatchException(
        "Required method $name in $type was not found (returnType=$returnType, parameters=$parameters)"
    )

/**
 * Returns the first method with [name] that also satisfies [predicate].
 */
fun MutableClass.requireMethod(
    name: String,
    predicate: (MutableMethod) -> Boolean,
): MutableMethod =
    methods.firstOrNull { it.name == name && predicate(it) }
        ?: throw PatchException("Required method $name in $type was not found")
