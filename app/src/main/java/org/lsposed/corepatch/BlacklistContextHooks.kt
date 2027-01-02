package org.lsposed.corepatch

import io.github.libxposed.api.XposedInterface

/** Transparent boundaries give identity-free nested calls the target's deny scope. */
internal object BlacklistContextHooks {
    private val boundaries = mapOf(
        "android.content.pm.PackageParser" to setOf(
            "parsePackage", "parseBaseApk", "parseMonolithicPackage", "parseClusterPackage",
            "parseApkLite", "collectCertificates"
        ),
        "android.content.pm.parsing.ParsingPackageUtils" to setOf(
            "parsePackage", "parseBaseApk", "parseMonolithicPackage", "parseClusterPackage"
        ),
        "android.content.pm.parsing.ApkLiteParseUtils" to setOf(
            "parsePackageLite", "parseApkLite", "parseMonolithicPackageLite", "parseClusterPackageLite"
        ),
        "com.android.internal.pm.parsing.ParsingPackageUtils" to setOf(
            "parsePackage", "parseBaseApk", "parseMonolithicPackage", "parseClusterPackage"
        ),
        "com.android.internal.pm.pkg.parsing.ParsingPackageUtils" to setOf(
            "parsePackage", "parseBaseApk", "parseMonolithicPackage", "parseClusterPackage"
        ),
        "com.android.internal.pm.parsing.ApkLiteParseUtils" to setOf(
            "parsePackageLite", "parseApkLite", "parseMonolithicPackageLite", "parseClusterPackageLite"
        ),
        "com.android.server.pm.parsing.PackageParser2" to setOf("parsePackage"),
        "com.android.internal.pm.parsing.PackageParser2" to setOf("parsePackage"),
        "android.util.apk.ApkSignatureVerifier" to setOf(
            "verify", "verifySignatures", "verifyV1Signature", "verifyV2Signature",
            "verifyV3Signature", "verifyV4Signature", "unsafeGetCertsWithoutVerification"
        ),
        "com.android.server.pm.PackageManagerServiceUtils" to setOf(
            "verifySignatures", "canJoinSharedUserId"
        ),
        "com.android.server.pm.PackageManagerService" to setOf(
            "installPackageLI", "preparePackageLI", "scanPackageLI", "scanPackageDirtyLI"
        ),
        "com.android.server.pm.InstallPackageHelper" to setOf(
            "preparePackage", "preparePackageLI", "scanPackageTracedLI", "scanPackageNewLI",
            "scanPackageOnlyLI", "scanPackageForInitLI", "reconcileInstallPackages"
        ),
        "com.android.server.pm.ReconcilePackageUtils" to setOf("reconcilePackages"),
        "com.android.server.pm.PackageInstallerSession" to setOf(
            "validateApkInstallLocked", "validateInstallLocked", "verify", "verifyNonStaged"
        ),
        "com.android.server.pm.VerifyingSession" to setOf("handleStartVerify"),
        "com.android.server.pm.VerificationParams" to setOf("handleStartCopy")
    )

    fun init() {
        boundaries.forEach { (className, names) ->
            val methods = runCatching {
                XposedHelper.findClassIfExists(className)?.declaredMethods
                    ?.filter { it.name in names } ?: emptyList()
            }.getOrElse {
                XposedHelper.log("Blacklist context class unavailable: $className", it)
                emptyList()
            }
            methods.forEach { method ->
                runCatching {
                    XposedHelper.xposedModule.hook(method).intercept(
                        object : XposedInterface.Hooker {
                            override fun intercept(chain: XposedInterface.Chain): Any? =
                                BlacklistGuard.withCall(chain) { chain.proceed() }
                        }
                    )
                }.onFailure { XposedHelper.log("Blacklist context unavailable: $method", it) }
            }
        }
    }
}
