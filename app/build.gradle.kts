plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zonekocu.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zonekocu.app"
        minSdk = 30 // Wear OS 3+
        targetSdk = 35
        versionCode = 7
        versionName = "0.5"
    }

    // CI aynı anahtarı önbellekte tutar; böylece yeni sürüm eskisinin üzerine kurulur
    val ci = file(System.getenv("SIGNING_KEYSTORE") ?: "none")
    if (ci.exists()) {
        signingConfigs.create("ci") {
            storeFile = ci
            storePassword = "zonekocu"
            keyAlias = "zonekocu"
            keyPassword = "zonekocu"
        }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("ci")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.wear.compose:compose-material:1.4.0")
    implementation("androidx.wear.compose:compose-foundation:1.4.0")
    implementation("androidx.wear:wear:1.3.0")
    implementation("androidx.health:health-services-client:1.1.0-rc02")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    testImplementation("junit:junit:4.13.2")
}
