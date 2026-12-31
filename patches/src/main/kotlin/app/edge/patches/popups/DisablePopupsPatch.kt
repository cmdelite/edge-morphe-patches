package app.edge.patches.popups

import app.edge.patches.shared.Constants
import app.edge.patches.shared.requireClass
import app.edge.patches.shared.requireMethod
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import app.morphe.patcher.util.smali.ExternalLabel
import java.util.logging.Logger

private const val BOTTOM_SHEET_CLASS = "Lid9;"
private const val EDGE_UPSELL_BRIDGE =
    "Lcom/microsoft/edge/components/EdgeUpsellBridge;"
private const val EDGE_UPSELL_WRAPPER =
    "Lcom/microsoft/edge/components/EdgeUpsellWrapper;"

private val logger = Logger.getLogger("DisablePopupsPatch")

@Suppress("unused")
val disablePopupsPatch = bytecodePatch(
    name = "Block Promotional Popups",
    description = "Blocks Edge's promotional and upsell popups, including rewards and widget " +
        "campaign sheets, Edge upsell overlays and Microsoft Autofill upsell prompts. Normal " +
        "screens, permission prompts, downloads and autofill features still work.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)

    execute {
        // All Edge campaign upsell sheets (nqa) and the multilingual autofill
        // upsell sheets extend id9, Edge's Dewey bottom sheet. Skip show() only for those
        // promotional subclasses; every functional bottom sheet keeps working.
        val show = requireClass(BOTTOM_SHEET_CLASS)
            .requireMethod("show", "V", emptyList())
        val original = show.implementation?.instructions?.first()
            ?: error("Dewey bottom sheet show() has no implementation")
        show.addInstructionsWithLabels(
            0,
            """
                invoke-virtual {p0}, Ljava/lang/Object;->getClass()Ljava/lang/Class;
                move-result-object v0
                invoke-virtual {v0}, Ljava/lang/Class;->getName()Ljava/lang/String;
                move-result-object v0
                invoke-static {v0}, ${Constants.EDGE_POLICY_CLASS}->isBlockedPromoPopup(Ljava/lang/String;)Z
                move-result v0
                if-eqz v0, :continue_edge_show
                return-void
            """.trimIndent(),
            ExternalLabel("continue_edge_show", original),
        )
        logger.info("Blocked Edge campaign and autofill promotional bottom sheets")

        // Native Edge upsell overlays (EdgeUpsellBridge.showUpsell) are invoked from C++
        // with an EdgeUpsellWrapper. Returning early suppresses the overlay before any
        // activity/view work happens.
        requireClass(EDGE_UPSELL_BRIDGE)
            .requireMethod("showUpsell", "V", listOf(EDGE_UPSELL_WRAPPER))
            .returnEarly()
        logger.info("Blocked native Edge upsell overlays")
    }
}
