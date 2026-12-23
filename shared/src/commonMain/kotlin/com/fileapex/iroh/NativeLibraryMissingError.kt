package com.fileapex.iroh

/** Thrown when the native library has no build for this machine, for example Iroh on an Intel Mac. */
expect open class NativeLibraryMissingError : Error
