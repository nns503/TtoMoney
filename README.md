# 또머니

첫 버전은 **iOS·Android에서 서버 없이 쓰는 개인 가계부**다. 공통 UI와 업무 로직에 Kotlin Multiplatform·Compose Multiplatform, 기기 저장에 Room·SQLite를 쓰는 안을 검토한다. [첫 버전 설계](docs/android-ledger-design.md#local-first)에서 플랫폼별 기능 범위·저장·검증 계획을 볼 수 있다.

## 현재 구현

현재 코드는 핵심 기록 흐름을 확인하는 초기 프로토타입이다. 제품 전체 구현 완료를 의미하지 않는다.

- 수입·지출 작성, 날짜·금액 검증, 분류·내용·메모
- 시스템 사진 선택, 앱 전용 파일로 복사(5장, 각 10MB), 상세에서 사진 확대
- 날짜별 내역, 상세·수정, 삭제·실행 취소, Room 영구 저장
- 기간별 목록·합계와 달력의 기본 UI, 날짜 이동, 고정 추가 버튼
- 설정의 라이트·다크 모드와 DataStore 설정 저장

- Android 알림 자동 등록의 첫 구현. 설정에서 알림 접근·자동 등록을 켜면 신한 SOL페이 패키지의 알림을 받는다. 현재 파서는 테스트 결제 문구로 확인했으며 신한 SOL페이의 실제 한국 결제 알림 형식은 실기기 검증이 필요하다.
- 공통 Kotlin 결제 문구 해석, 승인금액·누적 사용액 구분, 중복 재수신 방지, 키워드 제외. 모호한 후보는 확인함에서 기존 거래 연결·별도 거래 기록·제외를 선택할 수 있다.
- 기록 화면에서 결제 문구를 직접 붙여넣고 확인할 수 있다. DB v1→v2에서 기존 거래·메모·사진 참조를 유지한다.

iOS 앱과 단축어 연결, 실기기 금융앱 검증, 온디바이스 AI와 읽기 전용 공유는 남아 있다. [첫 버전 설계](docs/android-ledger-design.md#local-first)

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

현재 실행 가능한 코드는 Android 8.0(API 26) 이상을 대상으로 하는 로컬 프로토타입이다. 첫 버전 구현은 지원 결제 알림 한 건을 기기에서 받아 자동 등록하고 내역과 합계에서 확인하는 흐름부터 검증한다. Android 알림 수집과 iOS 27 단축어 자동화는 기기별로 확인한다. [프로젝트 규칙](docs/project-rules.md) · [프로토타입 검증 기록](docs/changes/android-ledger-kickoff.md)
