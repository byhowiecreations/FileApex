package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.util.concurrent.atomic.AtomicBoolean
import org.freedesktop.dbus.annotations.DBusBoundProperty
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.Struct

internal class LinuxIconStruct(
    @field:Position(0) val width: Int,
    @field:Position(1) val height: Int,
    @field:Position(2) val data: ByteArray
) : Struct()

@DBusInterfaceName("org.kde.StatusNotifierItem")
internal interface StatusNotifierItemApi : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    @DBusBoundProperty(name = "Category") fun category(): String
    @DBusBoundProperty(name = "Id") fun id(): String
    @DBusBoundProperty(name = "Title") fun title(): String
    @DBusBoundProperty(name = "Status") fun status(): String
    @DBusBoundProperty(name = "WindowId") fun windowId(): Int
    @DBusBoundProperty(name = "IconName") fun iconName(): String
    @DBusBoundProperty(name = "IconPixmap") fun iconPixmap(): List<LinuxIconStruct>
    @DBusBoundProperty(name = "ItemIsMenu") fun itemIsMenu(): Boolean
    @DBusBoundProperty(name = "Menu") fun menu(): org.freedesktop.dbus.DBusPath
}

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
internal interface StatusNotifierWatcherApi : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)

    @DBusBoundProperty(name = "IsStatusNotifierHostRegistered") fun isHostRegistered(): Boolean
}

/**
 * The tray icon on Linux: a StatusNotifierItem on the session bus, shown by KDE Plasma, XFCE, Cinnamon, MATE, LXQt,
 * Budgie and GNOME with the AppIndicator extension (on by default in Ubuntu, Pop and Mint). A click asks for the
 * Compose flyout. No D-Bus menu is exported, so GNOME's extension sends the click only on a double click.
 */
internal class DesktopLinuxStatusNotifierItem(
    private val properties: LinuxStatusNotifierProperties,
    private val onActivate: (x: Int, y: Int) -> Unit,
    private val onHostChanged: (registered: Boolean) -> Unit
) : StatusNotifierItemApi {
    private var connection: DBusConnection? = null
    private val busName = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
    private val closed = AtomicBoolean(false)

    @Volatile
    var hostRegistered: Boolean = false
        private set

    override fun getObjectPath(): String = LinuxStatusNotifier.ITEM_PATH
    override fun Activate(x: Int, y: Int) = onActivate(x, y)
    override fun SecondaryActivate(x: Int, y: Int) = onActivate(x, y)
    override fun ContextMenu(x: Int, y: Int) = onActivate(x, y)
    override fun Scroll(delta: Int, orientation: String) = Unit
    override fun category(): String = properties.category
    override fun id(): String = properties.id
    override fun title(): String = properties.title
    override fun status(): String = properties.status
    override fun windowId(): Int = 0
    override fun iconName(): String = ""
    override fun iconPixmap(): List<LinuxIconStruct> = listOf(LinuxIconStruct(properties.icon.width, properties.icon.height, properties.icon.argb))
    override fun itemIsMenu(): Boolean = properties.itemIsMenu
    override fun menu(): org.freedesktop.dbus.DBusPath = org.freedesktop.dbus.DBusPath(properties.menuPath)

    /** Connects, exports the item and registers it with the host. Returns false when there is no session bus or no host. */
    fun start(): Boolean {
        val result = cancellableCatching("DesktopLinuxStatusNotifierItem start") {
            val bus = DBusConnectionBuilder.forSessionBus().build()
            connection = bus
            bus.requestBusName(busName)
            bus.exportObject(LinuxStatusNotifier.ITEM_PATH, this)
            bus.addSigHandler(DBus.NameOwnerChanged::class.java) { signal ->
                if (signal.name == LinuxStatusNotifier.WATCHER_NAME && signal.newOwner.isNotEmpty()) {
                    updateHost(bus)
                }
            }
            updateHost(bus)
        }
        if (result.isFailure) {
            close()
            return false
        }
        return hostRegistered
    }

    private fun updateHost(bus: DBusConnection) {
        val registered = cancellableCatching("DesktopLinuxStatusNotifierItem register") {
            val watcher = bus.getRemoteObject(LinuxStatusNotifier.WATCHER_NAME, LinuxStatusNotifier.WATCHER_PATH, StatusNotifierWatcherApi::class.java)
            if (!watcher.isHostRegistered()) return@cancellableCatching false
            watcher.RegisterStatusNotifierItem(busName)
            true
        }.getOrDefault(false)
        if (registered != hostRegistered) {
            hostRegistered = registered
            onHostChanged(registered)
        } else {
            hostRegistered = registered
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        cancellableCatching("DesktopLinuxStatusNotifierItem close") { connection?.close() }
        connection = null
        hostRegistered = false
    }
}
