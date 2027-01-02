package org.lsposed.corepatch

import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/** Resolves target metadata, never the installer/calling UID or a process name. */
internal object BlacklistPackages {
    private data class Accessors(val fields: List<Field>, val methods: List<Method>)
    private val accessors = ConcurrentHashMap<Class<*>, Accessors>()
    private val packageStrings = setOf(
        "isInstallingAppForbidden", "isStartingAppForbidden",
        "doesSignatureMatchForPermissions", "verifyInstallFromShell", "canJoinSharedUserId"
    )
    private val packageFields = setOf("packageName", "mPackageName", "appPackageName")
    private val pathFields = setOf(
        "codePath", "mCodePath", "baseCodePath", "mBaseCodePath", "baseApkPath", "mBaseApkPath",
        "sourceDir", "publicSourceDir", "splitSourceDirs", "resolvedPath", "resolvedFile",
        "mResolvedBaseFile", "mStageDir", "stageDir", "file", "mFile"
    )
    private val childFields = setOf(
        "pkg", "mPkg", "mPackage", "parsedPackage", "mParsedPackage", "packageSetting",
        "pkgSetting", "mPkgSetting", "mPackageSetting", "pkgInfo", "mPackageInfo", "mPackageLite",
        "packageLite", "origin", "mOrigin", "originInfo", "mOriginInfo", "mSigningPackage",
        "scanRequest", "mScanRequest", "mScanResult", "scanResult", "mInstallRequest", "request", "mRequest",
        "args", "mArgs", "mInstallArgs", "mSessionParams", "mParams", "params", "mChildSessions",
        "packages", "mPackages", "mStorage", "mPackageInfoLite"
    )
    private val getterNames = setOf(
        "getPackageName", "getAndroidPackage", "getPkg", "getParsedPackage", "getPkgSetting",
        "getPackageLite", "getScanResult", "getScanRequest", "getOriginInfo", "getCodePath",
        "getBaseApkPath", "getParsedPackage", "getPackageSetting", "getPackageInfo"
    )

    fun contains(
        blacklist: Set<String>, executable: Executable, receiver: Any?, args: List<Any?>
    ): Boolean {
        if (blacklist.isEmpty()) return false
        val seen = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        var visited = 0

        fun visit(value: Any?, depth: Int, packageString: Boolean = false): Boolean {
            if (value == null) return false
            check(depth <= 10 && ++visited <= 2048) { "Package metadata traversal limit reached" }
            if (value is String) {
                if (packageString && value in blacklist) return true
                if (value.startsWith("/") && value.endsWith(".apk")) {
                    return ApkPackageName.read(File(value)) in blacklist
                }
                return false
            }
            if (value is File) return ApkPackageName.read(value) in blacklist
            if (!seen.add(value)) return false
            if (value is Map<*, *>) return value.values.any { visit(it, depth + 1) }
            if (value is Iterable<*>) return value.any { visit(it, depth + 1) }
            if (value is Array<*>) return value.any { visit(it, depth + 1, packageString) }
            val clazz = value.javaClass
            if (clazz.name == "android.util.SparseArray" || clazz.name == "android.util.LongSparseArray") {
                val size = clazz.getMethod("size").invoke(value) as Int
                val valueAt = clazz.getMethod("valueAt", Int::class.javaPrimitiveType)
                return (0 until size).any { index ->
                    visit(valueAt.invoke(value, index), depth + 1)
                }
            }
            // Only inspect Android package metadata. Do not walk service/context graphs,
            // invoke arbitrary app getters, or infer identity from arbitrary strings.
            if (!isPackageMetadata(clazz)) return false
            val readers = accessors.getOrPut(clazz) { readersFor(clazz) }
            return readers.fields.any { field ->
                val child = field.get(value)
                visit(child, depth + 1, field.name in packageFields ||
                    (field.name == "name" && clazz.simpleName.startsWith("PackageSetting")))
            } || readers.methods.any { method ->
                val child = method.invoke(value)
                visit(child, depth + 1, method.name == "getPackageName")
            }
        }

        // Reconciliation's remaining arguments include the GLOBAL installed-package
        // map. Inspect only the target request list/map, never all installed apps.
        val targets = if (executable.name == "reconcilePackages" ||
            executable.name == "reconcileInstallPackages") args.take(1) else args
        if (visit(receiver, 0)) return true
        return targets.any { visit(it, 0, executable.name in packageStrings) }
    }

    private fun isPackageMetadata(clazz: Class<*>): Boolean {
        val name = clazz.name
        if (name.startsWith("android.content.pm.")) return true
        if (name.startsWith("com.android.internal.pm.parsing.pkg.")) return true
        if (name.startsWith("com.android.server.pm.")) {
            return clazz.simpleName !in setOf("Settings", "ComputerEngine", "PackageManagerServiceImpl") &&
                !clazz.simpleName.endsWith("Service") &&
                !clazz.simpleName.endsWith("Helper") &&
                !clazz.simpleName.endsWith("Utils")
        }
        return name == "com.android.server.utils.WatchedArraySet"
    }

    private fun readersFor(clazz: Class<*>): Accessors {
        val fields = mutableListOf<Field>()
        val methods = linkedMapOf<String, Method>()
        var type: Class<*>? = clazz
        while (type != null && type != Any::class.java) {
            type.declaredFields.filter { field ->
                !Modifier.isStatic(field.modifiers) &&
                    (field.name in packageFields || field.name in pathFields ||
                        field.name in childFields || (field.name == "name" &&
                        clazz.simpleName.startsWith("PackageSetting")))
            }.forEach { field ->
                field.isAccessible = true
                fields.add(field)
            }
            type.declaredMethods.filter { method ->
                !Modifier.isStatic(method.modifiers) && method.parameterCount == 0 &&
                    method.name in getterNames
            }.forEach { method ->
                method.isAccessible = true
                methods.putIfAbsent(method.name, method)
            }
            type = type.superclass
        }
        return Accessors(fields, methods.values.toList())
    }
}
