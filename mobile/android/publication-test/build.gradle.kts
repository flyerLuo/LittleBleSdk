import java.util.Properties

plugins {
    id("com.android.application") version "8.2.2"
    id("org.jetbrains.kotlin.android") version "1.9.22"
}

android {
    namespace = "com.littleble.publicationtest"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.littleble.publicationtest"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

val sdkDefaults = Properties()
rootDir.resolve("../gradle.properties").inputStream().use { sdkDefaults.load(it) }
val sdkGroup = providers.gradleProperty("sdkGroup").orElse(sdkDefaults.getProperty("sdkGroup"))
val sdkVersion = providers.gradleProperty("sdkVersion").orElse(sdkDefaults.getProperty("sdkVersion"))

dependencies {
    // Intentionally declare only the published coordinate: its metadata must supply dependencies.
    implementation("${sdkGroup.get()}:bluetooth-sdk:${sdkVersion.get()}")
}
