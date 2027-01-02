package org.lsposed.corepatch

import android.annotation.SuppressLint
import android.content.res.XmlResourceParser
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import org.xmlpull.v1.XmlPullParser

/** Reads only the manifest package attribute; never parses or substitutes signatures. */
internal object ApkPackageName {
    private data class Key(val path: String, val modified: Long, val length: Long)
    private val cache = object : LinkedHashMap<Key, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, String>?) = size > 256
    }

    @SuppressLint("PrivateApi", "SoonBlockedPrivateApi")
    fun read(file: File): String? {
        val apk = if (file.isDirectory) File(file, "base.apk") else file
        if (!apk.name.endsWith(".apk")) return null
        if (file.isDirectory && !apk.exists()) return null
        // Installer cleanup can retain a path after its staged APK has gone.
        // Keep identity unknown (not a cache hit or an unselected package).
        if (!apk.isFile) {
            if (!apk.exists()) throw FileNotFoundException("APK package metadata is unavailable: $apk")
            throw IOException("Cannot read APK package metadata: $apk")
        }
        val key = Key(apk.absolutePath, apk.lastModified(), apk.length())
        synchronized(cache) { cache[key]?.let { return it } }
        // ApkAssets exists since API 28. Unlike getPackageArchiveInfo, this does not
        // re-enter package parsing/min-SDK checks while identifying a staged APK.
        val packageName = run {
            val clazz = Class.forName("android.content.res.ApkAssets")
            val assets = try {
                clazz.getDeclaredMethod("loadFromPath", String::class.java)
                    .invoke(null, apk.absolutePath)
            } catch (failure: InvocationTargetException) {
                // Native asset loading can fail even after the file check succeeds.
                // Preserve the cause and leave identity unknown; never cache failure.
                val cause = failure.targetException
                if (cause is IOException) throw ApkMetadataUnavailableException(apk, cause)
                throw failure
            }
            try {
                val parser = clazz.getDeclaredMethod("openXml", String::class.java)
                    .invoke(assets, "AndroidManifest.xml") as XmlResourceParser
                parser.use {
                    var event = it.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && it.name == "manifest") {
                            return@use it.getAttributeValue(null, "package")
                        }
                        event = it.next()
                    }
                    null
                }
            } finally {
                closeAssets(clazz, assets)
            }
        }?.takeIf { it.isNotBlank() }
            ?: throw IOException("APK manifest has no package name: $apk")
        synchronized(cache) { cache[key] = packageName }
        return packageName
    }

    // ApkAssets is not AutoCloseable, even on versions exposing close(). This
    // system-server metadata reader uses optional cleanup: API 28 has no close(),
    // and a hidden-API denial must not replace a manifest result or its exception.
    // Keep the lint exception local to cleanup, not the reader or release build.
    @SuppressLint("BlockedPrivateApi")
    private fun closeAssets(clazz: Class<*>, assets: Any?) {
        runCatching { clazz.getDeclaredMethod("close").invoke(assets) }
    }
}
