package com.fileapex.data.settings

import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults

/**
 * The settings key-value store on the app's own NSUserDefaults, every key namespaced by [suite] so [clear] only touches
 * this store. A named suite is not used: on the simulator its file is shared by every app on the device.
 */
class AppleSettingsKvStore(private val suite: String) : SettingsKvStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val namespace = "$suite:"

    private fun stored(key: String): String = namespace + key

    private fun value(key: String): Any? = defaults.objectForKey(stored(key))

    override fun contains(key: String) = value(key) != null

    override fun getBoolean(key: String, default: Boolean) = (value(key) as? NSNumber)?.boolValue ?: default
    override fun putBoolean(key: String, value: Boolean) = defaults.setBool(value, stored(key))

    override fun getString(key: String, default: String) = value(key) as? String ?: default
    override fun putString(key: String, value: String) = defaults.setObject(value, stored(key))

    override fun getInt(key: String, default: Int) = (value(key) as? NSNumber)?.intValue ?: default
    override fun putInt(key: String, value: Int) = defaults.setInteger(value.toLong(), stored(key))

    override fun getLong(key: String, default: Long) = (value(key) as? NSNumber)?.longLongValue ?: default
    override fun putLong(key: String, value: Long) = defaults.setObject(NSNumber(longLong = value), stored(key))

    private fun ownKeys(): List<String> =
        defaults.dictionaryRepresentation().keys.mapNotNull { it as? String }.filter { it.startsWith(namespace) }.map { it.removePrefix(namespace) }

    override fun keys(prefix: String): List<String> = ownKeys().filter { it.startsWith(prefix) }

    override fun remove(key: String) = defaults.removeObjectForKey(stored(key))

    override fun clear() = ownKeys().forEach { remove(it) }
}
