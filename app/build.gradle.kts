import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// 릴리스 서명: CI가 GitHub Actions Secret에서 받은 키를 환경 변수로 넘긴다. 키는 레포에 두지 않는다
val signingStoreFile: String? = System.getenv("SIGNING_STORE_FILE")
val hasSigning = signingStoreFile != null && file(signingStoreFile).isFile

android {
    namespace = "io.github.leepy0.notirelay"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.leepy0.notirelay"
        minSdk = 34
        targetSdk = 36
        // CI가 커밋 수로 버전을 넘겨준다 (앱 내 업데이트 비교용). 로컬 빌드는 1
        val appVersion = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 1
        versionCode = appVersion
        versionName = "0.1.$appVersion"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(signingStoreFile!!)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // 개인 사이드로드용이라 난독화·축소는 끈다 (문제 원인을 줄인다)
            isMinifyEnabled = false
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
            else logger.warn("SIGNING_STORE_FILE 없음: 서명 안 된 release APK (설치 불가, 컴파일 확인용)")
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

    // 사이드로드 전용: Play 정책성 lint(REQUEST_INSTALL_PACKAGES 등)로 release 빌드가 막히지 않도록
    lint { checkReleaseBuilds = false }

    // 메일 라이브러리 두 개가 같은 이름의 안내 파일을 담고 있어 하나로 합칠 수 없다: APK에는 넣지 않는다
    packaging {
        resources {
            excludes += setOf("META-INF/NOTICE.md", "META-INF/LICENSE.md")
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Drive 업로드: Google 로그인(권한 허용), 예약 작업, HTTP
    implementation(libs.play.services.auth)
    implementation(libs.work.runtime.ktx)
    implementation(libs.okhttp)

    // 주문 메일 읽기 (IMAP)
    implementation(libs.android.mail)
    implementation(libs.android.activation)

    testImplementation(libs.junit)
}
