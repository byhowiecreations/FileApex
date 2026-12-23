package com.fileapex.network

import com.fileapex.domain.pairing.PairingBeacon
import com.fileapex.domain.pairing.PairingBonjour
import com.fileapex.platform.DesktopMacLanDiscovery
import com.fileapex.platform.DesktopPlatformPaths
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

internal actual object PairingBonjourTransport {
    private val lock = Any()
    private var advertiser: JmDNS? = null
    private val browsers = mutableListOf<JmDNS>()

    actual fun advertise(beacon: PairingBeacon) {
        val address = desktopMdnsBindAddress() ?: return
        stopAdvertise()
        cancellableCatching("PairingBonjourTransport.desktop: advertise") {
            val instance = JmDNS.create(address)
            instance.registerService(
                ServiceInfo.create(PairingBonjour.SERVICE_TYPE, PairingBonjour.serviceNameFor(beacon.deviceId), beacon.port, 0, 0, PairingBonjour.txtFor(beacon))
            )
            synchronized(lock) { advertiser = instance }
        }.onFailure { println("PairingBonjourTransport: advertise failed - ${it::class.simpleName}") }
    }

    actual fun stopAdvertise() {
        val instance = synchronized(lock) { advertiser.also { advertiser = null } } ?: return
        cancellableCatching("PairingBonjourTransport.desktop: stop advertise") {
            instance.unregisterAllServices()
            instance.close()
        }
    }

    actual fun startBrowse(onFound: (PairingBeacon) -> Unit, onLost: (deviceIdPrefix: String) -> Unit) {
        stopBrowse()
        if (DesktopPlatformPaths.isMacOs()) {
            browseNatively(onFound, onLost)
            return
        }
        val addresses = desktopMdnsBrowseAddresses()
        if (addresses.isEmpty()) browseOn(null, onFound, onLost) else addresses.forEach { browseOn(it, onFound, onLost) }
    }

    actual fun stopBrowse() {
        DesktopMacLanDiscovery.setPairingListener(null)
        val toClose = synchronized(lock) { browsers.toList().also { browsers.clear() } }
        for (instance in toClose) cancellableCatching("PairingBonjourTransport.desktop: stop browse") { instance.close() }
    }

    /** macOS: the system's Bonjour daemon owns mDNS and Local Network permission belongs to the native tray, so it browses. */
    private fun browseNatively(onFound: (PairingBeacon) -> Unit, onLost: (String) -> Unit) {
        DesktopMacLanDiscovery.setPairingListener(
            onFound = { host, port, _, txtJson ->
                val txt = cancellableCatching("PairingBonjourTransport.desktop: txt") {
                    (Json.parseToJsonElement(txtJson) as JsonObject).mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }
                }.getOrNull() ?: return@setPairingListener
                PairingBonjour.beaconFrom(host, port, txt, TimeUtils.now())?.let(onFound)
            },
            onLost = { name -> PairingBonjour.deviceIdFromServiceName(name)?.let(onLost) }
        )
    }

    private fun browseOn(address: InetAddress?, onFound: (PairingBeacon) -> Unit, onLost: (String) -> Unit) {
        cancellableCatching("PairingBonjourTransport.desktop: browse") {
            val instance = if (address != null) JmDNS.create(address) else JmDNS.create()
            instance.addServiceListener(PairingBonjour.SERVICE_TYPE, object : ServiceListener {
                override fun serviceAdded(event: ServiceEvent) {
                    instance.requestServiceInfo(event.type, event.name, true)
                }

                override fun serviceRemoved(event: ServiceEvent) {
                    PairingBonjour.deviceIdFromServiceName(event.name)?.let(onLost)
                }

                override fun serviceResolved(event: ServiceEvent) {
                    val info = event.info ?: return
                    if (PairingBonjour.deviceIdFromServiceName(info.name) == null) return
                    val host = resolveMdnsIpv4(info) ?: return
                    val txt = info.propertyNames.toList().associateWith { info.getPropertyString(it).orEmpty() }
                    PairingBonjour.beaconFrom(host, info.port, txt, TimeUtils.now())?.let(onFound)
                }
            })
            synchronized(lock) { browsers += instance }
        }.onFailure { println("PairingBonjourTransport: browse failed - ${it::class.simpleName}") }
    }
}
