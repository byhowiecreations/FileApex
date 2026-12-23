package com.fileapex.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingBonjour
import com.fileapex.platform.androidApplicationContextOrNull
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import java.util.concurrent.Executors

internal actual object PairingBonjourTransport {
    private val lock = Any()
    private val resolveExecutor = Executors.newSingleThreadExecutor()
    private var manager: NsdManager? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolving = HashSet<String>()

    actual fun advertise(beacon: PairingBeacon) {
        stopAdvertise()
        val nsd = nsdManager() ?: return
        val info = NsdServiceInfo().apply {
            serviceName = PairingBonjour.serviceNameFor(beacon.deviceId)
            serviceType = PairingBonjour.SERVICE_TYPE
            setPort(beacon.port)
            PairingBonjour.txtFor(beacon).forEach { (key, value) -> setAttribute(key, value) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                println("PairingBonjourTransport: registration failed code=$errorCode")
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        synchronized(lock) { registration = listener }
        cancellableCatching("PairingBonjourTransport.android: register") {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            println("PairingBonjourTransport: registerService failed - ${it::class.simpleName}")
            synchronized(lock) { registration = null }
        }
    }

    actual fun stopAdvertise() {
        val (nsd, listener) = synchronized(lock) { manager to registration.also { registration = null } }
        if (nsd == null || listener == null) return
        cancellableCatching("PairingBonjourTransport.android: unregister") { nsd.unregisterService(listener) }
    }

    actual fun startBrowse(onFound: (PairingBeacon) -> Unit, onLost: (deviceIdPrefix: String) -> Unit) {
        stopBrowse()
        val nsd = nsdManager() ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (PairingBonjour.deviceIdFromServiceName(serviceInfo.serviceName) == null) return
                if (!synchronized(lock) { resolving.add(serviceInfo.serviceName) }) return
                NsdResolver.resolve(nsd, serviceInfo, resolveExecutor) { resolved ->
                    synchronized(lock) { resolving.remove(serviceInfo.serviceName) }
                    deliver(resolved, onFound)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(lock) { resolving.remove(serviceInfo.serviceName) }
                PairingBonjour.deviceIdFromServiceName(serviceInfo.serviceName)?.let(onLost)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                println("PairingBonjourTransport: discovery failed code=$errorCode")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        synchronized(lock) { discovery = listener }
        cancellableCatching("PairingBonjourTransport.android: discover") {
            nsd.discoverServices(PairingBonjour.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            println("PairingBonjourTransport: discoverServices failed - ${it::class.simpleName}")
            synchronized(lock) { discovery = null }
        }
    }

    actual fun stopBrowse() {
        val (nsd, listener) = synchronized(lock) {
            resolving.clear()
            manager to discovery.also { discovery = null }
        }
        if (nsd == null || listener == null) return
        cancellableCatching("PairingBonjourTransport.android: stop discovery") { nsd.stopServiceDiscovery(listener) }
    }

    private fun deliver(info: NsdServiceInfo, onFound: (PairingBeacon) -> Unit) {
        val host = NsdResolver.hostFrom(info)
        val txt = info.attributes.mapValues { (_, value) -> value?.decodeToString().orEmpty() }
        PairingBonjour.beaconFrom(host, info.port, txt, TimeUtils.now())?.let(onFound)
    }

    private fun nsdManager(): NsdManager? = synchronized(lock) {
        manager ?: (androidApplicationContextOrNull()?.getSystemService(Context.NSD_SERVICE) as? NsdManager)?.also { manager = it }
    }
}
