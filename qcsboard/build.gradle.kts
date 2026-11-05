plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.fivehome.qcsboard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fivehome.qcsboard"
        minSdk = 26
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(files("libs/sherpa-onnx-2.0.1.aar"))
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
}

