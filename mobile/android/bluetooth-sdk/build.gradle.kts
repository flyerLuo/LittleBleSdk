plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.google.protobuf")
    id("maven-publish")
}

group = providers.gradleProperty("sdkGroup").get()
version = providers.gradleProperty("sdkVersion").get()
val sdkArtifactId = providers.gradleProperty("sdkArtifactId").orElse("bluetooth-sdk")

android {
    namespace = "com.littleble.sdk"
    compileSdk = 34

    defaultConfig {
        minSdk = 24
        targetSdk = 34
        consumerProguardFiles("consumer-rules.pro")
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

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

// 单一协议真源：构建期从仓库级 protocol/proto 同步到 protobuf 插件默认目录。
// src/main/proto 为生成产物，已加入 .gitignore。
val protocolSources = file("../../../protocol/proto")
check(protocolSources.resolve("common.proto").isFile) {
    "Missing protocol/proto/common.proto. Clone the complete LittleBleSdk repository; mobile/android is not a standalone source distribution."
}
val syncProto by tasks.registering(Sync::class) {
    from(protocolSources)
    into(layout.projectDirectory.dir("src/main/proto"))
    include("*.proto")
}

tasks.matching { it.name.startsWith("generate") && it.name.endsWith("Proto") }
    .configureEach { dependsOn(syncProto) }

tasks.matching { it.name == "sourceReleaseJar" }
    .configureEach { dependsOn("generateReleaseProto") }

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:3.25.2"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                // javalite（Android 轻量运行时）
                create("java") {
                    option("lite")
                }
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.14.2")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("com.google.protobuf:protobuf-javalite:3.25.2")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = sdkArtifactId.get()
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("LittleBle Android SDK")
                description.set("Android BLE transport and LittleBle protocol SDK (preview)")
                providers.gradleProperty("sdkProjectUrl").orNull?.let { url.set(it) }
            }
        }
    }
    repositories {
        maven {
            name = "localRelease"
            url = uri(rootProject.layout.buildDirectory.dir("repository"))
        }
        providers.gradleProperty("publishRepositoryUrl").orNull?.let { repositoryUrl ->
            maven {
                name = "remote"
                url = uri(repositoryUrl)
                credentials {
                    username = providers.environmentVariable("MAVEN_USERNAME").orNull
                    password = providers.environmentVariable("MAVEN_PASSWORD").orNull
                }
            }
        }
    }
}

tasks.register<Zip>("releaseRepositoryZip") {
    group = "publishing"
    description = "Packages the local Maven repository, including AAR, sources and dependency metadata."
    dependsOn("publishReleasePublicationToLocalReleaseRepository")
    from(rootProject.layout.buildDirectory.dir("repository"))
    destinationDirectory.set(rootProject.layout.buildDirectory.dir("distributions"))
    archiveFileName.set("littleble-android-${project.version}-maven.zip")
}
