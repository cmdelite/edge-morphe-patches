package app.edge.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.SupportedAbi

object Constants {
    const val EDGE_PACKAGE = "com.microsoft.emmx"
    const val EDGE_CANARY_PACKAGE = "com.microsoft.emmx.canary"

    const val EXTENSION_BUNDLE = "extensions/extension.mpe"
    const val EDGE_POLICY_CLASS = "Lapp/edge/extension/EdgePolicy;"

    /**
     * Microsoft Edge Stable. The APK used to develop and verify these patches is the
     * arm64-v8a APKMirror build 159.0.4402.85 (versionCode 440208505), SHA-256
     * 03E8CF84CB02914C0EECAD1830729671F807F025A1E4E9971F8157A3FCE1BF9C.
     */
    val EDGE_COMPATIBILITY = Compatibility(
        name = "Microsoft Edge",
        packageName = EDGE_PACKAGE,
        apkFileType = ApkFileType.APK,
        appIconColor = 0x0F6CBD,
        targets = listOf(
            AppTarget(
                version = "159.0.4402.85",
                versionCodes = mapOf(
                    SupportedAbi.ARM64_V8A to 440208505,
                ),
            ),
        ),
    )

    /**
     * Microsoft Edge Canary 159. Canary ships more frequently and re-obfuscates classes
     * between builds, so the patches use structural fingerprints wherever possible and
     * treat missing optional components as non-fatal. Marked experimental until verified
     * against a Canary APK in CI.
     */
    val EDGE_CANARY_COMPATIBILITY = Compatibility(
        name = "Microsoft Edge Canary",
        packageName = EDGE_CANARY_PACKAGE,
        apkFileType = ApkFileType.APK,
        appIconColor = 0x0F6CBD,
        targets = listOf(
            AppTarget(
                version = "159.0.4399.0",
                isExperimental = true,
            ),
        ),
    )
}
