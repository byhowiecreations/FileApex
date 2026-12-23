package com.fileapex.platform

import com.fileapex.util.NetworkUtils

actual fun isActiveLanConnectivity(): Boolean = NetworkUtils.isUsableLanIpv4(NetworkUtils.preferredLanIpv4())

actual fun hasUsableNetwork(): Boolean = NetworkUtils.lanIpv4Addresses().isNotEmpty()
