package com.fileapex.network

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.fileapex.util.NetworkUtils
import com.fileapex.util.cancellableCatching
import java.util.concurrent.Executor

/** Resolving a discovered NSD service to an address and port, across the two Android APIs for it. */
internal object NsdResolver {
    /** [onResolved] runs on [executor] or the platform's callback thread. */
    fun resolve(manager: NsdManager, serviceInfo: NsdServiceInfo, executor: Executor, onResolved: (NsdServiceInfo) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resolveWithServiceInfoCallback(manager, serviceInfo, executor, onResolved)
        } else {
            resolveLegacy(manager, serviceInfo, onResolved)
        }
    }

    fun hostFrom(info: NsdServiceInfo): String {
        val addresses = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                addAll(
                    info.hostAddresses.mapNotNull { address ->
                        address.hostAddress?.trim()?.substringBefore('%')
                    }
                )
            } else {
                hostFromServiceInfoLegacy(info).takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }.filter { NetworkUtils.isPrivateLanPeerHost(it) }
        return NetworkUtils.selectBestLanIpv4(addresses).orEmpty()
    }

    // Pre-API 34 resolve path on devices below Android 14.
    private fun resolveLegacy(manager: NsdManager, serviceInfo: NsdServiceInfo, onResolved: (NsdServiceInfo) -> Unit) {
        cancellableCatching("resolving an mDNS service through the legacy API") {
            val listenerClass = Class.forName("android.net.nsd.NsdManager\$ResolveListener")
            val proxy = java.lang.reflect.Proxy.newProxyInstance(
                listenerClass.classLoader,
                arrayOf(listenerClass)
            ) { _, method, args ->
                when (method.name) {
                    "onResolveFailed" -> println("NsdResolver: resolve failed code=${args?.getOrNull(1)}")
                    "onServiceResolved" -> (args?.getOrNull(0) as? NsdServiceInfo)?.let(onResolved)
                }
                null
            }
            manager.javaClass.getMethod("resolveService", NsdServiceInfo::class.java, listenerClass)
                .invoke(manager, serviceInfo, proxy)
        }
    }

    private fun resolveWithServiceInfoCallback(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        executor: Executor,
        onResolved: (NsdServiceInfo) -> Unit
    ) {
        val serviceCallback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                println("NsdResolver: callback registration failed code=$errorCode")
            }

            override fun onServiceUpdated(info: NsdServiceInfo) {
                onResolved(info)
                try {
                    manager.unregisterServiceInfoCallback(this)
                } catch (_: IllegalArgumentException) {
                }
            }

            override fun onServiceLost() {
                try {
                    manager.unregisterServiceInfoCallback(this)
                } catch (_: IllegalArgumentException) {
                }
            }

            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        manager.registerServiceInfoCallback(serviceInfo, executor, serviceCallback)
    }

    private fun hostFromServiceInfoLegacy(info: NsdServiceInfo): String {
        val hostObj = cancellableCatching("NsdResolver: info.javaClass.getMethod") {
            info.javaClass.getMethod("getHost").invoke(info) as? java.net.InetAddress
        }.getOrNull()
        return hostObj?.hostAddress?.trim().orEmpty()
    }
}
