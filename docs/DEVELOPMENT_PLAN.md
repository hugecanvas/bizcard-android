# 명함첩 (BizCard) 개발 계획 & 작업 규칙

## 1. 목표
갤러리의 "명함 사진 폴더"를 최초 1회 지정하면, 그 폴더에 들어오는 명함 사진을 OCR로 분석해
**앱 자체 전화번호부**(기본 주소록 미사용)를 만드는 Android 앱.

| # | 요구사항 | 구현 방식 |
|---|---|---|
| 2 | 최초 구동 시 폴더 지정 → OCR → 전화번호부 | 온보딩에서 SAF `OPEN_DOCUMENT_TREE` → 영구 권한 → 새 이미지 감지 → ML Kit 한국어 OCR → 파서 → Room 저장 |
| 3 | 자체 전화번호부 | Room DB(`BusinessCard`), 연락처 권한 없음 |
| 4 | 전화번호 → 전화/문자 | `ACTION_DIAL tel:` / `ACTION_SENDTO smsto:` 선택 |
| 5 | 메일 → 이메일 앱 | `ACTION_SENDTO mailto:` |
| 6 | 조회/찾기 | 통합 검색(이름/회사/부서/직함/이메일/주소/메모 + 숫자만으로 전화번호), 정렬 |
| 7 | 명함 프리뷰 | 목록 썸네일 + 상세 상단 이미지 + 전체화면 핀치 줌 |
| 8 | APK | debug APK + 로컬 키스토어 서명 release APK |

## 2. 기술 스택
Kotlin 2.2.10 (AGP 9.4.1 내장 Kotlin), Gradle 9.6.0, compileSdk/targetSdk 37, minSdk 26,
Jetpack Compose(BOM 2026.02.01) + Material 3, Navigation Compose(문자열 route),
Room 2.8.4(KSP), DataStore, WorkManager, DocumentFile, Coil 2.7, ML Kit `text-recognition-korean` 16.0.1(번들 모델, 온디바이스).
테스트: JUnit 4(JVM 단위 테스트), androidx.test runner 1.7.0 / ext-junit 1.3.0(기기 테스트, `src/androidTest`), 공유 케이스 `src/sharedTest`.

## 3. 패키지 구조와 담당(소유권)

| 경로 (`app/src/main/java/com/jplee/bizcard/…`) | 담당 | 내용 |
|---|---|---|
| `domain/**`, `di/**`, `MainActivity.kt`, `BizCardApplication.kt`, 빌드 파일, `AndroidManifest.xml` | Coordinator | 계약(인터페이스/모델), DI, 빌드 설정 |
| `parser/**` (+ `src/test/.../parser/**`) | dev-parser | `CardParser` 구현 + 단위 테스트 |
| `data/**` (+ `src/test/.../data/**`) | dev-data | `CardRepository`, `SettingsRepository` 구현 (Room/DataStore) |
| `scan/**` (+ `src/test/.../scan/**`) | dev-scan | `OcrEngine`, `FolderManager`, `CardScanner`, WorkManager 워커, 이미지 사본 저장 |
| `ui/**` | dev-ui | 테마, 내비게이션, 온보딩/목록/상세/편집/설정 화면, 전화·문자·메일 인텐트 |

### 규칙
1. **자기 소유 경로만 수정**합니다. 계약(`domain/Contracts.kt`, `domain/model/Models.kt`) 변경이 필요하면 Coordinator에게 `ask`로 요청합니다.
2. 각 모듈은 `XxxModule.kt`의 `provide…()` 함수만 바꿔 구현체를 연결합니다. `di/AppContainer.kt`는 건드리지 않습니다.
3. 빌드 파일(`*.gradle.kts`, `libs.versions.toml`)과 `AndroidManifest.xml`은 수정하지 않습니다. 의존성/매니페스트 항목이 더 필요하면 `ask`로 요청합니다.
4. 문자열 리소스는 모듈별 파일을 따로 씁니다: `res/values/strings_ui.xml`, `strings_scan.xml` 등 (공용 `strings.xml`은 수정 금지). Compose 화면 문자열은 코드 상수로 써도 됩니다.
5. **빌드는 반드시 잠금 래퍼로** 실행합니다 (PC 메모리 8GB, 빌드는 한 번에 하나만):
   `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-locked.ps1 assembleDebug testDebugUnitTest`
   `gradlew`를 직접 실행하지 않습니다. 에뮬레이터는 Checker만 사용합니다.
6. 완료 조건: 위 명령 성공. 결과를 자기 브랜치에 커밋하고 보고합니다.
7. 개인정보: 샘플/테스트 데이터는 모두 가상의 이름·회사·번호(예: 010-0000-xxxx, example.com)만 씁니다.
8. 정규식은 Android(ICU)와 JVM(OpenJDK)에서 같은 뜻이어야 합니다. JVM 단위 테스트만으로는 차이를 못 잡습니다(Checker#1에서 `[:.]` 때문에 기기에서 파서가 통째로 실패).
   - 문자 클래스 안에 `[:`를 쓰지 않습니다(ICU는 POSIX 속성 식으로 읽음). `(?U)` 같은 JVM 전용 플래그도 쓰지 않습니다.
   - `\w`, `\b`, `\s`, `\d`와 대소문자 무시는 Android에서 유니코드 기준이고 JVM에서는 ASCII 기준입니다. 뜻이 갈릴 수 있는 곳은 명시적인 문자 범위로 씁니다.
   - 파서 케이스는 `src/sharedTest/java`에 두고 JVM 단위 테스트와 기기 테스트(`androidTest`, Checker가 `connectedDebugAndroidTest`로 실행) 양쪽에서 돌립니다.
9. 파일 단위 처리와 백그라운드 작업은 `Exception`뿐 아니라 `Error`도 잡아 실패로 기록합니다(`CancellationException`은 다시 던짐). 상태가 "진행 중"에 남으면 안 됩니다.
10. release는 R8 전체 모드로 축소되므로 debug에서 통과해도 release에서 깨질 수 있습니다(Checker#2에서 ML Kit 등록 클래스 생성자가 제거돼 OCR 전부 실패). Checker 단계마다 **서명 release APK 설치 → 사진 1장 등록 → 검색·상세** 확인을 필수로 합니다. 리플렉션으로 생성되는 클래스는 `proguard-rules.pro`에 생성자까지 keep하고, 빌드 후 `outputs/mapping/release/usage.txt`에서 제거 기록을 확인합니다.

## 4. 공용 동작 약속
- **이미지 사본:** 스캔 시 원본을 `filesDir/cards/<uuid>.jpg`로 복사(긴 변 최대 1600px, EXIF 회전 반영)하고 `BusinessCard.imagePath`에 절대 경로를 넣습니다. 원본이 지워져도 프리뷰는 유지됩니다.
- **중복 방지 키:** 선택한 폴더(tree)와 무관하게 정규화한 document URI(`sourceUri` = `content://<authority>/document/<documentId>`). 파일을 열 때는 현재 폴더 tree URI로 다시 만듭니다. 그래서 상위/하위 폴더로 바꿔도 같은 파일을 다시 등록하지 않습니다. 처리 기록(`ImportRecord`)이 있으면 일반 스캔에서는 건너뜁니다. 사용자가 지운 명함은 일반 스캔으로 되살아나지 않습니다(강제 스캔 시에만).
- **신규 등록:** 명함 INSERT와 처리 기록은 한 트랜잭션(`registerScannedCard`)으로 저장합니다. 어떤 명함도 참조하지 않는 `filesDir/cards` 사본은 정리합니다.
- **명함 아님 판정:** OCR 텍스트가 거의 없거나(예: 5자 미만) 전화/이메일/이름 후보가 모두 없으면 `NOT_A_CARD`로 기록합니다. 스캔 요약의 `notCard`로 세서 화면에 알리고, 설정에서 인식하지 못한 사진 목록을 볼 수 있습니다.
- **실패 재시도:** `FAILED`는 일반 스캔에서 파일이 바뀌었거나 마지막 시도 후 1시간이 지났을 때만, 강제 스캔에서는 항상 다시 시도합니다.
- **다시 인식:** 원본에 접근할 수 있으면 원본으로, 아니면 사본으로 OCR합니다. OCR이 찾은 필드만 바꾸고(빈 필드는 기존 값 유지) 메모·즐겨찾기는 그대로 둡니다. 확인 다이얼로그를 거칩니다.
- **네트워크:** 앱은 인터넷 권한을 쓰지 않습니다. ML Kit 통계 모듈이 넣는 `INTERNET`은 매니페스트에서 `tools:node="remove"`로 뺍니다(번들 모델이라 OCR은 오프라인으로 동작).
- **스캔 시점:** 앱 시작·화면 복귀(ON_RESUME) 시 `requestScan()`, 목록 당겨서 새로고침, WorkManager 15분 주기.
- **전화번호 형식:** 저장은 `PhoneNumbers.format()` 결과(예: `010-1234-5678`), 검색은 숫자만 비교.
- **이름·회사 표기(v1.1):** 한글이 닿은 띄어쓰기는 없앱니다(예: "김 가 람" → "김가람", "주식회사 가상 누리" → "주식회사가상누리", "(주) 가상누리" → "(주)가상누리"). 영문·숫자 단어 사이 공백은 둡니다(예: "John Smith").
- **주소 한자(v1.1):** 국내 주소에 쓰인 한자는 한글 독음으로 바꿔 저장합니다(두음법칙 적용, 예: 論峴洞 → 논현동, 龍山區 → 용산구). OCR 원문(`rawText`)에는 한국어 인식 결과만 남으므로 한자 자리는 엉뚱한 글자로 보일 수 있습니다(한자 후보는 저장하지 않음).
  - 한국어 인식기는 한자를 읽지 못합니다. 그래서 한국어 결과로 주소를 못 찾았거나 연락처는 있는데 이름이 없는 명함만(`CardParser.wantsAlternativeReadings`) 중국어 인식기로 다시 읽어, 줄마다 후보(`OcrLine.alternatives`)와 글자별 신뢰도(`alternativeConfidences`)를 붙입니다.
  - 후보는 중국어 읽기와 합친 읽기(`GlyphFusion`) 두 가지입니다. 합친 읽기는 중국어 읽기를 뼈대로 두고, 한국어가 또렷하게 읽은 한글 자리만 그 한글로 바꿉니다(江南區印创赴路 → 江南區테헤란路). 상자 위치나 신뢰도 하나로 가르지 않고 글자 수로 짝짓습니다(한국어 상자는 빠뜨린 한자까지 늘어나고, 중국어가 한글을 잘못 읽은 글자의 6.6%는 신뢰도가 0.5 이상임).
  - 파서는 주소 줄에서 후보를 공식 지명과 대조해 가장 맞는 것을 고릅니다. 한 글자가 바뀌거나 빠지거나 끼어든 오인식은 짝이 맞는 이름이 하나뿐일 때만 바로잡습니다. 시군구(세종 제외), 동·도로, 번지가 모두 있어야 하고, 확인되지 않으면 주소를 비워 둡니다(틀린 값을 저장하지 않음).
  - **동·읍·면·리는 공식 법정동 목록(`legal_dongs.tsv`, 행정안전부 법정동코드, 없어진 이름 포함)과 대조합니다.** 없어진 이름은 꼭 같을 때만 받고 그 이름으로 고치지 않습니다. 도로 이름은 목록이 없어서, 한자 하나라도 신뢰도가 0.18 미만이면 저장하지 않습니다(실측: 틀린 도로 이름은 모두 0.14 이하, 맞은 이름은 모두 0.20 이상).
  - **한자로 인쇄한 이름·회사·부서·직함(`HanjaFields`)은 한국어 결과가 빈칸일 때만 채웁니다.** 사전으로 확인되는 말(직함, 주식회사, 부서·회사 끝말)이 아닌 글자는 모두 신뢰도 0.5 이상이어야 합니다. 성씨는 따로 읽습니다(金 김, 沈 심, 車 차). 전화·메일은 한국어 결과만 씁니다.
  - **읽는 방법은 늘 한국식입니다(사용자 요구).** 중국어 인식기는 글자 모양을 알아보는 데만 씁니다. 간체자·일본 신자체로 나와도 한국 한자음으로 읽습니다(广州市 → 광주시, 蚕室洞 → 잠실동). 간체자가 한국에서 드물게 쓰는 다른 한자와 모양이 같으면 한국에서 쓰는 글자의 독음을 대표로 씁니다(`GenerateHanjaTable`). 지명에서만 다르게 읽는 낱말(金浦 김포, 石串洞 석관동)은 `HanjaHangul.WORD_READINGS`에 둡니다.
  - **지역 사전(`admin_regions.tsv`)은 공식 자료와 글자 단위로 대조했습니다**(2026-11-25 기준 시도 16·시군구 229·일반구 39 일치). 없어진 시군구와 직할시도 들어 있습니다.
  - **지역 이름은 독음이 아니라 공식 한자끼리 비교합니다**(`admin_regions_hanja.tsv`, `RegionHanja`). 독음만 같은 다른 한자는 다른 곳입니다(九路區는 구로구(九老區)가 아니라 종로구(鍾路區)를 잘못 읽은 것). 간체자·번체자·신자체는 같은 글자로 보되, 간체자에서 거슬러 올라가 다른 번체자까지 묶지 않습니다(臺 → 台 → 颱 금지).
  - **낱말 경계는 `HanjaHangul.isUnitBoundary` 하나로 정합니다**(두음법칙과 띄어쓰기가 함께 씀). 행정 단위 글자가 지명 가운데 있으면 끊지 않습니다(新道林洞, 踏十里洞, 乙支路2街). 새 지명 예외는 여기에 넣고 `HanjaAddressCases`에 케이스를 더합니다.
- **기존 명함 정리(v1.1):** 파서 규칙 버전(`CardParser.version`)이 저장된 버전(`AppSettings.parserVersion`)보다 크면, 앱 시작 뒤 한 번 기존 명함마다 `CardParser.refine`을 적용합니다. 값의 형태(띄어쓰기·한자)만 바꾸고, 비어 있는 연락처만 OCR 원문에서 채웁니다. 메모·즐겨찾기와 값이 있는 연락처는 그대로입니다.

## 5. PDCA 체계
- **P** Coordinator: 계획·계약·작업 명세
- **D** dev-parser / dev-data / dev-scan / dev-ui (병렬, 각자 하위 워크트리·브랜치)
- **C** Checker(기술 검증) 2회, Producer(요구사항 검수) 2회
- **A** 지적 사항 수정 후 재검증. Act 단계에서는 Coordinator가 작업 명세(`.orch/act*.md`)로 범위를 정하면 한 담당이 여러 모듈을 함께 고칠 수 있습니다(Act#1: scan+data 한 담당, ui 한 담당, parser 한 담당. Act#2: release R8 규칙은 Coordinator, scan+ui P3는 한 담당).
- 순서: Do → 통합 → [Checker#1 + Producer#1] → Act#1 → Checker#2 → Act#2 → Producer#2(최종 검토·보고서) → 사용자 보고 → (승인 후) GitHub 등록
