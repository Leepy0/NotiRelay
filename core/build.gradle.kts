import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 안드로이드 의존성 없는 순수 로직 (수집 규칙, 파서, 기록 모델, jsonl 직렬화)
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    // 주문 메일의 HTML 표를 읽는다
    implementation(libs.jsoup)
    testImplementation(libs.junit)
}
