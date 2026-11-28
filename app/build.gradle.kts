plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "de.tsi.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.tsi.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }

    // Fester Schlüssel im Repo, damit neue APK-Versionen die alte ohne Deinstallation
    // ersetzen können. Nur für den privaten Gebrauch gedacht (kein Play-Store-Schlüssel).
    signingConfigs {
        create("tsi") {
            storeFile = file("tsi.keystore")
            storePassword = "tsiapp123"
            keyAlias = "tsi"
            keyPassword = "tsiapp123"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("tsi") }
        release {
            // R8 entfernt den ungenutzten Großteil des Anthropic-SDK (Jar ~47 MB); das SDK liefert eigene Regeln mit.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("tsi")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/*LICENSE*", "META-INF/*NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
    testOptions {
        unitTests.all {
            it.testLogging {
                showStandardStreams = true
                events("passed", "failed", "skipped")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
            it.environment("LIVE_TESTS", System.getenv("LIVE_TESTS") ?: "0")
        }
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Offizielles Anthropic-SDK für das KI-News-Radar
    implementation("com.anthropic:anthropic-java:3.14.0")
    // API-Schlüssel per QR-Code: Erzeugen (offline), Scannen (Google Code Scanner, ohne Kamera-Berechtigung), Entsperren
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("androidx.biometric:biometric:1.1.0")
    testImplementation("junit:junit:4.13.2")
    // echte org.json-Implementierung für JVM-Tests (android.jar enthält nur Stubs)
    testImplementation("org.json:json:20240303")
}
