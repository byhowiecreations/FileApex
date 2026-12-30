import com.android.build.api.dsl.ApplicationExtension
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.kotlinSerialization)
}

// Android delivers messages only between apps with the same signature, so the watch app takes the phone app's signing.
evaluationDependsOn(":composeApp")
val phoneSigning = project(":composeApp").extensions.getByType<ApplicationExtension>().signingConfigs.findByName("release")

val fileapexVersionName = extra["fileapex.version.name"] as String
val fileapexVersionCode = extra["fileapex.version.code"] as String
/** Play wants a code of its own for every file of one app, and phone and watch are two files. */
val wearVersionCodeOffset = 1_000_000

/** The messages and the battery rules, straight from the shared module, so phone and watch cannot drift apart. */
val linkSources = tasks.register<Sync>("syncWearLinkSources") {
    from(rootProject.file("shared/src/commonMain/kotlin")) {
        include("com/fileapex/wear/link/**", "com/fileapex/platform/BatteryBulletinPolicy.kt")
    }
    into(layout.buildDirectory.dir("generated/wearLink/kotlin"))
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir(linkSources)
}

android {
    namespace = "com.fileapex.watch"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.fileapex"
        minSdk = 30
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = wearVersionCodeOffset + fileapexVersionCode.toInt()
        versionName = fileapexVersionName
        androidResources { localeFilters += listOf("en", "es", "zh-rCN") }
    }

    base { archivesName.set("FileApex-Watch-v$fileapexVersionName") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    signingConfigs {
        if (phoneSigning != null) create("release") { initWith(phoneSigning) }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (phoneSigning != null) signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.input)
    implementation(libs.wear.watchface.complications.data.source.ktx)
    implementation(libs.wear.tiles)
    implementation(libs.androidx.concurrent.futures)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.play.services.wearable) // fdroid:remove
    implementation(libs.kotlinx.coroutines.play.services) // fdroid:remove
    implementation(libs.kotlinx.serialization.json)
    constraints {
        implementation("androidx.fragment:fragment:1.5.7") { because("Google Play services asks for 1.1.0, which breaks activity results") }
    }
    testImplementation(libs.junit)
}

/** Moves the one finished file of [folder] into current/, after [check]. */
fun moveFinished(folder: String, extension: String, name: String, check: (File) -> Unit) {
    val found = layout.buildDirectory.dir(folder).get().asFile.listFiles().orEmpty()
        .filter { it.isFile && it.extension == extension }
    val file = found.singleOrNull() ?: error("Expected one .$extension in $folder, found ${found.map { it.name }}")
    check(file)
    val target = rootProject.layout.projectDirectory.dir("current").asFile.apply { mkdirs() }.resolve(name)
    Files.move(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    logger.lifecycle("Moved ${file.name} -> current/$name")
}

tasks.register("shipWearRelease") {
    group = "distribution"
    description = "Watch app APK into current/, for a test on a watch"
    dependsOn(":composeApp:verifyReleaseSigning", "assembleRelease")
    outputs.upToDateWhen { false }
    doLast {
        moveFinished("outputs/apk/release", "apk", "FileApex-v$fileapexVersionName-watch.apk") {
            check(!it.name.contains("unsigned")) { "The watch APK is unsigned" }
        }
    }
}

tasks.register("shipWearBundle") {
    group = "distribution"
    description = "Watch app bundle for the Wear OS track on Google Play into current/"
    dependsOn(":composeApp:verifyReleaseSigning", "bundleRelease")
    outputs.upToDateWhen { false }
    doLast {
        moveFinished("outputs/bundle/release", "aab", "FileApex-v$fileapexVersionName-watch-release.aab") { bundle ->
            val process = ProcessBuilder("python3", "-I", rootProject.file("scripts/check_play_bundle.py").absolutePath, bundle.absolutePath)
                .redirectErrorStream(true).start()
            process.inputStream.bufferedReader().readText().trim().lines().forEach { logger.lifecycle("play check: $it") }
            check(process.waitFor() == 0) { "The watch bundle is not Play ready, see the play check lines above" }
        }
    }
}
