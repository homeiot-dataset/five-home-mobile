plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 백엔드 주소는 저장소 최상위 .env 파일의 BACKEND_URL에서 읽습니다. (.env는 git에 올리지 않음, 예시는 .env.example)
// 빌드할 때 앱에 고정되므로, 주소를 바꾸면 다시 빌드해야 합니다.
val backendUrl: String = rootProject.file(".env").let { env ->
    if (!env.isFile) return@let ""
    env.readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
        .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim().trim('"', '\'') }["BACKEND_URL"] ?: ""
}
if (backendUrl.isBlank()) {
    logger.warn("⚠ .env에 BACKEND_URL이 없습니다. 앱이 백엔드에 연결하지 않습니다. (.env.example 참고)")
}

android {
    namespace = "com.fivehome.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.fivehome.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "BACKEND_URL", "\"${backendUrl.replace("\"", "")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
}