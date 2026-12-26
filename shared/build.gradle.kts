plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

kotlin {
    jvmToolchain(21)

    android {
        namespace = "dn8245v.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 26
    }
    jvm("desktop")

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.material3)
            api(libs.compose.ui)
            implementation(libs.compose.icons)
            api(libs.coroutines.core)
        }
        // Android and desktop both run on the JVM, so the router client and the screens live here.
        val sharedJvmMain by creating {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.okhttp) }
        }
        androidMain.get().dependsOn(sharedJvmMain)
        val desktopMain by getting {
            dependsOn(sharedJvmMain)
            dependencies { implementation(libs.jna.platform) }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
