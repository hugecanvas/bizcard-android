// 최상위 빌드 파일: 플러그인 버전만 선언하고 실제 설정은 각 모듈에서 해요.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

// 워크스페이스 경로에 한글 등 비ASCII 문자가 있으면, Windows의 java 런처가 Gradle 테스트 워커의
// classpath 인자 파일(UTF-8)을 시스템 코드페이지(CP949)로 읽어 경로가 깨지고 테스트가
// ClassNotFoundException으로 실패해요. 그래서 빌드 출력 폴더를 Gradle 사용자 홈(ASCII 경로) 아래로 옮겨요.
// 위치: <Gradle 사용자 홈>/bizcard-builds/<워크스페이스 이름>-<해시>/<모듈>
val workspaceDir: File = rootProject.projectDir
if (workspaceDir.absolutePath.any { it.code > 127 }) {
    val safeName = workspaceDir.name.filter { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_') }
        .ifEmpty { "workspace" }
    val hash = Integer.toHexString(workspaceDir.absolutePath.hashCode())
    val buildRoot = File(gradle.gradleUserHomeDir, "bizcard-builds/$safeName-$hash")
    allprojects {
        layout.buildDirectory.set(File(buildRoot, if (this == rootProject) "_root" else name))
    }
}
