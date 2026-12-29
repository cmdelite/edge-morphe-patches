// Adapted from weird-aftertaste/quetta-privacy-patches (GPL-3.0-only)
// Upstream: patches/src/main/kotlin/app/quetta/patches/DexHosts.kt and Hosts.kt
// Copyright (C) 2026 weird-aftertaste and contributors
// Modified for Edge Morphe Patches: keeps the longest-first host rewrite and idempotent
// `.invalid` markers, uses typed dexlib string instructions so quotes or backslashes in
// Edge URL literals cannot break smali injection, handles const-string/jumbo, and also
// rewrites encoded static-final String field values (for example Adjust's Constants).

package app.edge.patches.shared

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.encodedValue.MutableStringEncodedValue
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue

/**
 * Builds a same-length, RFC 2606 `.invalid` placeholder for [host].
 *
 * Equal length is what makes the same replacement safe inside native ELF libraries:
 * changing the byte length of a string constant would shift every following offset in
 * the shared object and break `dlopen`.
 */
fun deadHost(host: String): String {
    require(host.length >= 10) { "host too short to neutralise: $host" }
    return "b" + "0".repeat(host.length - 9) + ".invalid"
}

/** Longest first, so a shorter host never rewrites part of a longer one. */
fun deadHosts(vararg hosts: String): List<Pair<String, String>> =
    hosts.sortedByDescending { it.length }.map { it to deadHost(it) }

/** The replacement strings a host group writes; finding one proves the group already ran. */
fun List<Pair<String, String>>.deadMarkers(): Set<String> = map { it.second }.toSet()

private fun String.replaceHosts(hosts: List<Pair<String, String>>): String {
    var value = this
    for ((from, to) in hosts) {
        if (value.contains(from)) value = value.replace(from, to)
    }
    return value
}

/** Outcome of [rewriteHosts]: what changed, and whether an earlier run already neutralised the group. */
class HostRewrite(val rewritten: Int, val alreadyPatched: Boolean)

/**
 * Rewrites every string constant that contains one of [hosts], not only constants that are
 * exactly equal to a host. Edge stores full URLs (`https://mobile.events.../OneCollector/1.0/`)
 * in some places and bare hostnames in others, so substring rewriting reaches both.
 */
fun BytecodePatchContext.rewriteHosts(hosts: List<Pair<String, String>>): HostRewrite {
    val markers = hosts.deadMarkers()
    val classesWithHosts = mutableListOf<ClassDef>()
    var alreadyPatched = false

    classDefForEach { classDef ->
        var found = false
        for (method in classDef.methods) {
            val instructions = method.implementation?.instructions ?: continue
            for (instruction in instructions) {
                val reference = (instruction as? ReferenceInstruction)?.reference
                if (reference !is StringReference) continue
                val value = reference.string
                if (!alreadyPatched && markers.any { value.contains(it) }) alreadyPatched = true
                if (!found && value.replaceHosts(hosts) != value) found = true
            }
        }
        // Static final String fields store their value in the dex encoded-value table,
        // not in method bytecode, so they need a separate check and rewrite.
        for (field in classDef.staticFields) {
            val value = (field.initialValue as? StringEncodedValue)?.value ?: continue
            if (!alreadyPatched && markers.any { value.contains(it) }) alreadyPatched = true
            if (!found && value.replaceHosts(hosts) != value) found = true
        }
        if (found) classesWithHosts += classDef
    }

    var rewritten = 0
    for (classDef in classesWithHosts) {
        val mutableClass = mutableClassDefBy(classDef)
        for (method in mutableClass.methods) {
            val instructions = method.implementation?.instructions ?: continue
            for (index in instructions.indices) {
                val instruction = method.getInstruction(index)
                val reference = (instruction as? ReferenceInstruction)?.reference ?: continue
                if (reference !is StringReference) continue
                val replaced = reference.string.replaceHosts(hosts)
                if (replaced == reference.string) continue
                val register = (instruction as OneRegisterInstruction).registerA
                val newReference = ImmutableStringReference(replaced)
                val newInstruction = if (instruction.opcode == Opcode.CONST_STRING_JUMBO || register > 255) {
                    BuilderInstruction31c(Opcode.CONST_STRING_JUMBO, register, newReference)
                } else {
                    BuilderInstruction21c(Opcode.CONST_STRING, register, newReference)
                }
                method.replaceInstruction(index, newInstruction)
                rewritten++
            }
        }
        for (field in mutableClass.staticFields) {
            val initial = field.initialValue as? StringEncodedValue ?: continue
            val replaced = initial.value.replaceHosts(hosts)
            if (replaced == initial.value) continue
            field.initialValue = MutableStringEncodedValue(ImmutableStringEncodedValue(replaced))
            rewritten++
        }
    }
    return HostRewrite(rewritten, alreadyPatched)
}
