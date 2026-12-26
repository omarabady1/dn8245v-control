import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.coroutines.swing)
}

compose.desktop {
    application {
        mainClass = "dn8245v.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Router Control"
            packageVersion = providers.gradleProperty("app.version").get()
            description = "Control for the Huawei DN8245V-56 router"
            vendor = "Omar"
            // jdk.httpserver serves the router's own pages, jdk.crypto.ec is for its HTTPS.
            modules("jdk.httpserver", "jdk.crypto.ec", "jdk.unsupported")
            windows {
                iconFile.set(project.file("icons/icon.ico"))
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "5b0c3f0e-7f0e-4a53-9d5e-2c7f6d1a8245"
            }
        }
    }
}
