# Orca 설정 스크립트
# 새 워크스페이스(worktree)를 만들 때마다 Orca가 orca.yaml을 통해 자동으로 실행해요.
#
# 하는 일
#   1. 원본 폴더에서 git에 올리지 않는 로컬 파일을 새 워크스페이스로 복사해요.
#   2. local.properties가 없으면 Android SDK 경로로 새로 만들어요.
#
# 복사할 파일을 더 추가하려면 아래 $localFiles 목록에 경로를 적으세요.

$ErrorActionPreference = 'Stop'
# git이 출력하는 한글 경로가 깨지지 않도록 UTF-8로 읽어요.
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$localFiles = @(
    'local.properties',          # Android SDK 경로
    'keystore.properties',       # 앱 서명 정보
    'app\google-services.json',  # Firebase 설정
    '.claude\settings.local.json' # Claude Code 권한 설정 (워커가 승인 창 없이 작업)
)

$worktree = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')).TrimEnd('\')
$gitCommonDir = git -C $worktree rev-parse --path-format=absolute --git-common-dir
if ($LASTEXITCODE -ne 0) { throw 'git 저장소를 찾지 못했어요.' }
$mainRepo = [IO.Path]::GetFullPath((Split-Path -Parent $gitCommonDir)).TrimEnd('\')

Write-Host "[orca-setup] 워크스페이스: $worktree"

# 1. 원본 폴더의 로컬 파일 복사
if ($mainRepo -ieq $worktree) {
    Write-Host '[orca-setup] 원본 폴더라서 복사는 건너뛰어요.'
} else {
    foreach ($file in $localFiles) {
        $src = Join-Path $mainRepo $file
        $dst = Join-Path $worktree $file
        if ((Test-Path -LiteralPath $src) -and -not (Test-Path -LiteralPath $dst)) {
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dst) | Out-Null
            Copy-Item -LiteralPath $src -Destination $dst
            Write-Host "[orca-setup] 복사함: $file"
        }
    }
}

# 2. local.properties가 없으면 새로 만들기
$localProps = Join-Path $worktree 'local.properties'
if (-not (Test-Path -LiteralPath $localProps)) {
    $sdk = $env:ANDROID_HOME
    if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    if (Test-Path -LiteralPath $sdk) {
        # local.properties 형식에 맞게 ':'와 '\'를 이스케이프해요. 예: C\:\\Users\\...
        $escaped = ($sdk.TrimEnd('\') -replace '\\', '\\') -replace ':', '\:'
        Set-Content -LiteralPath $localProps -Value "sdk.dir=$escaped" -Encoding ASCII
        Write-Host "[orca-setup] local.properties 만듦 (SDK: $sdk)"
    } else {
        Write-Host '[orca-setup] Android SDK를 찾지 못해서 local.properties는 만들지 않았어요.'
    }
}

Write-Host '[orca-setup] 완료'
exit 0
