package org.lsposed.corepatch

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.libxposed.service.XposedServiceHelper.OnServiceListener

class App : Application(), OnServiceListener {

    companion object {
        @Volatile var rwPrefs: SharedPreferences? = null
        @Volatile var mService: XposedService? = null
        @Volatile var reloadListener: () -> Unit = {}

        fun isServiceAvailable(): Boolean {
            val service = mService ?: return false
            val preferences = rwPrefs ?: return false
            return try {
                "system" in service.scope && service === mService && preferences === rwPrefs
            } catch (_: RuntimeException) {
                // The binder may die between reading mService and querying its scope.
                false
            }
        }
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        synchronized(this) {
            rwPrefs = null
            mService = service
            rwPrefs = runCatching { service.getRemotePreferences("conf") }.getOrNull()
            reloadListener()
        }
    }

    override fun onServiceDied(service: XposedService) {
        synchronized(this) {
            if (mService !== service) return
            mService = null
            rwPrefs = null
            reloadListener()
        }
    }
}
