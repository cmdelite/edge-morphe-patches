package app.edge.patches.shared

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import org.w3c.dom.Element

private val COMPONENT_TAGS = setOf("activity", "activity-alias", "service", "receiver", "provider")

/** Normalizes a class descriptor (`Lfoo/Bar;`) to a dotted Android component name. */
fun descriptorToComponentName(descriptor: String): String =
    descriptor.removePrefix("L").removeSuffix(";").replace('/', '.')

/**
 * Sets `android:enabled="false"` on the given manifest components and returns the names
 * that were found. Throws when none of [descriptors] exist so an opt-in patch cannot
 * silently become a no-op.
 */
fun ResourcePatchContext.disableManifestComponents(descriptors: Collection<String>): List<String> {
    val targets = descriptors.map(::descriptorToComponentName).toSet()
    val found = LinkedHashSet<String>()
    document("AndroidManifest.xml").use { document ->
        val packageName = document.documentElement.getAttribute("package")
        val nodes = document.getElementsByTagName("*")
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            if (element.tagName !in COMPONENT_TAGS) continue
            val rawName = element.getAttribute("android:name")
            if (rawName.isEmpty()) continue
            val name = when {
                rawName.startsWith(".") -> packageName + rawName
                !rawName.contains('.') -> "$packageName.$rawName"
                else -> rawName
            }
            if (name in targets) {
                element.setAttribute("android:enabled", "false")
                found += name
            }
        }
    }
    if (found.isEmpty()) {
        throw PatchException(
            "None of the expected manifest components were found: ${targets.joinToString()}"
        )
    }
    return found.toList()
}
