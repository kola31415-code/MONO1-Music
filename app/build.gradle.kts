plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

tasks.register<Exec>("buildRustCore") {
    workingDir = rootProject.projectDir.resolve("rust-core")
    commandLine("cargo", "ndk", "-t", "arm64-v8a", "-t", "armeabi-v7a", "-t", "x86_64", "-o", rootProject.projectDir.resolve("app/src/main/jniLibs").absolutePath, "build", "--release")
}

tasks.named("preBuild").configure {
    dependsOn("buildRustCore")
}

android {
    namespace = "com.mono.music"
    compileSdk = 36

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    defaultConfig {
        applicationId = "com.mono.music"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.4"
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("com.github.Adonai:jaudiotagger:2.3.15")
}
