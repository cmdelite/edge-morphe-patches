package app.edge.patches.accounts

import app.edge.patches.shared.Constants
import app.edge.patches.shared.hookPreferenceVisibility
import app.edge.patches.shared.requireClass
import app.edge.patches.shared.requireMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private const val SIGN_IN_ACTIVITY =
    "Lorg/chromium/chrome/browser/edge_signin/auth/EdgeSignInActivity;"
private const val SIGN_IN_FLOW_ACTIVITY =
    "Lorg/chromium/chrome/browser/edge_signin/auth/EdgeSignInFlowActivity;"
private const val SIGN_IN_MANAGER =
    "Lorg/chromium/chrome/browser/edge_signin/auth/EdgeSignInManager;"

private val logger = Logger.getLogger("RemoveAccountsPatch")

/**
 * Finishes a sign-in activity as soon as it is created. This catches direct intents that
 * bypass the static sign-in launchers (for example the shared-device and system-account
 * flows) without disabling the manifest component, which could crash callers.
 */
private fun app.morphe.patcher.util.proxy.mutableTypes.MutableClass.finishOnCreate() {
    val create = methods.firstOrNull {
        it.name == "onMAMCreate" &&
            it.returnType == "V" &&
            it.parameterTypes.size == 1 &&
            it.parameterTypes[0].toString() == "Landroid/os/Bundle;" &&
            it.implementation != null
    } ?: throw PatchException("Required onMAMCreate(Bundle) method was not found in $type")
    // The Intune MAM wrapper routes Activity.onCreate through super.onMAMCreate(); returning
    // before that call would skip Activity.onCreate() and crash with SuperNotCalledException.
    // Finish immediately after the super call so the activity closes without setting up UI.
    val superCallIndex = create.implementation!!.instructions.indexOfFirst { instruction ->
        if (instruction.opcode != Opcode.INVOKE_SUPER) return@indexOfFirst false
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        reference?.name == "onMAMCreate" &&
            reference.parameterTypes.size == 1 &&
            reference.parameterTypes[0].toString() == "Landroid/os/Bundle;"
    }
    if (superCallIndex < 0) {
        throw PatchException("super.onMAMCreate(Bundle) call was not found in $type")
    }
    create.addInstructions(
        superCallIndex + 1,
        """
            invoke-virtual {p0}, Landroid/app/Activity;->finish()V
            return-void
        """.trimIndent(),
    )
}

@Suppress("unused")
val removeAccountsPatch = bytecodePatch(
    name = "Remove Accounts and Sign-In",
    description = "Blocks Microsoft account sign-in throughout Edge, hides account and sync " +
        "settings, and closes sign-in pages as soon as they open. Browsing, profiles and " +
        "Android system sign-in dialogs still work, and account data already on the device " +
        "is not deleted.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        // Edge's own kill switch (PrefService key edge.block_signin.enabled) is checked by
        // the sign-in preference, the NTP account header, the first-run sign-in page and
        // the MSN sign-in entry point. Force it on so every caller treats sign-in as blocked.
        requireClass(SIGN_IN_MANAGER)
            .requireMethod("o", "Z", emptyList())
            .returnEarly(true)
        logger.info("Enabled Edge's sign-in kill switch")

        // Every in-app sign-in entry point funnels through these two static launchers.
        val signInActivity = requireClass(SIGN_IN_ACTIVITY)
        signInActivity.requireMethod(
            "Q1",
            "V",
            listOf("I", "Landroid/content/Context;"),
        ).returnEarly()
        signInActivity.requireMethod(
            "R1",
            "V",
            listOf("Landroid/content/Context;", "I", "Lpon;"),
        ).returnEarly()
        signInActivity.finishOnCreate()

        requireClass(SIGN_IN_FLOW_ACTIVITY).finishOnCreate()
        logger.info("Neutralized Edge sign-in activities and launchers")

        // Hide account/sign-in/sync rows in Edge's main settings and sync & services pages.
        hookPreferenceVisibility("hideAccountPreference", "accounts")
        logger.info("Hid account and sign-in settings entries")
    }
}
