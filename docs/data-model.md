# 또머니 데이터 모델 제안

> 2026-12-05 이후 이 문서는 후속 서버 설계 참고안이다. 첫 버전은 iOS·Android에서 기기에 저장한다. [현재 로컬 데이터 설계](android-ledger-design.md#local-first)

2026-11-03 갱신. 사용자는 도메인별 부가정보 테이블을 늘리는 대신 공용 `contents` 하나에 타입별 JSON을 저장하는 방향과 이름을 승인했다. 자동 입력 이름은 `import_candidates`·`import_rules`로 접두사를 맞춘 제안이다. 그 외 세부 컬럼·제약은 검토안이며 앱 코드·Supabase DB·APK에는 적용하지 않았다. 이전의 7개 테이블 통합안은 변경 이력이다.

## 현재 방향

- Android 최신 안정 Kotlin·Compose → Kotlin Spring Boot API → Supabase PostgreSQL.
- Supabase Auth 익명 사용자로 시작하고 후속 OAuth identity 연결을 고려한다. 설치 ID와 데이터 소유자는 분리한다.
- 첫 버전은 개인 기록·메모/사진·기간/달력·선택 앱 알림 자동 입력·제외/중복 확인이다. 읽기 전용 공유와 AI는 후속이다.
- 이번 목적은 이름·관계·처리 경계를 검토하는 것이다. 테이블 수 자체를 고정하지 않으며 실제 서버 연결 시점·오프라인 편집 범위·사진 보관소·환불 집계는 남은 결정이다.

## 도메인과 테이블 소유권

DDD 적용 방향은 사용자 결정이다. 테이블은 업무 경계·불변 조건·애그리거트·연결 계약을 정리한 뒤 구체화한다. 현재 원본은 [도메인 경계 설계](domain-design.md)이며 아래 매핑과 세부 이름은 검토안이다.

| 컨텍스트 | 소유 테이블 |
| --- | --- |
| `identity` 사용자 | `users` |
| `bookkeeping` 가계부 기록 | `account_books`, `entry_categories`, `entries`; 공용 `contents`의 `ENTRY_NOTE` 유형 |
| `importing` 자동 입력 | `import_candidates`, `import_rules` |
| `sharing` 후속 공유 | 후속 `book_sharing`, `shares`, `invites` |
| 인프라 | `outbox_events`, `api_requests`, `notification_logs` |

후보와 확정 거래는 다른 모델이다. `contents`는 여러 도메인이 함께 사용하는 물리적 JSON 저장소다. 새 부가정보 유형에는 타입·Kotlin 모델·JSON 검증 규칙을 추가하며 도메인별 부가정보 테이블을 반복해서 만들지 않는다. 첫 거래 메모의 업무 규칙은 bookkeeping의 Entry가 소유한다. 공용 저장 어댑터를 재사용할 수 있지만 각 모듈은 자신이 소유한 유형만 업무 명령을 통해 수정한다.

## 이름과 역할 제안

### 업무 데이터

| 테이블 | 주요 필드 | 역할 |
| --- | --- | --- |
| `users` | `id`, `auth_user_id`, `name`, `created_at`, `updated_at` | 앱 사용자. Supabase 관리 `auth.users`와 유일하게 연결한다. |
| `account_books` | `id`, `user_id`, `name`, `currency`, `created_at`, `updated_at` | 가계부와 소유자. 기존 `ledgers`의 이름을 구체화했다. 첫 버전에는 사용자당 기본 가계부 하나를 제공한다. |
| `entry_categories` | `id`, `account_book_id`, `name`, `type`, `archived_at?`, `created_at`, `updated_at` | 가계부 내 거래의 분류. 수입·지출·공통을 구분한다. 사용자 지정 정렬 컬럼은 두지 않는다. |
| `entries` | `id`, `account_book_id`, `type`, `date`, `amount`, `category_id`, `title`, `source`, `source_import_id?`, `content_id?`, `version`, `created_at`, `updated_at`, `deleted_at?` | 확정 수입·지출과 집계의 원본. 기본 금액·날짜·분류는 명시적 컬럼으로 둔다. |
| `contents` | `id`, `user_id`, `type`, `schema_version`, `data`, `version`, `created_at`, `updated_at` | 다형적 JSON 부가정보. 첫 유형은 `ENTRY_NOTE`이며 메모·사진 메타데이터를 담는다. `entries.content_id`가 참조한다. |
| `import_candidates` | `id`, `account_book_id`, `source_key`, `part_key`, `notification_log_id?`, `status`, `parsed_data`, `applied_rule_id?`, `entry_id?`, `reason_code?`, `history`, `version`, `created_at`, `updated_at`, `processed_at?` | 거래 후보의 현재 상태·추출 값·처리 결과·의미 있는 상태 변경 이력. 확인함과 처리 이력 조회의 원본이다. |
| `import_rules` | `id`, `account_book_id`, `type`, `field`, `operator`, `value`, `source_package?`, `category_id?`, `enabled`, `priority`, `version`, `created_at`, `updated_at` | 자동 입력의 제외·분류 규칙. 사용자가 저장한 ‘메모리’도 여기서 관리한다. |

### 전달과 운영 데이터

| 테이블 | 주요 필드 | 역할 |
| --- | --- | --- |
| `notification_logs` | `id`, `user_id`, `source_package`, `received_at`, `content_hash`, `summary`, `expires_at`, `created_at`, `updated_at` | 알림 수신·진단 로그. 업무 상태나 영구 중복 판단의 원본으로 사용하지 않는다. 전체 원문은 기본 서버 업로드에서 제외한다. |
| `outbox_events` | `id`, `aggregate_type`, `aggregate_id`, `aggregate_version`, `event_type`, `payload_version`, `payload`, `status`, `attempts`, `available_at`, `locked_until?`, `published_at?`, `created_at`, `updated_at` | 업무 변경과 함께 저장한 발행 대기 메시지. 별도 릴레이가 커밋 이후 전달한다. |
| `api_requests` | `user_id`, `request_id`, `operation`, `payload_hash`, `result_ref`, `created_at`, `updated_at` | 클라이언트 쓰기 재시도의 처리 결과. HTTP 접근 로그·알림 로그·아웃박스와 역할을 구분한다. |

`entries.source_import_id`는 해당 거래를 최초 생성한 후보를 가리킨다. `import_candidates.entry_id`는 후보의 처리 결과이며, 중복 알림 후보 여러 개가 같은 거래에 연결될 수 있다. 두 컬럼은 같은 관계를 단순히 역방향으로 복제하는 의미가 아니다.

`api_requests`는 `(user_id, request_id)`를 기본키로 하는 제안이다. 나머지 위 테이블은 `id`를 기본키로 사용한다. `result_ref`는 처리 대상의 종류·ID·필요한 결과 정보를 담는 JSONB 제안이며, 상세 응답 재현 범위와 보관 기간은 API 계약에서 확정한다.

모든 앱 관리 테이블에 `created_at`, `updated_at`을 기본으로 둔다. 생성 시 두 값은 동일하며, 실제 행 변경 시 updated_at을 갱신한다. 수정하지 않는 로그·요청 결과는 두 값이 같을 수 있다. 이 공통 규칙은 Supabase 관리 auth 테이블을 변경한다는 의미가 아니다.

가계부의 `currency=KRW`를 초기 기본값으로 둔다. 한국 전용 첫 버전에서는 가계부별 timezone 컬럼을 제거하고, 거래일 해석·알림 시각의 날짜 변환은 애플리케이션 설정 `Asia/Seoul`을 사용한다. 수동 거래의 date는 입력된 날짜 자체를 유지하고, 생성·수정 등 시각은 UTC 기준으로 기록하는 안이다. 수입·지출 금액은 모두 양수로 저장하고 방향은 `entries.type`으로 판단한다. 미분류 거래는 `category_id`를 비울 수 있다. 외래키의 `?` 표시는 값이 없을 수 있다는 의미이며 별도 테이블 생성을 뜻하지 않는다.

분류의 sort_order는 제거한다. 사용자 지정 순서 변경 기능은 현재 범위에 없으므로 이름순·동일 이름일 때 ID순을 조회 기본안으로 제안한다. 표시 순서는 별도 저장하지 않는다.

업무 7개와 인프라 3개로 구분한 제안이다. API 재시도 결과를 별도 저장하지 않는 대안을 선택하려면 동일 요청의 결과 재현·본문 충돌 처리 기준을 먼저 변경해야 한다. 이름을 바꾸는 것만으로 기존 재시도 계약을 없애지 않는다.

`?`는 값이 없을 수 있다는 뜻이다. PostgreSQL의 주요 ID는 UUID, 금액은 원화 정수 `bigint`, 거래일은 `date`, 시각은 `timestamptz`로 설계한다. 실제 DDL·인덱스·Spring 타입은 다음 상세 설계에서 고정한다.

```mermaid
erDiagram
    supabase_auth_users ||--o| users : identifies
    users ||--o{ account_books : owns
    users ||--o{ contents : owns
    account_books ||--o{ entry_categories : contains
    account_books ||--o{ entries : contains
    account_books ||--o{ import_candidates : receives
    account_books ||--o{ import_rules : applies
    entry_categories ||--o{ entries : classifies
    contents o|--o| entries : extends
    entries o|--o{ import_candidates : resolves_to
    notification_logs o|--o{ import_candidates : explains
```

## contents의 다형성과 entries 연결

`entries.content_id → contents.id`로 실제 FK를 둔다. `owner_type + owner_id` 문자열 조합으로 임의 테이블을 가리키는 방식 대신, 각 업무 테이블이 contents를 명시적으로 참조하는 안이다. 테이블은 공통 JSON 저장소지만 참조 관계와 권한은 업무별로 검증한다.

- `type`은 JSON의 종류, `schema_version`은 그 종류의 스키마 버전, `version`은 문서 수정 버전이다.
- 첫 허용 유형 `ENTRY_NOTE`의 `data`는 `{memo, attachments}` 구조다. 사진 배열은 최대 5개이며 항목별 ID·객체 키·MIME·크기·순서·업로드 상태를 검증한다. 파일 바이너리를 JSON에 넣지 않는다.
- 한 entry가 같은 contents를 다른 entry와 공유하지 않도록 `entries.content_id`에 유일성을 둔다. 첫 버전에서 entry에 연결할 수 있는 type은 `ENTRY_NOTE`로 제한한다. 후속 유형은 실제 기능과 함께 추가한다.
- Spring이 entry의 가계부 소유자와 contents의 `user_id`가 일치하는지 트랜잭션에서 확인한다. 클라이언트가 다른 사용자의 content ID를 붙이거나 type을 임의 변경하지 못하게 한다.
- 메모·사진 변경은 문서와 부모 거래의 예상 버전을 확인하고 같은 DB 트랜잭션에 반영한다. 일반 기록 조회나 후속 공유 응답에 content ID·JSON·파일 키를 그대로 직렬화하지 않는다.
- contents 삭제는 참조와 실행 취소·파일 보존 여부를 확인하는 업무 흐름에서 처리한다. entry의 소프트 삭제만으로 복구용 파일을 즉시 지우지 않는다.

이 구조는 데이터 형식의 다형성을 위한 것이다. JSON을 무제한 자유 입력으로 취급하지 않으며 금액·거래일·분류·소유권은 entries와 관계 컬럼에 유지한다. JSON 구조와 문서 크기를 제한하는 방향은 [PostgreSQL JSON 설계 지침](https://www.postgresql.org/docs/current/datatype-json.html#JSON-DESIGN)을 참고한다.

## 알림 로그와 거래 후보 처리

알림 원문과 진단은 로그로 볼 수 있다. 다만 알림 수집 후 후보가 영속화되기 전까지 입력을 안전하게 인계하는 과정과, 이미 처리한 원천의 중복 식별 정보는 보존한다.

1. 기기는 허용한 금융앱의 알림을 로컬 수집 버퍼에 보존한 뒤 처리를 이어간다. 단순 출력 로그를 업무 큐로 삼지 않는다. 구체 저장 방식은 기기 오프라인 범위와 함께 결정한다.
2. 서버는 알림의 거래 부분마다 `import_candidates`를 만들고, 필요한 후처리가 있다면 `outbox_events`도 같은 트랜잭션에 기록한다. 원천 단위 `source_key`와 `part_key`를 후보 테이블에 유지한다.
3. 수집 로그가 정리돼도 후보는 남는다. `notification_log_id`는 선택 관계이며 로그 삭제 시 참조를 해제할 수 있다. 후보가 처리된 사실·중복 식별을 로그의 보관 기간에 의존시키지 않는다.
4. 중복 비교 후 새로운 결제라면 entries를 생성한다. 같은 결제면 기존 entry에 연결한다. 실제 같은 금액의 별도 결제는 별도 entry로 유지한다.
5. 후보 상태는 `import_candidates.status`에서 `PENDING`, `NEEDS_REVIEW`, `RECORDED`, `LINKED`, `EXCLUDED`, `FAILED`로 관리한다. `RECORDED`·`LINKED`에는 `entry_id`가 필요하며 처리 전 후보는 합계에 포함하지 않는다.

`import_candidates.history`는 사용자 확인·제외·복구·확정 같은 의미 있는 변경을 `{from, to, reason, actor, command_id, at}` 항목으로 추가하는 JSONB 이력 제안이다. 중복 메시지 재전달마다 이력을 추가하지 않는다. 예상 버전으로 동시 수정을 검사하고 동일 명령을 반복 반영하지 않는다. 모든 워커 전달 시도·스택 추적을 이 배열에 쌓지 않으며, 이력의 크기 제한·보관 정책을 구현 전에 정한다. 독립된 이력 검색·감사 요구가 커지면 `import_candidate_history`로 분리하는 기준을 검토한다.

업무 유일성은 `(account_book_id, source_key, part_key)`와 `entries.source_import_id`로 유지한다. 알림 key·금액·가맹점 하나만으로 새 결제를 제거하지 않으며 출처별 사례로 source_key 구성을 검증한다. 초기 공통 Spring/DB 구성에서는 애플리케이션 유스케이스가 importing과 bookkeeping의 공개 명령을 조합하고 거래 생성/연결·후보 상태·이력·필요한 outbox를 하나의 로컬 트랜잭션으로 커밋한다. 각 모듈은 자기 저장소 쓰기를 소유한다. 이 완료 계약의 공통 DB 결합과 향후 비동기 전환 조건은 도메인 경계 문서에 명시한다.

## 아웃박스의 책임

아웃박스는 커밋된 업무 변경에 따른 메시지를 신뢰성 있게 전달하기 위한 저장소다. 후보의 현재 상태·사용자 처리 이력·수신 알림 로그·HTTP 재시도 결과를 대신하지 않는다.

- 후보 저장과 처리 요청 발행이 함께 필요하면 후보 행과 발행 대기 행을 같은 DB 트랜잭션으로 커밋한다. 롤백된 후보의 메시지를 먼저 발행하지 않는다.
- 릴레이는 커밋된 대기 메시지를 읽어 전달하고 확인된 전달 결과를 기록한다. 다중 릴레이의 중복 선점·장애 후 재시도를 위해 lease와 재시도 시각을 설계한다. 전달 수단·브로커·폴링/CDC 구현은 아직 선택하지 않았다.
- 전달 후 발행 완료 표시 전에 장애가 나면 메시지가 다시 전달될 수 있다. 소비자는 메시지 ID와 업무 유일성·후보 상태·버전 검사로 중복 효과를 막는다. 모든 외부 효과에 대한 exactly-once를 보장한다고 표시하지 않는다.
- `outbox_events.status=PUBLISHED`는 전달 완료이며 `import_candidates.status=RECORDED`라는 뜻이 아니다. 두 상태는 서로 다른 수명 주기다.
- outbox의 payload에는 실제 후처리에 필요한 ID·버전·최소 데이터만 담는다. 인증 토큰·전체 알림 원문·개인 메모를 메시지에 복제하지 않는다.
- 같은 aggregate에 순서가 중요한 이벤트는 aggregate ID·버전/순서 기준을 포함하고 소비자가 오래된 메시지를 덮어쓰기 처리하지 않게 한다.

이 구분은 [트랜잭셔널 아웃박스 패턴](https://microservices.io/patterns/data/transactional-outbox.html)의 커밋·릴레이·중복 전달 성질을 따른다. 아웃박스를 선택해도 Kafka·별도 마이크로서비스·MSA를 자동 도입하지 않는다.

## 규칙과 접근 제약

`import_rules`는 자동 입력 전용이다. `type=EXCLUDE` 또는 `CATEGORY`로 동작을 구분하고 앱 범위·키워드·가맹점·실제 알림에 있는 결제수단 조건을 사용한다. 제외가 분류보다 우선하며 같은 우선순위의 상충 분류는 미분류로 남긴다. 한 번의 거래 수정과 ‘앞으로도 적용’ 규칙 저장은 별도 동작이다.

Spring은 검증한 Supabase 토큰으로 users를 결정하고 `account_books.user_id`를 검사한다. 가계부·분류·후보·거래·규칙 참조가 같은 소유 범위인지 확인한다. 익명 사용자에 OAuth를 연결하는 흐름과 기존 계정 충돌은 [인증 설계](auth-design.md)를 따른다.

후속 조회자 응답은 기본 거래·분류·합계만 허용한다. contents·후보/이력·규칙·로그·아웃박스·API 재시도 정보를 조회자에게 반환하지 않는다. Supabase DB 접근 권한과 Spring의 업무 권한을 구분하고 JDBC에 사용자 문맥이 자동 전달된다고 가정하지 않는다.

## 재시도와 데이터 전환

- HTTP 쓰기는 사용자 범위의 request_id로 재시도한다. `api_requests`의 유일성·본문 지문으로 동일 결과 반환과 다른 본문 충돌을 구분한다. 처리 결과와 업무 변경을 같은 DB 트랜잭션에 커밋한다.
- 클라이언트 재시도, 아웃박스 메시지 재전달, 실제로 비슷한 새 결제는 각각 다른 중복 문제다. source_import_id·원천 식별 키·request_id·message ID를 목적에 맞춰 사용한다.
- 기존 프로토타입의 UUID·날짜·금액·내용·메모·사진 파일은 보존한다. 이전 entries_memo 안의 메모·사진은 type이 있는 contents로 매핑하고 entries에 FK를 연결하는 전환 계획을 세운다. 이전 안들은 실제 DB에 적용되지 않았다.
- 후속 sharing 컨텍스트에는 book_sharing·shares·invites를 account_book_id 기준으로 연결한다. 공유 활성·세대는 book_sharing이 소유하고 account_books와 공동 수정하지 않는다. AI 판단 이력은 import_candidates에 연결하는 별도 설계를 그 단계에서 검토한다. 아웃박스를 AI 판단 기록의 원본으로 삼지 않는다.
- 구현 전에 도메인 경계·애그리거트·교차 컨텍스트 계약과 JSON 유형별 스키마·소유권·후보 이력 제한·로그 만료·아웃박스 전달 수단·소비자 멱등성·API 결과 보관 기간을 검토한다. 실제 지원 앱과 익명화한 알림 사례는 파서 구현 전에 필요하다.
- 검증은 기존 데이터 보존, 잘못된 content 유형·다른 소유자 FK 거부, 후보 확정과 outbox 원자성, 커밋 후 장애·중복 전달, 로그 정리 후 중복 방지, 후보 상태와 발행 상태 분리, 제외 복구 이력·메모/사진 비공개를 중심으로 한다.

이번 작업은 설계 문서만 변경했다. 실제 서버·DB·앱 구현 및 위 시나리오의 실행 검증은 수행하지 않았다.
