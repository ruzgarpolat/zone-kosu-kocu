plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zonekocu.phone"
    compileSdk = 36

    defaultConfig {
        // Saatle aynı paket adı ve imza: Wear OS veri katmanı sadece böyle eşleştirir
        applicationId = "com.zonekocu.app"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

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
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
