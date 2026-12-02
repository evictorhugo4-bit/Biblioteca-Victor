plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.victor.leeme"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.victor.leeme"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "1.9"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.core:core:1.13.1")
    // Controles en la notificación / pantalla de bloqueo / auriculares
    implementation("androidx.media:media:1.7.0")
    // Lectura de PDF
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Lectura de páginas web
    implementation("org.jsoup:jsoup:1.17.2")
}
