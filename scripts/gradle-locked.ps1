# Gradle 빌드를 PC 전체에서 한 번에 하나씩만 실행하는 래퍼 (메모리 8GB 환경용)
# 여러 워커(워크트리)가 동시에 빌드하면 메모리가 부족해서, 이름 있는 뮤텍스로 순서를 정해요.
#
# 사용법: powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-locked.ps1 assembleDebug testDebugUnitTest

param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$mutex = New-Object System.Threading.Mutex($false, 'Local\BizCardGradleBuild')
Write-Host "[gradle-locked] 빌드 잠금 대기 중... ($projectRoot)"
$acquired = $false
try {
    $acquired = $mutex.WaitOne([TimeSpan]::FromMinutes(40))
} catch [System.Threading.AbandonedMutexException] {
    # 이전 빌드 프로세스가 비정상 종료한 경우에도 잠금을 넘겨받아요.
    $acquired = $true
}
if (-not $acquired) {
    Write-Host '[gradle-locked] 40분 동안 잠금을 얻지 못했어요.'
    exit 1
}

$code = 1
try {
    Write-Host "[gradle-locked] 빌드 시작: gradlew $($GradleArgs -join ' ')"
    Push-Location $projectRoot
    & (Join-Path $projectRoot 'gradlew.bat') @GradleArgs --console=plain
    $code = $LASTEXITCODE
} finally {
    Pop-Location
    $mutex.ReleaseMutex()
    $mutex.Dispose()
}
Write-Host "[gradle-locked] 종료 코드: $code"
exit $code
