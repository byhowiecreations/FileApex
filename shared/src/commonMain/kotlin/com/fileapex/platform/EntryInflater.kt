package com.fileapex.platform

/** Unpacks one deflated zip entry piece by piece. Throws [ArchiveRefusedException] on damaged data. */
internal expect class EntryInflater() : AutoCloseable {
    /** True once the end of the entry was reached. */
    val finished: Boolean

    /** How much of the input the last [inflate] used. */
    val consumed: Int

    /** Returns how many bytes were put into [output]. Call again with the rest while either number is above zero. */
    fun inflate(input: ByteArray, offset: Int, length: Int, output: ByteArray): Int

    override fun close()
}
