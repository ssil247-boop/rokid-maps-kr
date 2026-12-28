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
        versionCode = 92
        versionName = "0.86.1"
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
        // v0.83: 실제 HudView 렌더(정지 이미지 PNG)용 Robolectric — 리소스 포함
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")

    // v2.17: OutlineFilter(순수 배열 연산) JVM 단위 테스트
    testImplementation("junit:junit:4.13.2")
    // v0.83: 실제 HudView.onDraw → Bitmap 렌더(480×640 3분할 정지 이미지) 로컬 Robolectric
    testImplementation("org.robolectric:robolectric:4.13")
}

// v0.83: 로컬 m2 의 android-all-instrumented jar 로 Robolectric 오프라인 실행
tasks.withType<Test>().configureEach {
    val m2 = File("/workspace/.m2/repository/org/robolectric/android-all-instrumented/14-robolectric-10818077-i6")
    if (m2.isDirectory) {
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", m2.absolutePath)
        // /tmp(tmpfs 128MB) 대신 여유 있는 작업 공간으로 — Robolectric 네이티브 런타임 압축 해제
        val t = File("/workspace/tmp/robo-tmp").apply { mkdirs() }
        systemProperty("java.io.tmpdir", t.absolutePath)
    }
}
