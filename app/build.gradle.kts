plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// One fixed signing key, so a new build can install over the old one without wiping data.
// Both variables unset: Gradle's per-machine debug key is used, as before.
val keystoreFile: String? = System.getenv("RECALL_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val keystorePassword: String? = System.getenv("RECALL_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.recall.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.recall.app"
        minSdk = 33
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (keystoreFile != null && keystorePassword != null) {
            getByName("debug") {
                storeFile = file(keystoreFile)
                storeType = "PKCS12"
                storePassword = keystorePassword
                keyAlias = "recall"
                keyPassword = keystorePassword // PKCS12 uses one password for both
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

base {
    archivesName.set("recall")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.work:work-runtime-ktx:2.9.1")

    testImplementation("junit:junit:4.13.2")
    // Android's unit-test jar only stubs org.json; the backup tests need the real one.
    testImplementation("org.json:json:20240303")
    // A real SQLite, to run the migration statements.
    testImplementation("org.xerial:sqlite-jdbc:3.45.3.0")
}
