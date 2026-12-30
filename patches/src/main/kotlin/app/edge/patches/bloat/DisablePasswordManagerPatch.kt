package app.edge.patches.bloat

import app.edge.patches.shared.Constants
import app.edge.patches.shared.disableManifestComponents
import app.edge.patches.shared.hookPrefBooleanRead
import app.edge.patches.shared.hookPrefBooleanWrite
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireClass
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import java.util.logging.Logger

private const val PASSWORD_SETTINGS_BRIDGE =
    "Lorg/chromium/chrome/browser/password_manager/EdgePasswordSettingsBridge;"

private val logger = Logger.getLogger("DisablePasswordManagerPatch")

private val passwordManagerComponents = resourcePatch {
    execute {
        val disabled = disableManifestComponents(
            listOf(
                "Lorg/chromium/chrome/browser/edge_passwords/autofill_provider/ui/EdgeAutofillAuthActivity;",
                "Lorg/chromium/chrome/browser/edge_passwords/import_passwords/ImportPasswordActivity;",
                "Lorg/chromium/chrome/browser/password_manager/settings/edge/EdgeAddPasswordActivity;",
                "Lorg/chromium/chrome/browser/password_manager/settings/edge/EdgeEditPasswordActivity;",
                "Lorg/chromium/chrome/browser/edge_autofill/EdgeAutofillService;",
            )
        )
        logger.info("Disabled password-manager manifest components: ${disabled.joinToString()}")
    }
}

@Suppress("unused")
val disablePasswordManagerPatch = bytecodePatch(
    name = "Disable Password Manager",
    description = "Aggressively removes Edge Password Manager and its autofill integration: " +
        "stubs the password settings bridge, disables the autofill service and password " +
        "activities in the manifest, hides password/autofill settings entries, and locks " +
        "password-related preferences off through PrefService.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    dependsOn(passwordManagerComponents)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        val bridge = requireClass(PASSWORD_SETTINGS_BRIDGE)
        bridge.methods.firstOrNull {
            it.name == "b" && it.returnType == "Z" && it.parameterTypes.isEmpty()
        }?.returnEarly(false) ?: error("EdgePasswordSettingsBridge.b() not found")
        bridge.methods.firstOrNull {
            it.name == "d" && it.returnType == "V" &&
                it.parameterTypes.map { type -> type.toString() } == listOf("Z")
        }?.returnEarly() ?: error("EdgePasswordSettingsBridge.d(Z) not found")
        bridge.methods.firstOrNull {
            it.name == "isAutofillAuthEnabled" && it.returnType == "Z" && it.parameterTypes.isEmpty()
        }?.returnEarly(false)
        bridge.methods.firstOrNull {
            it.name == "isAutofillAuthEnforcedByPolicy" && it.returnType == "Z" &&
                it.parameterTypes.isEmpty()
        }?.returnEarly(false)

        hookPreferenceVisibility("hidePasswordManagerPreference", "password_manager")
        hookPrefBooleanRead("passwordBool", "password_manager")
        hookPrefBooleanWrite("passwordWrite")

        logger.info("Disabled Password Manager bridge, settings entries and preferences")
    }
}
