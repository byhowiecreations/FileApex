plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.composeMultiplatform)
}

kotlin {
    // iOS 15 is the floor (App Store minimum from April 2027). The simulator target runs on the Mac, the arm64 one on an iPhone.
    iosSimulatorArm64 {
        compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=osVersionMin.ios_simulator_arm64=15.0")
        binaries.framework {
            baseName = "FileApexIos"
            isStatic = true
        }
    }
    iosArm64 {
        compilerOptions.freeCompilerArgs.add("-Xoverride-konan-properties=osVersionMin.ios_arm64=15.0")
        binaries.framework {
            baseName = "FileApexIos"
            isStatic = true
        }
    }

    sourceSets {
        val iosMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                implementation(project(":shared"))
                implementation(project(":composeApp"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
            }
        }
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        getByName("iosArm64Main").dependsOn(iosMain)
    }
}
