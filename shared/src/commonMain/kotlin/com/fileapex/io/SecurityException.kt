package com.fileapex.io

/** Thrown when the platform refuses an operation on a path: `java.lang.SecurityException` on the JVM and Android. */
expect open class SecurityException : RuntimeException
