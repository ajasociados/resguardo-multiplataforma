import java.util.Properties
import java.io.FileInputStream

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "rd.ajasociados.vigentedoc"
    compileSdk = 36

    signingConfigs {
        if (keystorePropertiesFile.exists()) create("release") {
            storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
            storePassword = keystoreProperties.getProperty("storePassword")
            keyAlias = keystoreProperties.getProperty("keyAlias")
            keyPassword = keystoreProperties.getProperty("keyPassword")
        }
    }

    defaultConfig {
        applicationId = "rd.ajasociados.vigentedoc"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "1.8"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Con Android/keystore.properties (fuera de git) firma con la clave propia; si no, con la de depuración.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { jvmToolchain(17) }
    buildFeatures { compose = true }
    // Las pruebas de NfcShare usan SystemClock; fuera del teléfono devuelve 0.
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF", "/META-INF/DEPENDENCIES")
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.biometric:biometric:1.1.0")
    // La biometría trae un fragment antiguo que rompe los selectores (fotos, contactos) de Compose.
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    // Escáner de documentos de Google (cámara, bordes automáticos, PDF). No necesita permiso de cámara.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // Escáner con silueta: cámara (CameraX) + lectura de la zona MRZ (ML Kit, en el teléfono, sin internet).
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    // Chip de pasaportes y cédulas electrónicas (ICAO 9303: BAC/PACE, DG1/DG2/DG11/DG12).
    implementation("org.jmrtd:jmrtd:0.8.1")
    implementation("net.sf.scuba:scuba-sc-android:0.0.26")
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // Foto del chip en JPEG 2000 (Java puro, de UCAR/Unidata).
    implementation("edu.ucar:jj2000:5.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
