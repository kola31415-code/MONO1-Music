plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

tasks.register<Exec>("buildRustCore") {
    workingDir = rootProject.projectDir.resolve("rust-core")
    environment("WHISPER_DONT_GENERATE_BINDINGS", "1")
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "--link-libcxx-shared", "-o", rootProject.projectDir.resolve("node/src/main/jniLibs").absolutePath, "build", "--release", "--offline", "--features", "whisper")
}

tasks.named("preBuild").configure {
    dependsOn("buildRustCore")
}

android {
    namespace = "com.mono.node"
    compileSdk = 36
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    defaultConfig {
        applicationId = "com.mono.node"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.7"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
}
