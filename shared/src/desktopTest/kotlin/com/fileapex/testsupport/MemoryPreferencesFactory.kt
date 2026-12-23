package com.fileapex.testsupport

import java.util.prefs.AbstractPreferences
import java.util.prefs.Preferences
import java.util.prefs.PreferencesFactory

/** Named in the test task: every `Preferences` node of a test JVM lives in memory and ends with it. */
class MemoryPreferencesFactory : PreferencesFactory {
    private val user = Node(null, "")
    private val system = Node(null, "")

    override fun userRoot(): Preferences = user
    override fun systemRoot(): Preferences = system

    class Node(parent: Node?, name: String) : AbstractPreferences(parent, name) {
        private val values = HashMap<String, String>()
        private val children = HashMap<String, Node>()

        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String): String? = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() { (parent() as? Node)?.children?.remove(name()) }
        override fun keysSpi(): Array<String> = values.keys.toTypedArray()
        override fun childrenNamesSpi(): Array<String> = children.keys.toTypedArray()
        override fun childSpi(name: String): AbstractPreferences = children.getOrPut(name) { Node(this, name) }
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }
}
