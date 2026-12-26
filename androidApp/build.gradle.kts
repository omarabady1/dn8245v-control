plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dn8245v.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.omarabady.dn8245v"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("app.versionCode").get().toInt()
        versionName = providers.gradleProperty("app.version").get()
    }
    // An update only installs over an app signed with the same key, so releases use a key kept outside the repository.
    val keystore = System.getenv("ROUTER_KEYSTORE")?.takeIf { it.isNotEmpty() }
    if (keystore != null) signingConfigs.create("release") {
        storeFile = file(keystore)
        storePassword = System.getenv("ROUTER_KEYSTORE_PASSWORD")
        keyAlias = "router-control"
        keyPassword = System.getenv("ROUTER_KEYSTORE_PASSWORD")
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared"))
    implementation(libs.activity.compose)
}
