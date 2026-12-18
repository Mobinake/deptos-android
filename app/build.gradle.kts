import java.io.File
import java.util.Properties
import org.gradle.api.GradleException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.androidx.room)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun resolveReleaseSigningValue(propertyKey: String, envKey: String): String? =
    keystoreProperties.getProperty(propertyKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }

fun resolveKeystoreFile(rawPath: String): File =
    if (rawPath.startsWith("~/")) {
        File(System.getProperty("user.home"), rawPath.removePrefix("~/"))
    } else {
        rootProject.file(rawPath)
    }

val releaseStorePath = resolveReleaseSigningValue("storeFile", "DEPTOS_KEYSTORE_PATH")
val releaseStorePassword = resolveReleaseSigningValue("storePassword", "DEPTOS_KEYSTORE_PASSWORD")
val releaseKeyAlias = resolveReleaseSigningValue("keyAlias", "DEPTOS_KEY_ALIAS")
val releaseKeyPassword = resolveReleaseSigningValue("keyPassword", "DEPTOS_KEY_PASSWORD")

val releaseStoreFile = releaseStorePath?.let(::resolveKeystoreFile)
val completeReleaseKeystore =
    releaseStoreFile != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null

android {
    namespace = "com.deptos.android"
    compileSdk {
        version = release(37)
    }

    // Permite apuntar el build debug a otro host sin tocar el código: -PdeptosBaseUrl=http://192.168.0.10:8000/
    val debugBaseUrl = (findProperty("deptosBaseUrl") as String?) ?: "http://10.0.2.2:8000/"
    val releaseBaseUrl = "https://api-production-093469f0.up.railway.app/"

    defaultConfig {
        applicationId = "com.deptos.android"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (completeReleaseKeystore) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "DEPTOS_BASE_URL", "\"$debugBaseUrl\"")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("String", "DEPTOS_BASE_URL", "\"$releaseBaseUrl\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Robolectric necesita recursos y assets reales para abrir SQLite en JVM (Room testing).
            isIncludeAndroidResources = true
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(platform(libs.okhttp.bom))
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

gradle.taskGraph.whenReady {
    val runningAppReleaseTask = allTasks.any { task ->
        task.project.path == project.path && task.name.contains("Release")
    }
    if (runningAppReleaseTask) {
        if (!completeReleaseKeystore) {
            throw GradleException(
                "Configuración de firma release incompleta. Definí keystore.properties en la raíz " +
                    "(storeFile, storePassword, keyAlias, keyPassword) o las variables de entorno " +
                    "DEPTOS_KEYSTORE_PATH, DEPTOS_KEYSTORE_PASSWORD, DEPTOS_KEY_ALIAS y " +
                    "DEPTOS_KEY_PASSWORD. Consultá docs/RELEASE.md.",
            )
        }
        if (releaseStoreFile == null || !releaseStoreFile.isFile) {
            throw GradleException(
                "No se encontró el archivo de keystore release en '${releaseStoreFile?.path}'. " +
                    "Verificá storeFile en keystore.properties o DEPTOS_KEYSTORE_PATH.",
            )
        }
    }
}
