import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.gatekrishnan.pos"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.gatekrishnan.pos"
        minSdk = 24            // Sunmi V3 Mix runs Android 11+; 24 keeps older Sunmi tablets working
        targetSdk = 34
        versionCode = 65
        versionName = "1.64"
        // The live API (the one the web app uses). For a test server: ./gradlew assembleDebug -PserverUrl=http://10.0.2.2:4000
        val server = (project.findProperty("serverUrl") as String?) ?: "https://financebackend.vetri100x.com"
        buildConfigField("String", "SERVER_URL", "\"$server\"")
        // The web app (finance-frontend): the menu pages without a POS screen open it inside the app. Test: -PwebUrl=http://10.0.2.2:5199
        val web = (project.findProperty("webUrl") as String?) ?: "https://finance.vetri100x.com"
        buildConfigField("String", "WEB_URL", "\"$web\"")
    }
    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug { manifestPlaceholders["cleartext"] = "true" }          // test servers over http
        release {
            isMinifyEnabled = false          // keeps Sunmi's printer service classes untouched
            isDebuggable = false
            manifestPlaceholders["cleartext"] = "false"                // the live server is https only
            // Signed only when keystore.properties exists (kept out of the shared source); otherwise an unsigned APK is built.
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Sunmi's official printer SDK (InnerPrinterManager / SunmiPrinterService).
    implementation("com.sunmi:printerlibrary:1.0.24")
}
