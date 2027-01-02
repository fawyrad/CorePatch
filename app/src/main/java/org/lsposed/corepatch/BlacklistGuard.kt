package org.lsposed.corepatch

import io.github.libxposed.api.XposedInterface
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicBoolean

/** All mutating CorePatch interceptors pass through this gate, before either callback. */
internal object BlacklistGuard {
    private val unavailableApkLogged = AtomicBoolean()
    private val resolutionFailureLogged = AtomicBoolean()
    fun <T> withCall(chain: XposedInterface.Chain, action: (Boolean) -> T): T {
        if (BlacklistScope.isBlocked) return action(true)
        val packages = Config.getHookBlacklistedApps()
        if (packages.isEmpty()) return action(false)
        // Resolving APK metadata must itself run without CorePatch modifications.
        val excluded = BlacklistScope.run(true) {
            runCatching {
                BlacklistPackages.contains(
                    packages, chain.executable, chain.thisObject, chain.args
                )
            }.getOrElse { failure ->
                if (failure is FileNotFoundException || failure is ApkMetadataUnavailableException) {
                    // Missing files and native asset I/O failures leave identity unknown.
                    // Keep callbacks excluded and retain a separate budget for other errors.
                    if (unavailableApkLogged.compareAndSet(false, true)) {
                        XposedHelper.log(
                            "Blacklist APK metadata unavailable; keeping system behavior: ${failure.message}"
                        )
                    }
                } else if (resolutionFailureLogged.compareAndSet(false, true)) {
                    XposedHelper.log("Blacklist metadata lookup failed; keeping system behavior", failure)
                }
                true
            }
        }
        return BlacklistScope.run(excluded) { action(excluded) }
    }
}
