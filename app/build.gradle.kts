plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val keystorePath: String? = System.getenv("BINDZEM_KEYSTORE")
val keystorePassword: String? = System.getenv("BINDZEM_KEYSTORE_PASSWORD")
val hasReleaseKey = !keystorePath.isNullOrBlank() && file(keystorePath!!).exists() && !keystorePassword.isNullOrBlank()

android {
    namespace = "fr.bindzem"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.bindzem"
        minSdk = 26
        targetSdk = 35
        // Écrits en clair : F-Droid les lit ici sans lancer Gradle. Voir « Publier une version » dans le README.
        versionCode = 62
        versionName = "0.10.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("bindzem") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = "bindzem"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("bindzem") else signingConfigs.getByName("debug")
        }
    }

    // Bloc chiffré que seul Google peut lire, refusé par F-Droid.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/LICENSE*", "/META-INF/NOTICE*", "/META-INF/*.kotlin_module", "/META-INF/versions/**")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")

    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Liste de lecture : appui long puis glisser pour changer l'ordre.
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    // Article complet extrait de la page web quand le flux ne donne qu'un résumé.
    implementation("net.dankito.readability4j:readability4j:1.0.8") {
        exclude(group = "org.jsoup")
    }
    implementation("org.jsoup:jsoup:1.18.3")

    // YouTube : même version de NewPipeExtractor que l'appli NewPipe (commit, JitPack).
    implementation("com.github.TeamNewPipe:NewPipeExtractor:87dea8c68c654025d6eeb8dea80f1c211c2f5d32")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
