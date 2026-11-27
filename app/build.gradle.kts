plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.jonny.disneyhits"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.jonny.disneyhits"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    signingConfigs {
        create("hitster") {
            // Fester Schlüssel nur für dieses private Hobby-Projekt,
            // damit neue Versionen über alte installiert werden können.
            storeFile = file("hitster.keystore")
            storePassword = "hitster123"
            keyAlias = "hitster"
            keyPassword = "hitster123"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("hitster")
        }
        getByName("debug") {
            signingConfig = signingConfigs.getByName("hitster")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
