# 또머니 스토어 심사 준비

기준일 2026-12-06. 우선 한국어 개인 가계부 0.1.0을 준비한다. 가격·배포 국가·개발자 계정은 콘솔 확인 후 확정한다.

## 작업 순서

| 순서 | 준비 항목 | 확인 방법 |
| --- | --- | --- |
| 1 | 개인정보 안내·알림 동의 | 앱 설정에서 정책 열기. Android에서 동의 취소 시 자동 입력이 켜지거나 시스템 설정이 열리지 않는지 확인. 신고용 문구는 구현과 대조. |
| 2 | 플랫폼 패키지와 화면 자료 | Android Release AAB와 iOS 아카이브 생성. 앱 ID·버전·개인정보 매니페스트·앱 아이콘·앱 실행 QA 확인. |
| 3 | 스토어 등록 문구와 심사 안내 | [등록 정보 초안](metadata.md)과 [지원 및 개인정보 페이지 원본](site/index.html) 사용. 공개 HTTPS 주소 두 곳을 확인했다. 심사팀 연락처와 비공개 지원 연락처는 등록 단계에서 확정한다. |
| 4 | 계정·서명·테스트 채널 | Play Console 앱·업로드 키 및 Play App Signing, App Store Connect 앱 ID·Developer 팀·배포 서명 대조. 서명 후 내부 테스트/TestFlight와 실기기 결제 알림·사진 테스트 진행. |
| 5 | 콘솔 확인 및 제출 전 검토 | 심사팀 연락처와 국가·가격, 개인정보·콘텐츠·연령·금융·수출 신고를 검토. 등록과 제출 상태는 콘솔에서 확인. 현재 작업 범위는 심사 준비이며 지원 문서는 공개 HTTPS로 운영한다. |

## Android · Google Play

- 패키지 `com.ttomoney.app`, 버전 0.1.0, 버전 코드 1. 신규 제출의 API 36 요건과 현재 대상 SDK가 일치한다. [Google Play 대상 API](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)
- `./gradlew :app:bundleRelease`로 생성한 AAB에 개발자의 업로드 키 서명이 필요하다. 기존 콘솔 빌드가 있다면 버전 코드와 업로드 키를 대조한 뒤 새 후보를 만든다. [Android 배포용 서명](https://developer.android.com/studio/publish/app-signing)
- 목록에는 512×512 아이콘, 1024×500 피처 그래픽, 앱 동작을 보여주는 휴대전화 스크린샷을 사용한다. [Google Play 목록 자료](https://support.google.com/googleplay/android-developer/answer/9866151)
- Data safety 초안에 Android ML Kit 진단·사용량 지표를 반영한다. 결제 문구와 모델 결과는 기기에서 처리한다. 제출 전 실제 릴리스 AAB의 권한·SDK 구성과 공개 지원 페이지를 대조한다. [ML Kit 데이터 공개 안내](https://developers.google.com/ml-kit/android-data-disclosure) 알림 접근과 기기 내 저장은 앱과 정책 페이지에 설명한다. [Data safety 적용 범위](https://support.google.com/googleplay/android-developer/answer/10787469) · [인앱 안내와 동의](https://support.google.com/googleplay/android-developer/answer/11150561)
- 금융 기능 선언에는 개인 가계부의 기록·집계 기능을 기재하고 콘솔의 기타 금융 지원 항목에 해당하는지 검토한다. 현재 제품에 결제 실행·송금·대출·투자·금융 자문이 없다. [금융 기능 선언](https://support.google.com/googleplay/android-developer/answer/13849271)
- 2023-11-13 이후 개설된 개인 계정이라면 비공개 테스트에서 12명이 연속 14일 참여한 뒤 프로덕션 접근을 신청한다. 이 앱의 계정 유형과 트랙 상태는 확인 전이다. [신규 개인 계정 테스트 요건](https://support.google.com/googleplay/android-developer/answer/14151465)

## iOS · App Store Connect

- Bundle ID `com.ttomoney.ios`, 버전 0.1.0, 빌드 1. iPhone 우선 후보이며 iOS 17 이상을 대상으로 한다. Xcode 26.3과 iOS 26.2 SDK로 기기용 아카이브를 만들 수 있다. [Apple 제출 요건](https://developer.apple.com/support/upcoming-requirements/)
- iPhone 17 Pro의 1206×2622 캡처를 사용한다. 배포 대상에 iPad를 추가할 때는 13인치 캡처와 iPad QA를 준비한다. [App Store 화면 규격](https://developer.apple.com/help/app-store-connect/reference/app-information/screenshot-specifications/)
- SwiftUI 화면 설정의 앱 전용 UserDefaults 사용은 개인정보 매니페스트에 `CA92.1`로 기재했다. 앱은 거래·사진·알림 처리 결과를 기기에서 처리하며 App Privacy 초안은 데이터 수집 없음이다. SHA-256 해싱과 시스템 프레임워크 사용을 기준으로 암호화 문항을 팀에서 확인한다. [Required Reason API](https://developer.apple.com/documentation/bundleresources/describing-use-of-required-reason-api) · [Apple 개인정보 선언](https://developer.apple.com/app-store/app-privacy-details/) · [수출 규정](https://developer.apple.com/help/app-store-connect/manage-app-information/overview-of-export-compliance/)
- 지원 URL, 개인정보 URL과 심사용 연락처가 필요하다. 앱 접근에는 계정이 필요 없다. 지원 채널은 공개 이슈와 별도로 비공개 문의 연락처를 앱 소유자가 확정한다. [Apple 심사 안내](https://developer.apple.com/app-store/review/)
- iOS 27 단축어 알림은 실제 금융앱과 잠금·백그라운드 기동을 실물폰에서 검증한다. 시뮬레이터는 iOS 26.2이며, 합성 결제의 로컬 규칙을 검증할 수 있다. [Apple 알림 자동화](https://support.apple.com/en-us/149045)

## 지원 문서 갱신

원본은 `docs/store/site/index.html`이다. GitHub Pages는 `store-pages` 브랜치 루트를 공개한다. 원본 수정이 `main`에 푸시된 후 아래 명령으로 공개 브랜치를 갱신하고 HTTPS 응답을 다시 확인한다.

```sh
git subtree push --prefix=docs/store/site origin store-pages
```


## 이번 후보 빌드의 근거

- Android API 35 에뮬레이터에서 UI 테스트 8개, JVM·Room 테스트 29개, Lint 오류 0개. 알림 접근 안내에서 취소한 경우 자동 등록이 꺼진 상태를 유지하고, 동의한 뒤 활성화되는 것을 확인했다.
- Android Release AAB의 `bundletool validate`가 통과했다. 릴리스 매니페스트에 인터넷 권한이 없고, AAB의 네이티브 라이브러리 ELF와 AAB 설정의 16KB 정렬을 확인했다. AAB에서 만든 테스트 APK를 Android 15·16 에뮬레이터에 설치했다. Android 15에서 기록·합계·달력, Android 16에서 신규 설치·기록 재실행·앱 내 개인정보 안내, 알림 동의 취소와 Android 시스템 권한 부여, 백그라운드의 합성 결제 자동 등록을 확인했다. Android 16 기기의 실행 페이지 크기는 4KB였으며 16KB는 패키지 정렬 검사 결과다.
- iPhone 17 Pro·iOS 26.2에서 단위 테스트 5개와 UI 테스트 2개가 통과했다. iPhone용 Release 아카이브가 생성됐으며 내장 아이콘·개인정보 매니페스트·단축어 메타데이터를 확인했다.
- 두 패키지는 스토어용 인증서·업로드 키로 서명하기 전이다. 이 환경의 Apple 코드 서명 인증서가 0개임을 확인했다. Google Play 업로드 키와 실제 콘솔 레코드·검토 상태는 확인 전이다.
