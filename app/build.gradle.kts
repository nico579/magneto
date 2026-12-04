// Kotlin est intégré à AGP depuis sa version 9 : pas de plugin Kotlin à appliquer.
plugins {
    alias(libs.plugins.android.application)
}

// Une seule version : celle du fichier VERSION, que la release vérifie contre
// son tag. 0.1.0 donne le code 100 ; le code ne fait que croître, condition
// d'Android pour installer une mise à jour par-dessus.
val versionMagneto: String = rootProject.file("VERSION").readText().trim()
val codeMagneto: Int = versionMagneto.split(".").map { it.toInt() }
    .let { (majeure, mineure, corrective) -> majeure * 10000 + mineure * 100 + corrective }

android {
    namespace = "io.github.nico579.magneto"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.nico579.magneto"
        minSdk = 26
        targetSdk = 36
        versionCode = codeMagneto
        versionName = versionMagneto
        // La transcription (whisper.cpp) est du code natif, compilé pour les
        // processeurs ARM des téléphones : 64 bits, et 32 bits pour les anciens.
        // Pas de x86 : seuls les émulateurs en ont besoin.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        externalNativeBuild {
            cmake {
                // Optimisé même pour l'APK d'essai : en -O0, Whisper serait des dizaines de fois plus lent.
                arguments += "-DCMAKE_BUILD_TYPE=Release"
            }
        }
    }
    // Le NDK et CMake épinglés : Gradle les installe d'eux-mêmes s'ils manquent (CI comprise).
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    // Comme hike2gpx et gpx2elev : la release restaure la clé du projet
    // (secret ANDROID_KEYSTORE_BASE64) sous app/debug.keystore. Une clé stable,
    // sinon Android refuse d'installer la version suivante par-dessus. Sans ce
    // fichier, en local ou dans une PR, Gradle prend sa clé de débogage.
    signingConfigs.getByName("debug") {
        val clePersonnelle = file("debug.keystore")
        if (clePersonnelle.exists()) {
            storeFile = clePersonnelle
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
        }
        // L'APK de débogage s'installe à côté de la release (autre identifiant,
        // nom « magneto (essai) » dans src/debug) : sa clé diffère, il ne
        // pourrait pas la remplacer, et l'essayer n'efface pas les enregistrements.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-essai"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.core)
    testImplementation(libs.junit)
    // org.json d'Android n'existe pas sur la JVM des tests : la bibliothèque d'origine.
    testImplementation(libs.json)
}
