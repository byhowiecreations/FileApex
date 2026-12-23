package com.fileapex.data.settings

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.platform.appSupportDirectory
import com.fileapex.security.KeychainSecretSealer
import com.fileapex.util.SingleInstance

private const val SETTINGS_SUITE = "com.fileapex.settings"

/** Every value sealed with the settings key; the key and the secrets (PIN, private keys, tokens) are wrapped by a Keychain key. */
private fun sealedSettingsStore(base: SettingsKvStore): SettingsKvStore {
    val secretSealer = KeychainSecretSealer(SETTINGS_SUITE)
    val master = SettingsMasterKey(base, secretSealer)
    val values = SealedValuesKvStore(
        inner = base,
        sealer = { master.sealer() },
        excluded = BaseAppSettings.SECRET_KEYS + SettingsMasterKey.KEY,
        secretSealer = { secretSealer }
    )
    values.sealAll()
    return SealingKvStore(values, secretSealer, BaseAppSettings.SECRET_KEYS)
}

/** Built once: two threads asking for the settings together must not each open and key the store. */
private val appleSettings = SingleInstance<AppSettings> {
    BaseAppSettings(
        sealedSettingsStore(AppleSettingsKvStore(SETTINGS_SUITE)),
        existingInstall = File(File(appSupportDirectory()), "fileapex.db").exists()
    )
}

actual fun createAppSettings(): AppSettings = appleSettings.get()
