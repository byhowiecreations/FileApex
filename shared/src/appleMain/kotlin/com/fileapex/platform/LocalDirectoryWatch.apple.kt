@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.concurrent.AtomicBoolean
import kotlinx.cinterop.ExperimentalForeignApi
import platform.darwin.DISPATCH_SOURCE_TYPE_VNODE
import platform.darwin.DISPATCH_VNODE_DELETE
import platform.darwin.DISPATCH_VNODE_EXTEND
import platform.darwin.DISPATCH_VNODE_RENAME
import platform.darwin.DISPATCH_VNODE_WRITE
import platform.darwin.DISPATCH_QUEUE_SERIAL
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_resume
import platform.darwin.dispatch_source_cancel
import platform.darwin.dispatch_source_create
import platform.darwin.dispatch_source_set_cancel_handler
import platform.darwin.dispatch_source_set_event_handler
import platform.posix.O_EVTONLY
import platform.posix.close
import platform.posix.open

/** A kernel vnode event source on the folder's descriptor: it wakes only when the folder changes, nothing polls. */
actual fun watchLocalDirectory(absolutePath: String, onChange: () -> Unit): DirectoryWatch {
    val descriptor = open(absolutePath, O_EVTONLY)
    check(descriptor >= 0) { "cannot watch $absolutePath" }
    val queue = dispatch_queue_create("com.fileapex.dirwatch", DISPATCH_QUEUE_SERIAL as platform.darwin.dispatch_queue_attr_t?)
    val source = dispatch_source_create(
        DISPATCH_SOURCE_TYPE_VNODE, descriptor.toULong(),
        (DISPATCH_VNODE_WRITE or DISPATCH_VNODE_DELETE or DISPATCH_VNODE_RENAME or DISPATCH_VNODE_EXTEND).toULong(), queue
    )
    val closed = AtomicBoolean(false)
    dispatch_source_set_event_handler(source) { if (!closed.get()) onChange() }
    dispatch_source_set_cancel_handler(source) { close(descriptor) }
    dispatch_resume(source)
    return DirectoryWatch {
        if (closed.compareAndSet(false, true)) dispatch_source_cancel(source)
    }
}
