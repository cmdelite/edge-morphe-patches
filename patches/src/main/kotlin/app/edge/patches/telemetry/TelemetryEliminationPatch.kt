// Telemetry elimination for Microsoft Edge.
// The exact-literal endpoint replacement base was adapted from
// quantavil/edge-morphe-patches (GPL-3.0) TelemetryEliminationPatch.kt, then replaced with
// the substring host rewriting and `.invalid` marker design ported from
// weird-aftertaste/quetta-privacy-patches (GPL-3.0-only) DexHosts.kt / EndpointsPatches.kt.
// Adjust, UMA and native-library handling are Edge-specific (see edge-re-report.md).

package app.edge.patches.telemetry

import app.edge.patches.shared.Constants
import app.edge.patches.shared.neutralizeResidualDexHosts
import app.edge.patches.shared.rewriteHosts
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import java.util.logging.Logger

private const val ADJUST_CLIENT_CLASS = "Lcom/adjust/sdk/Adjust;"
private const val ADJUST_MANAGER_CLASS = "Lcom/microsoft/edge/adjust/AdjustManager;"
private const val UMA_RECORDER_STRING = "cr_CachingUmaRecorder"

private val logger = Logger.getLogger("TelemetryEliminationPatch")

/**
 * Names of Adjust SDK entry points that schedule or send tracking work.
 * Callback-based getters are intentionally left alone: Edge's native bridge
 * calls `getAdid(listener)` and expects the listener contract to behave
 * normally, while no SDK is ever initialized after `AdjustManager.a` is
 * short-circuited.
 */
private val ADJUST_BLOCKED_PREFIXES = listOf(
    "initSdk",
    "onResume",
    "onPause",
    "onStop",
    "track",
    "set",
    "send",
    "gdpr",
    "appWillOpenUrl",
    "addGlobal",
    "enable",
    "disable",
    "setReferrer",
)

@Suppress("unused")
val telemetryEliminationPatch = bytecodePatch(
    name = "Telemetry elimination",
    description = "Neutralises Edge telemetry and attribution: rewrites every dex string " +
        "containing Adjust, OneCollector, Vortex, AppCenter and MSN telemetry hosts to " +
        "non-resolvable '.invalid' placeholders (including full URL literals), disables " +
        "Adjust initialisation and tracking entry points, short-circuits the UMA recorder, " +
        "and strips the matching endpoints from native lib*.so files, assets (including the " +
        "PDF WebAssembly module) and raw dex string pools.",
    default = true,
) {
    compatibleWith(Constants.EDGE_COMPATIBILITY, Constants.EDGE_CANARY_COMPATIBILITY)
    dependsOn(nativeTelemetryEndpointsPatch)

    execute {
        // 1. Rewrite every string constant containing a telemetry/attribution host.
        val hostRewrite = rewriteHosts(TELEMETRY_HOSTS)
        if (hostRewrite.rewritten > 0) {
            logger.info("Rewrote ${hostRewrite.rewritten} dex string(s) containing telemetry hosts")
        } else if (hostRewrite.alreadyPatched) {
            logger.info("Telemetry endpoint markers already present - skipping host rewrite")
        }

        // 2. Stop Edge's Adjust initialization.
        var adjustManagerPatched = false
        mutableClassDefByOrNull(ADJUST_MANAGER_CLASS)?.let { manager ->
            manager.methods.firstOrNull {
                it.name == "a" && it.returnType == "V" && it.parameterTypes.size == 1
            }?.let { method ->
                method.returnEarly()
                adjustManagerPatched = true
                logger.info("Short-circuited AdjustManager.a(Application)")
            }
        }

        // 3. Short-circuit Adjust SDK tracking entry points.
        var adjustMethodsPatched = 0
        mutableClassDefByOrNull(ADJUST_CLIENT_CLASS)?.let { adjustClass ->
            adjustClass.methods.forEach { method ->
                if (method.name.startsWith("<") || method.implementation == null) return@forEach
                if (method.returnType != "V") return@forEach
                if (ADJUST_BLOCKED_PREFIXES.none { method.name.startsWith(it) }) return@forEach
                method.returnEarly()
                adjustMethodsPatched++
            }
        }

        // 4. Short-circuit Chromium UMA histogram recording.
        val umaClasses = classDefByStrings(UMA_RECORDER_STRING, app.morphe.patcher.StringComparisonType.CONTAINS)
        if (umaClasses.isEmpty()) {
            logger.warning("UMA recorder class not found - native UMA may be absent in this build")
        }

        var umaMethodsPatched = 0
        for (umaClassDef in umaClasses) {
            val mutable = mutableClassDefByOrNull(umaClassDef.type) ?: continue

            // Every void method on the recorder is a record/flush operation. The
            // constructor and static initializer are excluded.
            mutable.methods.forEach { method ->
                if (method.name.startsWith("<") || method.implementation == null) return@forEach
                if (method.returnType != "V") return@forEach
                method.returnEarly()
                umaMethodsPatched++
            }

            // The recorder owns a bridge object (`f`) whose void methods forward
            // to native UMA. Short-circuit that bridge too, including its static
            // user-action forwarder used by the caching path.
            val bridgeType = mutable.fields.firstOrNull { field ->
                field.name == "f" && field.type.startsWith("L")
            }?.type
            if (bridgeType != null) {
                mutableClassDefByOrNull(bridgeType)?.let { bridge ->
                    bridge.methods.forEach { method ->
                        if (method.name.startsWith("<") || method.implementation == null) return@forEach
                        if (method.returnType != "V") return@forEach
                        method.returnEarly()
                        umaMethodsPatched++
                    }
                }
            }
        }

        if (hostRewrite.rewritten == 0 &&
            !hostRewrite.alreadyPatched &&
            adjustMethodsPatched == 0 &&
            umaMethodsPatched == 0 &&
            !adjustManagerPatched
        ) {
            throw PatchException(
                "No telemetry endpoints or tracking classes found - telemetry implementation may have changed"
            )
        }

        logger.info(
            "Telemetry elimination complete: dexStrings=${hostRewrite.rewritten}, " +
                "adjustManager=$adjustManagerPatched, adjustMethods=$adjustMethodsPatched, " +
                "umaMethods=$umaMethodsPatched"
        )
    }

    finalize {
        // Classes moved to the new dex leave their original host literals behind in the
        // source dex string pools. Rewrite those residual copies in place so no telemetry
        // host survives anywhere in the final APK.
        val residual = neutralizeResidualDexHosts(TELEMETRY_HOSTS)
        if (residual > 0) {
            logger.info("Neutralised $residual residual telemetry host string(s) in original dex pools")
        }
    }
}
