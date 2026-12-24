plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rokid.hud.glasses"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rokid.hud.glasses"
        minSdk = 28
        targetSdk = 36
        versionCode = 75
        versionName = "0.71.1"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // v0.71.1: HudView 생성 크래시(NPE) 회귀 테스트가 Android View/Paint 스텁을 호출할 수 있도록 기본값 반환
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")

    // v2.17: OutlineFilter(순수 배열 연산) JVM 단위 테스트
    testImplementation("junit:junit:4.13.2")
}
