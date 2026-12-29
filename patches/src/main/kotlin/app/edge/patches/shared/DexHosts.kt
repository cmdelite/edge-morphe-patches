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
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Adler32

/**
 * Builds a same-length, RFC 2606 `.invalid` placeholder for [host].
 *
 * Equal length is what makes the same replacement safe inside native ELF libraries:
 * changing the byte length of a string constant would shift every following offset in
 * the shared object and break `dlopen`.
 */
fun deadHost(host: String): String {
    require(host.length >= 9) { "host too short to neutralise: $host" }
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

/** Recomputes a dex header signature (SHA-1) and checksum (Adler-32) after equal-length edits. */
private fun refreshDexHeader(bytes: ByteArray) {
    if (bytes.size < 0x70) return
    if (bytes[0] != 'd'.code.toByte() || bytes[1] != 'e'.code.toByte() ||
        bytes[2] != 'x'.code.toByte() || bytes[3] != '\n'.code.toByte()
    ) {
        return
    }

    val digest = MessageDigest.getInstance("SHA-1")
    digest.update(bytes, 32, bytes.size - 32)
    val sha1 = digest.digest()
    System.arraycopy(sha1, 0, bytes, 12, 20)

    val adler = Adler32()
    adler.update(bytes, 12, bytes.size - 12)
    val checksum = adler.value.toInt()
    bytes[8] = (checksum and 0xFF).toByte()
    bytes[9] = ((checksum ushr 8) and 0xFF).toByte()
    bytes[10] = ((checksum ushr 16) and 0xFF).toByte()
    bytes[11] = ((checksum ushr 24) and 0xFF).toByte()
}

private fun readIntLE(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)

/** Offset of the MUTF-8 payload of string_ids[index], after its uleb128 utf16 size. */
private fun dexStringDataOffset(bytes: ByteArray, index: Int): Int {
    val stringIdsOff = readIntLE(bytes, 0x3C)
    var offset = readIntLE(bytes, stringIdsOff + index * 4)
    while (true) {
        val b = bytes[offset].toInt() and 0xFF
        offset++
        if (b and 0x80 == 0) break
    }
    return offset
}

private fun replaceHostsInString(value: String, replacement: (String) -> String, hosts: List<Pair<String, String>>): String {
    var result = value
    for ((from, _) in hosts) {
        if (result.contains(from)) result = result.replace(from, replacement(from))
    }
    return result
}

/** Candidate rewrites of one host-bearing string, in preference order. */
private fun residualHostCandidates(value: String, hosts: List<Pair<String, String>>): List<String> {
    if (!value.all { it.code < 128 }) return emptyList()
    if (hosts.none { value.contains(it.first) }) return emptyList()

    val candidates = LinkedHashSet<String>()

    // Preferred: the same `.invalid` marker used for live dex strings when it fits the
    // sorted string_ids neighbourhood.
    candidates += replaceHostsInString(value, ::deadHost, hosts)

    // Fallback for tight lexicographic neighbourhoods (for example a plain hostname
    // surrounded by longer `app...` strings): changing the final character of each host
    // to a digit removes the hostname and puts the TLD outside the DNS root zone while
    // keeping the surrounding prefix and sort position intact.
    for (digit in "0123456789") {
        candidates += replaceHostsInString(value, { host -> host.dropLast(1) + digit }, hosts)
    }

    return candidates.filter { candidate ->
        candidate != value &&
            candidate.length == value.length &&
            hosts.none { (host, _) -> candidate.contains(host) }
    }
}

/**
 * Neutralises telemetry host strings that remain in the original dex string pools.
 *
 * When a bytecode patch edits a class, the patcher moves that class to a new dex file and
 * strips its old definition from the original dex, but the original dex string pool is kept.
 * Any host literals that were referenced by the moved class therefore stay behind as
 * unreferenced strings. This walks the patcher's memory-mapped original dex buffers and
 * rewrites every remaining host-bearing string in place. Replacements are equal length ASCII,
 * so string data item sizes, offsets and all string indices remain valid.
 *
 * DEX requires `string_ids` to stay sorted, so each replacement is checked against its
 * immediate sorted neighbours (and adjacent replaced strings are solved together). Headers
 * are refreshed afterwards so ART and static scanners accept the repacked dex files.
 */
fun BytecodePatchContext.neutralizeResidualDexHosts(hosts: List<Pair<String, String>>): Int {
    val mappings = runCatching {
        val field = BytecodePatchContext::class.java.getDeclaredField("originalDexMappings")
        field.isAccessible = true
        field.get(this) as? Map<*, *>
    }.getOrNull() ?: return 0

    var rewritten = 0
    for (value in mappings.values) {
        val mapped = value ?: continue
        // MappedFile is internal to the patcher module, so read its buffer reflectively.
        val buffer = runCatching {
            val getter = mapped.javaClass.getMethod("getBuffer")
            getter.isAccessible = true
            getter.invoke(mapped) as? ByteBuffer
        }.getOrNull() ?: continue
        val size = buffer.capacity()
        if (size < 0x70) continue

        val bytes = ByteArray(size)
        val view = buffer.duplicate()
        view.position(0)
        view.get(bytes)

        if (bytes[0] != 'd'.code.toByte() || bytes[1] != 'e'.code.toByte() ||
            bytes[2] != 'x'.code.toByte() || bytes[3] != '\n'.code.toByte()
        ) {
            continue
        }

        val dex = DexBackedDexFile(Opcodes.getDefault(), ByteBuffer.wrap(bytes))
        val stringCount = dex.stringSection.size
        val strings = Array(stringCount) { dex.stringSection[it] }

        // Group every host-bearing string, including consecutive string_ids neighbours, so
        // their replacements can be chosen without breaking the sorted string table.
        val targetIndices = strings.indices.filter { index ->
            val text = strings[index]
            text.all { it.code < 128 } && hosts.any { (host, _) -> text.contains(host) }
        }
        if (targetIndices.isEmpty()) continue

        val replacements = HashMap<Int, String>()
        var cursor = 0
        while (cursor < targetIndices.size) {
            val blockStart = cursor
            while (cursor + 1 < targetIndices.size &&
                targetIndices[cursor + 1] == targetIndices[cursor] + 1
            ) {
                cursor++
            }
            val blockEnd = cursor
            cursor++

            val indices = targetIndices.subList(blockStart, blockEnd + 1)
            val lower = if (indices.first() > 0) strings[indices.first() - 1] else null
            val upper = if (indices.last() + 1 < stringCount) strings[indices.last() + 1] else null
            val options = indices.map { residualHostCandidates(strings[it], hosts) }
            val chosen = arrayOfNulls<String>(indices.size)

            fun solve(position: Int, previous: String?): Boolean {
                if (position == indices.size) return true
                for (candidate in options[position]) {
                    if (previous != null && candidate <= previous) continue
                    if (upper != null && candidate >= upper) continue
                    chosen[position] = candidate
                    if (solve(position + 1, candidate)) return true
                }
                chosen[position] = null
                return false
            }

            if (!solve(0, lower)) {
                error(
                    "Unable to find an order-preserving telemetry placeholder for " +
                        "\"${strings[indices.first()]}\""
                )
            }
            for (position in indices.indices) {
                replacements[indices[position]] = chosen[position]!!
            }
        }

        for ((index, replacement) in replacements) {
            val original = strings[index]
            val payload = dexStringDataOffset(bytes, index)
            val originalBytes = original.toByteArray(Charsets.US_ASCII)
            // Sanity-check that the string table points at the expected payload.
            for (i in originalBytes.indices) {
                require(bytes[payload + i] == originalBytes[i]) {
                    "DEX string payload mismatch at index $index"
                }
            }
            val replacementBytes = replacement.toByteArray(Charsets.US_ASCII)
            System.arraycopy(replacementBytes, 0, bytes, payload, replacementBytes.size)
        }

        refreshDexHeader(bytes)
        val out = buffer.duplicate()
        out.position(0)
        out.put(bytes)
        runCatching {
            val force = mapped.javaClass.getMethod("force")
            force.isAccessible = true
            force.invoke(mapped)
        }
        rewritten += replacements.size
    }
    return rewritten
}

private fun countOccurrences(haystack: String, needle: String): Int {
    var count = 0
    var searchFrom = 0
    while (true) {
        val hit = haystack.indexOf(needle, searchFrom)
        if (hit < 0) return count
        count++
        searchFrom = hit + needle.length
    }
}
