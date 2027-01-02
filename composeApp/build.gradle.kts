import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Year
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private fun isMacHost(): Boolean =
    System.getProperty("os.name").orEmpty().contains("mac", ignoreCase = true)

private fun isWindowsHost(): Boolean =
    System.getProperty("os.name").orEmpty().contains("windows", ignoreCase = true)

private fun isLinuxHost(): Boolean =
    System.getProperty("os.name").orEmpty().contains("linux", ignoreCase = true)

private fun linuxDebArch(): String =
    if (System.getProperty("os.arch").orEmpty().let { it == "aarch64" || it == "arm64" }) "arm64" else "amd64"

private fun linuxRpmArch(): String =
    if (linuxDebArch() == "arm64") "aarch64" else "x86_64"

/** Inno LZMA2 thread budget, scale with CPU, cap at 6 (Inno compresses faster above that with diminishing returns). */
private val innoThreadCap = 6

private fun innoSetupThreadCount(): Int {
    val logical = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
    return (logical / 4).coerceIn(2, innoThreadCap)
}

/**
 * jlink modules for the bundled JRE. `includeAllModules` packed a ~120MB `modules` file
 * (plus `ct.sym` / JFR) for a Compose + Ktor + Room desktop app that does not need it.
 */
private val fileapexJlinkModules = listOf(
    "java.base",
    "java.datatransfer",
    "java.desktop",
    "java.instrument",
    "java.logging",
    "java.management",
    "java.naming",
    "java.net.http",
    "java.prefs",
    "java.scripting",
    "java.security.jgss",
    "java.security.sasl",
    "java.sql",
    "java.xml",
    "jdk.charsets",
    "jdk.crypto.cryptoki",
    "jdk.crypto.ec",
    "jdk.localedata",
    "jdk.management",
    "jdk.net",
    "jdk.security.auth",
    "jdk.unsupported",
    "jdk.unsupported.desktop",
    "jdk.zipfs",
)

private fun pruneJlinkRuntime(runtimeHome: java.io.File) {
    val lib = runtimeHome.resolve("lib")
    lib.resolve("ct.sym").takeIf { it.isFile }?.delete()
    lib.resolve("jfr").takeIf { it.exists() }?.deleteRecursively()
}

/**
 * Register only the installer format for the current OS so Gradle never schedules
 * Mac DMG work on Windows (or jpackage EXE work on macOS, Windows ships Inno EXE only).
 */
private fun desktopInstallerFormats(): Array<TargetFormat> = when {
    isMacHost() -> arrayOf(TargetFormat.Dmg)
    isWindowsHost() -> arrayOf(TargetFormat.Exe)
    isLinuxHost() -> arrayOf(TargetFormat.Deb, TargetFormat.Rpm)
    else -> emptyArray()
}

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

// Loaded from committed version.md via settings.gradle.kts (beforeProject).
val fileapexVersionName = extra["fileapex.version.name"] as String
val fileapexVersionCode = extra["fileapex.version.code"] as String
val fileapexExtensionVersion = extra["fileapex.extension.version"] as String
val fileapexFdroid = extra["fileapex.fdroid"] as Boolean
val toolchainJdk: String = Regex("(?m)^jdk=(\\S+)$")
    .find(rootProject.file("toolchain.properties").readText())!!.groupValues[1]
apply(from = rootProject.file("gradle/runtime-jdk.gradle.kts"))
val runtimeJdkHome = rootProject.extra["fileapex.runtime.jdk.home"] as String
val runtimeJdkExpected = rootProject.extra["fileapex.runtime.jdk.expected"] as String
val runtimeJdkVersion = rootProject.extra["fileapex.runtime.jdk.version"] as String

// The bundled runtime is the JDK that has the hybrid TLS group, so packaging without it must stop instead of shipping 21.
gradle.taskGraph.whenReady {
    val packaging = allTasks.any { it.project == project && it.name in setOf("createRuntimeImage", "createDistributable", "createReleaseDistributable") }
    if (packaging && runtimeJdkHome.isEmpty()) {
        throw GradleException("Runtime JDK $runtimeJdkVersion not found: install it at $runtimeJdkExpected or set FILEAPEX_RUNTIME_JDK")
    }
}

// JDK 27 ships no jmods, which ProGuard 7.7 needs for the JDK classes, so it runs on the build JDK; jlink and jpackage use the runtime JDK.
afterEvaluate {
    tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask>().configureEach {
        javaHome.set(System.getProperty("java.home"))
    }
}

// The F-Droid build carries no Firebase, so the Google Services plugin stays off for it.
if (!fileapexFdroid) {
    apply(plugin = "com.google.gms.google-services") // fdroid:remove
}

apply(from = "desktop-slim-jars.gradle.kts")

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm("desktop")

    // The iOS target exists only on a Mac (Xcode and the Apple SDKs); iOS 15 is the floor.
    if (isMacHost()) {
        iosSimulatorArm64 {
            compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=osVersionMin.ios_simulator_arm64=15.0")
        }
        iosArm64 {
            compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=osVersionMin.ios_arm64=15.0")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
        }

        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.work.runtime)
            val tsnetAar = rootProject.file("native/tsnet/build/tsnetbridge.aar")
            // The F-Droid build cannot ship a prebuilt binary, so it runs without Tailscale.
            if (tsnetAar.isFile && !fileapexFdroid) {
                implementation(files(tsnetAar))
            }
        }

        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
                // Icons, Icons.Sharp and the core icons reached the runtime only through the extended module that desktop-slim-jars replaces.
                runtimeOnly("org.jetbrains.compose.material:material-icons-core:1.7.3")
                runtimeOnly(
                    files(
                        tasks.named("slimMaterialIconsJar"), tasks.named("slimIrohJar"), tasks.named("slimSqliteJar"),
                        tasks.named("slimJnaJar"), tasks.named("slimJlineJar"), tasks.named("slimJlineNativeJar"),
                        tasks.named("slimSkikoRuntimeJar")
                    )
                )
            }
        }
    }
}

dependencies {
    debugImplementation(libs.compose.ui.tooling)
}

// Only Ktor's config-file module loader reaches kotlin-reflect, and the server starts with an explicit module.
configurations.matching { it.name.endsWith("ReleaseRuntimeClasspath") }.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}


android {
    namespace = "com.fileapex"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.fileapex"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = fileapexVersionCode.toInt()
        versionName = fileapexVersionName
        androidResources {
            localeFilters += listOf("en", "es", "zh-rCN")
        }
    }

    val isBundleBuild = providers.gradleProperty("bundleBuild").orNull == "true" ||
        gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
    splits {
        abi {
            isEnable = !isBundleBuild
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    base {
        archivesName.set("FileApex-v$fileapexVersionName")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    val baseVersionCode = fileapexVersionCode.toInt()
    val yearPrefix = Year.now(ZoneOffset.UTC).value
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            versionCode = yearPrefix * 1000 + baseVersionCode
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
            buildConfigField("boolean", "IS_FDROID", "false")
            buildConfigField("String", "BUILD_CHANNEL", "\"GitHub\"")
        }
        create("play") {
            dimension = "distribution"
            versionCode = baseVersionCode
            buildConfigField("boolean", "IS_PLAY_STORE", "true")
            buildConfigField("boolean", "IS_FDROID", "false")
            buildConfigField("String", "BUILD_CHANNEL", "\"Play\"")
            proguardFile("proguard-play-logs.pro")
        }
        create("fdroid") {
            dimension = "distribution"
            versionCode = baseVersionCode
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
            buildConfigField("boolean", "IS_FDROID", "true")
            buildConfigField("String", "BUILD_CHANNEL", "\"F-Droid\"")
        }
    }

    sourceSets {
        getByName("play") {
            manifest.srcFile("src/play/AndroidManifest.xml")
            res.srcDir("src/google/res")
        }
        getByName("github") {
            manifest.srcFile("src/github/AndroidManifest.xml")
            res.srcDir("src/google/res")
        }
        getByName("fdroid") {
            manifest.srcFile("src/fdroid/AndroidManifest.xml")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // The Iroh Kotlin jar carries desktop natives; Android gets its own from iroh-android.
            excludes += listOf("win32-x86-64/**", "linux-aarch64/**", "linux-x86-64/**", "darwin-aarch64/**")
            pickFirsts += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // BouncyCastle 1.87 ships the same license file in bcprov, bcpkix and bcutil.
            pickFirsts += "META-INF/LICENSE.md"
        }
        jniLibs {
            excludes += listOf("lib/x86/**", "lib/x86_64/**", "lib/mips/**", "lib/mips64/**", "lib/riscv64/**")
        }
    }

    // rules.md §18, keystore at ~/All-projects/signed_files/{project}/;
    // credentials from KEYSTORE_PASSWORD / KEY_PASSWORD / KEY_ALIAS only.
    val releaseKeystoreDir = file("${System.getProperty("user.home")}/All-projects/signed_files/FileApex")
    val releaseKeystoreFileName = "fileapex-release.jks"
    val releaseKeystoreFile = releaseKeystoreDir.resolve(releaseKeystoreFileName).takeIf { it.isFile }
    val envStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD")
    val envKeyPassword = providers.environmentVariable("KEY_PASSWORD")
    val envKeyAlias = providers.environmentVariable("KEY_ALIAS")
    val resolvedReleaseAlias = if (releaseKeystoreFile != null && envStorePassword.isPresent) {
        resolveReleaseKeyAlias(releaseKeystoreFile, envStorePassword.get(), envKeyAlias.orNull)
    } else {
        null
    }
    val canSignRelease = releaseKeystoreFile != null &&
        envStorePassword.isPresent &&
        envKeyPassword.isPresent &&
        resolvedReleaseAlias != null

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = envStorePassword.get()
                keyAlias = resolvedReleaseAlias!!
                keyPassword = envKeyPassword.get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    "githubImplementation"(libs.shizuku.api)
    "githubImplementation"(libs.shizuku.provider)
    "fdroidImplementation"(libs.shizuku.api)
    "fdroidImplementation"(libs.shizuku.provider)
}

tasks.register("verifyReleaseSigning") {
    group = "verification"
    description = "Fail unless FileApex release keystore and signing env vars are configured"
    doLast {
        val keystoreDir = file("${System.getProperty("user.home")}/All-projects/signed_files/FileApex")
        val keystoreFile = keystoreDir.resolve("fileapex-release.jks").takeIf { it.isFile }
        val missing = buildList {
            if (!keystoreDir.isDirectory) {
                add("Keystore directory not found: ${keystoreDir.absolutePath}")
            } else if (keystoreFile == null) {
                add("Release keystore not found: ${keystoreDir.resolve("fileapex-release.jks").absolutePath}")
            }
            if (!providers.environmentVariable("KEYSTORE_PASSWORD").isPresent) {
                add("KEYSTORE_PASSWORD environment variable is not set")
            }
            if (!providers.environmentVariable("KEY_PASSWORD").isPresent) {
                add("KEY_PASSWORD environment variable is not set")
            }
            if (keystoreFile != null &&
                providers.environmentVariable("KEYSTORE_PASSWORD").isPresent &&
                resolveReleaseKeyAlias(
                    keystoreFile,
                    providers.environmentVariable("KEYSTORE_PASSWORD").get(),
                    providers.environmentVariable("KEY_ALIAS").orNull,
                ).isBlank()
            ) {
                add("No signing alias found in fileapex-release.jks")
            }
        }
        if (missing.isNotEmpty()) {
            throw org.gradle.api.GradleException(
                "Release signing is required but not configured. Fix the following, then rebuild:\n" +
                    missing.joinToString("\n") { "  • $it" }
            )
        }
        val alias = resolveReleaseKeyAlias(
            keystoreFile!!,
            providers.environmentVariable("KEYSTORE_PASSWORD").get(),
            providers.environmentVariable("KEY_ALIAS").orNull,
        )
        logger.lifecycle("Release signing: ${keystoreFile.absolutePath} (alias: $alias)")
    }
}

tasks.register("verifyReleaseApkSigned") {
    group = "verification"
    description = "Fail if assembleRelease produced an unsigned APK (unsigned artifacts are deleted)"
    dependsOn("assembleRelease")
    doLast {
        val apkRoot = layout.buildDirectory.dir("outputs/apk").get().asFile
        val apks = apkRoot.walkTopDown().filter { it.isFile && it.extension == "apk" && it.name.contains("release", ignoreCase = true) }.toList()
        check(apks.isNotEmpty()) { "No release APK found in ${apkRoot.absolutePath}" }
        val unsigned = apks.filter { it.name.contains("unsigned", ignoreCase = true) }
        if (unsigned.isNotEmpty()) {
            unsigned.forEach { artifact ->
                if (artifact.delete()) {
                    logger.lifecycle("Removed unsigned release artifact: ${artifact.name}")
                }
            }
            throw org.gradle.api.GradleException(
                "Release APK signing failed, unsigned artifact(s) removed. " +
                    "Configure ~/All-projects/signed_files/FileApex/*.jks and " +
                    "KEYSTORE_PASSWORD / KEY_PASSWORD / KEY_ALIAS, then rebuild."
            )
        }
    }
}

tasks.register("printReleaseSha1") {
    group = "verification"
    description = "Print SHA-1 for fileapex-release.jks using KEY_ALIAS and KEYSTORE_PASSWORD"
    dependsOn("verifyReleaseSigning")
    doLast {
        val keystoreFile = file("${System.getProperty("user.home")}/All-projects/signed_files/FileApex/fileapex-release.jks")
        val storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
            ?: error("KEYSTORE_PASSWORD environment variable is not set")
        val configuredAlias = providers.environmentVariable("KEY_ALIAS").orNull
        val alias = resolveReleaseKeyAlias(keystoreFile, storePassword, configuredAlias)
        val output = ByteArrayOutputStream()
        val errors = ByteArrayOutputStream()
        exec {
            commandLine(
                "keytool",
                "-list",
                "-v",
                "-keystore",
                keystoreFile.absolutePath,
                "-alias",
                alias,
                "-storepass",
                storePassword,
            )
            standardOutput = output
            errorOutput = errors
            isIgnoreExitValue = true
        }
        val combined = output.toString() + errors.toString()
        if (combined.contains("keytool error", ignoreCase = true)) {
            error(
                "Could not read SHA-1 from ${keystoreFile.name}. Check KEYSTORE_PASSWORD.\n${combined.trim()}"
            )
        }
        val sha1 = Regex("""SHA1:\s*([0-9A-Fa-f:]+)""")
            .find(output.toString())
            ?.groupValues
            ?.get(1)
            ?.uppercase()
            ?: error("Could not parse SHA-1 from keytool output")
        logger.lifecycle("Release keystore: ${keystoreFile.absolutePath}")
        logger.lifecycle("Release alias: $alias")
        if (configuredAlias != null && configuredAlias != alias) {
            logger.lifecycle("Configured KEY_ALIAS='$configuredAlias' does not exist; using '$alias'")
        }
        logger.lifecycle("Release SHA-1: $sha1")
    }
}

fun org.gradle.api.Project.resolveReleaseKeyAlias(
    keystoreFile: java.io.File,
    storePassword: String,
    configuredAlias: String?,
): String {
    if (!configuredAlias.isNullOrBlank()) {
        val probe = ByteArrayOutputStream()
        val probeErrors = ByteArrayOutputStream()
        exec {
            commandLine(
                "keytool",
                "-list",
                "-v",
                "-keystore",
                keystoreFile.absolutePath,
                "-alias",
                configuredAlias,
                "-storepass",
                storePassword,
            )
            standardOutput = probe
            errorOutput = probeErrors
            isIgnoreExitValue = true
        }
        if (!(probe.toString() + probeErrors.toString()).contains("keytool error", ignoreCase = true)) {
            return configuredAlias
        }
    }
    val listing = ByteArrayOutputStream()
    val listingErrors = ByteArrayOutputStream()
    exec {
        commandLine(
            "keytool",
            "-list",
            "-keystore",
            keystoreFile.absolutePath,
            "-storepass",
            storePassword,
        )
        standardOutput = listing
        errorOutput = listingErrors
        isIgnoreExitValue = true
    }
    val combined = listing.toString() + listingErrors.toString()
    if (combined.contains("keytool error", ignoreCase = true)) {
        error("Could not inspect ${keystoreFile.name}. Check KEYSTORE_PASSWORD.\n${combined.trim()}")
    }
    val alias = Regex("""^([^\s,]+),\s""", RegexOption.MULTILINE)
        .findAll(listing.toString())
        .map { it.groupValues[1] }
        .firstOrNull()
        ?: error("No key aliases found in ${keystoreFile.name}")
    if (!configuredAlias.isNullOrBlank() && configuredAlias != alias) {
        logger.warn(
            "KEY_ALIAS='$configuredAlias' not found in ${keystoreFile.name}; release signing will use '$alias'. " +
                "Update KEY_ALIAS to match the new keystore."
        )
    }
    return alias
}

afterEvaluate {
    // F-Droid builds without our keystore and signs the APK itself.
    if (!fileapexFdroid) {
        tasks.matching {
            it.name.startsWith("assemble") && it.name.endsWith("Release") ||
            it.name.startsWith("package") && it.name.endsWith("Release") ||
            it.name.startsWith("bundle") && it.name.endsWith("Release") ||
            it.name in setOf("assembleRelease", "packageRelease", "bundleRelease")
        }.configureEach {
            dependsOn("verifyReleaseSigning")
        }
    }
    // Android release APK is built on macOS only; Windows ships desktop EXE.
    if (!isWindowsHost()) {
        listOf("copyReleaseBuilds", "copyAllBuilds", "copyWindowsBuilds", "shipAndroidBuilds").forEach { taskName ->
            tasks.matching { it.name == taskName }.configureEach {
                dependsOn("verifyReleaseSigning", "verifyReleaseApkSigned")
            }
        }
    }
}

/**
 * ProGuard rewrites classes inside signed jars (BouncyCastle) but copies their signature files, so the JVM then refuses
 * to load the rewritten classes ("SHA-256 digest error"). The signatures are dropped from the jars it writes.
 */
fun stripJarSignatures(jar: File) {
    val signature = Regex("META-INF/[^/]+\\.(SF|DSA|RSA|EC)", RegexOption.IGNORE_CASE)
    val temp = File(jar.parentFile, jar.name + ".unsigned")
    ZipFile(jar).use { zip ->
        ZipOutputStream(temp.outputStream().buffered()).use { out ->
            for (entry in zip.entries()) {
                if (signature.matches(entry.name)) continue
                out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                if (!entry.isDirectory) zip.getInputStream(entry).use { it.copyTo(out) }
                out.closeEntry()
            }
        }
    }
    check(jar.delete() && temp.renameTo(jar)) { "could not replace ${jar.name}" }
}

/** A bad ProGuard stack map rewrite makes the app fail at launch with a VerifyError, so the build fails here instead. */
fun verifyProcessedJars(dir: File, verifier: File) {
    val java = File(System.getProperty("java.home"), "bin/java").path
    val process = ProcessBuilder(java, "-Xverify:all", verifier.path, dir.path)
        .redirectErrorStream(true)
        .start()
    val report = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) { "ProGuard output failed bytecode verification:\n$report" }
    logger.lifecycle(report.trim())
}

tasks.matching { it.name == "proguardReleaseJars" }.configureEach {
    doLast {
        outputs.files.files.filter { it.isDirectory }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "jar" }.toList() }
            .forEach { stripJarSignatures(it) }
        outputs.files.files.filter { it.isDirectory }.forEach { verifyProcessedJars(it, rootProject.file("scripts/VerifyJarClasses.java")) }
    }
}

compose.desktop {
    application {
        mainClass = "com.fileapex.MainKt"

        jvmArgs += listOf(
            "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/javax.swing=ALL-UNNAMED",
            "-Djava.awt.headless=false",
            // JNA and the bundled SQLite load native code; Java prints a warning at every start without this.
            "--enable-native-access=ALL-UNNAMED",
            // Under load Java fills whatever it may use, so the ceiling is what a 4 GB computer can spare. A 300 000 file
            // folder needs about 100 MB, a 200 megapixel photo about 600 MB. The collector gets 3 helper threads, not 12.
            "-Xmx1g",
            "-XX:ParallelGCThreads=2",
            "-XX:ConcGCThreads=1",
        )
        if (isMacHost()) {
            jvmArgs += listOf(
                "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED",
                "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED",
            )
        }
        if (isLinuxHost()) {
            jvmArgs += listOf("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")
        }
        if (isWindowsHost()) {
            // Java2D's own Direct3D pipeline is not used (Skia draws the window); switching it off saves a thread pool and
            // about 60 MB. The Skia renderer is chosen in DesktopJvmStartup from the user's saved choice.
            jvmArgs += listOf("-Dsun.java2d.d3d=false")
        }

        buildTypes.release.proguard {
            if (isLinuxHost()) {
                isEnabled.set(false)
            } else {
                obfuscate.set(false)
                configurationFiles.from(project.file("proguard-desktop.pro"))
            }
        }

        nativeDistributions {
            targetFormats(*desktopInstallerFormats())
            packageName = "FileApex"
            vendor = "ByHowieCreations"
            description = "FileApex"
            if (isLinuxHost()) {
                appResourcesRootDir.set(layout.buildDirectory.dir("linux-jpackage-resources"))
            } else {
                appResourcesRootDir.set(project.file("windows/jpackage-resources"))
            }
            // jpackage macOS requires MAJOR > 0 and digits-only (no 0.0.6a).
            // Marketing version stays version.md name=; installers are renamed on copy.
            packageVersion = "1.0.$fileapexVersionCode"
            includeAllModules = false
            modules(*fileapexJlinkModules.toTypedArray())

            // The bundled runtime comes from the runtime JDK in toolchain.properties (gradle/runtime-jdk.gradle.kts picks the
            // arm64 or x64 copy on a Mac from JAVA_HOME, which the Intel build points at its x64 JDK), while the build stays on jdk.
            if (runtimeJdkHome.isNotEmpty()) {
                javaHome = runtimeJdkHome
            }

            macOS {
                iconFile.set(project.file("icons/FileApex.icns"))


                bundleID = "com.fileapex"
                // Empty entitlements, no App Sandbox (avoids TCC "access data from other apps").
                entitlementsFile.set(project.file("macos/FileApex.entitlements"))
                runtimeEntitlementsFile.set(project.file("macos/FileApex.entitlements"))
                // Prompt for Local Network so phones can reach this Mac share server.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>FileApex communicates directly with local devices over your network to sync files and manage node discovery.</string>
                        <key>NSAppTransportSecurity</key>
                        <dict>
                            <key>NSAllowsLocalNetworking</key>
                            <true/>
                            <key>NSAllowsArbitraryLoads</key>
                            <true/>
                        </dict>
                        <key>NSBonjourServices</key>
                        <array>
                            <string>_fileapex._tcp</string>
                            <string>_fileapex-ln._tcp</string>
                            <string>_fileapex-pair._tcp</string>
                        </array>
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>com.fileapex</string>
                                <key>CFBundleURLSchemes</key>
                                <array>
                                    <string>fileapex</string>
                                    <string>omni</string>
                                </array>
                            </dict>
                        </array>
                        <key>CFBundleDocumentTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleTypeName</key>
                                <string>FileApex Sendable Item</string>
                                <key>CFBundleTypeRole</key>
                                <string>Viewer</string>
                                <key>LSHandlerRank</key>
                                <string>Alternate</string>
                                <key>LSItemContentTypes</key>
                                <array>
                                    <string>public.item</string>
                                    <string>public.folder</string>
                                </array>
                            </dict>
                        </array>
                        <key>NSServices</key>
                        <array>
                            <dict>
                                <key>NSMenuItem</key>
                                <dict>
                                    <key>default</key>
                                    <string>Send with FileApex</string>
                                </dict>
                                <key>NSMessage</key>
                                <string>sendFilesService</string>
                                <key>NSPortName</key>
                                <string>FileApex</string>
                                <key>NSSendFileTypes</key>
                                <array>
                                    <string>public.item</string>
                                    <string>public.folder</string>
                                </array>
                                <key>NSRequiredContext</key>
                                <dict/>
                            </dict>
                            <dict>
                                <key>NSMenuItem</key>
                                <dict>
                                    <key>default</key>
                                    <string>Post to FileApex Bulletin Board</string>
                                </dict>
                                <key>NSMessage</key>
                                <string>postBulletinService</string>
                                <key>NSPortName</key>
                                <string>FileApex</string>
                                <key>NSSendTypes</key>
                                <array>
                                    <string>NSStringPboardType</string>
                                    <string>public.utf8-plain-text</string>
                                </array>
                                <key>NSSendFileTypes</key>
                                <array>
                                    <string>public.item</string>
                                </array>
                                <key>NSRequiredContext</key>
                                <dict/>
                            </dict>
                        </array>
                    """.trimIndent()
                }
            }

            linux {
                iconFile.set(project.file("icons/FileApex-1024.png"))
                packageName = "fileapex"
                debMaintainer = "ByHowieCreations"
                menuGroup = "Utility"
                appCategory = "Utility"
                shortcut = true
                rpmLicenseType = "MIT"
            }

            windows {
                iconFile.set(project.file("icons/FileApex.ico"))
                menuGroup = "FileApex"
                menu = true
                dirChooser = true
                shortcut = false
                // Same upgrade UUID as windows/FileApex.iss AppId (Inno in-place upgrades).
                upgradeUuid = "7c4f8a2e-9b1d-4e6a-c3f5-8d2e1a0b9c7f"
            }
        }
    }
}

tasks.register("buildMacTrayBridge") {
    group = "distribution"
    description = "Compile libFileApexTray.dylib (NSStatusItem + NSPopover)"
    onlyIf { isMacHost() }
    inputs.dir(rootProject.layout.projectDirectory.dir("macos/Tray"))
    inputs.file(rootProject.layout.projectDirectory.file("macos/scripts/build_tray_bridge.sh"))
    outputs.file(rootProject.layout.projectDirectory.file("macos/build/Tray/libFileApexTray.dylib"))
    doLast {
        val script = rootProject.layout.projectDirectory.file("macos/scripts/build_tray_bridge.sh").asFile
        if (!script.exists()) {
            logger.warn("Missing ${script.absolutePath}")
            return@doLast
        }
        val process = ProcessBuilder("bash", script.absolutePath)
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val code = process.waitFor()
        if (code != 0) {
            logger.warn("build_tray_bridge.sh exited $code (tray may be disabled)")
        }
    }
}

/** The Firefox native messaging helper (native/host, standard library only) is built beside FileApexTsnet so every package layout that finds one finds the other. */
private fun hostHelperFileName(): String = if (isWindowsHost()) "fileapex-host.exe" else "fileapex-host"

private fun Project.hostHelperOutput(): File {
    val os = when {
        isMacHost() -> "macos"
        isWindowsHost() -> "windows"
        else -> "linux"
    }
    return rootProject.layout.projectDirectory.file("$os/build/Tsnet/${hostHelperFileName()}").asFile
}

private fun Project.goExecutable(): String {
    val configured = System.getenv("FILEAPEX_GO")?.takeIf { File(it).isFile }
    val mac = File(System.getProperty("user.home"), "Library/FileApex-build/go/bin/go").takeIf { it.isFile }?.absolutePath
    return configured ?: mac ?: "go"
}

private fun Project.goBuildHost(goos: String, goarch: String, output: File) {
    output.parentFile.mkdirs()
    val process = ProcessBuilder(goExecutable(), "build", "-trimpath", "-ldflags", "-s -w", "-o", output.absolutePath, ".")
        .directory(rootProject.layout.projectDirectory.dir("native/host").asFile)
        .inheritIO()
    process.environment().apply { put("CGO_ENABLED", "0"); put("GOOS", goos); put("GOARCH", goarch); put("GOFLAGS", "-mod=readonly") }
    check(process.start().waitFor() == 0) { "go build of fileapex-host for $goos/$goarch failed" }
}

val hostHelperInputs = rootProject.fileTree(rootProject.layout.projectDirectory.dir("native/host")) { include("*.go", "go.mod") }

tasks.register("buildNativeHost") {
    group = "distribution"
    description = "Compile fileapex-host, the Firefox native messaging helper that tells the extension the app's port"
    inputs.files(hostHelperInputs)
    outputs.file(provider { hostHelperOutput() })
    doLast {
        val out = hostHelperOutput()
        when {
            isMacHost() -> {
                val arm = File(out.parentFile, "fileapex-host_arm64")
                val intel = File(out.parentFile, "fileapex-host_x86_64")
                goBuildHost("darwin", "arm64", arm)
                goBuildHost("darwin", "amd64", intel)
                check(ProcessBuilder("lipo", "-create", "-output", out.absolutePath, arm.absolutePath, intel.absolutePath).inheritIO().start().waitFor() == 0) { "lipo of fileapex-host failed" }
                arm.delete(); intel.delete()
                check(ProcessBuilder(listOf("/usr/bin/codesign", "--force") + macSignArgs() + out.absolutePath).inheritIO().start().waitFor() == 0) { "codesign of fileapex-host failed" }
            }
            isWindowsHost() -> goBuildHost("windows", "amd64", out)
            else -> goBuildHost("linux", if (System.getProperty("os.arch") == "aarch64") "arm64" else "amd64", out)
        }
        check(out.isFile) { "${out.name} was not produced" }
    }
}

/** The helper process does not use the Docker daemon sources or the AAR output kept under native/tsnet/build. */
val tsnetLibraryInputs = rootProject.fileTree(rootProject.layout.projectDirectory.dir("native/tsnet")) {
    exclude("daemon/**", "build/**", "**/.DS_Store")
}

tasks.register("buildMacTsnet") {
    group = "distribution"
    description = "Compile FileApexTsnet (userspace Tailscale node as a helper process)"
    onlyIf { isMacHost() }
    inputs.files(tsnetLibraryInputs)
    inputs.file(rootProject.layout.projectDirectory.file("macos/scripts/build_tsnet.sh"))
    outputs.file(rootProject.layout.projectDirectory.file("macos/build/Tsnet/FileApexTsnet"))
    doLast {
        val script = rootProject.layout.projectDirectory.file("macos/scripts/build_tsnet.sh").asFile
        check(script.isFile) { "Missing ${script.absolutePath}" }
        val process = ProcessBuilder("bash", script.absolutePath)
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val code = process.waitFor()
        check(code == 0) { "build_tsnet.sh exited $code" }
        val helper = rootProject.layout.projectDirectory.file("macos/build/Tsnet/FileApexTsnet").asFile
        check(helper.isFile) { "FileApexTsnet was not produced" }
    }
}

tasks.register("buildWindowsTsnet") {
    group = "distribution"
    description = "Compile FileApexTsnet.exe (userspace Tailscale node as a helper process)"
    onlyIf { isWindowsHost() }
    inputs.files(tsnetLibraryInputs)
    inputs.file(rootProject.layout.projectDirectory.file("windows/scripts/build_tsnet.bat"))
    outputs.file(rootProject.layout.projectDirectory.file("windows/build/Tsnet/FileApexTsnet.exe"))
    doLast {
        val script = rootProject.layout.projectDirectory.file("windows/scripts/build_tsnet.bat").asFile
        check(script.isFile) { "Missing ${script.absolutePath}" }
        val process = ProcessBuilder("cmd", "/c", script.absolutePath)
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val code = process.waitFor()
        check(code == 0) { "build_tsnet.bat exited $code" }
        val helper = rootProject.layout.projectDirectory.file("windows/build/Tsnet/FileApexTsnet.exe").asFile
        check(helper.isFile) { "FileApexTsnet.exe was not produced" }
    }
}

tasks.register("buildLinuxTsnet") {
    group = "distribution"
    description = "Compile FileApexTsnet (userspace Tailscale node as a helper process)"
    onlyIf { isLinuxHost() }
    inputs.files(tsnetLibraryInputs)
    inputs.file(rootProject.layout.projectDirectory.file("linux/scripts/build_tsnet.sh"))
    outputs.file(rootProject.layout.projectDirectory.file("linux/build/Tsnet/FileApexTsnet"))
    doLast {
        val script = rootProject.layout.projectDirectory.file("linux/scripts/build_tsnet.sh").asFile
        check(script.isFile) { "Missing ${script.absolutePath}" }
        val process = ProcessBuilder("bash", script.absolutePath)
            .directory(rootProject.projectDir)
            .inheritIO()
            .start()
        val code = process.waitFor()
        check(code == 0) { "linux/scripts/build_tsnet.sh exited $code" }
        val helper = rootProject.layout.projectDirectory.file("linux/build/Tsnet/FileApexTsnet").asFile
        check(helper.isFile) { "FileApexTsnet was not produced" }
    }
}

/** The one launcher file of every Linux package; jpackage fills in the APPLICATION_* fields and the AppImage task does the same. */
val linuxLauncher: File = project.file("linux/FileApex.desktop")
val linuxSummary = "Local-first file explorer for your own devices"

tasks.register<Copy>("stageLinuxJpackageResources") {
    group = "distribution"
    description = "Place FileApexTsnet where jpackage copies app resources from"
    onlyIf { isLinuxHost() }
    dependsOn("buildLinuxTsnet", "buildNativeHost")
    from(rootProject.layout.projectDirectory.file("linux/build/Tsnet/FileApexTsnet"))
    from(rootProject.layout.projectDirectory.file("linux/build/Tsnet/fileapex-host"))
    from(project.file("icons/FileApex-1024.png")) { rename { "FileApex.png" } }
    into(layout.buildDirectory.dir("linux-jpackage-resources/common"))
}

if (isLinuxHost()) {
    tasks.matching {
        it.name in setOf(
            "prepareAppResources", "prepareReleaseAppResources",
            "createDistributable", "createReleaseDistributable",
            "packageDeb", "packageReleaseDeb", "packageRpm", "packageReleaseRpm"
        )
    }.configureEach {
        dependsOn("stageLinuxJpackageResources")
    }
}

tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
    if (isMacHost()) {
        dependsOn("buildMacTrayBridge")
        dependsOn("buildMacTsnet")
        dependsOn("buildNativeHost")
    }
}
tasks.matching { it.name == "createReleaseDistributable" }.configureEach {
    if (isWindowsHost()) {
        dependsOn("buildWindowsTsnet")
    }
}

tasks.matching { it.name == "createRuntimeImage" }.configureEach {
    doLast {
        if (!isMacHost()) return@doLast
        val stagingRuntime = layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile
        val libjli = stagingRuntime.resolve("lib/libjli.dylib")
        if (!libjli.exists()) return@doLast

        // Determine which arch this build needs.
        val envJavaHome = System.getenv("JAVA_HOME") ?: ""
        val needsArch = if (envJavaHome.contains("x64")) "x86_64" else "arm64"

        // Determine what jlink actually produced.
        val fileProc = ProcessBuilder("file", libjli.absolutePath).start()
        val fileOut = fileProc.inputStream.bufferedReader().readText()
        fileProc.waitFor()
        val producedArch = if (fileOut.contains("x86_64")) "x86_64" else "arm64"

        if (producedArch == needsArch) {
            logger.lifecycle("Runtime image arch: $producedArch ✓")
            pruneJlinkRuntime(stagingRuntime)
            return@doLast
        }

        // Wrong arch, rebuild using the correct JDK's jlink directly.
        logger.lifecycle("Runtime image is $producedArch but need $needsArch - rebuilding with correct jlink")
        val correctJdkHome = when (needsArch) {
            "arm64"  -> File(System.getProperty("user.home"), ".jdks/jdk-$runtimeJdkVersion/Contents/Home")
            "x86_64" -> File(System.getProperty("user.home"), ".jdks/jdk-$runtimeJdkVersion-x64/Contents/Home")
            else -> null
        }
        checkNotNull(correctJdkHome) { "Cannot determine correct JDK home for arch $needsArch" }
        check(correctJdkHome.isDirectory) { "JDK not found at ${correctJdkHome.absolutePath}" }

        val jlink   = File(correctJdkHome, "bin/jlink")
        val jmodsDir = File(correctJdkHome, "jmods")
        check(jlink.canExecute())  { "jlink not executable at ${jlink.absolutePath}" }

        stagingRuntime.deleteRecursively()
        // JDK 24 and later ship without jmods; jlink then links from the JDK's own run-time image.
        val modulePath = if (jmodsDir.isDirectory) listOf("--module-path", jmodsDir.absolutePath) else emptyList()
        val jlinkResult = ProcessBuilder(
            listOf(jlink.absolutePath) + modulePath + listOf(
                "--add-modules", fileapexJlinkModules.joinToString(","),
                "--include-locales=en,es,zh",
                "--no-header-files", "--no-man-pages",
                "--compress=1", "--strip-debug",
                "--generate-cds-archive",
                "--output", stagingRuntime.absolutePath
            )
        ).inheritIO().start().waitFor()
        check(jlinkResult == 0) { "jlink failed with exit code $jlinkResult" }
        pruneJlinkRuntime(stagingRuntime)
        logger.lifecycle("Runtime image rebuilt as $needsArch ✓")
    }
}

private fun Project.embedMacTrayBridgeIn(appBundle: File) {
    if (!isMacHost()) {
        logger.lifecycle("Skipping Mac tray dylib embed - not a macOS build host")
        return
    }
    val dylib = rootProject.layout.projectDirectory.file("macos/build/Tray/libFileApexTray.dylib").asFile
    if (!dylib.isFile) {
        logger.warn("libFileApexTray.dylib missing - menu bar tray disabled")
        return
    }
    val frameworksDir = appBundle.resolve("Contents/Frameworks")
    frameworksDir.mkdirs()
    val dest = frameworksDir.resolve("libFileApexTray.dylib")
    Files.copy(dylib.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    dest.setExecutable(true, false)
    ProcessBuilder(listOf("/usr/bin/codesign", "--force") + macSignArgs() + dest.absolutePath)
        .inheritIO()
        .start()
        .waitFor()
    logger.lifecycle("Embedded native tray bridge at ${dest.absolutePath}")
}

private fun Project.embedMacTsnetIn(appBundle: File) {
    if (!isMacHost()) return
    val helper = rootProject.layout.projectDirectory.file("macos/build/Tsnet/FileApexTsnet").asFile
    check(helper.isFile) { "FileApexTsnet missing, the Tailscale node cannot start" }
    val helpersDir = appBundle.resolve("Contents/Helpers")
    helpersDir.mkdirs()
    val dest = helpersDir.resolve("FileApexTsnet")
    Files.copy(helper.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    dest.setExecutable(true, false)
    ProcessBuilder(listOf("/usr/bin/codesign", "--force") + macSignArgs() + dest.absolutePath)
        .inheritIO()
        .start()
        .waitFor()
    logger.lifecycle("Embedded tsnet helper at ${dest.absolutePath}")
    val host = hostHelperOutput()
    check(host.isFile) { "fileapex-host missing, the browser extension cannot find the app" }
    val hostDest = helpersDir.resolve(host.name)
    Files.copy(host.toPath(), hostDest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    hostDest.setExecutable(true, false)
    ProcessBuilder(listOf("/usr/bin/codesign", "--force") + macSignArgs() + hostDest.absolutePath).inheritIO().start().waitFor()
    logger.lifecycle("Embedded fileapex-host at ${hostDest.absolutePath}")
}

private fun Project.embedMacInfoPlistStrings(appBundle: File) {
    if (!isMacHost()) return
    val srcRoot = project.file("macos/lproj")
    if (!srcRoot.isDirectory) return
    val resources = appBundle.resolve("Contents/Resources")
    resources.mkdirs()
    srcRoot.listFiles()?.filter { it.isDirectory && it.name.endsWith(".lproj") }?.forEach { lproj ->
        val src = lproj.resolve("InfoPlist.strings")
        if (!src.isFile) return@forEach
        val destDir = resources.resolve(lproj.name)
        destDir.mkdirs()
        Files.copy(
            src.toPath(),
            destDir.resolve("InfoPlist.strings").toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
    }
    logger.lifecycle("Embedded localized InfoPlist.strings for Local Network usage")
}

private fun Project.patchMacRuntimeLocalNetworkPlist(appBundle: File) {
    if (!isMacHost()) return
    val runtimePlist = appBundle.resolve("Contents/runtime/Contents/Info.plist")
    if (!runtimePlist.isFile) {
        logger.warn("Nested JRE Info.plist missing - skipped Local Network keys")
        return
    }
    val description =
        "FileApex communicates directly with local devices over your network to sync files and manage node discovery."
    fun buddy(vararg args: String): Int =
        ProcessBuilder("/usr/libexec/PlistBuddy", *args, runtimePlist.absolutePath)
            .redirectErrorStream(true)
            .start()
            .waitFor()
    buddy("-c", "Delete :NSLocalNetworkUsageDescription")
    buddy("-c", "Add :NSLocalNetworkUsageDescription string \"$description\"")
    buddy("-c", "Delete :NSBonjourServices")
    buddy("-c", "Add :NSBonjourServices array")
    buddy("-c", "Add :NSBonjourServices:0 string _fileapex._tcp")
    buddy("-c", "Add :NSBonjourServices:1 string _fileapex-ln._tcp")
    buddy("-c", "Add :NSBonjourServices:2 string _fileapex-pair._tcp")
    buddy("-c", "Delete :NSAppTransportSecurity")
    buddy("-c", "Add :NSAppTransportSecurity dict")
    buddy("-c", "Add :NSAppTransportSecurity:NSAllowsLocalNetworking bool true")
    buddy("-c", "Add :NSAppTransportSecurity:NSAllowsArbitraryLoads bool true")
    logger.lifecycle("Patched nested JRE Info.plist with Local Network + Bonjour keys")
}

tasks.register("embedMacExtensions") {
    group = "distribution"
    description = "Build Share Extension and embed into FileApex.app"
    dependsOn("createDistributable")
    onlyIf { isMacHost() }
    outputs.upToDateWhen { false }
    doLast {
        val appBundle = layout.buildDirectory.dir("compose/binaries/main/app/FileApex.app").get().asFile
        embedMacExtensionsIn(appBundle)
    }
}

tasks.matching { it.name == "packageDmg" || it.name == "packageReleaseDmg" }.configureEach {
    if (isMacHost()) {
        dependsOn("embedMacExtensions")
    }
}

/**
 * Runs a command, failing the build with its combined output if it exits non-zero.
 * Kept minimal (no plist parsing) by always driving hdiutil with an explicit `-mountpoint`.
 */
private fun Project.runPackagingSubprocess(
    logName: String,
    cmd: String,
    extraPrefix: List<String> = emptyList()
): Int {
    val logFile = layout.buildDirectory.file(logName).get().asFile
    logFile.parentFile.mkdirs()
    val process = ProcessBuilder(extraPrefix + listOf("bash", "-c", cmd))
        .directory(rootProject.projectDir)
        .redirectErrorStream(true)
        .redirectOutput(logFile)
        .start()
    val exit = process.waitFor()
    if (exit != 0) {
        logger.error(logFile.readText())
        logger.error("Packaging subprocess log: ${logFile.absolutePath}")
    }
    return exit
}

private fun runOrFail(vararg command: String) {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    val code = process.waitFor()
    check(code == 0) { "Command failed (${command.joinToString(" ")}), exit $code:\n$output" }
}

/**
 * Compose Desktop's DMG task (hdiutil create + osascript Finder styling) never sets a custom
 * volume icon. hdiutil then leaves whatever `.VolumeIcon.icns` happens to already be attached to
 * the source folder's Finder metadata, which resolves to the JDK's own generic `JavaApp.icns`
 * (jpackage's placeholder "Duke" icon), so every mounted FileApex.dmg showed that instead of the
 * app icon. Fix: decompress the finished DMG to a writable image, drop our own icon in as
 * `.VolumeIcon.icns`, flag the volume as having a custom icon, then recompress in place.
 */
private fun Project.setDmgVolumeIcon(dmg: File) {
    val iconFile = project.file("icons/FileApex.icns")
    check(iconFile.isFile) { "Missing ${iconFile.absolutePath}" }

    val rwDmg = File(dmg.parentFile, "${dmg.nameWithoutExtension}-rw.dmg")
    rwDmg.delete()
    runOrFail("hdiutil", "convert", dmg.absolutePath, "-format", "UDRW", "-o", rwDmg.absolutePath)

    val mountPoint = Files.createTempDirectory("fileapex-dmg-icon-").toFile()
    mountPoint.delete()
    try {
        runOrFail("hdiutil", "attach", rwDmg.absolutePath, "-nobrowse", "-noautoopen", "-mountpoint", mountPoint.absolutePath)
        try {
            Files.copy(
                iconFile.toPath(),
                File(mountPoint, ".VolumeIcon.icns").toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
            runOrFail("/usr/bin/SetFile", "-a", "C", mountPoint.absolutePath)
        } finally {
            runOrFail("hdiutil", "detach", mountPoint.absolutePath, "-quiet")
        }
    } finally {
        mountPoint.deleteRecursively()
    }

    check(dmg.delete()) { "Could not remove pre-icon-fix DMG at ${dmg.absolutePath}" }
    runOrFail("hdiutil", "convert", rwDmg.absolutePath, "-format", "UDZO", "-imagekey", "zlib-level=9", "-o", dmg.absolutePath)
    rwDmg.delete()
    logger.lifecycle("Set FileApex volume icon on ${dmg.name}")
}

/** The CDHash line of `codesign -dvvv`, which differs for any two different builds of an app. */
private fun cdHash(app: File): String {
    val process = ProcessBuilder("/usr/bin/codesign", "-dvvv", app.absolutePath).redirectErrorStream(true).start()
    val out = process.inputStream.bufferedReader().readText()
    process.waitFor()
    return out.lineSequence().firstOrNull { it.startsWith("CDHash=") }?.removePrefix("CDHash=").orEmpty()
}

/**
 * jpackage signs the app inside the DMG ad-hoc, which changes every build and makes macOS forget the user's privacy
 * grants. Swap in the app signed with the stable identity, keeping the DMG's Finder layout, background and icon.
 */
private fun Project.replaceAppInDmg(dmg: File, signedApp: File) {
    val work = Files.createTempDirectory("fileapex-dmg-swap-").toFile()
    val rw = File(work, "rw.dmg")
    val mount = File(work, "mnt").also { it.mkdirs() }
    try {
        runOrFail("hdiutil", "convert", dmg.absolutePath, "-format", "UDRW", "-o", rw.absolutePath, "-quiet")
        // Apple's signatures are larger than the ones jpackage left room for.
        runOrFail("hdiutil", "resize", "-size", "${rw.length() / 1_048_576 + 32}m", rw.absolutePath)
        runOrFail("hdiutil", "attach", rw.absolutePath, "-nobrowse", "-noautoopen", "-mountpoint", mount.absolutePath, "-quiet")
        try {
            val inDmg = File(mount, signedApp.name)
            check(inDmg.isDirectory) { "${signedApp.name} is not in ${dmg.name}" }
            inDmg.deleteRecursively()
            runOrFail("ditto", signedApp.absolutePath, inDmg.absolutePath)
            runOrFail("/usr/bin/codesign", "--verify", "--deep", "--strict", inDmg.absolutePath)
            check(cdHash(inDmg) == cdHash(signedApp)) { "The app in ${dmg.name} differs from the signed app" }
        } finally {
            runOrFail("hdiutil", "detach", mount.absolutePath, "-quiet")
        }
        check(dmg.delete()) { "Could not replace ${dmg.absolutePath}" }
        runOrFail("hdiutil", "convert", rw.absolutePath, "-format", "UDZO", "-imagekey", "zlib-level=9", "-o", dmg.absolutePath, "-quiet")
    } finally {
        work.deleteRecursively()
    }
    logger.lifecycle("Signed app placed in ${dmg.name}")
}

/**
 * Last gate before a DMG is shipped: mount it read-only and require that its app verifies and, for a signed build, that its
 * signature is the Apple Developer ID. This catches any step that signs the app again with something else.
 */
private fun Project.verifyDmgSignature(dmg: File) {
    val work = Files.createTempDirectory("fileapex-dmg-verify-").toFile()
    val mount = File(work, "mnt").also { it.mkdirs() }
    try {
        runOrFail("hdiutil", "attach", dmg.absolutePath, "-readonly", "-nobrowse", "-noautoopen", "-mountpoint", mount.absolutePath, "-quiet")
        try {
            val app = File(mount, "FileApex.app")
            check(app.isDirectory) { "FileApex.app is not in ${dmg.name}" }
            runOrFail("/usr/bin/codesign", "--verify", "--deep", "--strict", app.absolutePath)
            requireDeveloperId(app)
        } finally {
            runOrFail("hdiutil", "detach", mount.absolutePath, "-quiet")
        }
    } finally {
        work.deleteRecursively()
    }
    logger.lifecycle("Verified signing identity inside ${dmg.name}")
}

private fun macSigningMode(): String {
    val raw = System.getenv("FILEAPEX_MAC_SIGN_MODE")?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty() || raw == "developer-id") return "developer-id"
    check(raw == "self-signed") {
        "Invalid FILEAPEX_MAC_SIGN_MODE='$raw'. Expected 'developer-id' or 'self-signed'."
    }
    return "self-signed"
}

private fun isMacDeveloperIdMode(): Boolean =
    System.getenv("FILEAPEX_MAC_UNSIGNED") != "1" && macSigningMode() == "developer-id"

/** The last signature of a Mac app or DMG: the Apple Developer ID, or the pinned local certificate when self-signed mode is chosen. */
private fun Project.signWithDeveloperId(appOrDmg: File) {
    if (System.getenv("FILEAPEX_MAC_UNSIGNED") == "1") return
    if (macSigningMode() == "self-signed") {
        if (appOrDmg.extension.equals("dmg", ignoreCase = true)) {
            runCodesign(*((listOf("/usr/bin/codesign", "--force", "--timestamp=none") + macSignArgs() + listOf(appOrDmg.absolutePath)).toTypedArray()))
            logger.lifecycle("Signed ${appOrDmg.name} with the pinned local certificate (self-signed mode)")
        }
        return
    }
    runOrFail(developerIdScript().absolutePath, appOrDmg.absolutePath)
    logger.lifecycle("Signed ${appOrDmg.name} with the Apple Developer ID")
}

private fun Project.requireDeveloperId(app: File) {
    if (System.getenv("FILEAPEX_MAC_UNSIGNED") == "1") return
    if (macSigningMode() == "self-signed") {
        val rule = "identifier \"com.fileapex\" and certificate root = H\"${pinnedSigningHash()}\""
        runOrFail("/usr/bin/codesign", "--verify", "--strict", "-R=$rule", app.absolutePath)
        return
    }
    runOrFail(developerIdScript().absolutePath, "--check", app.absolutePath)
}

private fun Project.developerIdScript(): File =
    rootProject.layout.projectDirectory.file("macos/scripts/sign_developer_id.sh").asFile

/** Runs after [packageDmg] so `current/`-bound DMGs mount with the real FileApex icon, not jpackage's generic one. */
tasks.register("fixDmgVolumeIcon") {
    group = "distribution"
    description = "Replace the default JDK volume icon in packaged DMGs with FileApex's icon"
    dependsOn("packageDmg")
    onlyIf { isMacHost() }
    doLast {
        val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile
        val dmgs = dmgDir.listFiles().orEmpty().filter { it.isFile && it.extension.equals("dmg", ignoreCase = true) }
        check(dmgs.isNotEmpty()) { "No DMG found in ${dmgDir.absolutePath}" }
        dmgs.forEach { dmg -> setDmgVolumeIcon(dmg) }
    }
}

/** After [moveToCurrent], Gradle must rebuild when outputs no longer exist under `build/`. */
afterEvaluate {
    fun Project.apkOutputsPresent(variant: String): Boolean =
        layout.buildDirectory.dir("outputs/apk").get().asFile
            .walkTopDown().any { it.isFile && it.extension == "apk" && it.name.contains(variant, ignoreCase = true) }

    tasks.matching {
        it.name.startsWith("assemble") && it.name.contains("Debug", ignoreCase = true) ||
        it.name.startsWith("package") && it.name.contains("Debug", ignoreCase = true)
    }.configureEach {
        outputs.upToDateWhen { apkOutputsPresent("debug") }
    }

    tasks.matching {
        it.name.startsWith("assemble") && it.name.contains("Release", ignoreCase = true) ||
        it.name.startsWith("package") && it.name.contains("Release", ignoreCase = true)
    }.configureEach {
        outputs.upToDateWhen { apkOutputsPresent("release") }
    }

    fun Project.bundleOutputsPresent(variant: String): Boolean =
        layout.buildDirectory.dir("outputs/bundle").get().asFile
            .walkTopDown().any { it.isFile && it.extension == "aab" && it.name.contains(variant, ignoreCase = true) }

    tasks.matching {
        it.name.contains("Bundle", ignoreCase = true) && it.name.contains("Release", ignoreCase = true)
    }.configureEach {
        outputs.upToDateWhen { bundleOutputsPresent("release") }
    }

    tasks.named("createDistributable").configure {
        outputs.upToDateWhen {
            distributableDesktopApp().exists()
        }
    }

    tasks.matching { it.name == "packageDmg" || it.name == "packageReleaseDmg" }.configureEach {
        outputs.upToDateWhen {
            val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile
            dmgDir.listFiles()?.any { it.isFile && it.extension.equals("dmg", ignoreCase = true) } == true
        }
    }

    if (isWindowsHost()) {
        // Windows ships release Inno EXE only, disable jpackage debug app-image / EXE tasks.
        tasks.matching { it.name == "createDistributable" || it.name == "packageExe" }.configureEach {
            enabled = false
        }
    }

}

private fun Project.apkOutputDir(variant: String): File {
    val github = layout.buildDirectory.dir("outputs/apk/github/$variant").get().asFile
    if (github.exists()) return github
    val direct = layout.buildDirectory.dir("outputs/apk/$variant").get().asFile
    if (direct.exists()) return direct
    val play = layout.buildDirectory.dir("outputs/apk/play/$variant").get().asFile
    if (play.exists()) return play
    return github
}

private fun Project.distributableMacAppBundle(): File =
    layout.buildDirectory.dir("compose/binaries/main/app/FileApex.app").get().asFile

private fun Project.distributableWindowsAppDir(): File =
    layout.buildDirectory.dir("compose/binaries/main/app/FileApex").get().asFile

private fun Project.distributableDesktopApp(): File =
    if (isMacHost()) distributableMacAppBundle() else distributableWindowsAppDir()

private fun Project.exeOutputDir(release: Boolean = false): File =
    layout.buildDirectory.dir(
        if (release) "compose/binaries/main-release/exe" else "compose/binaries/main/exe"
    ).get().asFile

private fun Project.shipExeToCurrent(
    dest: File,
    appVersionName: String,
    logger: org.gradle.api.logging.Logger,
    release: Boolean = false
) {
    val exeDir = exeOutputDir(release)
    val exes = exeDir.listFiles().orEmpty().filter { it.isFile && it.extension.equals("exe", ignoreCase = true) }
    if (exes.isEmpty()) {
        val targetExe = dest.resolve("FileApex-v$appVersionName.exe")
        if (targetExe.isFile) {
            logger.lifecycle("Windows installer already present in current/${targetExe.name}")
        }
        return
    }
    val preferred = exes.maxByOrNull { it.lastModified() } ?: exes.first()
    val destName = "FileApex-v$appVersionName.exe"
    moveToCurrent(dest, preferred, destName = destName, logger = logger)
    copyToBackupDir(dest.resolve(destName), logger)
}

/** Copies a shipped file to `fileapex.backup.dir` (set per machine in ~/.gradle/gradle.properties); unset means no copy. */
private fun Project.copyToBackupDir(shipped: File, logger: org.gradle.api.logging.Logger) {
    val backupPath = providers.gradleProperty("fileapex.backup.dir").orNull?.trim().orEmpty()
    if (backupPath.isEmpty()) return
    val backupDir = File(backupPath)
    check(backupDir.isDirectory) {
        "fileapex.backup.dir is not reachable: $backupPath. ${shipped.name} is already in current/."
    }
    val target = backupDir.resolve(shipped.name)
    Files.copy(shipped.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    check(target.length() == shipped.length()) {
        "Backup copy of ${shipped.name} is ${target.length()} bytes, expected ${shipped.length()}."
    }
    logger.lifecycle("Copied ${shipped.name} to $backupPath")
}

/**
 * Moves build outputs into project-root `current/` (never copies, avoids duplicating large artifacts).
 */
private fun Project.currentBuildsDest(): File =
    rootProject.layout.projectDirectory.dir("current").asFile

private fun Project.moveToCurrent(
    dest: File,
    source: File,
    destName: String = source.name,
    logger: org.gradle.api.logging.Logger
) {
    check(source.exists()) { "Missing build output: ${source.absolutePath}" }
    val target = dest.resolve(destName)
    if (target.exists()) {
        target.deleteRecursively()
    }
    Files.move(
        source.toPath(),
        target.toPath(),
        StandardCopyOption.REPLACE_EXISTING
    )
    if (isMacHost()) {
        ProcessBuilder("xattr", "-cr", target.absolutePath).start().waitFor()
        if (target.name.endsWith(".app")) {
            requireDeveloperId(target)
            requireMacShareEntitlements(target)
        }
    }
    logger.lifecycle("Moved ${source.name} -> current/$destName")
}

private val firefoxExtensionFiles = listOf(
    "manifest.json",
    "logic.js",
    "background.js",
    "popup.html",
    "popup.js",
    "options.html",
    "options.js",
    "panel.css",
    "icons/icon-16.png",
    "icons/icon-32.png",
    "icons/icon-48.png",
    "icons/icon-96.png",
    "icons/icon-128.png",
)

private fun Project.stageFirefoxExtension(stageDir: File) {
    val srcDir = rootProject.file("browser-extension")
    check(srcDir.isDirectory) { "Missing browser-extension at ${srcDir.absolutePath}" }
    stageDir.deleteRecursively()
    val stagedSet = firefoxExtensionFiles.toSet()
    firefoxExtensionFiles.forEach { rel ->
        val src = srcDir.resolve(rel)
        check(src.isFile) { "Missing extension file: ${src.absolutePath}" }
        val dest = stageDir.resolve(rel)
        dest.parentFile.mkdirs()
        if (rel == "manifest.json") {
            @Suppress("UNCHECKED_CAST")
            val manifest = JsonSlurper().parseText(src.readText()) as MutableMap<String, Any?>
            val popup = (manifest["action"] as? Map<*, *>)?.get("default_popup") as? String
            if (!popup.isNullOrBlank()) {
                check(popup in stagedSet) { "manifest default_popup '$popup' is missing from firefoxExtensionFiles" }
            }
            val options = (manifest["options_ui"] as? Map<*, *>)?.get("page") as? String
            if (!options.isNullOrBlank()) {
                check(options in stagedSet) { "manifest options page '$options' is missing from firefoxExtensionFiles" }
            }
            val scripts = ((manifest["background"] as? Map<*, *>)?.get("scripts") as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            scripts.forEach { script ->
                check(script in stagedSet) { "manifest background script '$script' is missing from firefoxExtensionFiles" }
            }
            manifest["version"] = fileapexExtensionVersion
            dest.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)))
        } else {
            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

private fun zipDirectoryContents(sourceDir: File, zipFile: File) {
    zipFile.parentFile.mkdirs()
    if (zipFile.exists()) {
        zipFile.delete()
    }
    ZipOutputStream(zipFile.outputStream()).use { zos ->
        sourceDir.walkTopDown().filter { it.isFile }.forEach { file ->
            val entryName = file.relativeTo(sourceDir).invariantSeparatorsPath
            zos.putNextEntry(ZipEntry(entryName))
            file.inputStream().use { input -> input.copyTo(zos) }
            zos.closeEntry()
        }
    }
}

private fun Project.packageFirefoxExtensionXpi(output: File) {
    val stageDir = layout.buildDirectory.dir("firefox-extension/staging").get().asFile
    stageFirefoxExtension(stageDir)
    zipDirectoryContents(stageDir, output)
}

/**
 * Identity args for every Mac codesign call. With FILEAPEX_MAC_SIGN_IDENTITY set (signing.local.env) the app is signed
 * with that certificate from FILEAPEX_MAC_SIGN_KEYCHAIN, so macOS keeps the user's privacy grants across updates, and
 * the keychain must hold the certificate pinned in macos/signing-identity.sha1. A configured identity that cannot be
 * used fails the build: an ad-hoc fallback would reset every user's grants. With no identity the build stops unless
 * FILEAPEX_MAC_UNSIGNED=1 (build-fileapex.sh -unsigned) asked for an ad-hoc signature.
 */
private fun macSignArgs(): List<String> {
    val identity = System.getenv("FILEAPEX_MAC_SIGN_IDENTITY")?.takeIf { it.isNotBlank() }
    if (identity == null) {
        check(System.getenv("FILEAPEX_MAC_UNSIGNED") == "1") {
            "No Mac signing identity is configured. Run scripts/build-fileapex.sh -doctor, or add -unsigned for a build " +
                "whose privacy grants reset on every update."
        }
        return listOf("--sign") + "-"
    }
    val keychain = System.getenv("FILEAPEX_MAC_SIGN_KEYCHAIN")?.takeIf { it.isNotBlank() }
    check(keychain != null && File(keychain).isFile) { "FILEAPEX_MAC_SIGN_IDENTITY is set but its keychain file is missing" }
    runCodesign("/usr/bin/security", "unlock-keychain", "-p", "", keychain)
    val found = ProcessBuilder("/usr/bin/security", "find-identity", "-p", "codesigning", keychain)
        .redirectErrorStream(true).start().let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } }
    check(found.contains(pinnedSigningHash())) {
        "The signing keychain does not hold the certificate pinned in macos/signing-identity.sha1. " +
            "Restore it with scripts/build-fileapex.sh -restore-signing <backup p12>; never create a new one."
    }
    return listOf("--sign", identity, "--keychain", keychain)
}

private fun pinnedSigningHash(): String {
    val pin = rootProject.layout.projectDirectory.file("macos/signing-identity.sha1").asFile
    check(pin.isFile) { "Missing ${pin.absolutePath}" }
    return pin.readText().trim().uppercase()
}

private fun runCodesign(vararg args: String) {
    val process = ProcessBuilder(*args).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) {
        "codesign failed:\n${args.joinToString(" ")}\n$output"
    }
}

/** Sign Share/Bulletin PlugIns with sandbox entitlements, then the host (no --deep). */
private fun signMacAppWithPluginEntitlements(
    appBundle: File,
    logger: org.gradle.api.logging.Logger
) {
    val entsDir = appBundle.resolve("Contents/Resources/ExtensionEntitlements")
    val share = appBundle.resolve("Contents/PlugIns/FileApexShareExtension.appex")
    val bulletin = appBundle.resolve("Contents/PlugIns/FileApexBulletinShareExtension.appex")
    val tray = appBundle.resolve("Contents/Frameworks/libFileApexTray.dylib")
    val shareEnts = entsDir.resolve("ShareExtension.entitlements")
    val bulletinEnts = entsDir.resolve("BulletinShareExtension.entitlements")
    val hostEnts = entsDir.resolve("FileApex.entitlements")
    check(share.isDirectory) { "Missing Share PlugIn at $share" }
    check(bulletin.isDirectory) { "Missing Bulletin PlugIn at $bulletin" }
    check(shareEnts.isFile) { "Missing $shareEnts" }
    check(bulletinEnts.isFile) { "Missing $bulletinEnts" }
    check(hostEnts.isFile) { "Missing $hostEnts" }
    runCodesign(
        "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
        "--entitlements", shareEnts.absolutePath, share.absolutePath
    )
    runCodesign(
        "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
        "--entitlements", bulletinEnts.absolutePath, bulletin.absolutePath
    )
    val finderMenu = appBundle.resolve("Contents/PlugIns/FileApexFinderMenu.appex")
    val finderMenuEnts = entsDir.resolve("FinderMenuExtension.entitlements")
    if (finderMenu.isDirectory && finderMenuEnts.isFile) {
        runCodesign(
            "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
            "--entitlements", finderMenuEnts.absolutePath, finderMenu.absolutePath
        )
    }
    if (tray.isFile) {
        runCodesign(
            "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
            tray.absolutePath
        )
    }
    val tsnet = appBundle.resolve("Contents/Helpers/FileApexTsnet")
    if (tsnet.isFile) {
        runCodesign(
            "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
            tsnet.absolutePath
        )
    }
    val nativeHost = appBundle.resolve("Contents/Helpers/fileapex-host")
    if (nativeHost.isFile) {
        runCodesign(
            "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
            nativeHost.absolutePath
        )
    }
    runCodesign(
        "/usr/bin/codesign", "--force", *macSignArgs().toTypedArray(), "--timestamp=none",
        "--entitlements", hostEnts.absolutePath, appBundle.absolutePath
    )
    logger.lifecycle("Signed FileApex.app PlugIns with sandbox entitlements")
}

private fun requireMacShareEntitlements(appBundle: File) {
    listOf(
        appBundle.resolve("Contents/PlugIns/FileApexShareExtension.appex"),
        appBundle.resolve("Contents/PlugIns/FileApexBulletinShareExtension.appex")
    ).forEach { appex ->
        check(appex.isDirectory) { "Missing $appex" }
        val dump = Files.createTempFile("fileapex-ents-", ".plist").toFile()
        dump.deleteOnExit()
        val process = ProcessBuilder(
            "/usr/bin/codesign", "--display", "--entitlements", dump.absolutePath,
            appex.absolutePath
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) {
            "codesign entitlements dump failed for $appex:\n$output"
        }
        check(dump.isFile && dump.length() > 0L) {
            "$appex has no embedded entitlements, pluginkit will ignore it"
        }
    }
}

private fun Project.pruneMacComposeStaging(reason: String) {
    if (!isMacHost()) return
    listOf(
        layout.buildDirectory.dir("compose/binaries/main/app").get().asFile,
        layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile,
        layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile,
        rootProject.layout.projectDirectory.dir("macos/build/DerivedData").asFile,
    ).forEach { dir ->
        if (dir.exists()) {
            dir.deleteRecursively()
            logger.lifecycle("Pruned $reason: ${dir.absolutePath}")
        }
    }
}

/** Detach FileApex installer volumes so `current/` can be replaced safely. */
private fun detachFileApexDmgVolumes() {
    if (!isMacHost()) return
    val d = "$"
    ProcessBuilder(
        "bash",
        "-c",
        """
        for vol in /Volumes/FileApex*; do
          [ -d "${d}vol" ] || continue
          hdiutil detach "${d}vol" -quiet 2>/dev/null || true
        done
        """.trimIndent()
    ).start().waitFor()
}

private fun prepareCurrentDirectory(
    dest: File,
    preserveDmgFiles: Boolean,
    preserveMacApp: Boolean = false
) {
    if (!dest.exists()) {
        dest.mkdirs()
        return
    }
    dest.listFiles().orEmpty().forEach { entry ->
        if (preserveDmgFiles && entry.isFile && entry.extension.equals("dmg", ignoreCase = true)) {
            return@forEach
        }
        if (preserveDmgFiles && entry.isFile && entry.extension.equals("xpi", ignoreCase = true)) {
            return@forEach
        }
        if (preserveDmgFiles && entry.isFile && entry.extension.equals("apk", ignoreCase = true)) {
            return@forEach
        }
        if (entry.isFile && entry.extension.equals("aab", ignoreCase = true)) {
            return@forEach
        }
        if ((preserveMacApp || preserveDmgFiles) && entry.name == "FileApex.app") {
            return@forEach
        }
        if (entry.isFile && entry.name == "FileApex-v$fileapexVersionName.exe") {
            return@forEach
        }
        entry.deleteRecursively()
    }
}

private fun patchAppInfoPlistVersions(appBundle: File, appVersionName: String, versionCode: String) {
    val infoPlist = appBundle.resolve("Contents/Info.plist")
    if (!infoPlist.isFile) return
    ProcessBuilder(
        "plutil", "-replace", "CFBundleShortVersionString",
        "-string", appVersionName, infoPlist.absolutePath
    ).start().waitFor()
    ProcessBuilder(
        "plutil", "-replace", "CFBundleVersion",
        "-string", versionCode, infoPlist.absolutePath
    ).start().waitFor()
}

private fun Project.finalizeMacAppSignature(appBundle: File) {
    signMacAppWithPluginEntitlements(appBundle, logger)
    requireMacShareEntitlements(appBundle)
    val verify = ProcessBuilder("/usr/bin/codesign", "--verify", "--verbose=2", appBundle.absolutePath)
        .redirectErrorStream(true)
        .start()
    val verifyOut = verify.inputStream.bufferedReader().readText()
    check(verify.waitFor() == 0) {
        "FileApex.app signature invalid after packaging:\n$verifyOut"
    }
    logger.lifecycle("Verified FileApex.app code signature")
}

private fun Project.requireMacShareCatalogs(appBundle: File) {
    val shareXml = appBundle.resolve(
        "Contents/PlugIns/FileApexShareExtension.appex/Contents/Resources/en.xml"
    )
    val bulletinXml = appBundle.resolve(
        "Contents/PlugIns/FileApexBulletinShareExtension.appex/Contents/Resources/en.xml"
    )
    check(shareXml.isFile) { "Share extension catalog missing at $shareXml" }
    check(bulletinXml.isFile) { "Bulletin extension catalog missing at $bulletinXml" }
}

private fun Project.embedMacServiceAgentPlistIn(appBundle: File) {
    val agentsDir = appBundle.resolve("Contents/Library/LaunchAgents")
    val plist = agentsDir.resolve("com.fileapex.service.plist")
    if (!isMacDeveloperIdMode()) {
        plist.delete()
        return
    }
    agentsDir.mkdirs()
    plist.writeText(
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>Label</key>
            <string>com.fileapex.service</string>
            <key>BundleProgram</key>
            <string>Contents/MacOS/FileApex</string>
            <key>ProgramArguments</key>
            <array>
                <string>Contents/MacOS/FileApex</string>
                <string>--headless</string>
            </array>
            <key>KeepAlive</key>
            <dict>
                <key>SuccessfulExit</key>
                <false/>
            </dict>
            <key>ProcessType</key>
            <string>Background</string>
            <key>LimitLoadToSessionType</key>
            <string>Aqua</string>
        </dict>
        </plist>
        """.trimIndent() + "\n"
    )
    logger.lifecycle("Embedded SMAppService LaunchAgent plist for Developer ID mode")
}

private fun Project.embedMacExtensionsIn(appBundle: File) {
    if (!isMacHost()) {
        logger.lifecycle("Skipping Mac extension embed - not a macOS build host")
        return
    }
    embedMacTrayBridgeIn(appBundle)
    embedMacTsnetIn(appBundle)
    embedMacInfoPlistStrings(appBundle)
    patchMacRuntimeLocalNetworkPlist(appBundle)
    embedMacServiceAgentPlistIn(appBundle)
    val embedScript = rootProject.layout.projectDirectory.file("macos/scripts/embed_extensions.sh").asFile
    check(embedScript.isFile) { "Missing ${embedScript.absolutePath}" }
    val embedCode = ProcessBuilder("bash", embedScript.absolutePath, appBundle.absolutePath, "Release")
        .directory(rootProject.projectDir)
        .inheritIO()
        .start()
        .waitFor()
    check(embedCode == 0) { "embed_extensions.sh exited $embedCode, Share PlugIns were not embedded" }
    patchAppInfoPlistVersions(appBundle, fileapexVersionName, fileapexVersionCode)
    logger.lifecycle("Set FileApex.app CFBundleShortVersionString=$fileapexVersionName before final codesign")
    val uuidScript = rootProject.layout.projectDirectory.file("macos/scripts/unique_main_uuid.sh").asFile
    check(uuidScript.isFile) { "Missing ${uuidScript.absolutePath}" }
    logger.lifecycle("Uniquing FileApex launcher Mach-O UUID for Local Network policy")
    val uuidCode = ProcessBuilder("bash", uuidScript.absolutePath, appBundle.absolutePath)
        .directory(rootProject.projectDir)
        .inheritIO()
        .start()
        .waitFor()
    check(uuidCode == 0) { "unique_main_uuid.sh exited $uuidCode, Local Network UUID patch failed" }
    finalizeMacAppSignature(appBundle)
    requireMacShareCatalogs(appBundle)
}

private fun Project.shipToCurrent(
    includeReleaseApk: Boolean,
    includeDmg: Boolean,
    includeMacApp: Boolean,
    mountDmg: Boolean,
    preserveExistingDmgOnWipe: Boolean
) {
    if (!preserveExistingDmgOnWipe) {
        detachFileApexDmgVolumes()
    }
    val dest = currentBuildsDest()
    prepareCurrentDirectory(
        dest,
        preserveDmgFiles = preserveExistingDmgOnWipe,
        preserveMacApp = !includeMacApp
    )

    val logger = logger
    val appVersionName = fileapexVersionName

    fun moveApksFrom(variant: String) {
        val apkRoot = layout.buildDirectory.dir("outputs/apk").get().asFile
        val apks = apkRoot.walkTopDown().filter { it.isFile && it.extension == "apk" && it.name.contains(variant, ignoreCase = true) }.toList()
        check(apks.isNotEmpty()) { "No APK found in ${apkRoot.absolutePath}" }
        apks.forEach { apk ->
            if (variant == "release" && apk.name.contains("unsigned", ignoreCase = true)) {
                error(
                    "Release APK is unsigned (${apk.name}), not shipped. " +
                        "Configure ~/All-projects/signed_files/FileApex/*.jks and " +
                        "KEYSTORE_PASSWORD / KEY_PASSWORD / KEY_ALIAS, then run assembleRelease."
                )
            }
            val isArm32 = apk.name.contains("armeabi-v7a", ignoreCase = true)
            val destName = when {
                apk.name.contains("play", ignoreCase = true) ->
                    if (isArm32) "FileApex-v$appVersionName-play-armeabi-v7a.apk" else "FileApex-v$appVersionName-play.apk"
                apk.name.contains("fdroid", ignoreCase = true) ->
                    if (isArm32) "FileApex-v$appVersionName-fdroid-armeabi-v7a.apk" else "FileApex-v$appVersionName-fdroid.apk"
                else ->
                    if (isArm32) "FileApex-v$appVersionName-armeabi-v7a.apk" else "FileApex-v$appVersionName-arm64-v8a.apk"
            }
            moveToCurrent(dest, apk, destName = destName, logger = logger)
        }
    }
    if (includeReleaseApk) {
        moveApksFrom("release")
        movePlayReleaseAabToCurrent(requirePresent = false)
        val apkRoot = layout.buildDirectory.dir("outputs/apk").get().asFile
        if (apkRoot.exists()) {
            apkRoot.walkTopDown()
                .filter { it.isFile && it.extension == "apk" && it.name.contains("debug", ignoreCase = true) }
                .forEach { debugApk ->
                    debugApk.delete()
                    logger.lifecycle("Pruned residual debug APK: ${debugApk.name}")
                }
            apkRoot.listFiles()?.filter { it.isDirectory }?.forEach { flavorDir ->
                flavorDir.listFiles()?.filter { it.isDirectory && it.name.contains("debug", ignoreCase = true) }?.forEach {
                    it.deleteRecursively()
                    logger.lifecycle("Pruned residual debug output directory: ${it.absolutePath}")
                }
            }
        }
        val intermediates = layout.buildDirectory.dir("intermediates").get().asFile
        if (intermediates.exists()) {
            listOf("incremental", "dex").forEach { subName ->
                val subDir = intermediates.resolve(subName)
                if (subDir.exists()) {
                    subDir.listFiles()?.filter { it.name.contains("debug", ignoreCase = true) }?.forEach { debugCache ->
                        debugCache.deleteRecursively()
                        logger.lifecycle("Pruned residual debug cache: ${debugCache.name}")
                    }
                }
            }
        }
    }

    if (includeDmg && isMacHost()) {
        val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile
        val dmgs = dmgDir.listFiles().orEmpty().filter { it.isFile && it.extension.equals("dmg", ignoreCase = true) }
        check(dmgs.isNotEmpty()) { "No DMG found in ${dmgDir.absolutePath}" }
        dmgs.forEach { dmg ->
            val destName = when {
                dmg.name.contains("x86") || dmg.name.contains("x64") || dmg.name.contains("Intel") -> "FileApex-v$appVersionName-Intel.dmg"
                else -> "FileApex-v$appVersionName-Silicon.dmg"
            }
            moveToCurrent(dest, dmg, destName = destName, logger = logger)
        }
    }



    if (isWindowsHost()) {
        shipExeToCurrent(dest, appVersionName, logger, release = true)
    }

    if (includeMacApp && isMacHost()) {
        val buildAppBundle = distributableMacAppBundle()
        check(buildAppBundle.exists()) {
            "Missing build output: ${buildAppBundle.absolutePath}"
        }
        embedMacExtensionsIn(buildAppBundle)
        signWithDeveloperId(buildAppBundle)
        moveToCurrent(dest, buildAppBundle, logger = logger)

        val launchedBinary = dest.resolve("FileApex.app/Contents/MacOS/FileApex")
        check(launchedBinary.exists() && launchedBinary.canExecute()) {
            "FileApex.app binary missing execute permission after move"
        }
    }

    if (mountDmg && isMacHost()) {
        val dmgs = dest.listFiles().orEmpty().filter { it.isFile && it.extension.equals("dmg", ignoreCase = true) }
        dmgs.forEach { shippedDmg ->
            ProcessBuilder("open", shippedDmg.absolutePath).start().waitFor()
            logger.lifecycle("Mounted ${shippedDmg.name} for manual install (left attached)")
        }
    }

}

/**
 * Final release ship into `current/`. Mac: APK + DMG. Windows: EXE only.
 */
tasks.register("copyReleaseBuilds") {
    group = "distribution"
    description = "Release ship into current/ (Mac: APK + DMG; Windows: EXE only)"
    if (isMacHost()) {
        dependsOn("verifyReleaseApkSigned", "embedMacExtensions", "fixDmgVolumeIcon")
    } else if (isWindowsHost()) {
        dependsOn("createReleaseDistributable", "packageInnoExe")
    } else {
        dependsOn("verifyReleaseApkSigned")
    }

    doLast {
        shipToCurrent(
            includeReleaseApk = isMacHost(),
            includeDmg = isMacHost(),
            includeMacApp = isMacHost(),
            mountDmg = false,
            preserveExistingDmgOnWipe = false
        )
    }
}

/**
 * Stops a bundle that Google Play would flag or refuse from reaching current/: a 64-bit native library that is not
 * 16 KB aligned, a restricted permission, or a version code that was already uploaded. The AAB stays in build/outputs.
 * See scripts/check_play_bundle.py. Fails closed: a check that cannot run also stops the build.
 */
private fun Project.requirePlayReadyBundle(aab: File) {
    val script = rootProject.file("scripts/check_play_bundle.py")
    check(script.isFile) { "scripts/check_play_bundle.py is missing, so the Play bundle cannot be checked" }
    val process = ProcessBuilder("python3", "-I", script.absolutePath, aab.absolutePath)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().readText().trim()
    val exit = process.waitFor()
    output.lines().forEach { logger.lifecycle("play check: $it") }
    check(exit == 0) { "The Play bundle is not Play ready (check exit $exit). It was not moved to current/. See the play check lines above." }
}

private val playAabMoveLock = Any()

/**
 * Move the Play release AAB out of build outputs into current/.
 * Safe to call more than once in one build: a second call finds it already in current/.
 */
private fun Project.movePlayReleaseAabToCurrent(requirePresent: Boolean) {
    synchronized(playAabMoveLock) {
        val bundleDir = layout.buildDirectory.dir("outputs/bundle/playRelease").get().asFile
        val aab = bundleDir.listFiles().orEmpty().firstOrNull {
            it.isFile && it.extension.equals("aab", ignoreCase = true)
        }
        val destDir = currentBuildsDest()
        val destName = "FileApex-v$fileapexVersionName-release.aab"
        val shipped = destDir.resolve(destName)
        if (aab != null && aab.isFile) {
            requirePlayReadyBundle(aab)
            destDir.mkdirs()
            moveToCurrent(destDir, aab, destName = destName, logger = logger)
            return
        }
        if (shipped.isFile) {
            logger.lifecycle("Play AAB already in current/$destName")
            return
        }
        if (requirePresent) {
            error("No playRelease AAB in ${bundleDir.absolutePath} or current/$destName")
        }
    }
}

private fun Project.moveFlavorReleaseApkToCurrent(flavor: String) {
    val apkDir = layout.buildDirectory.dir("outputs/apk/$flavor/release").get().asFile
    val apks = apkDir.listFiles().orEmpty().filter {
        it.isFile && it.extension.equals("apk", ignoreCase = true)
    }
    check(apks.isNotEmpty()) { "No $flavor release APK in ${apkDir.absolutePath}" }
    val destDir = currentBuildsDest()
    destDir.mkdirs()
    apks.forEach { apk ->
        if (apk.name.contains("unsigned", ignoreCase = true)) {
            error(
                "Release APK is unsigned (${apk.name}), not shipped. " +
                    "Configure ~/All-projects/signed_files/FileApex/*.jks and " +
                    "KEYSTORE_PASSWORD / KEY_PASSWORD / KEY_ALIAS, then rebuild."
            )
        }
        val isArm32 = apk.name.contains("armeabi-v7a", ignoreCase = true)
        val destName = if (flavor.equals("play", ignoreCase = true)) {
            if (isArm32) "FileApex-v$fileapexVersionName-play-armeabi-v7a.apk" else "FileApex-v$fileapexVersionName-play.apk"
        } else if (flavor.equals("fdroid", ignoreCase = true)) {
            if (isArm32) "FileApex-v$fileapexVersionName-fdroid-armeabi-v7a.apk" else "FileApex-v$fileapexVersionName-fdroid.apk"
        } else {
            if (isArm32) "FileApex-v$fileapexVersionName-armeabi-v7a.apk" else "FileApex-v$fileapexVersionName-arm64-v8a.apk"
        }
        moveToCurrent(destDir, apk, destName = destName, logger = logger)
    }
}

/**
 * Runs after bundlePlayRelease even when that task is UP-TO-DATE, so a finished AAB
 * cannot sit in build/outputs/bundle.
 */
tasks.register("movePlayReleaseAab") {
    description = "Move Play release AAB from build outputs into current/"
    outputs.upToDateWhen { false }
    doLast {
        movePlayReleaseAabToCurrent(requirePresent = true)
    }
}

tasks.matching { it.name == "bundlePlayRelease" }.configureEach {
    finalizedBy("movePlayReleaseAab")
}

tasks.register("shipGithubRelease") {
    group = "distribution"
    description = "GitHub release APK into current/"
    dependsOn("assembleGithubRelease")
    mustRunAfter("verifyReleaseApkSigned")
    outputs.upToDateWhen { false }
    doLast {
        moveFlavorReleaseApkToCurrent("github")
    }
}

/**
 * Run on its own: the F-Droid flag swaps :shared source sets, so it cannot share a Gradle
 * invocation with the GitHub or Play tasks (see settings.gradle.kts).
 */
tasks.register("shipFdroidRelease") {
    group = "distribution"
    description = "F-Droid flavor release APK into current/ (no Firebase, FCM or Drive)"
    dependsOn("assembleFdroidRelease")
    outputs.upToDateWhen { false }
    doLast {
        moveFlavorReleaseApkToCurrent("fdroid")
    }
}

tasks.register("shipPlayRelease") {
    group = "distribution"
    description = "Play release APK and Play AAB into current/"
    dependsOn("assemblePlayRelease")
    mustRunAfter("verifyReleaseApkSigned")
    outputs.upToDateWhen { false }
    doLast {
        moveFlavorReleaseApkToCurrent("play")
        exec {
            commandLine(
                rootProject.rootDir.resolve("gradlew").absolutePath,
                ":composeApp:bundlePlayRelease",
                "-PbundleBuild=true"
            )
        }
    }
}

tasks.register("shipAndroidBuilds") {
    group = "distribution"
    description = "All three Android release files into current/: GitHub APK, Play APK, Play AAB"
    dependsOn("shipGithubRelease", "shipPlayRelease")
}

/**
 * Windows ship: release EXE into `current/` (no APK, no portable folder).
 */
tasks.register("copyWindowsBuilds") {
    group = "distribution"
    description = "Build release EXE and move to current/ (Windows host only)"
    dependsOn("createReleaseDistributable", "packageInnoExe")
    onlyIf { isWindowsHost() }

    doLast {
        shipToCurrent(
            includeReleaseApk = false,
            includeDmg = false,
            includeMacApp = false,
            mountDmg = false,
            preserveExistingDmgOnWipe = true
        )
    }
}

/** Compose's `AppImage` target only makes the app-image folder, so the .AppImage file is packed here with appimagetool. */
tasks.register("packageLinuxAppImage") {
    group = "distribution"
    description = "Build FileApex-<version>-<arch>.AppImage with appimagetool (Linux host only)"
    dependsOn("createReleaseDistributable")
    onlyIf { isLinuxHost() }

    doLast {
        val appImageDir = layout.buildDirectory.dir("compose/binaries/main-release/app").get().asFile
            .listFiles().orEmpty().firstOrNull { it.isDirectory && it.resolve("bin").isDirectory }
        check(appImageDir != null) { "No release app image under build/compose/binaries/main-release/app" }
        val launcher = appImageDir.resolve("bin").listFiles().orEmpty().firstOrNull { it.isFile && it.canExecute() }
        check(launcher != null) { "No launcher in ${appImageDir.resolve("bin")}" }

        val work = layout.buildDirectory.dir("linux-appimage").get().asFile
        work.deleteRecursively()
        val appDir = work.resolve("FileApex.AppDir")
        val payload = appDir.resolve("usr/lib/fileapex")
        payload.mkdirs()
        // copyRecursively drops the executable bits on the launcher and runtime.
        val copy = ProcessBuilder("cp", "-a", "${appImageDir.absolutePath}/.", payload.absolutePath)
            .redirectErrorStream(true)
            .start()
        val copyOutput = copy.inputStream.bufferedReader().readText()
        check(copy.waitFor() == 0) { "Copying the app image failed: $copyOutput" }

        val icon = project.file("icons/FileApex-1024.png")
        icon.copyTo(appDir.resolve("fileapex.png"), overwrite = true)
        icon.copyTo(appDir.resolve(".DirIcon"), overwrite = true)
        appDir.resolve("fileapex.desktop").writeText(
            linuxLauncher.readText()
                .replace("APPLICATION_NAME", "FileApex")
                .replace("APPLICATION_DESCRIPTION", linuxSummary)
                .replace("APPLICATION_LAUNCHER", "fileapex")
                .replace("APPLICATION_ICON", "fileapex")
                .replace("DEPLOY_BUNDLE_CATEGORY", "Utility;FileTools;Network;")
                .replace("DESKTOP_MIMES\n", "")
                .trimEnd() + "\nX-AppImage-Version=$fileapexVersionName\n"
        )
        val run = appDir.resolve("AppRun")
        run.writeText(
            """
            #!/bin/sh
            HERE="${'$'}(dirname "${'$'}(readlink -f "${'$'}0")")"
            exec "${'$'}HERE/usr/lib/fileapex/bin/${launcher.name}" "${'$'}@"
            """.trimIndent() + "\n"
        )
        Files.setPosixFilePermissions(run.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        listOf(run, payload.resolve("bin/${launcher.name}")).forEach { entry ->
            check(PosixFilePermission.OTHERS_EXECUTE in Files.getPosixFilePermissions(entry.toPath())) {
                "${entry.name} is not executable by other users, so the AppImage fails for any uid but the builder's"
            }
        }

        val arch = linuxRpmArch()
        val out = work.resolve("FileApex-v$fileapexVersionName-$arch.AppImage")
        val zsync = work.resolve("${out.name}.zsync")
        val updateInfo = "gh-releases-zsync|byhowiecreations|FileApex|latest|FileApex-v*-$arch.AppImage.zsync"
        val process = ProcessBuilder(
            "appimagetool",
            "-u", updateInfo,
            appDir.absolutePath,
            out.name
        )
            .directory(work)
            .redirectErrorStream(true)
            .also {
                it.environment()["ARCH"] = arch
                it.environment()["VERSION"] = fileapexVersionName
            }
            .start()
        process.inputStream.bufferedReader().forEachLine { logger.lifecycle(it) }
        val code = process.waitFor()
        check(code == 0 && out.isFile) { "appimagetool exited $code" }
        check(zsync.isFile && zsync.length() > 0L) {
            "appimagetool did not produce ${zsync.name}; install zsync (zsyncmake on PATH)"
        }
        val zsyncHeader = zsync.inputStream().bufferedReader(Charsets.ISO_8859_1).use { reader ->
            buildList {
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    add(line)
                }
            }
        }
        check(zsyncHeader.any { it == "URL: ${out.name}" }) {
            "Expected relative URL: ${out.name} in ${zsync.name}, header was: $zsyncHeader"
        }
        logger.lifecycle("Built ${out.absolutePath} (${out.length()} bytes) and ${zsync.name} (${zsync.length()} bytes)")
    }
}

/** Library names a distro JDK links to the system; a package that needs any of them will not install on other distros. */
private val linuxDistroOnlyLibs = listOf("libjpeg", "libgif", "liblcms", "libharfbuzz")

/** Stops the Linux build before jlink if Gradle is running on a JDK that links the system image libraries. */
tasks.register("verifyLinuxBuildJdk") {
    group = "verification"
    description = "Fail if the JDK used for the Linux packages links system libjpeg (use scripts/build_linux.sh)"
    onlyIf { isLinuxHost() }
    doLast {
        val jpeg = File(System.getProperty("java.home"), "lib/libjavajpeg.so")
        if (jpeg.isFile) {
            val p = ProcessBuilder("ldd", jpeg.absolutePath).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            check(!out.contains("libjpeg.so")) {
                "This JDK (${System.getProperty("java.home")}) links system image libraries, so the .deb/.rpm would " +
                    "depend on packages that only exist on this distro. Build with scripts/build_linux.sh " +
                    "(Temurin 21) or set FILEAPEX_JDK to a self-contained JDK 21."
            }
        }
    }
}

if (isLinuxHost()) {
    tasks.matching { it.name == "createReleaseDistributable" || it.name == "createDistributable" }
        .configureEach { dependsOn("verifyLinuxBuildJdk") }
}

/**
 * The Compose plugin empties its own jpackage resource directory on every run, so its package tasks cannot carry our
 * launcher file. These tasks run jpackage on the app image the plugin already builds, with our directory as the
 * resource directory: jpackage then writes the launcher from `linux/FileApex.desktop`, which names `StartupWMClass`
 * so the dock matches the window to the app and shows its icon.
 */
fun registerLinuxPackage(name: String, type: String) {
    tasks.register(name) {
        group = "distribution"
        description = "Build the $type from the app image with FileApex's own launcher file"
        dependsOn("createReleaseDistributable")
        onlyIf { isLinuxHost() }
        doLast {
            val resources = layout.buildDirectory.dir("linux-launcher-resources").get().asFile
            resources.deleteRecursively()
            resources.mkdirs()
            val appImage = layout.buildDirectory.dir("compose/binaries/main-release/app/FileApex").get().asFile
            check(appImage.isDirectory) { "The app image is missing: $appImage" }
            // jpackage 27 overwrites lib/FileApex.png with its 32x32 Duke icon and ignores --icon and the resource directory,
            // so the launcher names a copy of the icon that lives with the app files, which it copies untouched.
            project.file("icons/FileApex-1024.png").copyTo(appImage.resolve("lib/app/FileApex.png"), overwrite = true)
            // jpackage fills DESKTOP_MIMES with an empty MimeType line, and a second one makes the launcher invalid.
            resources.resolve("FileApex.desktop").writeText(
                linuxLauncher.readText()
                    .replace("APPLICATION_ICON", "/opt/fileapex/lib/app/FileApex.png")
                    .replace("DESKTOP_MIMES\n", "")
            )
            if (type == "deb") project.file("linux/control").copyTo(resources.resolve("control"), overwrite = true)
            val dest = layout.buildDirectory.dir("compose/binaries/main-release/$type").get().asFile
            dest.mkdirs()
            dest.listFiles().orEmpty().filter { it.extension == type }.forEach { it.delete() }
            val command = listOf(
                File(runtimeJdkHome, "bin/jpackage").absolutePath,
                "--type", type,
                "--app-image", appImage.absolutePath,
                "--resource-dir", resources.absolutePath,
                "--dest", dest.absolutePath,
                "--name", "FileApex",
                "--description", linuxSummary,
                "--about-url", "https://getfileapex.com",
                "--license-file", rootProject.file("LICENSE").absolutePath,
                "--vendor", "ByHowieCreations",
                "--app-version", "1.0.$fileapexVersionCode",
                "--linux-package-name", "fileapex",
                "--linux-shortcut",
                "--linux-app-category", "Utility",
                "--linux-menu-group", "Utility"
            ) + if (type == "rpm") listOf("--linux-rpm-license-type", "MIT") else listOf("--linux-deb-maintainer", "ByHowieCreations")
            val process = ProcessBuilder(command).directory(layout.buildDirectory.get().asFile).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "jpackage for the $type failed: $output" }
            check(dest.listFiles().orEmpty().any { it.extension == type }) { "jpackage made no .$type in $dest" }
        }
    }
}
registerLinuxPackage("packageLinuxDeb", "deb")
registerLinuxPackage("packageLinuxRpm", "rpm")

/** -PlinuxParts=deb,rpm,appimage picks what shipLinuxPackages builds and moves; all three when it is not given. */
val linuxParts: Set<String> = (findProperty("linuxParts") as String?)
    ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()?.takeIf { it.isNotEmpty() }
    ?: setOf("deb", "rpm", "appimage")

tasks.register("shipLinuxPackages") {
    group = "distribution"
    description = "Build release .deb, .rpm and AppImage (or the -PlinuxParts chosen) and move them to current/ (Linux host only)"
    require(linuxParts.all { it in setOf("deb", "rpm", "appimage") }) { "linuxParts takes deb, rpm and appimage: $linuxParts" }
    dependsOn(listOfNotNull("packageLinuxDeb".takeIf { "deb" in linuxParts }, "packageLinuxRpm".takeIf { "rpm" in linuxParts }, "packageLinuxAppImage".takeIf { "appimage" in linuxParts }))
    onlyIf { isLinuxHost() }

    doLast {
        val debDir = layout.buildDirectory.dir("compose/binaries/main-release/deb").get().asFile
        if ("deb" in linuxParts) debDir.listFiles().orEmpty().filter { it.extension == "deb" }.maxByOrNull { it.lastModified() }?.let { deb ->
            val p = ProcessBuilder("dpkg-deb", "-f", deb.absolutePath, "Depends").redirectErrorStream(true).start()
            val depends = p.inputStream.bufferedReader().readText()
            p.waitFor()
            val bad = linuxDistroOnlyLibs.filter { depends.contains(it) }
            check(bad.isEmpty()) { "${deb.name} depends on ${bad.joinToString()}; it will not install on every distro. Depends: $depends" }
        }
        val dest = currentBuildsDest().also { it.mkdirs() }
        val packages = layout.buildDirectory.dir("compose/binaries/main-release").get().asFile
        fun newest(ext: String): File = packages.resolve(ext).listFiles().orEmpty()
            .filter { it.isFile && it.extension == ext }
            .maxByOrNull { it.lastModified() }
            ?: error("No .$ext found in ${packages.resolve(ext)}")
        if ("deb" in linuxParts) moveToCurrent(dest, newest("deb"), "FileApex-v$fileapexVersionName-${linuxDebArch()}.deb", logger)
        if ("rpm" in linuxParts) moveToCurrent(dest, newest("rpm"), "FileApex-v$fileapexVersionName-${linuxRpmArch()}.rpm", logger)
        if ("appimage" in linuxParts) {
            val appImage = layout.buildDirectory.dir("linux-appimage").get().asFile
                .resolve("FileApex-v$fileapexVersionName-${linuxRpmArch()}.AppImage")
            moveToCurrent(dest, appImage, appImage.name, logger)
            val zsync = layout.buildDirectory.dir("linux-appimage").get().asFile
                .resolve("FileApex-v$fileapexVersionName-${linuxRpmArch()}.AppImage.zsync")
            moveToCurrent(dest, zsync, zsync.name, logger)
        }
    }
}

tasks.register("prepareWindowsCliLauncher") {
    group = "distribution"
    description =
        "Copy FileApex.exe → fileapex.exe and set PE subsystem to CONSOLE so CLI/TUI own a real console"
    dependsOn("createReleaseDistributable")
    onlyIf { isWindowsHost() }

    doLast {
        val appRoot = layout.buildDirectory.dir("compose/binaries/main-release/app/FileApex").get().asFile
        val guiExe = File(appRoot, "FileApex.exe")
        val installedStub = File(System.getProperty("user.home"), "AppData/Local/Programs/FileApex/FileApex.exe")
        val stubSource = when {
            guiExe.isFile -> guiExe
            installedStub.isFile -> {
                logger.warn("App image missing FileApex.exe, using installed launcher stub")
                installedStub
            }
            else -> error(
                "Missing GUI launcher at ${guiExe.absolutePath} and no installed stub at ${installedStub.absolutePath}"
            )
        }

        if (!guiExe.isFile) {
            stubSource.copyTo(guiExe, overwrite = true)
            check(guiExe.isFile) { "Failed to materialize FileApex.exe into app image" }
        }

        // Console launcher must sit beside FileApex.exe so jpackage finds ../app/*.cfg.
        // Cannot use fileapex.exe in the same folder, Windows is case-insensitive.
        val cliExe = File(appRoot, "FileApexCli.exe")
        guiExe.copyTo(cliExe, overwrite = true)
        setWindowsPeSubsystemConsole(cliExe)

        // jpackage resolves cfg from the exe basename: FileApexCli.exe → FileApexCli.cfg
        val cfg = File(appRoot, "app/FileApex.cfg")
        val cliCfg = File(appRoot, "app/FileApexCli.cfg")
        check(cfg.isFile) { "Missing ${cfg.absolutePath}" }
        cfg.copyTo(cliCfg, overwrite = true)

        val binDir = File(appRoot, "bin")
        binDir.mkdirs()
        rootProject.file("windows/bin/fileapex.cmd").copyTo(File(binDir, "fileapex.cmd"), overwrite = true)
        rootProject.file("windows/bin/fileapex").copyTo(File(binDir, "fileapex"), overwrite = true)
        File(binDir, "fileapex.exe").delete()

        val bytes = cliExe.readBytes()
        val pe = leInt32(bytes, 0x3C)
        val subsystem = leUInt16(bytes, pe + 0x5C)
        check(subsystem == 3) { "FileApexCli.exe subsystem=$subsystem (expected 3=CONSOLE)" }
        logger.lifecycle("Windows CLI launcher ready: ${cliExe.absolutePath} (CONSOLE subsystem)")
    }
}

/** PE optional-header Subsystem: 2=WINDOWS GUI, 3=CONSOLE. */
fun setWindowsPeSubsystemConsole(exe: File) {
    val bytes = exe.readBytes()
    val pe = leInt32(bytes, 0x3C)
    val subsystemOffset = pe + 0x5C
    require(subsystemOffset + 1 < bytes.size) { "Invalid PE: subsystem offset out of range" }
    bytes[subsystemOffset] = 3
    bytes[subsystemOffset + 1] = 0
    exe.writeBytes(bytes)
}

fun leInt32(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}

fun leUInt16(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}

tasks.register("packageInnoExe") {
    group = "distribution"
    description = "Compile Inno Setup EXE installer using ISCC"
    dependsOn("createReleaseDistributable", "prepareWindowsCliLauncher", "buildNativeHost")
    onlyIf { isWindowsHost() }

    doLast {
        val userHome = System.getProperty("user.home")
        val isccExe = File(userHome, "AppData/Local/Programs/Inno Setup 6/ISCC.exe")
        val issFile = rootProject.file("windows/FileApex.iss")
        check(isccExe.exists()) { "ISCC.exe not found at ${isccExe.absolutePath}" }
        check(issFile.exists()) { "FileApex.iss not found at ${issFile.absolutePath}" }

        val tsnetDll = rootProject.layout.projectDirectory.file("windows/build/Tsnet/FileApexTsnet.exe").asFile
        check(tsnetDll.isFile) { "FileApexTsnet.exe missing, the Windows Tailscale node cannot start" }
        val appRoot = layout.buildDirectory.dir("compose/binaries/main-release/app/FileApex").get().asFile
        check(appRoot.isDirectory) { "Windows app image missing at ${appRoot.absolutePath}" }
        Files.copy(
            tsnetDll.toPath(),
            appRoot.resolve("FileApexTsnet.exe").toPath(),
            StandardCopyOption.REPLACE_EXISTING
        )
        val host = hostHelperOutput()
        check(host.isFile) { "fileapex-host.exe missing, the browser extension cannot find the app" }
        Files.copy(host.toPath(), appRoot.resolve(host.name).toPath(), StandardCopyOption.REPLACE_EXISTING)
        logger.lifecycle("Embedded tsnet helper and fileapex-host beside FileApex.exe")

        // ISCC is a 32-bit process: on a many-core PC the default thread count exhausts its address space.
        val threadCount = providers.gradleProperty("fileapex.inno.threads").orNull?.toIntOrNull()?.coerceAtLeast(1)
            ?: innoSetupThreadCount()
        logger.lifecycle(
            "Inno Setup: ${Runtime.getRuntime().availableProcessors()} logical CPUs → " +
                "LZMANumBlockThreads=$threadCount, CompressionThreads=$threadCount (cap $innoThreadCap)"
        )

        exec {
            commandLine(
                isccExe.absolutePath,
                "/DAppVersion=$fileapexVersionName",
                "/DLZMANumBlockThreads=$threadCount",
                "/DCompressionThreads=$threadCount",
                issFile.absolutePath
            )
        }

        // Keep main-release/app so createReleaseDistributable stays honest for CLI launcher
        // stamping on the next ship. Only prune the debug app-image.
        val debugApp = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
        if (debugApp.exists()) {
            debugApp.deleteRecursively()
            logger.lifecycle("Pruned app-image staging dir ${debugApp.absolutePath}")
        }

        val dest = currentBuildsDest()
        dest.mkdirs()
        dest.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("exe", ignoreCase = true) && it.name != "FileApex-v$fileapexVersionName.exe" }
            .forEach {
                it.delete()
                logger.lifecycle("Pruned older installer: ${it.name}")
            }
        shipExeToCurrent(dest, fileapexVersionName, logger, release = true)
    }
}

tasks.register("verifyDesktopPackagingTasks") {
    group = "verification"
    description = "Confirm Compose Desktop packaging tasks are registered for this host OS"
    doLast {
        val requiredTasks = buildList {
            add("packageDistributionForCurrentOS")
            if (isMacHost()) {
                add("createDistributable")
                add("packageDmg")
                add("packageReleaseDmg")
            }
            if (isWindowsHost()) {
                add("createReleaseDistributable")
                add("packageInnoExe")
            }
        }
        requiredTasks.forEach { taskName ->
            check(tasks.findByName(taskName) != null) { "Missing desktop packaging task: $taskName" }
        }
        logger.lifecycle(
            "Desktop packaging tasks registered (host=${System.getProperty("os.name")}). " +
                when {
                    isMacHost() -> "Mac: APK + DMG (Android/desktop ship via copyAllBuilds on macOS)."
                    isWindowsHost() -> "Windows: Inno EXE only (copyAllBuilds / copyWindowsBuilds)."
                    else -> "No native installer format registered for this host."
                }
        )
    }
}

fun escapeJsonString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

/**
 * Writes `composeApp/google-services.json` before the Google Services plugin runs.
 * Prefers `json/google-services.json` when present; otherwise generates from ~/.gradle/gradle.properties.
 * The output file is gitignored, never commit real credentials.
 */
val generateGoogleServicesJson = tasks.register("generateGoogleServicesJson") {
    group = "build setup"
    description = "Copy or generate composeApp/google-services.json from local config"
    val projectId = providers.gradleProperty("fileapex.firebase.project.id").orElse("")
    val apiKey = providers.gradleProperty("fileapex.firebase.api.key").orElse("")
    val applicationId = providers.gradleProperty("fileapex.firebase.application.id").orElse("")
    inputs.property("projectId", projectId)
    inputs.property("apiKey", apiKey)
    inputs.property("applicationId", applicationId)
    val sourceFile = rootProject.layout.projectDirectory.file("json/google-services.json")
    inputs.file(sourceFile).optional()
    val outFile = layout.projectDirectory.file("google-services.json")
    outputs.file(outFile)
    doLast {
        val source = sourceFile.asFile
        if (source.isFile) {
            source.copyTo(outFile.asFile, overwrite = true)
            logger.lifecycle("Copied google-services.json from ${source.absolutePath}")
            return@doLast
        }
        val appId = applicationId.get().trim()
        val pid = projectId.get().trim()
        val key = apiKey.get().trim()
        require(pid.isNotEmpty() && key.isNotEmpty() && appId.isNotEmpty()) {
            "Set fileapex.firebase.project.id, fileapex.firebase.api.key, and " +
                "fileapex.firebase.application.id in ~/.gradle/gradle.properties, or add json/google-services.json"
        }
        val projectNumber = appId.split(":").getOrNull(1)
            ?: error(
                "Invalid fileapex.firebase.application.id, expected format " +
                    "1:<project_number>:android:<app_hash>"
            )
        outFile.asFile.writeText(
            """
            |{
            |  "project_info": {
            |    "project_number": "$projectNumber",
            |    "project_id": "${escapeJsonString(pid)}",
            |    "storage_bucket": "${escapeJsonString(pid)}.firebasestorage.app"
            |  },
            |  "client": [
            |    {
            |      "client_info": {
            |        "mobilesdk_app_id": "${escapeJsonString(appId)}",
            |        "android_client_info": {
            |          "package_name": "com.fileapex"
            |        }
            |      },
            |      "oauth_client": [],
            |      "api_key": [
            |        {
            |          "current_key": "${escapeJsonString(key)}"
            |        }
            |      ],
            |      "services": {
            |        "appinvite_service": {
            |          "other_platform_oauth_client": []
            |        }
            |      }
            |    }
            |  ],
            |  "configuration_version": "1"
            |}
            """.trimMargin()
        )
    }
}

if (fileapexFdroid) {
    tasks.matching { it.name.matches(Regex("pre(Github|Play)(Debug|Release)Build")) }.configureEach {
        doFirst {
            throw GradleException(
                "fileapex.fdroid is set, so :shared was configured without Firebase. " +
                    "Build GitHub and Play variants in a separate Gradle run."
            )
        }
    }
} else {
    tasks.matching { it.name == "preBuild" }.configureEach {
        dependsOn(generateGoogleServicesJson)
        dependsOn(
            ":shared:verifyGoogleOAuthProjectAlignment",
            ":shared:verifyFirebaseAndroidOAuthSetup",
        )
    }

    tasks.matching { it.name.startsWith("process") && it.name.endsWith("GoogleServices") }.configureEach {
        dependsOn(generateGoogleServicesJson)
    }
}

/**
 * Silicon (arm64) .app only, no DMG, no Android. Use while iterating Mac launch fixes.
 */
tasks.register("packageSiliconApp") {
    group = "distribution"
    description = "Package Silicon arm64 FileApex.app into current/ (no DMG, no Android)"
    onlyIf { isMacHost() }
    dependsOn("buildMacTrayBridge")
    doLast {
        val arm64Jdk = File(System.getProperty("user.home"), ".jdks/jdk-$toolchainJdk/Contents/Home")
        check(arm64Jdk.isDirectory) { "arm64 JDK not found at ${arm64Jdk.absolutePath}" }

        val stagingAppDir = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
        val stagingRuntime = layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile
        if (stagingAppDir.exists()) stagingAppDir.deleteRecursively()
        if (stagingRuntime.exists()) stagingRuntime.deleteRecursively()

        val cmd = "source signing.local.env && unset JAVA_HOME && export JAVA_HOME='${arm64Jdk.absolutePath}' &&" +
            " ./gradlew --no-daemon createDistributable embedMacExtensions" +
            " -x assembleRelease -x packageDmg -x packageReleaseDmg" +
            " -x packageSiliconDmg -x packageIntelDmg" +
            " -x verifyReleaseApkSigned -x verifyReleaseSigning" +
            " -x shipFirefoxExtension -x copyAllBuilds -x copyAllBuildsFinalize"
        val exit = runPackagingSubprocess("package-silicon-app-subprocess.log", cmd)
        check(exit == 0) { "Silicon .app packaging failed with exit code $exit" }

        val stagingApp = stagingAppDir.resolve("FileApex.app")
        check(stagingApp.isDirectory) {
            "Silicon .app missing at ${stagingApp.absolutePath}"
        }
        if (!stagingApp.resolve(
                "Contents/PlugIns/FileApexShareExtension.appex/Contents/Resources/en.xml"
            ).isFile
        ) {
            embedMacExtensionsIn(stagingApp)
        }
        embedMacTrayBridgeIn(stagingApp)
        embedMacTsnetIn(stagingApp)
        patchAppInfoPlistVersions(stagingApp, fileapexVersionName, fileapexVersionCode)
        finalizeMacAppSignature(stagingApp)
        signWithDeveloperId(stagingApp)

        val dest = currentBuildsDest()
        moveToCurrent(dest, stagingApp, logger = logger)
        requireMacShareCatalogs(dest.resolve("FileApex.app"))
        requireMacShareEntitlements(dest.resolve("FileApex.app"))
        val shippedVerify = ProcessBuilder(
            "/usr/bin/codesign", "--verify", "--verbose=2",
            dest.resolve("FileApex.app").absolutePath
        ).redirectErrorStream(true).start()
        val shippedOut = shippedVerify.inputStream.bufferedReader().readText()
        check(shippedVerify.waitFor() == 0) {
            "Shipped current/FileApex.app signature invalid:\n$shippedOut"
        }
        logger.lifecycle("Shipped current/FileApex.app only (no DMG/Android)")
    }
}

/**
 * Silicon (arm64) DMG and FileApex.app only. Does not build the Intel DMG or Android artifacts.
 * Spawns a fresh Gradle subprocess with JAVA_HOME set to the arm64 JDK so the Compose plugin
 * bundles the correct JRE regardless of what the parent daemon has cached.
 */
tasks.register("packageSiliconDmg") {
    group = "distribution"
    description = "Package Silicon arm64 FileApex.app and DMG into current/ (no Intel, no Android)"
    onlyIf { isMacHost() }
    dependsOn("buildMacTrayBridge")
    doLast {
        val arm64Jdk = File(System.getProperty("user.home"), ".jdks/jdk-$toolchainJdk/Contents/Home")
        check(arm64Jdk.isDirectory) { "arm64 JDK not found at ${arm64Jdk.absolutePath}" }

        // Clear any stale x86_64 runtime that a cached checkRuntime task may have restored.
        val stagingAppDir = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
        val stagingRuntime = layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile
        if (stagingAppDir.exists()) stagingAppDir.deleteRecursively()
        if (stagingRuntime.exists()) stagingRuntime.deleteRecursively()

        val cmd = "source signing.local.env && unset JAVA_HOME && export JAVA_HOME='${arm64Jdk.absolutePath}' &&" +
            " ./gradlew --no-daemon packageDmg fixDmgVolumeIcon embedMacExtensions" +
            " -x assembleRelease -x verifyReleaseApkSigned -x verifyReleaseSigning" +
            " -x shipFirefoxExtension -x copyAllBuildsFinalize"
        val exit = runPackagingSubprocess("package-silicon-subprocess.log", cmd)
        check(exit == 0) { "Silicon DMG packaging failed with exit code $exit" }

        val stagingApp = stagingAppDir.resolve("FileApex.app")
        check(stagingApp.isDirectory) {
            "Silicon .app missing at ${stagingApp.absolutePath}"
        }
        val shareXml = stagingApp.resolve(
            "Contents/PlugIns/FileApexShareExtension.appex/Contents/Resources/en.xml"
        )
        if (!shareXml.isFile) {
            logger.lifecycle("Share PlugIns missing after packageDmg; embedding into staging .app")
            embedMacExtensionsIn(stagingApp)
            val dmgCmd = "source signing.local.env && unset JAVA_HOME && export JAVA_HOME='${arm64Jdk.absolutePath}' &&" +
                " ./gradlew --no-daemon packageDmg fixDmgVolumeIcon" +
                " -x createDistributable -x embedMacExtensions" +
                " -x assembleRelease -x verifyReleaseApkSigned -x verifyReleaseSigning" +
                " -x shipFirefoxExtension -x copyAllBuildsFinalize"
            val dmgExit = runPackagingSubprocess("package-silicon-repack-subprocess.log", dmgCmd)
            check(dmgExit == 0) { "Silicon DMG re-pack after embed failed with exit code $dmgExit" }
        }
        requireMacShareCatalogs(stagingApp)
        val stagingVerify = ProcessBuilder(
            "/usr/bin/codesign", "--verify", "--verbose=2", stagingApp.absolutePath
        ).redirectErrorStream(true).start()
        val stagingOut = stagingVerify.inputStream.bufferedReader().readText()
        if (stagingVerify.waitFor() != 0) {
            logger.lifecycle("Staging .app signature invalid after packageDmg; re-signing")
            logger.lifecycle(stagingOut)
            patchAppInfoPlistVersions(stagingApp, fileapexVersionName, fileapexVersionCode)
            finalizeMacAppSignature(stagingApp)
            val dmgCmd = "source signing.local.env && unset JAVA_HOME && export JAVA_HOME='${arm64Jdk.absolutePath}' &&" +
                " ./gradlew --no-daemon packageDmg fixDmgVolumeIcon" +
                " -x createDistributable -x embedMacExtensions" +
                " -x assembleRelease -x verifyReleaseApkSigned -x verifyReleaseSigning" +
                " -x shipFirefoxExtension -x copyAllBuildsFinalize"
            val dmgExit = runPackagingSubprocess("package-silicon-resign-dmg.log", dmgCmd)
            check(dmgExit == 0) { "Silicon DMG re-pack after re-sign failed with exit code $dmgExit" }
            finalizeMacAppSignature(stagingApp)
        }

        // Fresh dylib, buildMacTrayBridge may have run after createDistributable cached the .app.
        embedMacTrayBridgeIn(stagingApp)
        embedMacTsnetIn(stagingApp)
        patchAppInfoPlistVersions(stagingApp, fileapexVersionName, fileapexVersionCode)
        finalizeMacAppSignature(stagingApp)
        signWithDeveloperId(stagingApp)

        // Ship DMG first (embeds staging .app), then move .app out of build/ into current/.
        val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile
        val siliconDmg = dmgDir.listFiles().orEmpty()
            .firstOrNull { it.isFile && it.extension.equals("dmg", ignoreCase = true) }
        val dest = currentBuildsDest()
        if (siliconDmg != null) {
            replaceAppInDmg(siliconDmg, stagingApp)
            signWithDeveloperId(siliconDmg)
            verifyDmgSignature(siliconDmg)
            moveToCurrent(dest, siliconDmg, destName = "FileApex-v$fileapexVersionName-Silicon.dmg", logger = logger)
        }
        moveToCurrent(dest, stagingApp, logger = logger)
        requireMacShareCatalogs(dest.resolve("FileApex.app"))
        requireMacShareEntitlements(dest.resolve("FileApex.app"))
        val shippedVerify = ProcessBuilder(
            "/usr/bin/codesign", "--verify", "--verbose=2",
            dest.resolve("FileApex.app").absolutePath
        ).redirectErrorStream(true).start()
        val shippedOut = shippedVerify.inputStream.bufferedReader().readText()
        check(shippedVerify.waitFor() == 0) {
            "Shipped current/FileApex.app signature invalid:\n$shippedOut"
        }
    }
}

/**
 * Intel (x86_64) DMG only. Spawns a fresh Gradle subprocess under Rosetta with JAVA_HOME set to
 * the x64 JDK. When a Silicon package is in the same build, this runs after it so the two
 * builds never share a runtime staging dir.
 */
tasks.register("packageIntelDmg") {
    group = "distribution"
    description = "Package Intel x86_64 DMG into current/ (no Silicon app, no Android)"
    onlyIf { isMacHost() }
    doLast {
        val x64Jdk = File(System.getProperty("user.home"), ".jdks/jdk-21-x64/Contents/Home")
        check(x64Jdk.isDirectory) { "x86_64 JDK not found at ${x64Jdk.absolutePath}" }

        // Clear any arm64 runtime left by packageSiliconDmg.
        val stagingApp     = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
        val stagingRuntime = layout.buildDirectory.dir("compose/tmp/main/runtime").get().asFile
        if (stagingApp.exists())     stagingApp.deleteRecursively()
        if (stagingRuntime.exists()) stagingRuntime.deleteRecursively()

        val cmd = "source signing.local.env && unset JAVA_HOME && export JAVA_HOME='${x64Jdk.absolutePath}' &&" +
            " ./gradlew --no-daemon packageDmg fixDmgVolumeIcon embedMacExtensions" +
            " -x assembleRelease -x verifyReleaseApkSigned -x verifyReleaseSigning" +
            " -x shipFirefoxExtension -x copyAllBuildsFinalize"
        val exit = runPackagingSubprocess(
            "package-intel-subprocess.log",
            cmd,
            extraPrefix = listOf("arch", "-x86_64")
        )
        check(exit == 0) { "Intel DMG packaging failed with exit code $exit" }

        val dmgDir = layout.buildDirectory.dir("compose/binaries/main/dmg").get().asFile
        val x64Dmg = dmgDir.listFiles().orEmpty()
            .firstOrNull { it.isFile && it.extension.equals("dmg", ignoreCase = true) }
        if (x64Dmg != null) {
            val intelApp = stagingApp.resolve("FileApex.app")
            check(intelApp.isDirectory) { "Intel .app missing at ${intelApp.absolutePath}" }
            finalizeMacAppSignature(intelApp)
            signWithDeveloperId(intelApp)
            replaceAppInDmg(x64Dmg, intelApp)
            signWithDeveloperId(x64Dmg)
            verifyDmgSignature(x64Dmg)
            moveToCurrent(
                currentBuildsDest(), x64Dmg,
                destName = "FileApex-v$fileapexVersionName-Intel.dmg",
                logger = logger
            )
        }
        pruneMacComposeStaging("after Intel DMG ship")
    }
}

tasks.register("packageBothDmg") {
    group = "distribution"
    description = "Silicon FileApex.app + DMG, then the Intel DMG, into current/"
    onlyIf { isMacHost() }
    dependsOn("packageSiliconDmg")
    finalizedBy("packageIntelDmg")
}

/**
 * Package browser-extension/ as FileApex-v{version}.xpi and move to current/.
 * Invoked only by [copyCompleteBuilds] / [copyAllBuildsFinalize], or when run directly:
 *   ./gradlew shipFirefoxExtension
 */
tasks.register("shipFirefoxExtension") {
    group = "distribution"
    description = "Package Firefox extension XPI into current/ (standalone or copyCompleteBuilds only)"
    doLast {
        val xpi = layout.buildDirectory.file("firefox-extension/FileApex-v$fileapexVersionName.xpi").get().asFile
        packageFirefoxExtensionXpi(xpi)
        val dest = currentBuildsDest()
        dest.mkdirs()
        moveToCurrent(
            dest = dest,
            source = xpi,
            destName = "FileApex-v$fileapexVersionName.xpi",
            logger = logger
        )
    }
}

tasks.register("copyAllBuilds") {
    group = "distribution"
    description =
        "Mac: GitHub APK, Play APK, Play AAB, Silicon app+DMG, Intel DMG. Windows: installer EXE. No Firefox XPI."
    if (isMacHost()) {
        dependsOn("shipAndroidBuilds", "packageBothDmg", ":verifyGitExecutableScripts")
    } else if (isWindowsHost()) {
        dependsOn("copyWindowsBuilds", ":verifyGitExecutableScripts")
    } else {
        dependsOn("shipAndroidBuilds")
    }
}

/**
 * Full ship: [copyAllBuilds] plus Firefox XPI. Use only when you want every artifact.
 * For XPI alone: ./gradlew shipFirefoxExtension
 */
tasks.register("copyCompleteBuilds") {
    group = "distribution"
    description = "copyAllBuilds plus the Firefox XPI"
    dependsOn("copyAllBuilds")
    finalizedBy("copyAllBuildsFinalize")
}

/** Ships Firefox XPI, wired to [copyCompleteBuilds] only, not Mac/Android/Windows partial builds. */
tasks.register("copyAllBuildsFinalize") {
    group = "distribution"
    description = "Ship Firefox XPI (copyCompleteBuilds only)"
    dependsOn("shipFirefoxExtension")
    onlyIf {
        val requested = gradle.startParameter.taskNames
        requested.any { it.endsWith("copyCompleteBuilds") }
    }
    if (isMacHost()) {
        mustRunAfter("packageIntelDmg")
    }
}

// Order only. packageSiliconDmg does not build the Intel DMG.
tasks.matching { it.name == "packageIntelDmg" }.configureEach {
    mustRunAfter("packageSiliconDmg")
}

