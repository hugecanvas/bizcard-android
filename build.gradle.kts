// 최상위 빌드 파일: 플러그인 버전만 선언하고 실제 설정은 각 모듈에서 해요.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
