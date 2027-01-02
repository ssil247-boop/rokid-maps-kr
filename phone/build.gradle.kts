import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) load(f.inputStream())
}

android {
    namespace = "com.rokid.hud.phone"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rokid.hud.phone"
        minSdk = 28
        targetSdk = 36
        versionCode = 106
        versionName = "1.00"

        buildConfigField("String", "ROKID_CLIENT_ID",
            "\"${localProps.getProperty("rokid.client.id", "")}\"")
        buildConfigField("String", "ROKID_CLIENT_SECRET",
            "\"${localProps.getProperty("rokid.client.secret", "")}\"")
        buildConfigField("String", "ROKID_ACCESS_KEY",
            "\"${localProps.getProperty("rokid.access.key", "")}\"")
        // v5.8 (9): 익명 도로 제보 중계 서버 공용 기본 URL — 저장소에 하드코딩하지 않고
        // 로컬/CI 빌드 속성(balni.relay.url)으로만 심는다. 비어 있으면 앱 설정에서 입력.
        buildConfigField("String", "ROAD_REPORT_RELAY_URL",
            "\"${localProps.getProperty("balni.relay.url", "")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // v1.00: Kotlin 2.3.20 — kotlinOptions DSL 제거에 맞춰 compilerOptions 로 이전(jvmTarget 17 동일)
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            // v1.00 (#1): MapLibre 는 arm64-v8a 만 포함한다(32비트 기기는 기존 OSM 폴백 — APK +12MB 절감).
            excludes += "lib/armeabi-v7a/libmaplibre.so"
            excludes += "lib/x86/libmaplibre.so"
            excludes += "lib/x86_64/libmaplibre.so"
        }
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("com.google.android.gms:play-services-location:21.1.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): OpenFreeMap 벡터지도(3D) — OpenGL ES 아티팩트만(폰 전용, 안경 모듈 미포함)
    implementation("org.maplibre.gl:android-sdk-opengl:13.9.0")
    // v3.3: API 키 암호화 저장 (EncryptedSharedPreferences, AES256_GCM)
    implementation("androidx.security:security-crypto:1.1.0")
    // v6.4 지시 3: 내비 종료 시 음성 제보 자동 일괄 업로드(WorkManager)
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    // Rokid CXR-M SDK for glasses connection and device control
    implementation("com.rokid.cxr:client-m:1.0.4")

    // CXR SDK required transitive dependencies
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")

    testImplementation("junit:junit:4.13.2")
}
