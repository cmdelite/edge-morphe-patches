package app.edge.patches.promos

import app.edge.patches.shared.Constants
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import java.util.logging.Logger

private val logger = Logger.getLogger("DisableSignInPromosPatch")

private val PROMO_VIEW_CLASSES = listOf(
    // Personalized sign-in promo hosted on the New Tab Page.
    "Lorg/chromium/chrome/browser/ntp/EdgePersonalizedSigninPromoView;",
    // Sign-in promo shown in the recent-tabs section on the New Tab Page.
    "Lorg/chromium/chrome/browser/ntp/edge_recent/promo/EdgeRecentTabSignInPromoView;",
)

/**
 * Hides a promotional view once it has finished inflating and makes it non-clickable.
 * The view keeps all of its fields initialized, so layout code and findViewById()
 * callers continue to work; it is simply GONE.
 */
private fun MutableClass.hideOnFinishInflate(): Boolean {
    val method = methods.firstOrNull {
        it.name == "onFinishInflate" && it.returnType == "V" && it.implementation != null
    } ?: return false

    // Hide at entry while p0 is still the root promo view. Chrome reuses p0 as a
    // scratch register later in onFinishInflate (for example to hold a child button),
    // so hiding at the tail would target the wrong object.
    method.addInstructions(
        0,
        """
            const/16 t0, 8
            invoke-virtual {p0, t0}, Landroid/view/View;->setVisibility(I)V
            const/4 t0, 0
            invoke-virtual {p0, t0}, Landroid/view/View;->setClickable(Z)V
        """.trimIndent(),
    )
    return true
}

@Suppress("unused")
val disableSignInPromosPatch = bytecodePatch(
    name = "Hide Sign-In Promotions",
    description = "Hides the sign-in suggestions on the New Tab page, including the " +
        "personalized sign-in card and the recent-tabs prompt, and stops them from " +
        "responding to taps. Signing in yourself from Settings or the profile menu still works.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)

    execute {
        var patchedViews = 0

        for (descriptor in PROMO_VIEW_CLASSES) {
            val viewClass = mutableClassDefByOrNull(descriptor) ?: continue

            if (viewClass.hideOnFinishInflate()) {
                patchedViews++
                logger.info("Hidden sign-in promo view $descriptor")
            }

            // EdgeRecentTabSignInPromoView implements OnClickListener and opens the sign-in
            // activity from onClick(); short-circuit it as a second line of defense.
            viewClass.methods.firstOrNull {
                it.name == "onClick" && it.returnType == "V" && it.implementation != null
            }?.let { method ->
                method.returnEarly()
                logger.info("Disabled sign-in promo click handler in $descriptor")
            }
        }

        if (patchedViews == 0) {
            logger.warning("No sign-in promo views found in this build - skipping UI hooks")
        }
    }
}
