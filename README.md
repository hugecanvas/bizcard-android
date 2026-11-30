# 명함첩 (BizCard)

갤러리의 "명함 사진 폴더"를 한 번 지정하면, 그 폴더에 들어오는 명함 사진을 기기 안에서 글자 인식(OCR)해
**앱 전용 전화번호부**를 만들어 주는 Android 앱입니다. 기본 주소록(연락처)에는 저장하지 않습니다.

## 주요 기능

| 기능 | 설명 |
|---|---|
| 폴더 지정 → 자동 등록 | 처음 실행할 때 명함 사진 폴더를 고르면, 새 사진이 들어올 때마다 이름·회사·부서·직함·전화·이메일·주소를 인식해 등록합니다. 앱 실행·화면 복귀·당겨서 새로고침·15분 주기로 확인합니다. |
| 한자 명함(1.1) | 국내 주소·이름·회사·부서·직함의 한자를 **한국 한자음**으로 읽어 한글로 저장합니다(論峴洞 → 논현동, 金佳藍 → 김가람). 아래 "한자 읽기"를 보세요. |
| 앱 전용 전화번호부 | 명함 정보는 앱 안의 DB에만 저장됩니다. 연락처 권한을 쓰지 않습니다. |
| 전화·문자·메일 연결 | 전화번호를 누르면 전화 걸기 또는 문자 보내기(휴대폰 번호만), 메일 주소를 누르면 메일 앱으로 연결합니다. 권한 없이 다이얼러·문자·메일 앱을 엽니다. |
| 조회·찾기 | 이름·회사·부서·직함·이메일·웹사이트·주소·메모 검색, 숫자만으로 전화번호 검색, 한글 초성 검색, 이름순/최근순 정렬. |
| 명함 프리뷰 | 목록 썸네일, 상세 화면 이미지, 전체 화면 확대(핀치·두 번 탭·확대 버튼). |
| 인식 실패 안내 | 명함으로 인식하지 못했거나 처리하지 못한 사진은 알림과 설정 목록으로 알려 줍니다. |
| 편집·삭제·다시 인식 | 직접 고치기, 삭제(원본 사진은 그대로), 다시 인식(찾은 항목만 바꾸고 메모·즐겨찾기는 유지). |

## 한자 읽기(1.1)

한국어 인식기는 한자를 읽지 못합니다. 그래서 주소나 이름을 찾지 못한 명함만 한 번 더 읽습니다(한글 명함은 한 번만 읽어서 속도가 그대로입니다).
두 번째에는 ML Kit 중국어 모델로 **글자 모양만** 알아보고, 읽기와 확인은 모두 한국식으로 합니다.

- **읽기:** 한국 한자음과 두음법칙, 성씨(金 김, 沈 심, 車 차), 지명에서만 다르게 읽는 낱말(金浦 김포, 石串洞 석관동)을 따릅니다. 간체자나 일본 신자체로 인식돼도 한국 한자음으로 읽습니다.
- **주소 확인:** 시도·시군구는 공식 한자 표기와, 동·읍·면·리는 행정안전부 법정동 목록(없어진 이름 포함)과 대조합니다. 맞는 이름이 하나뿐일 때만 바로잡고, **확인되지 않으면 틀린 값을 저장하지 않고 비워 둡니다.**
- **이름·회사·부서·직함:** 한글로 찾지 못한 칸만 채웁니다. 한글로 찾은 값은 바꾸지 않습니다.
- **한계:** 도로 이름은 대조할 목록이 없어서, 인식기가 자신 없게 읽은 글자가 있으면 주소를 비워 둡니다. 실제로 있는 다른 이름과 똑같이 잘못 읽히면(예: 大邱 → 大田) 구별할 수 없습니다. 비어 있는 주소는 편집 화면에서 직접 입력하면 됩니다.

## 개인정보

- 글자 인식은 ML Kit 한국어·중국어 **번들 모델**로 기기 안에서만 처리합니다. 한자 읽기에 쓰는 자료도 모두 앱 안에 들어 있습니다.
- 앱에 **인터넷 권한이 없습니다**. ML Kit 통계 모듈이 넣는 `INTERNET` 권한도 매니페스트에서 뺐습니다.
- 명함 DB와 사진 사본은 Android 백업과 기기 이전에서 제외됩니다. 앱을 지우거나 기기를 바꾸면 명함 정보는 옮겨지지 않습니다.
- 사진 폴더는 저장소 권한 대신 시스템 폴더 선택기(SAF)로 고른 폴더에만 접근합니다.

## 요구 환경

- Android 8.0(API 26) 이상. targetSdk/compileSdk 37.
- 빌드: JDK 17, Android SDK(platform 37, build-tools 36), Gradle 9.6(래퍼 포함), AGP 9.4.1, Kotlin 2.2.

## 빌드

```powershell
# 디버그 APK와 단위 테스트 (Windows, 메모리 8GB PC에서는 잠금 래퍼로 한 번에 하나만 빌드)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-locked.ps1 assembleDebug testDebugUnitTest

# 서명 release APK
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\gradle-locked.ps1 assembleRelease
```

다른 환경에서는 `./gradlew assembleDebug testDebugUnitTest`처럼 바로 실행해도 됩니다.
빌드 출력은 경로에 한글이 있으면 `<Gradle 사용자 홈>/bizcard-builds/<워크스페이스>-<해시>/` 아래에 만들어집니다(한글 경로의 테스트 실행 문제를 피하려고).

### release 서명

프로젝트 루트에 `keystore.properties`(git 제외)를 두면 release가 그 키로 서명됩니다.

```properties
storeFile=<키 저장소 파일 경로(.p12 또는 .jks)>
storePassword=<저장소 비밀번호>
keyAlias=<키 별칭>
keyPassword=<키 비밀번호>
```

키 저장소 파일과 비밀번호는 저장소에 올리지 마세요. 이 키를 잃어버리면 같은 앱으로 업데이트를 설치할 수 없으니 따로 안전하게 보관합니다.

## 테스트

- JVM 단위 테스트: `testDebugUnitTest` (파서·스캔·저장소·화면 모델).
- 기기 테스트: `connectedDebugAndroidTest`, 또는 미리 빌드한 APK를 설치한 뒤
  `adb shell am instrument -w -r com.jplee.bizcard.test/androidx.test.runner.AndroidJUnitRunner`.
  파서 케이스(`src/sharedTest`)를 기기의 정규식 엔진(ICU)으로 다시 돌리고, DB 마이그레이션과 두 인식기의 2단계 인식을 확인합니다.
- release는 R8로 축소되므로, 바꿀 때마다 서명 release APK로 사진 한 장 등록까지 확인합니다.

## 프로젝트 구조

`app/src/main/java/com/jplee/bizcard/`

| 경로 | 내용 |
|---|---|
| `domain/` | 모듈 사이 계약(인터페이스·모델) |
| `parser/` | OCR 텍스트 → 명함 필드 파서 |
| `scan/` | 폴더 접근(SAF), ML Kit OCR, 스캔 파이프라인, 주기 스캔(WorkManager) |
| `data/` | Room DB(명함·처리 기록), DataStore 설정 |
| `ui/` | Compose 화면(온보딩·목록·상세·편집·설정), 전화·문자·메일 연결 |
| `di/` | 구현 연결 |

### 한자 읽기에 쓰는 자료

`app/src/main/resources/com/jplee/bizcard/parser/`에 있고, 만드는 프로그램은 `app/src/test/java/com/jplee/bizcard/parser/hanja/`에 있습니다.

| 파일 | 내용과 출처 |
|---|---|
| `hanja_hangul.tsv` | 한자 → 한글 독음. Unicode Unihan 18.0.0(Unicode License V3, `hanja_hangul_LICENSE.txt`) |
| `legal_dongs.tsv` | 전국 읍·면·동·가·리 이름. 행정안전부 행정표준코드관리시스템의 법정동코드 전체자료(2026-11-25 기준) |
| `admin_regions.tsv` | 시도·시군구·일반구. 위 법정동코드 자료와 글자 단위로 대조했습니다 |
| `admin_regions_hanja.tsv` | 시도·시군구의 한자 표기(독음이 한글 이름과 같은지 테스트로 확인)와, 같은 글자의 다른 꼴(Unihan에서 만듦) |

개발 계획과 작업 규칙은 [docs/DEVELOPMENT_PLAN.md](docs/DEVELOPMENT_PLAN.md)에 있습니다.
