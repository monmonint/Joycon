import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Clé de signature permanente : keystore/joycon-release.jks + keystore/keystore.properties
// (ou variables d'environnement JOYCON_STORE_PASSWORD / JOYCON_KEY_PASSWORD en CI).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val storePw: String? = System.getenv("JOYCON_STORE_PASSWORD") ?: keystoreProps.getProperty("storePassword")
val keyPw: String? = System.getenv("JOYCON_KEY_PASSWORD") ?: keystoreProps.getProperty("keyPassword") ?: storePw
val ksFile = rootProject.file("keystore/joycon-release.jks")

android {
    namespace = "fr.joycon"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.joycon"
        minSdk = 28
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
    }

    signingConfigs {
        create("release") {
            if (ksFile.exists() && storePw != null) {
                storeFile = ksFile
                storePassword = storePw
                keyAlias = keystoreProps.getProperty("keyAlias") ?: "joycon"
                keyPassword = keyPw
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // même clé que la release pour pouvoir passer de l'une à l'autre sans désinstaller
            if (ksFile.exists() && storePw != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    testImplementation("junit:junit:4.13.2")
}
