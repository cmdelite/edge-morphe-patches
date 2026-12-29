// Ported from beepboopmachine/brave-patches (GPL-3.0)
// Upstream: patches/src/main/kotlin/dev/brave/patches/privacy/StripTrackingParamsPatch.kt
//           extensions/brave/src/main/java/dev/brave/extension/privacy/UrlStripper.java
// Copyright (C) 2026 beepboopmachine and contributors
// Modified for Edge Morphe Patches:
//  - Edge 159's share sheet builds an Intent from ShareParams (defpackage.h3u). Instead of
//    Brave's three hard-coded obfuscated classes, the share text getter and Chromium's
//    Clipboard implementation (defpackage.xy5) are located structurally, so the patch can
//    follow Edge's obfuscation between releases.
//  - The clipboard hook sanitizes the ClipData before ClipboardManager.setPrimaryClip,
//    covering "Copy link", "Copy page info" and generic text copies in one place.
//  - The share hook sanitizes every `return-object` of the share-text getter, covering
//    both the share sheet Intent and the share sheet's "copy" button.

package app.edge.patches.privacy

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private const val URL_STRIPPER_CLASS = "Lapp/edge/extension/UrlStripper;"
private const val CLIPBOARD_BASE = "Lorg/chromium/ui/base/Clipboard;"
private const val CLIP_DATA = "Landroid/content/ClipData;"
private const val WINDOW_ANDROID = "Lorg/chromium/ui/base/WindowAndroid;"
private const val BITMAP = "Landroid/graphics/Bitmap;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val URI = "Landroid/net/Uri;"
private const val STRING = "Ljava/lang/String;"
private const val TEXT_UTILS = "Landroid/text/TextUtils;"
private const val SHARE_PARAMS_DESCRIPTOR = "Ldefpackage/h3u;"

private val logger = Logger.getLogger("StripTrackingParamsPatch")

private fun Method.references(): List<MethodReference> =
    implementation?.instructions?.mapNotNull { instruction ->
        (instruction as? ReferenceInstruction)?.reference as? MethodReference
    } ?: emptyList()

private fun Method.isStatic(): Boolean = (accessFlags and 0x8) != 0

/**
 * Locates Chromium's Android clipboard implementation and its `setPrimaryClip` writer.
 * Edge 159 stores it in `defpackage.xy5` (a subclass of `org.chromium.ui.base.Clipboard`).
 */
private fun findClipboardWriter(classDefs: List<ClassDef>): Pair<ClassDef, Method>? {
    for (classDef in classDefs) {
        if (classDef.superclass != CLIPBOARD_BASE) continue
        val writer = classDef.methods.firstOrNull { method ->
            !method.isStatic() &&
                method.returnType == "V" &&
                method.parameterTypes.map { it.toString() } == listOf(CLIP_DATA) &&
                method.references().any { it.name == "setPrimaryClip" }
        }
        if (writer != null) return classDef to writer
    }
    return null
}

/**
 * Locates Edge's ShareParams-style holder and its share-text getter.
 *
 * The holder is the obfuscated class carrying a WindowAndroid, a Bitmap, an ArrayList,
 * Uri fields and multiple String fields. Its getter is a no-argument `String` method
 * that consults `TextUtils.isEmpty` and delegates to a sibling no-argument String
 * getter (the title/URL fields joined with a space in `c()`).
 */
private fun findShareTextGetter(classDefs: List<ClassDef>): Pair<ClassDef, Method>? {
    val candidates = ArrayList<Pair<ClassDef, Method>>()

    for (classDef in classDefs) {
        val fieldTypes = classDef.fields.map { it.type }
        if (WINDOW_ANDROID !in fieldTypes) continue
        if (BITMAP !in fieldTypes) continue
        if (ARRAY_LIST !in fieldTypes) continue
        if (URI !in fieldTypes) continue
        if (fieldTypes.count { it == STRING } < 4) continue

        val stringGetters = classDef.methods.filter { method ->
            method.returnType == STRING &&
                method.parameterTypes.isEmpty() &&
                !method.isStatic() &&
                method.implementation != null
        }
        if (stringGetters.size < 2) continue

        for (method in stringGetters) {
            val refs = method.references()
            val callsTextUtils = refs.any { it.definingClass == TEXT_UTILS && it.name == "isEmpty" }
            val callsSiblingGetter = refs.any { ref ->
                ref.definingClass == classDef.type &&
                    ref.parameterTypes.isEmpty() &&
                    ref.returnType == STRING
            }
            if (callsTextUtils && callsSiblingGetter) {
                candidates += classDef to method
            }
        }
    }

    if (candidates.isEmpty()) return null
    // Prefer the known Edge 159 descriptor when present; otherwise use the first match.
    return candidates.firstOrNull { it.first.type == SHARE_PARAMS_DESCRIPTOR } ?: candidates.first()
}

private fun BytecodePatchContext.hookShareTextGetter(classDef: ClassDef, method: Method) {
    val mutable = mutableClassDefByOrNull(classDef.type) ?: return
    val target = mutable.methods.firstOrNull { it.name == method.name } ?: return
    val instructions = target.implementation?.instructions ?: return

    val returns = instructions.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode == Opcode.RETURN_OBJECT) {
            index to (instruction as OneRegisterInstruction).registerA
        } else {
            null
        }
    }
    if (returns.isEmpty()) return

    // Insert from the bottom so earlier indices stay valid. `/range` keeps the
    // invocation valid even when the return value lives in a high register.
    for ((index, register) in returns.reversed()) {
        target.addInstructions(
            index,
            """
                invoke-static/range {v$register .. v$register}, ${URL_STRIPPER_CLASS}->sanitize(Ljava/lang/String;)Ljava/lang/String;
                move-result-object v$register
            """.trimIndent()
        )
    }
    logger.info(
        "Sanitizing share text returns of ${classDef.type}->${method.name}() (${returns.size} return site(s))"
    )
}

@Suppress("unused")
val stripTrackingParamsPatch = bytecodePatch(
    name = "Strip tracking parameters",
    description = "Removes marketing, analytics and advertising tracking parameters " +
        "(utm_*, gclid, fbclid, msclkid, ...) from URLs copied to the clipboard or shared " +
        "from Edge's share sheet. YouTube/Spotify 'si' parameters are stripped only on " +
        "those media hosts. Other URLs and clipboard contents are left unchanged.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val classDefs = ArrayList<ClassDef>()
        classDefForEach { classDefs += it }

        var hooked = 0

        val clipboard = findClipboardWriter(classDefs)
        if (clipboard != null) {
            val (classDef, method) = clipboard
            val mutable = mutableClassDefByOrNull(classDef.type)
                ?: throw PatchException("Clipboard class ${classDef.type} could not be made mutable")
            val writer = mutable.methods.firstOrNull { it.name == method.name && it.implementation != null }
                ?: throw PatchException("Clipboard writer ${classDef.type}->${method.name} not found")
            writer.addInstructions(
                0,
                """
                    invoke-static {p1}, ${URL_STRIPPER_CLASS}->sanitizeClip(Landroid/content/ClipData;)Landroid/content/ClipData;
                    move-result-object p1
                """.trimIndent()
            )
            logger.info("Sanitizing clipboard writes in ${classDef.type}->${method.name}($CLIP_DATA)")
            hooked++
        } else {
            logger.warning("Chromium Clipboard implementation not found - clipboard tracking-parameter stripping skipped")
        }

        val shareGetter = findShareTextGetter(classDefs)
        if (shareGetter != null) {
            val (classDef, method) = shareGetter
            hookShareTextGetter(classDef, method)
            hooked++
        } else {
            logger.warning("Edge share-text getter not found - share-sheet tracking-parameter stripping skipped")
        }

        if (hooked == 0) {
            throw PatchException("No clipboard or share-sheet hook points found for tracking-parameter stripping")
        }
    }
}
