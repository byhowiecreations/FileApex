// The JDK the packaged desktop app bundles and the hybrid TLS test runs on. Version: runtimejdk in toolchain.properties.
// Order: FILEAPEX_RUNTIME_JDK, then ~/.jdks/jdk-<version> on a Mac, then .build-jdk/runtime-jdk-<version> in the checkout
// (Windows, Linux). No match leaves the home unset. The Intel Mac build keeps the JAVA_HOME it runs on (an x64 JDK),
// because JDK 27 has no macOS x64 build from Temurin or Oracle; that app negotiates classical key exchange only.
if (!rootProject.extra.has("fileapex.runtime.jdk.home")) {
    val version = Regex("(?m)^runtimejdk=(\\S+)$").find(rootProject.file("toolchain.properties").readText())!!.groupValues[1]
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    val intelBuild = System.getenv("JAVA_HOME")?.contains("x64") == true
    val candidates = buildList {
        System.getenv("FILEAPEX_RUNTIME_JDK")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        if (os.contains("mac")) {
            if (intelBuild) add(File(System.getenv("JAVA_HOME")!!)) else add(File(home, ".jdks/jdk-$version/Contents/Home"))
        } else {
            add(rootProject.file(".build-jdk/runtime-jdk-$version"))
        }
    }
    rootProject.extra["fileapex.runtime.jdk.version"] = version
    rootProject.extra["fileapex.runtime.jdk.home"] = candidates.firstOrNull { File(it, "bin/java").isFile || File(it, "bin/java.exe").isFile }?.absolutePath ?: ""
    rootProject.extra["fileapex.runtime.jdk.expected"] = candidates.last().absolutePath
}
