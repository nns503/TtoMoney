# 또머니 익명 인증과 OAuth 연결 설계

> 2026-12-05 이후 첫 버전은 기기에 저장하며 로그인 없이 시작한다. 이 문서는 후속 계정 연결 설계의 참고안이다. [현재 첫 버전 설계](android-ledger-design.md#local-first)

2026-11-02. 사용자 방향: 초기에는 기기에서 바로 쓰고 Supabase Auth를 통해 후속 OAuth 연결이 자연스럽게 확장되도록 한다. 아래는 그 방향을 구체화한 설계 제안이다. 실제 Auth 설정·SDK·서버·DB는 이번에 변경하지 않았다.

## 인증의 역할

앱은 Supabase Auth에서 익명 사용자 세션을 발급받는다. 사용자가 이메일이나 OAuth 화면을 거치지 않아도 서버가 검증할 사용자 ID를 갖게 하는 방식이다. 이후 OAuth 인증 수단을 현재 사용자에 연결하는 흐름을 사용한다. 익명 사용자 생성과 OAuth identity 연결은 Supabase가 제공하는 기능이며 수동 연결 설정이 필요하다. [공식 익명 인증](https://supabase.com/docs/guides/auth/auth-anonymous), [인증 수단 연결](https://supabase.com/docs/guides/auth/auth-identity-linking).

```mermaid
sequenceDiagram
    participant A as Android 앱
    participant S as Supabase Auth
    participant B as Kotlin Spring API
    participant D as Supabase PostgreSQL
    A->>S: 익명 세션 생성 또는 기존 세션 재사용
    S-->>A: 사용자 UUID와 세션
    A->>B: Bearer access token으로 초기화 요청
    B->>B: 토큰 검증 후 사용자 식별
    B->>D: 사용자 프로필과 기본 가계부 조회 또는 생성
    D-->>B: 기존 가계부 또는 새 가계부
    B-->>A: 사용자와 가계부 초기화 결과
    Note over A,S: 후속 OAuth 연결
    A->>S: 현재 익명 세션에서 identity 연결 시작
    S-->>A: 외부 인증 완료 후 연결된 세션
    A->>B: 갱신 토큰으로 현재 사용자 재확인
    B->>D: 같은 사용자와 가계부 조회
```

## 세 종류의 식별자

| 식별자 | 의미 | 소유권과의 관계 |
| --- | --- | --- |
| `installation_id` | 앱 설치 인스턴스의 로컬 UUID. 하드웨어 ID·광고 ID·이메일을 쓰지 않음 | 기기 작업·전송 출처를 구분하는 정보. 로그인 자격 증명이나 데이터 소유자로 사용하지 않음 |
| Supabase `auth.users.id` | 익명 단계부터 발급되는 Auth 사용자 UUID | 검증한 토큰 `sub`와 매핑. 같은 사용자에 OAuth를 연결하는 경로에서는 이 ID 유지 여부를 확인 |
| `users.id` | 앱 업무 모델 내부의 안정된 UUID | `account_books.user_id`의 참조 대상. OAuth 제공자나 이메일이 바뀌어도 가계부 FK를 다시 만들지 않음 |

처음에는 설치 인스턴스에서 익명 사용자 하나를 사용하는 기본안이다. 이를 물리적 기기와 사용자가 영구히 1:1이라는 보장으로 해석하지 않는다. 세션을 잃거나 앱을 다시 설치하면 새 익명 사용자가 생길 수 있고, 후속 계정 연결 후에는 여러 기기에서 같은 사용자로 들어올 수 있다.

## 사용자 테이블 변경 제안

- Supabase 관리 `auth.users`와 `auth.identities`가 익명 사용자·OAuth identity를 담당한다. Google·Kakao별 사용자 테이블이나 비밀번호 테이블을 앱에서 복제하지 않는다.
- `users(id, auth_user_id, name, created_at, updated_at)`를 둔다. `auth_user_id`는 `uuid NOT NULL UNIQUE`이며 `auth.users(id)`를 참조한다. Auth 삭제가 가계부 자동 삭제로 이어지지 않게 FK 삭제 정책을 명시하고 계정 삭제는 별도 업무 흐름으로 설계한다.
- 이전의 범용 `auth_issuer`, `auth_subject` 컬럼 제안은 이번 Supabase Auth 방향에서 `auth_user_id`로 구체화한다. 검증할 프로젝트 issuer는 서버 설정에 고정한다.
- `account_books.user_id`는 계속 `users.id`를 참조한다. OAuth 연결 성공 시 거래나 가계부의 소유자를 변경하는 API를 호출하지 않는다.
- 첫 서버 초기화 요청은 `auth_user_id` 유일성으로 중복 프로필을 막고, 기본 가계부 생성도 같은 서버 트랜잭션에서 사용자별로 직렬화한다. 재시도에서 기본 가계부가 늘어나면 실패다.
- 별도 서버 `devices` 테이블은 기기별 세션 관리·작성 단말 제한 같은 실제 기능이 필요해질 때 추가한다. 현재 데이터 소유자를 기기 ID로 만드는 설계는 채택하지 않는다.

## 처음 사용하는 흐름

1. 저장된 세션이 있으면 복원하고 필요할 때 갱신한다. 정상 세션이 있는데 앱을 열 때마다 익명 사용자를 새로 만들지 않는다.
2. 세션이 전혀 없는 최초 온라인 실행에서 익명 인증을 시작한다. 토큰 갱신의 일시적 실패를 새 계정 생성으로 처리하지 않는다.
3. Spring에 검증 가능한 access token으로 요청해 현재 사용자와 기본 가계부를 초기화한다. 클라이언트 본문의 UID·익명 여부·설치 ID로 사용자를 정하지 않는다.
4. 처음부터 오프라인인 경우는 기기 저장 지원 범위에 따라 임시 로컬 기록을 제안한다. 서버에 저장됐다고 표시하지 않으며 연결 후 인증된 소유자에게 명시적으로 이전한다. 이 오프라인 동작은 아직 별도 결정 사항이다.

화면에서 별도 회원가입 절차를 강요하지 않는 것과 서버 인증이 없는 것은 구분한다. 토큰과 갱신 정보는 안전한 기기 세션 저장소로 관리하고 로그·공유 문서에 넣지 않는다. Android SDK와 실제 보관 방식은 구현 단계에서 확인한다.

## 후속 OAuth 연결

새 계정으로 로그인하는 동작과 현재 계정에 인증 수단을 연결하는 동작을 구분한다. 기본 경로는 현재 익명 세션을 유지한 상태에서 Supabase identity linking을 사용하는 것이다.

- OAuth 제공자 설정·수동 연결 활성화·등록된 redirect URI와 Android 앱 복귀 경로를 구성한다. 모바일 인증 상태·콜백 검증은 SDK 문서에 맞춰 구현한다.
- 성공 후 세션과 사용자 정보를 재조회하고 기존 Auth 사용자 ID와 앱 사용자 ID가 유지됐는지 확인한다. 취소·실패 시 기존 익명 가계부와 세션을 유지한다.
- 같은 ID의 연결 경로에서는 `account_books.user_id`나 `entries.account_book_id`를 이동하지 않는다. 식별자가 예상과 다르면 자동 소유권 변경 없이 오류 또는 기존 계정 로그인 경로로 분리한다.
- OAuth 제공자별 비밀 키나 Auth 관리자 키를 Android 앱에 넣지 않는다. 공급자 추가는 Supabase Auth 설정과 연동 흐름에서 처리한다.

**기존 계정 충돌은 별도 문제다.** 선택한 OAuth identity가 이미 다른 Supabase 사용자에게 연결된 경우 일반적인 identity 연결과 데이터 통합을 같은 작업으로 처리하지 않는다. 공식 문서도 기존 계정과의 데이터 충돌 해결을 별도 작업으로 설명한다. [기존 계정 충돌](https://supabase.com/docs/guides/auth/auth-anonymous#resolving-identity-conflicts).

첫 OAuth 연결 단계의 기본안은 자동 병합을 제공하지 않는 것이다. 기존 계정이 있다는 사실을 안내하고, 익명 기록을 보존한다. 향후 이전 기능이 필요하면 두 계정에 대한 권한 증명·사용자 선택·중복 거래와 규칙 충돌·재시도를 서버에서 별도로 설계한다. 이메일 문자열·설치 ID만으로 소유자를 변경하지 않는다.

## Spring의 검증과 업무 권한

- 인증 발급·갱신·OAuth 연결은 Supabase Auth, 가계부 API·업무 권한은 Spring이 담당한다. 앱의 Auth 접속과 앱의 업무 API 접속을 구분한다.
- Spring Security Resource Server에서 프로젝트의 서명 방식에 맞춰 access token 서명·허용 알고리즘·issuer·예상 audience·유효기간·사용자 subject를 검증한다. JWT를 단순히 디코딩하는 것으로 인증을 대체하지 않는다.
- 비대칭 서명 키를 사용하는 프로젝트는 Supabase JWKS를 검증에 사용한다. Spring의 기본 허용 알고리즘이 실제 Supabase 키와 맞는지 확인하며, 기존 대칭 키 프로젝트에는 동일한 공개키 검증 설정을 그대로 적용하지 않는다. [Supabase JWT 검증](https://supabase.com/docs/guides/auth/jwts), [Spring JWT 검증](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html).
- 검증된 `sub`로 `users.auth_user_id`를 조회하고 `account_books.user_id`를 검사한다. `installation_id`나 요청 본문에 담긴 UID를 인증으로 사용하지 않는다.
- 익명 사용자도 Supabase 인증 사용자라는 점을 고려한다. 후속 공유를 계정 연결 완료 사용자로 제한하는 정책은 신뢰할 수 있는 사용자 상태와 갱신된 토큰으로 검증하는 안이며 공유 단계에서 확정한다. 사용자 수정 가능한 메타데이터를 권한 기준으로 쓰지 않는다.
- JDBC 연결에 Auth 사용자 문맥이 자동으로 들어간다고 가정하지 않는다. DB 접근 권한과 Spring의 소유권 검증을 별도로 적용한다.

## 복구와 수명

익명 세션을 잃은 경우 같은 기기·이메일 없는 설치 ID만으로 서버의 기존 익명 계정을 복구할 수 있다고 안내하지 않는다. 데이터가 서버에 남아 있는 것과 접근 권한을 복구할 수 있는 것은 다른 상태다. 후속 OAuth 연결을 기기 변경·재설치 이후 다시 접근할 수 있는 수단으로 안내한다. [익명 인증의 제약](https://supabase.com/docs/guides/auth/auth-anonymous).

Supabase Auth의 익명 사용자 정리 예제 SQL을 업무 데이터 보관 정책으로 그대로 사용하지 않는다. 사용 중인 가계부의 소유자와 삭제 정책을 확인하지 않은 대량 계정 정리를 구현하지 않는다. 세션 상실·로그아웃 UI·계정 삭제 정책은 구현 전 UX 검토에 연결한다.

## 구현 전 확인과 완료 조건

| 시나리오 | 확인할 결과 |
| --- | --- |
| 첫 실행·재실행 | 익명 사용자·프로필·기본 가계부가 한 번 생성되고 재실행에 재사용됨 |
| 네트워크 단절·토큰 갱신 실패 | 새 사용자나 가계부를 임의로 만들지 않고 기존 기기 데이터 보존 |
| OAuth 연결 성공 | Auth 사용자·앱 사용자·가계부·거래 ID와 금액·메모·사진 관계 유지 |
| OAuth 취소·실패 | 익명 세션과 기록을 계속 사용할 수 있음 |
| 기존 OAuth 계정 충돌 | 다른 계정으로 자동 합치거나 기존 기록을 덮어쓰지 않음 |
| API 위조·다른 사용자·설치 ID 변경 | 유효하지 않은 토큰·다른 사용자의 가계부 접근 거부 |
| 익명 세션 상실·재설치 | 기존 기록 복구를 보장하는 잘못된 안내가 없음 |

현재는 설계 확인이며 위 시나리오를 실행한 결과가 아니다. Supabase 익명 인증·수동 identity linking 실제 설정, Android SDK 버전·redirect 구성, 프로젝트 서명 키·토큰 검증, 기존 계정 충돌 UX는 각 구현 전에 확인한다.
