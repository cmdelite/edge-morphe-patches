package app.edge.patches.misc

// Local WebAPK architecture adapted from vortexnode/SBrowserX (GPL-3.0); see CREDITS.md.

import app.edge.patches.shared.Constants
import app.edge.patches.shared.allClassDefs
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element
import java.util.logging.Logger

private const val TAG = "EnableLocalWebApkPatch"
private const val WEBAPK_HOOK_CLASS = "Lapp/edge/extension/webapk/WebApkHook;"
private const val WEBAPK_UI_HOOK_CLASS = "Lapp/edge/extension/webapk/WebApkUiHook;"
private const val WEBAPK_REGISTRY_CLASS = "Lapp/edge/extension/webapk/WebApkRegistry;"
private const val WEB_CONTENTS_TYPE = "Lorg/chromium/content_public/browser/WebContents;"
private const val MEDIATOR_TYPE = "Lorg/chromium/components/webapps/AddToHomescreenMediator;"
private const val VIEW_ON_CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"
private const val STOCK_PWA_BOTTOM_SHEET_INSTALL = 0x11f
private const val STOCK_MEDIATOR_INSTALL = 0x11e
// Must match WebApkPackageValidator.SHELL_QUERY_ACTION and the marker intent-filter in
// WebApkManifestWriter. Keeps local WebAPK shells visible without QUERY_ALL_PACKAGES.
private const val WEBAPK_SHELL_QUERY_ACTION = "app.edge.webapk.SHELL"
private val logger = Logger.getLogger(TAG)

/**
 * Adds an intent query for the local WebAPK marker filter. Android package visibility then
 * exposes locally installed WebAPK shells to Edge even if the "Hide Installed Apps from
 * Edge" patch removed QUERY_ALL_PACKAGES.
 */
private val webApkManifestQueries = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { document ->
            val manifest = document.documentElement
                ?: throw PatchException("AndroidManifest.xml has no document element")
            val existing = document.getElementsByTagName("queries")
            var queries = if (existing.length > 0) existing.item(0) as? Element else null
            if (queries == null) {
                queries = document.createElement("queries")
                val application = document.getElementsByTagName("application").item(0)
                if (application != null) {
                    manifest.insertBefore(queries, application)
                } else {
                    manifest.appendChild(queries)
                }
            }
            val intents = queries.getElementsByTagName("intent")
            var alreadyPresent = false
            for (index in 0 until intents.length) {
                val intent = intents.item(index) as? Element ?: continue
                val actions = intent.getElementsByTagName("action")
                for (actionIndex in 0 until actions.length) {
                    val action = actions.item(actionIndex) as? Element ?: continue
                    if (action.getAttribute("android:name") == WEBAPK_SHELL_QUERY_ACTION) {
                        alreadyPresent = true
                    }
                }
            }
            if (!alreadyPresent) {
                val intent = document.createElement("intent")
                val action = document.createElement("action")
                action.setAttribute("android:name", WEBAPK_SHELL_QUERY_ACTION)
                intent.appendChild(action)
                queries.appendChild(intent)
            }
        }
    }
}

private fun ClassDef.containsString(value: String): Boolean =
    methods.any { method ->
        method.implementation?.instructions?.any { instruction ->
            val reference = (instruction as? ReferenceInstruction)?.reference
            reference is StringReference && reference.string == value
        } ?: false
    }

private fun Method.referencesMethod(
    definingClass: String,
    name: String,
): Boolean = implementation?.instructions?.any { instruction ->
    val reference = (instruction as? ReferenceInstruction)?.reference
    reference is MethodReference &&
        reference.definingClass == definingClass &&
        reference.name == name
} ?: false

private fun ClassDef.implementsInterface(name: String): Boolean =
    interfaces.any { it == name }

private fun ClassDef.hasFieldOfType(type: String): Boolean =
    fields.any { it.type == type }

private fun Method.hasNarrowLiteral(value: Int): Boolean =
    implementation?.instructions?.any { instruction ->
        instruction is NarrowLiteralInstruction && instruction.narrowLiteral == value
    } ?: false

private fun Method.vjoInvokeIndexes(): List<Int> {
    val instructions = implementation?.instructions ?: return emptyList()
    return instructions.mapIndexedNotNull { index, instruction ->
        val reference = (instruction as? ReferenceInstruction)?.reference
        if (reference is MethodReference &&
            reference.definingClass == "LJ/N;" &&
            reference.name == "VJO" &&
            reference.parameterTypes.map { it.toString() } ==
            listOf("I", "J", "Ljava/lang/Object;")
        ) {
            index
        } else {
            null
        }
    }
}

/**
 * Replaces the single stock {@code J.N.VJO(int, long, Object)} call in [method] with a
 * typed hook that receives the owner ({@code p0}) in place of the numeric operation code,
 * keeping the original wide native pointer and trailing object argument registers.
 */
private fun hookStockVjoCall(method: MutableMethod, hookSignature: String, label: String) {
    val implementation = method.implementation
        ?: throw PatchException("$label has no implementation")
    val indexes = implementation.instructions.mapIndexedNotNull { index, instruction ->
        val reference = (instruction as? ReferenceInstruction)?.reference
        if (reference is MethodReference &&
            reference.definingClass == "LJ/N;" &&
            reference.name == "VJO" &&
            reference.parameterTypes.map { it.toString() } ==
            listOf("I", "J", "Ljava/lang/Object;")
        ) {
            index
        } else {
            null
        }
    }
    if (indexes.size != 1) {
        throw PatchException("Expected one stock VJO call in $label, found ${indexes.size}")
    }
    val index = indexes.single()
    val invoke = implementation.instructions[index] as? FiveRegisterInstruction
        ?: throw PatchException("Unexpected stock VJO call shape in $label")
    if (invoke.registerCount != 4) {
        throw PatchException("Unexpected stock VJO argument count in $label: ${invoke.registerCount}")
    }
    var parameterWidth = 0
    for (descriptor in method.parameterTypes) {
        val text = descriptor.toString()
        parameterWidth += if (text == "J" || text == "D") 2 else 1
    }
    val isStatic = (method.accessFlags and 0x8) != 0
    val ownerRegister = implementation.registerCount - parameterWidth - if (isStatic) 0 else 1
    hookVjo(
        method,
        index,
        "invoke-static {v$ownerRegister, v${invoke.registerD}, v${invoke.registerE}, " +
            "v${invoke.registerF}}, $WEBAPK_UI_HOOK_CLASS->$hookSignature",
        label,
    )
}

private fun hookVjo(method: MutableMethod, index: Int, instruction: String, label: String) {
    method.replaceInstruction(index, instruction)
    logger.info("Hooked $label")
}

private fun ClassDef.hasValidatorMethod(): Boolean =
    methods.any { method ->
        method.name == "d" &&
            method.returnType == "I" &&
            method.parameterTypes.map { it.toString() } ==
            listOf("Landroid/content/Context;", "Ljava/lang/String;") &&
            method.implementation != null
    }

/**
 * Local WebAPK support, adapted from the architecture of vortexnode/SBrowserX
 * (GPL-3.0) and Chromium's WebAPK shell contract. The stock Edge validator
 * (j120.d) checks package metadata and then requires an Edge-server-signed APK
 * (or the org.chromium.webapk legacy two-signature exception). This patch
 * inserts a narrow hook at the start of that validator:
 *
 *   - non-local package names fall through to the stock validator unchanged;
 *   - packages named <hostPackage>.webapk.* with a valid local signature,
 *     single-APK layout, non-empty startUrl and consistent scope are accepted
 *     with result 3 (same "trusted local WebAPK" result as stock's legacy path,
 *     which also bypasses the shell-version deprecation branch);
 *   - malformed/split/foreignly-signed local-prefix packages are rejected with 0.
 */
@Suppress("unused")
val enableLocalWebApkPatch = bytecodePatch(
    name = "Install Websites as Standalone Apps",
    description = "Lets you install a website from Edge as its own app, with a home screen " +
        "icon and a standalone window that opens without the address bar. The app is " +
        "built and signed on your device; regular shortcuts and other Edge install flows " +
        "still work as before.",
    default = false,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY)
    extendWith(Constants.EXTENSION_BUNDLE)
    dependsOn(webApkManifestQueries)

    execute {
        val classes = allClassDefs()
        val validatorClass = classes.firstOrNull { classDef ->
            classDef.containsString("cr_WebApkValidator") &&
                classDef.containsString("org.chromium.webapk.shell_apk.startUrl") &&
                classDef.hasValidatorMethod()
        } ?: throw PatchException(
            "WebAPK validator class was not found - Edge validator plumbing may have changed"
        )
        val validator = mutableClassDefByOrNull(validatorClass.type)
            ?: throw PatchException("Unable to resolve mutable WebAPK validator class")
        val method = validator.methods.firstOrNull { candidate ->
            candidate.name == "d" &&
                candidate.returnType == "I" &&
                candidate.parameterTypes.map { it.toString() } ==
                listOf("Landroid/content/Context;", "Ljava/lang/String;") &&
                candidate.implementation != null
        } ?: throw PatchException("Unable to resolve WebAPK validator method")
        val original = method.implementation?.instructions?.firstOrNull()
            ?: throw PatchException("WebAPK validator method has no implementation")
        val stockLabel = "stock_webapk_validation"
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static {p0, p1}, $WEBAPK_HOOK_CLASS->validateLocalPackage(Landroid/content/Context;Ljava/lang/String;)I
                move-result t0
                if-ltz t0, :$stockLabel
                return t0
            """.trimIndent(),
            ExternalLabel(stockLabel, original),
        )
        logger.info("Hooked local WebAPK validation at ${validatorClass.type}.d(Context, String)")

        val coordinatorClass = classes.firstOrNull { classDef ->
            classDef.type.endsWith("/AddToHomescreenCoordinator;") &&
                classDef.fields.any { field -> field.type == WEB_CONTENTS_TYPE }
        } ?: throw PatchException(
            "AddToHomescreenCoordinator class was not found - Edge install UI may have changed"
        )

        // Hook 1: the add-to-homescreen dispatcher (su0.a(tg5, WindowAndroid, trl, Tab, int)Z
        // in Edge 159). It is located structurally by its "cr_AppInstallMenu" log tag and
        // its construction of AddToHomescreenCoordinator. This covers the universal install
        // bottom sheet and the app-menu install flow. The helper only takes over the install
        // flow (type 2) on an http(s) page; shortcuts (type 1) and other cases fall through.
        val dispatcherClass = classes.firstOrNull { classDef ->
            classDef.containsString("cr_AppInstallMenu") &&
                classDef.methods.any { method ->
                    method.referencesMethod(coordinatorClass.type, "<init>")
                }
        } ?: throw PatchException(
            "Add-to-homescreen dispatcher class was not found - Edge install UI may have changed"
        )
        val dispatcherMethodDef = dispatcherClass.methods.firstOrNull { method ->
            (method.accessFlags and 0x8) != 0 &&
                method.returnType == "Z" &&
                method.parameterTypes.size == 5 &&
                method.parameterTypes.last().toString() == "I" &&
                method.referencesMethod(coordinatorClass.type, "<init>")
        } ?: throw PatchException(
            "Add-to-homescreen dispatcher method was not found in ${dispatcherClass.type}"
        )
        val dispatcher = mutableClassDefByOrNull(dispatcherClass.type)
            ?: throw PatchException("Unable to resolve mutable add-to-homescreen dispatcher")
        val dispatcherMethod = dispatcher.methods.firstOrNull { candidate ->
            candidate.name == dispatcherMethodDef.name &&
                candidate.returnType == dispatcherMethodDef.returnType &&
                candidate.parameterTypes.map { it.toString() } ==
                dispatcherMethodDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve add-to-homescreen dispatcher method")
        val dispatcherOriginal = dispatcherMethod.implementation?.instructions?.firstOrNull()
            ?: throw PatchException("Add-to-homescreen dispatcher method has no implementation")
        val stockInstallLabel = "stock_local_webapk_install"
        dispatcherMethod.addInstructionsWithLabels(
            0,
            """
                invoke-static {p0, p3, p4}, $WEBAPK_UI_HOOK_CLASS->handleTabInstall(Ljava/lang/Object;Ljava/lang/Object;I)Z
                move-result t0
                if-eqz t0, :$stockInstallLabel
                const/4 t1, 0x1
                return t1
            """.trimIndent(),
            ExternalLabel(stockInstallLabel, dispatcherOriginal),
        )
        logger.info(
            "Hooked local WebAPK install dispatch at ${dispatcherClass.type}.${dispatcherMethodDef.name}",
        )

        // Hook 2: AddToHomescreenCoordinator.a(int), which is called directly by the
        // omnibox install button and bypasses the dispatcher above.
        val coordinatorMethodDef = coordinatorClass.methods.firstOrNull { method ->
            (method.accessFlags and 0x8) == 0 &&
                method.returnType == "V" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0].toString() == "I" &&
                method.referencesMethod("LJ/N;", "OIOO")
        } ?: throw PatchException(
            "AddToHomescreenCoordinator install method was not found in ${coordinatorClass.type}"
        )
        val coordinator = mutableClassDefByOrNull(coordinatorClass.type)
            ?: throw PatchException("Unable to resolve mutable AddToHomescreenCoordinator class")
        val coordinatorMethod = coordinator.methods.firstOrNull { candidate ->
            candidate.name == coordinatorMethodDef.name &&
                candidate.returnType == coordinatorMethodDef.returnType &&
                candidate.parameterTypes.map { it.toString() } ==
                coordinatorMethodDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve AddToHomescreenCoordinator install method")
        val coordinatorOriginal = coordinatorMethod.implementation?.instructions?.firstOrNull()
            ?: throw PatchException("AddToHomescreenCoordinator install method has no implementation")
        val stockCoordinatorLabel = "stock_local_webapk_coordinator"
        coordinatorMethod.addInstructionsWithLabels(
            0,
            """
                invoke-static {p0, p1}, $WEBAPK_UI_HOOK_CLASS->handleCoordinatorFlow(Ljava/lang/Object;I)Z
                move-result t0
                if-eqz t0, :$stockCoordinatorLabel
                return-void
            """.trimIndent(),
            ExternalLabel(stockCoordinatorLabel, coordinatorOriginal),
        )
        logger.info(
            "Hooked local WebAPK coordinator at ${coordinatorClass.type}.${coordinatorMethodDef.name}(int)",
        )

        // Hook 3: site-triggered PWA installs (beforeinstallprompt / prompt()) open the PWA
        // bottom sheet instead of the dispatcher. Its install button calls the native
        // add-to-homescreen entry (VJO 0x11f); replace that single call with the local
        // installer and leave the trailing sheet-dismissal code untouched. Chromium only
        // shows this sheet for installable PWAs.
        val bottomSheetMethodPredicate: (Method) -> Boolean = { method ->
            method.name == "onClick" &&
                method.parameterTypes.map { it.toString() } ==
                listOf("Landroid/view/View;") &&
                method.hasNarrowLiteral(STOCK_PWA_BOTTOM_SHEET_INSTALL) &&
                method.vjoInvokeIndexes().size == 1
        }
        val bottomSheetClass = classes.firstOrNull { classDef ->
            classDef.implementsInterface(VIEW_ON_CLICK_LISTENER) &&
                classDef.hasFieldOfType(WEB_CONTENTS_TYPE) &&
                classDef.methods.any(bottomSheetMethodPredicate)
        } ?: throw PatchException(
            "PWA bottom-sheet install controller was not found - Edge install UI may have changed",
        )
        val bottomSheetMethodDef = bottomSheetClass.methods.first(bottomSheetMethodPredicate)
        val bottomSheet = mutableClassDefByOrNull(bottomSheetClass.type)
            ?: throw PatchException("Unable to resolve mutable PWA bottom-sheet controller")
        val bottomSheetMethod = bottomSheet.methods.firstOrNull { candidate ->
            candidate.name == bottomSheetMethodDef.name &&
                candidate.parameterTypes.map { it.toString() } ==
                bottomSheetMethodDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve PWA bottom-sheet onClick method")
        hookStockVjoCall(
            bottomSheetMethod,
            "handlePwaBottomSheetInstall(Ljava/lang/Object;JLjava/lang/Object;)V",
            "PWA bottom-sheet install at ${bottomSheetClass.type}.onClick(View)",
        )

        // Hook 4: remember the WebContents used by the app-banner add-to-homescreen dialog
        // so the dialog handler can find the page URL/title from its mediator.
        val appBannerEntryDef = coordinatorClass.methods.firstOrNull { method ->
            (method.accessFlags and 0x8) != 0 &&
                method.parameterTypes.map { it.toString() } == listOf(WEB_CONTENTS_TYPE) &&
                method.returnType.endsWith("JniPtr;") &&
                method.referencesMethod(coordinatorClass.type, "<init>")
        } ?: throw PatchException(
            "AddToHomescreenCoordinator app-banner entry was not found in ${coordinatorClass.type}",
        )
        val appBannerEntry = coordinator.methods.firstOrNull { candidate ->
            candidate.name == appBannerEntryDef.name &&
                candidate.parameterTypes.map { it.toString() } ==
                appBannerEntryDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve app-banner coordinator entry method")
        appBannerEntry.addInstructions(
            0,
            "invoke-static {p0}, $WEBAPK_UI_HOOK_CLASS->rememberAppBannerWebContents(Ljava/lang/Object;)V",
        )
        logger.info(
            "Hooked app-banner WebContents tracking at ${coordinatorClass.type}.${appBannerEntryDef.name}",
        )

        // Hook 5: the app-banner add-to-homescreen dialog's positive action calls
        // VJO(0x11e, ptr, title). Replace that call with the local installer, gated on the
        // WebAPK / WebAPK_DIY app types so shortcuts and native apps keep stock behaviour.
        val mediatorDialogMethodPredicate: (Method) -> Boolean = { method ->
            method.hasNarrowLiteral(STOCK_MEDIATOR_INSTALL) &&
                method.vjoInvokeIndexes().size == 1 &&
                method.parameterTypes.firstOrNull()?.toString()
                    ?.endsWith("/PropertyModel;") == true
        }
        val mediatorDialogClass = classes.firstOrNull { classDef ->
            classDef.implementsInterface(VIEW_ON_CLICK_LISTENER) &&
                classDef.hasFieldOfType(MEDIATOR_TYPE) &&
                classDef.methods.any(mediatorDialogMethodPredicate)
        } ?: throw PatchException(
            "Add-to-homescreen dialog class was not found - Edge install UI may have changed",
        )
        val mediatorDialogMethodDef =
            mediatorDialogClass.methods.first(mediatorDialogMethodPredicate)
        val mediatorDialog = mutableClassDefByOrNull(mediatorDialogClass.type)
            ?: throw PatchException("Unable to resolve mutable add-to-homescreen dialog class")
        val mediatorDialogMethod = mediatorDialog.methods.firstOrNull { candidate ->
            candidate.name == mediatorDialogMethodDef.name &&
                candidate.returnType == mediatorDialogMethodDef.returnType &&
                candidate.parameterTypes.map { it.toString() } ==
                mediatorDialogMethodDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve add-to-homescreen dialog action method")
        hookStockVjoCall(
            mediatorDialogMethod,
            "handleMediatorAdd(Ljava/lang/Object;JLjava/lang/Object;)V",
            "add-to-homescreen dialog at ${mediatorDialogClass.type}.${mediatorDialogMethodDef.name}",
        )

        // Hook 6: at the entry of Edge's WebappRegistry loader (g(String)), mirror persisted
        // local WebAPK entries into the live in-memory registry maps and prune stale pending
        // placeholders. The original loader still runs unchanged afterwards.
        val registryClass = classes.firstOrNull { classDef ->
            classDef.containsString("webapp_set") &&
                classDef.containsString("pending_placeholder") &&
                classDef.containsString("webapk_manifest_id") &&
                classDef.containsString("local_registration_timestamp")
        } ?: throw PatchException(
            "WebappRegistry class was not found - Edge registry layout may have changed"
        )
        val registryMethodDef = registryClass.methods.firstOrNull { method ->
            (method.accessFlags and 0x8) == 0 &&
                method.returnType == "V" &&
                method.parameterTypes.map { it.toString() } == listOf("Ljava/lang/String;") &&
                method.implementation?.instructions?.any { instruction ->
                    val reference = (instruction as? ReferenceInstruction)?.reference
                    reference is StringReference && reference.string == "webapp_set"
                } ?: false
        } ?: throw PatchException(
            "WebappRegistry loader method was not found in ${registryClass.type}"
        )
        val registry = mutableClassDefByOrNull(registryClass.type)
            ?: throw PatchException("Unable to resolve mutable WebappRegistry class")
        val registryMethod = registry.methods.firstOrNull { candidate ->
            candidate.name == registryMethodDef.name &&
                candidate.returnType == "V" &&
                candidate.parameterTypes.map { it.toString() } ==
                registryMethodDef.parameterTypes.map { it.toString() }
        } ?: throw PatchException("Unable to resolve WebappRegistry loader method")
        registryMethod.addInstructions(
            0,
            "invoke-static {p0}, $WEBAPK_REGISTRY_CLASS->syncLocalRegistry(Ljava/lang/Object;)V",
        )
        logger.info(
            "Hooked live registry sync at ${registryClass.type}.${registryMethodDef.name}(String)",
        )
    }
}
