# 또머니

첫 버전은 **iOS·Android에서 서버 없이 쓰는 개인 가계부**다. 공통 UI와 업무 로직에 Kotlin Multiplatform·Compose Multiplatform, 기기 저장에 Room·SQLite를 쓰는 안을 검토한다. [첫 버전 설계](docs/android-ledger-design.md#local-first)에서 플랫폼별 기능 범위·저장·검증 계획을 볼 수 있다.

## 현재 구현

현재 배포 전 Android MVP를 설치해 확인할 수 있다. 로그인과 서버 없이 기록과 사진을 기기에 저장한다.

- 수입·지출 추가·수정·삭제와 실행 취소, 분류·내용·메모·사진. 시스템 사진 선택으로 최대 5장, 한 장당 10MB까지 첨부할 수 있다.
- 일·주·월·연 합계, 연속 날짜 목록, 달력 날짜로 이동·복귀, 라이트·다크 모드.
- 설정에서 분류 추가·이름 변경·숨기기. 확인함과 붙여넣기에서 가맹점 분류를 기억하도록 선택할 수 있다.
- 설정에서 **자동 입력 설정 → Android 알림 접근 허용 → 수집할 앱 선택 → 결제 알림 자동 등록**을 설정한다. 신한 SOL페이·네이버페이·카카오페이·카카오톡 결제 알림을 선택할 수 있다. 이 앱들의 실제 알림 형식은 실기기 검증이 필요하다.
- 확실한 결제는 규칙으로 자동 저장하고, 제외 키워드에 걸린 알림은 제외함에 보낸다. 같은 날·같은 금액처럼 중복 판단이 필요한 거래와 카카오톡 결제 알림은 확인함에서 확인한다. 기존 기록 연결, 별도 거래로 저장, 제외 및 복원이 가능하다.
- **기록 추가 → 결제 문구 붙여넣기**에서 날짜·금액·가맹점을 확인하고 수정해 저장한다. 앱은 알림 원문을 DB에 보관하지 않는다.
- DB v3은 가계부·분류·거래와 메모·사진 참조를 분리한다. v1·v2의 거래 ID·기록·분류·사진 참조·가져오기 상태를 보존하는 마이그레이션이 있다.

iOS 앱과 단축어, 온디바이스 AI, 읽기 전용 공유는 후속 범위다. [첫 버전 설계](docs/android-ledger-design.md#local-first)

## 실행

Android Studio에서 이 폴더를 연다. JDK 17 이상, Android SDK Platform 36과 Build Tools 36.0.0이 필요하다. SDK 경로는 커밋되지 않는 `local.properties`의 `sdk.dir`에 지정한다. 이 작업 환경에서는 사용자 약관 동의 후 `.local/android-sdk`에 설치했다.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
# Android 단말 또는 에뮬레이터 연결 후
./gradlew :app:connectedDebugAndroidTest
```

디버그 APK: `app/build/outputs/apk/debug/app-debug.apk`.
테스트 결과: `app/build/reports/tests/testDebugUnitTest/`, lint: `app/build/reports/lint-results-debug.html`.
실제 Android 15 에뮬레이터 캡처: [기록 화면](docs/screenshots/ledger-light.png), [다크 설정](docs/screenshots/settings-dark.png).

## 구조와 다음 작업

`app/src/main/java/com/ttomoney/app/data`는 Room 모델·검증·사진 저장·결제 후보 처리를, `ui`는 Compose 화면·상태·기간 계산을 담당한다. `shared/src/commonMain/kotlin`에는 OS 의존성이 없는 결제 문구 파서를 둔다. 현재 Android 빌드가 이 소스를 사용한다. 기록과 사진은 기기 안에 저장한다.

현재 Android 앱은 Android 8.0(API 26) 이상을 대상으로 한다. [프로젝트 규칙](docs/project-rules.md) · [구현과 검증 기록](docs/changes/android-ledger-kickoff.md)
