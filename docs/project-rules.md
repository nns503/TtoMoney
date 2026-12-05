# 프로젝트 규칙

2026-12-05 갱신. 적용 범위는 또머니 iOS·Android 가계부다. 사용자 결정과 구현 전 기본안을 구분한다.

| 분야 | 상태 | 기준·출처·재확인 시점 |
| --- | --- | --- |
| 제품 제약 | decided | 사용자 요청: iOS·Android 공통 앱, 서버 없는 첫 버전. 수입·지출, 기간·달력 조회, 알림 자동 입력·제외, 후속 읽기 전용 공유와 AI 판단 검토 |
| 앱 표시 이름 | existing | 사용자 요청: 또머니. 기존 저장소 이름 TtoMoney는 그대로 구분해서 사용 |
| 화면 방향 | existing | 사용자 후속 피드백: 흰 배경·검은 글씨 중심과 다크모드, 달력뷰, 같은 너비의 수입·지출 영역과 월 이동 시 너비 유지, 날짜 변경, 촘촘한 거래 행, 분류와 부가 정보의 위계 구분, 위쪽의 작고 간격 있는 텍스트 배지 및 배지 아이콘 제거, 단위 행 제거, 여러 날짜의 연속 목록, 기간 변경 시 달력 보기 유지, 닫을 수 있는 알림 안내. 구체 색상 값은 설계 기본안 |
| 현재 실행 깊이 | decided | 현재는 프로토타입 이후 기능·기술 설계 검토 단계. 첫 버전 범위를 확정하고 미래 공유·AI를 고려한 데이터 모델 제안을 작성한다. 이번 작업은 문서 정리이며 앱 코드·DB 변경이나 추가 구현 진입을 포함하지 않음 |
| 첫 버전 기능 | decided | 기록·메모·사진·기간·달력과 함께 결제 알림 수집 및 자동 등록을 첫 버전 핵심으로 둔다. Android는 알림 접근, iOS는 iOS 27 단축어 알림 자동화를 사용한다. 실기기에서 확인한 앱·OS·알림 유형을 지원 범위로 확정한다. [현재 설계](android-ledger-design.md#local-first) |
| 데이터 확장 방향 | decided | 사용자 요청: 후속 기능도 고려한 테이블 설계. 가계부·거래의 안정된 ID와 개인 정보 경계를 먼저 정하고 공유·AI 저장소는 해당 단계에서 추가. 구체 테이블은 [데이터 모델 제안](data-model.md)의 검토안이며 현재 DB 적용 결과가 아님 |
| 설계 방식 | decided | 사용자 요청으로 도메인 주도 개발 적용. 업무 시나리오·규칙 → 도메인 경계 → 모듈 계약 → 테이블 순서. 기기에서 기록과 자동 입력 경계를 유지하며 사용자·공유 경계는 서버 도입 시 검토한다. [후속 서버 도메인 설계](domain-design.md) |
| 공용 JSON 저장소 | decided | 사용자 승인: 공용 contents 하나에 type·schema_version·JSON data를 저장하고 업무 테이블에서 content_id FK로 참조. 로컬은 SQLite의 JSON 텍스트, 후속 PostgreSQL은 JSONB를 사용하는 제안 |
| 공통 생성·수정 시각 | decided | 사용자 요청: created_at·updated_at은 앱 관리 테이블의 기본 컬럼. 생성 시 같은 값, 실제 수정 시 updated_at 갱신. notification_logs·api_requests 같은 불변 행은 수정이 없으면 같은 값을 유지. Supabase 관리 auth 테이블은 대상 제외 |
| 시간대·분류 순서 | defaulted | 한국 전용 첫 버전은 가계부별 timezone 컬럼을 제거하고 앱 공통 Asia/Seoul 기준으로 거래일을 해석. 사용자 피드백에 따라 분류 sort_order 제거. 사용자 지정 순서 기능 없이 이름순·동일 이름은 ID순을 조회 기본안으로 제안 |
| 로컬 테이블 | defaulted | account_books, entry_categories, entries, contents로 시작. 자동 입력에서 import_candidates·import_rules 추가를 검토. 사용자는 기기 내 기본 가계부를 로그인 없이 사용한다. 후속 서버 테이블은 [데이터 모델](data-model.md)에 보관 |
| 설계 기본값 | defaulted | [화면·기술 설계](android-ledger-design.md)의 기본안. 원화·한국 거래일·월요일 주 시작, 기본 필드 전체 공유 및 메모·사진 비공개. 구현에서 바꾸면 관련 설계·검증도 갱신 |
| 공통 기술 제안 | defaulted | Kotlin Multiplatform·Compose Multiplatform·Room/SQLite. 공통 기술 선택과 Kotlin·Compose·AGP·KSP·Xcode 호환 조합은 양쪽 기동 검증으로 확정 |
| 기기 기술 | defaulted | 기존 프로토타입은 Room·DataStore, minSdk 26·compile/target 36·AGP 9.1.1·Kotlin Compose 2.2.10. 이 버전은 실행된 프로토타입의 사실이며 정식 최신 버전 기준과 구분. 최신 Kotlin과 AGP·Compose·KSP·Spring의 호환 조합은 적용 전에 검증 |
| 인증·서버 연결 | deferred | 첫 버전은 로그인과 서버 없이 기기에 저장한다. 계정·동기화 기능을 선택할 때 기존 데이터의 소유자 연결과 이관을 먼저 설계한다. Kotlin Spring·Supabase PostgreSQL/Auth는 기존 서버 설계 참고안 |
| 공유 기술 | deferred | 초대를 통한 읽기 전용 공유는 해당 기능의 구현을 시작할 때 서버·인증 방식 및 접근 정책을 결정한다. [공유 설계](sharing-design.md) |
| 자동 입력 판단 | decided | iOS·Android 모두 규칙부터 적용하며 AI를 도입할 때도 온디바이스만 사용한다. 거래 데이터·결제 원문을 외부 모델로 보내거나 클라우드 AI로 전환하지 않는다. 모델은 분류·중복 가능성 판단을 보조하며 실제 기기의 정확도·속도·배터리 영향을 확인한 뒤 선정한다. [자동 입력 판단](android-ledger-design.md#자동-입력-판단) |
| 결제 문구 가져오기 | defaulted | 양쪽에서 사용자가 붙여넣은 텍스트를 공통 Kotlin 규칙으로 해석하고, 미리보기에서 확인·수정 후 저장하는 첫 버전 제안. [결제 문구 붙여넣기](android-ledger-design.md#결제-문구-붙여넣기) |
| 검증 | defaulted | 금액·기간·중복·권한 경계는 관찰 가능한 결과로 테스트. 문서·표현 수정에는 구현 복제 테스트를 추가하지 않음. 실제 단말·SDK 없는 검증은 미검증으로 표시 |
| TDD·커버리지 | deferred | 수치·전면 TDD 채택 없음. 위험한 로직은 해당 구현 전에 테스트 방식 확인. 더 엄격한 사용자 기준이 오면 적용 |
| 저장·변경 | defaulted | 개인 기록 오프라인 유지. 데이터·권한 변경은 복구·실패 상태 함께 구현. 공유와 단말 백업을 동일 기능으로 취급하지 않음 |
| 코드·구조 | defaulted | 거래 규칙과 공통 화면을 공통 코드로 이동하고 사진 선택·파일 경로·Android 알림은 플랫폼 코드로 둔다. 앱 공통 골격에서 빌드·포맷 검사·업무 테스트 명령을 문서화한다. 원문 금융 알림은 진단 로그·커밋에서 제외한다 |
| Git | deferred | 현재 커밋·푸시·PR 작업 없음. 작업할 때 사용자 지시와 앱의 codex/ 브랜치 기본 규칙 확인 |
| 릴리스 | deferred | 스토어·운영 배포는 출시 단계 요청 시 범위와 환경 결정 |
| 현재 완료 기준 | decided | 첫 버전 범위·논리 테이블·후속 연결점·기존 DB 전환 계획·개발 단위를 검토 가능하게 연결. 기존 T1 결과는 로컬 프로토타입의 근거로 보존하며 제품 전체 완료와 구분 |
| 개발 SDK | decided | 2026-11-02 사용자가 Google Android SDK 약관에 명시적으로 동의. 프로젝트의 무시되는 .local/android-sdk에 설치. 시스템 SDK·사용자 금융 데이터 변경 없음 |

현재 검사 명령: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`.
에뮬레이터 연결 시 `./gradlew :app:connectedDebugAndroidTest`. 실제 결과는 [구현 기록](changes/android-ledger-kickoff.md)에 남긴다.
