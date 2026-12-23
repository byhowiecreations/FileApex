package com.fileapex.io

actual typealias RandomAccessFile = java.io.RandomAccessFile

actual fun RandomAccessFile.sync() {
    channel.force(false)
}
