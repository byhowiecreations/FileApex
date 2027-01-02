package com.fileapex.platform

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.di.FileApexServices
import com.fileapex.platform.log.Log
import com.fileapex.util.cancellableCatching

private const val TAG = "AppCacheTools"
private const val ICON_PX = 72
private const val ICON_CACHE_MAX = 120

private val iconCache = object : LinkedHashMap<String, ImageBitmap>(ICON_CACHE_MAX, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
        size > ICON_CACHE_MAX
}

internal var clearAppCachePrompt: ((Intent) -> Unit)? = null

fun bindAndroidClearAppCachePrompt(launch: (Intent) -> Unit) {
    clearAppCachePrompt = launch
}

actual fun appCacheToolsSupported(): Boolean = true

actual fun queryAppCaches(): AppCacheState {
    val context = androidAppContextOrNull() ?: return AppCacheState(supported = true)
    val usageGranted = hasUsageStatsPermission(context)
    val pm = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val activities = cancellableCatching("AppCacheTools queryIntentActivities") {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            pm.queryIntentActivities(launcherIntent, 0)
        }
    }.getOrDefault(emptyList())

    val statsManager = if (usageGranted) {
        context.getSystemService(StorageStatsManager::class.java)
    } else {
        null
    }
    val userHandle = Process.myUserHandle()
    val rawEntries = ArrayList<AppCacheEntry>(activities.size)
    val seenPackages = HashSet<String>(activities.size)

    for (info in activities) {
        val pkg = info.activityInfo?.packageName ?: continue
        if (!seenPackages.add(pkg)) continue
        val label = cancellableCatching("AppCacheTools loadLabel") {
            info.loadLabel(pm).toString().takeIf { it.isNotBlank() }
        }.getOrNull() ?: pkg
        val cacheBytes = if (statsManager != null) {
            cancellableCatching("AppCacheTools queryStatsForPackage") {
                statsManager.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, userHandle).cacheBytes
            }.getOrDefault(0L)
        } else {
            0L
        }
        rawEntries += AppCacheEntry(packageName = pkg, appName = label, cacheBytes = cacheBytes)
    }

    val entries = if (usageGranted) {
        sortAndFilterAppCaches(rawEntries, minBytes = 1L)
    } else {
        sortAndFilterAppCaches(rawEntries, minBytes = 0L)
    }

    val canClearAllSystem = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        clearAppCacheIntent().resolveActivity(pm) != null
    val automationEligible = !FileApexServices.isPlayStoreBuild
    val shizukuReady = automationEligible && ClipboardShizukuAccess.isReady()
    val accessibilityReady = automationEligible && ClipboardAccessibilityHealth.isBound()

    return AppCacheState(
        supported = true,
        usageAccessGranted = usageGranted,
        entries = entries,
        canClearAllSystem = canClearAllSystem,
        automationEligible = automationEligible,
        shizukuReady = shizukuReady,
        accessibilityReady = accessibilityReady,
    )
}

actual fun loadAppCacheIcon(packageName: String): ImageBitmap? {
    synchronized(iconCache) {
        iconCache[packageName]?.let { return it }
    }
    val context = androidAppContextOrNull() ?: return null
    val bitmap = cancellableCatching("AppCacheTools loadAppCacheIcon") {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        val out = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawable.setBounds(0, 0, ICON_PX, ICON_PX)
        drawable.draw(canvas)
        out.asImageBitmap()
    }.getOrNull() ?: return null
    synchronized(iconCache) {
        iconCache[packageName] = bitmap
    }
    return bitmap
}

actual fun openUsageAccessSettings() {
    val context = androidAppContextOrNull() ?: return
    val packageSpecific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val started = cancellableCatching("AppCacheTools openUsageAccessSettings specific") {
        context.startActivity(packageSpecific)
        true
    }.getOrDefault(false)
    if (!started) {
        val general = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        cancellableCatching("AppCacheTools openUsageAccessSettings general") {
            context.startActivity(general)
        }.onFailure { Log.w(TAG, "Could not open usage access settings", it) }
    }
}

actual fun openAppStorageSettings(packageName: String) {
    val context = androidAppContextOrNull() ?: return
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    cancellableCatching("AppCacheTools openAppStorageSettings") {
        context.startActivity(intent)
    }.onFailure { Log.w(TAG, "Could not open app settings", it) }
}

actual fun launchSystemClearAppCache(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val context = androidAppContextOrNull() ?: return false
    val intent = clearAppCacheIntent()
    if (intent.resolveActivity(context.packageManager) == null) return false
    val launcher = clearAppCachePrompt
    if (launcher != null) {
        return cancellableCatching("AppCacheTools launchSystemClearAppCache prompt") {
            launcher(intent)
            true
        }.getOrDefault(false)
    }
    return cancellableCatching("AppCacheTools launchSystemClearAppCache fallback") {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

actual fun clearAppCachesDirectly(targets: List<String>): DirectClearOutcome =
    DirectClearOutcome(0, 0L, 0)

actual fun clearAppCachesViaShizuku(packageNames: List<String>): Int {
    if (FileApexServices.isPlayStoreBuild || packageNames.isEmpty()) return 0
    if (!ClipboardShizukuAccess.isReady()) return 0
    val pmProxy = shizukuPackageManagerProxy() ?: return 0
    val userId = cancellableCatching("AppCacheTools myUserId") {
        Class.forName("android.os.UserHandle").getMethod("myUserId").invoke(null) as Int
    }.getOrDefault(0)

    var cleared = 0
    for (pkg in packageNames) {
        val ok = invokeDeleteCache(pmProxy, pkg, userId)
        if (ok) cleared++
    }
    if (cleared > 0) {
        StorageToolsEvents.changed.tryEmit(Unit)
    }
    return cleared
}

actual fun startAccessibilityCacheClear(entries: List<AppCacheEntry>): Boolean {
    if (FileApexServices.isPlayStoreBuild) return false
    return AppCacheAccessibilityAutomator.start(entries)
}

actual fun stopAccessibilityCacheClear() {
    AppCacheAccessibilityAutomator.stop()
}

actual fun openShizukuForAppCache() {
    if (FileApexServices.isPlayStoreBuild) return
    ClipboardShizukuAccess.activate()
}

actual fun openAccessibilityForAppCache() {
    if (FileApexServices.isPlayStoreBuild) return
    ClipboardAccessibilitySettings.openSystemPrompt()
}

private fun clearAppCacheIntent(): Intent = Intent(StorageManager.ACTION_CLEAR_APP_CACHE)

private fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            context.attributionTag,
        )
    } else {
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return if (mode == AppOpsManager.MODE_DEFAULT) {
        context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
    } else {
        mode == AppOpsManager.MODE_ALLOWED
    }
}

private fun shizukuPackageManagerProxy(): Any? {
    val raw = cancellableCatching("AppCacheTools getPackageBinder helper") {
        Class.forName("rikka.shizuku.SystemServiceHelper")
            .getMethod("getSystemService", String::class.java)
            .invoke(null, "package") as? IBinder
    }.getOrNull() ?: cancellableCatching("AppCacheTools getPackageBinder sm") {
        Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "package") as? IBinder
    }.getOrNull() ?: return null

    val wrapped = cancellableCatching("AppCacheTools wrapBinder") {
        Class.forName("rikka.shizuku.ShizukuBinderWrapper")
            .getConstructor(IBinder::class.java)
            .newInstance(raw) as? IBinder
    }.getOrNull() ?: return null

    return cancellableCatching("AppCacheTools asInterface") {
        Class.forName("android.content.pm.IPackageManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, wrapped)
    }.getOrNull()
}

private fun invokeDeleteCache(pmProxy: Any, pkg: String, userId: Int): Boolean {
    val clazz = pmProxy.javaClass
    val asUser = clazz.methods.firstOrNull { method ->
        method.name == "deleteApplicationCacheFilesAsUser" &&
            method.parameterTypes.size == 3 &&
            method.parameterTypes[0] == String::class.java &&
            (method.parameterTypes[1] == Int::class.javaPrimitiveType || method.parameterTypes[1] == Int::class.java)
    }
    if (asUser != null) {
        return cancellableCatching("AppCacheTools deleteApplicationCacheFilesAsUser") {
            asUser.invoke(pmProxy, pkg, userId, null)
            true
        }.getOrDefault(false)
    }
    val legacy = clazz.methods.firstOrNull { method ->
        method.name == "deleteApplicationCacheFiles" &&
            method.parameterTypes.size == 2 &&
            method.parameterTypes[0] == String::class.java
    }
    if (legacy != null) {
        return cancellableCatching("AppCacheTools deleteApplicationCacheFiles") {
            legacy.invoke(pmProxy, pkg, null)
            true
        }.getOrDefault(false)
    }
    return false
}
