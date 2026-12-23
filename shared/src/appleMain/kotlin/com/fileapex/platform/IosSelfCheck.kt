package com.fileapex.platform

import com.fileapex.i18n.AppI18n
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.TlsPinFormat
import com.fileapex.update.currentAppVersionName

data class IosSelfCheckReport(
    val deviceName: String,
    val version: String,
    val pinShort: String,
    val languageSample: String,
    val storageRoot: String
)

/** What the iOS host shows on its first screen: real values from the platform layers, so a missing piece is visible at launch. */
object IosSelfCheck {
    fun run(): IosSelfCheckReport = IosSelfCheckReport(
        deviceName = platformDeviceName(),
        version = currentAppVersionName(),
        pinShort = TlsPinFormat.forLog(AppleTlsIdentityStore.pin()),
        languageSample = AppI18n.t("file_date_yesterday_short"),
        storageRoot = defaultStorageRoot().substringAfterLast("/Containers/")
    )
}
