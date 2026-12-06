# 또머니

또머니는 **iOS·Android에서 서버 없이 쓰는 개인 가계부**다. Android는 Kotlin·Compose·Room을, iOS는 Swift·SwiftUI·SwiftData를 사용한다. [첫 버전 설계](docs/android-ledger-design.md#local-first)에서 플랫폼별 기능 범위·저장·검증 계획을 볼 수 있다.

[화면 명세와 디자인 시스템](docs/design/index.html)에는 최신 Android 캡처, 화면별 치수·상태, 라이트·다크 색상, 현재 iOS 규격이 있다.

## Android

현재 배포 전 Android MVP를 설치해 확인할 수 있다. 로그인과 서버 없이 기록과 사진을 기기에 저장한다.

- 수입·지출 추가·수정·삭제와 실행 취소, 분류·내용·메모·사진. 시스템 사진 선택으로 최대 5장, 한 장당 10MB까지 첨부할 수 있다.
- 일·주·월·연 합계, 연속 날짜 목록, 달력 날짜로 이동·복귀, 라이트·다크 모드.
- 홈에서 이번 달 순금액과 수입·지출을 확인하고, 통계에서 최근 여섯 달 지출과 분류별 비중을 볼 수 있다.
- 내역은 목록과 달력을 전환한다. 날짜를 누르면 그날 기록만 열린다. 목록에서 거래를 길게 눌러 여러 건을 선택하거나 설정에서 날짜·월·전체 기록의 삭제 범위를 확인할 수 있다.
- 설정에서 분류 추가·이름 변경·숨기기. 확인함과 붙여넣기에서 가맹점 분류를 기억하도록 선택할 수 있다.
- 설정에서 **자동 입력 설정 → Android 알림 접근 허용 → 결제 알림을 가져올 앱 선택 → 결제 알림 자동 등록**을 설정한다. 또머니가 지원하며 기기에 설치된 앱이 목록에 표시된다. 지원 목록은 신한 SOL페이·네이버페이·카카오페이·카카오톡 결제 알림이며, 실제 알림 형식은 실기기 검증이 필요하다.
- 확실한 결제는 규칙으로 자동 저장하고, 제외 가맹점이나 키워드에 해당하는 알림은 확인함의 제외 탭으로 보낸다. 같은 날·같은 금액처럼 중복 판단이 필요한 거래와 카카오톡 결제 알림은 확인함에서 확인한다. 기존 기록 연결, 별도 거래로 저장, 이번만 제외, 가맹점 제외와 복원이 가능하다.
- 내역 화면에서 선택 기간을 HTML 파일로 공유할 수 있다. 설정에서 편한가계부 Android SQLite 백업의 원화 수입·지출을 미리 보고 기존 내역에 추가할 수 있다.
- **기록 추가 → 결제 문구 붙여넣기**에서 날짜·금액·가맹점을 확인하고 수정해 저장한다. 앱은 알림 원문을 DB에 보관하지 않는다.
- DB v3은 가계부·분류·거래와 메모·사진 참조를 분리한다. v1·v2의 거래 ID·기록·분류·사진 참조·가져오기 상태를 보존하는 마이그레이션이 있다.

온디바이스 AI와 초대 기반 읽기 전용 공유는 후속 범위다. [첫 버전 설계](docs/android-ledger-design.md#local-first)

### Android 실행

Android Studio에서 이 폴더를 연다. JDK 17 이상, Android SDK Platform 36과 Build Tools 36.0.0이 필요하다. SDK 경로는 커밋되지 않는 `local.properties`의 `sdk.dir`에 지정한다. 이 작업 환경에서는 사용자 약관 동의 후 `.local/android-sdk`에 설치했다.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
# Android 단말 또는 에뮬레이터 연결 후
./gradlew :app:connectedDebugAndroidTest
```

디버그 APK: `app/build/outputs/apk/debug/app-debug.apk`.
테스트 결과: `app/build/reports/tests/testDebugUnitTest/`, lint: `app/build/reports/lint-results-debug.html`.
[Android 실사용 QA 시나리오](docs/qa/android-scenarios.md)에 기존 앱 덮어쓰기, 합성 알림, 파일 공유, 백업 검증 절차를 정리했다.
실제 Android 15 에뮬레이터 캡처: [기록 화면](docs/screenshots/ledger-light.png), [다크 설정](docs/screenshots/settings-dark.png).

### Android 구조

`app/src/main/java/com/ttomoney/app/data`는 Room 모델·검증·사진 저장·결제 후보 처리를, `ui`는 Compose 화면·상태·기간 계산을 담당한다. `shared/src/commonMain/kotlin`에는 OS 의존성이 없는 결제 문구 파서를 둔다. 현재 Android 빌드가 이 소스를 사용한다. 기록과 사진은 기기 안에 저장한다.

현재 Android 앱은 Android 8.0(API 26) 이상을 대상으로 한다. [프로젝트 규칙](docs/project-rules.md) · [구현과 검증 기록](docs/changes/android-ledger-kickoff.md)

## iOS

iOS 17 이상에서 수입·지출, 메모·사진, 분류 관리, 일·주·월·연 합계와 달력, 확인함, 라이트·다크모드를 지원한다. 작성 화면의 시스템 붙여넣기 버튼으로 결제 문구를 가져오고 추출한 값을 확인·수정할 수 있다. 기록과 사진은 앱의 로컬 저장소에 저장된다.

Xcode에서 `ios/TtoMoney.xcodeproj`를 열고 공유 스킴 `TtoMoney`와 iPhone 시뮬레이터를 선택해 실행한다. 테스트는 Xcode의 **Product → Test** 또는 다음 명령으로 실행한다.

```sh
xcodebuild -project ios/TtoMoney.xcodeproj -scheme TtoMoney \
  -destination 'platform=iOS Simulator,name=iPhone 16e' \
  -parallel-testing-enabled NO test
```

사진 선택기 테스트에는 시뮬레이터 사진 보관함에 이미지가 한 장 이상 필요하다. 필요하면 `xcrun simctl addmedia booted <테스트 이미지 파일>`로 넣는다.

### 단축어로 가져오기

1. 또머니 **설정 → 자동 입력 설정 → 결제 알림 자동 등록**을 켠다.
2. 단축어에서 또머니의 **결제 가져오기** 동작에 결제 문구를 전달한다. 결제 앱 이름은 출처, 자동화에서 안정적인 식별자와 수신 시각을 제공할 때는 해당 매개변수도 전달한다.
3. iOS 27에서 알림 자동화를 설정할 때 수신할 앱을 단축어에서 고른다. iOS 26 이하에서는 결제 문구를 앱에 붙여넣거나 단축어에 직접 전달할 수 있다. [Apple 단축어의 알림 자동화](https://support.apple.com/en-us/149045)

앱은 승인 거래를 기기 내 규칙으로 처리하고, 같은 날짜·금액 등 판단이 필요한 거래는 확인함으로 보낸다. iOS 27 알림 트리거와 실제 카드사·페이·카카오톡 푸시 전달은 검증 전이다.

## 스토어 심사 준비

[릴리스 준비 기록](docs/store/review-readiness.md)과 [스토어 등록 문구](docs/store/metadata.md)를 참고한다. [지원](https://nns503.github.io/TtoMoney/#support) · [개인정보 처리방침](https://nns503.github.io/TtoMoney/#privacy)
