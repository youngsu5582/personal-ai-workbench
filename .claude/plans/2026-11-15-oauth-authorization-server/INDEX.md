# Plan: OAuth 2.1 인가 서버 1단계 — 콘솔
Created: 2026-11-15
Status: active

결정은 `docs/adr/0005-oauth-authorization-server.md` 에 있다(PR #102, 2026-11-15 머지). 이 문서는 그 1단계를 어떤 순서로 만드는지만 적는다.

## 정해진 것

- 대상은 1단계(콘솔)뿐이다. 2단계(CLI · MCP 클라이언트)는 1단계가 배포된 뒤 따로 시작한다.
- **PR 하나가 관심사 하나다.** PR 마다 OAuth 개념 하나를 만들고, 머지 전에 뜬 서버를 직접 두드려 동작을 본다.
- PR 1 ~ 5 는 기존 로그인(handoff 쿠키 + HS256)을 건드리지 않는다. 전환은 PR 6 에서만 일어난다 — ADR 이 두 방식을 함께 받는 기간을 두지 않기로 했다.
- PR 3 이 ADR 의 검증 지점이다. "Spring Authorization Server 는 회전한 옛 토큰을 기억하지 않는다" 는 전제를 여기서 직접 본다. 다르면 ADR 을 고치고 PR 4 의 설계를 바꾼다.
- PR 마다 확인 스크립트를 `scripts/` 에 남기고, PR 본문에 "내 말로 정리" 를 쓴다 — 무엇을 봤고 예상과 무엇이 달랐는지. 블로그 글의 "직접 확인" 절 재료가 된다.
- 스택 중간에는 배포하지 않는다. 스택을 다 쌓은 뒤 순서대로 머지한다 (덜 만든 인가 엔드포인트가 공개되지 않게. 켜고 끄는 설정 키는 만들지 않는다).
- 역할 — 구현은 AI 가 하고, 영수님은 PR 마다 뜬 서버를 직접 두드려 동작을 확인한다 (2026-11-16 변경).
- `authserver` 는 별도 Gradle 모듈(`module-authserver/`)이다. Gradle 모듈의 폴더에는 `module-` 를 붙여, 루트의 다른 폴더(`docs` · `deploy` · `frontend`)와 구분한다. 패키지와 설정 접두사는 `authserver` 그대로다. 인가 서버 라이브러리는 그 모듈의 `implementation` 이라 앱의 다른 모듈에는 보이지 않는다.
  - `authserver` 는 앱의 다른 모듈을 import 하지 않는다. 앱의 것이 필요하면 `authserver` 가 인터페이스를 선언하고 앱이 구현한다.
  - 테스트는 앱 모듈(`src/test`)에 둔다. 인가 서버의 동작은 앱 전체를 띄워야 드러나고, `.claude/scripts/test.sh` 와 CI 가 앱 모듈의 결과만 모은다.
  - `.claude/conventions.json` 의 `sourceRoot` 는 `src/main/kotlin` 하나다. AI 가 파일을 쓰는 순간의 관례 검사는 `module-authserver/` 아래에 걸리지 않는다.
  - Spring Modulith 의 모듈 검사는 `authserver` 를 여전히 모듈로 본다(일회용 테스트로 확인).
  - 설정 접두사는 `workbench.authserver` 가 아니라 최상위 `authserver` 다. 모듈이 앱에서 떨어져 나갈 때 설정 블록이 그대로 따라가게 한다. 환경변수 이름(`AUTH_…`)은 그대로 둔다.

## 스택

| PR | 브랜치 | 관심사 | 만드는 것 | 직접 확인하는 방법 |
|---|---|---|---|---|
| 1 | `feat/authserver-metadata` | 인가 서버가 밖으로 여는 것 · 비대칭 서명 | `authserver` 모듈 뼈대, RSA 서명 키, 메타데이터, JWKS | `./scripts/oauth-metadata.sh` — 엔드포인트 목록과 공개키가 보인다 |
| 2 | `feat/authserver-code-pkce` | 인가 코드 + PKCE · 연합 로그인 | 콘솔용 클라이언트 등록, Google 로그인을 인가 서버 뒤에 연결 | 브라우저로 인가 요청 → 받은 코드를 토큰과 교환. `code_verifier` 를 틀리게 보내 거절되는 것도 본다. 토큰을 디코드해 `iss` · `aud` · `sub` 를 읽는다 |
| 3 | `feat/authserver-refresh-rotation` | 리프레시 토큰과 회전 · 인가 저장소 | 회전 설정, 해시로 두는 인가 저장소, 낙관적 잠금, 만료 정리 | 리프레시를 두 번 한다. 옛 토큰은 거절된다. 같은 코드 · 리프레시 토큰을 동시에 써도 한 번만 성공한다 |
| 4 | `feat/authserver-reuse-detection` | **보류** — 재사용 감지 · 겹침 시간 | 물러난 토큰 테이블, 판정 로직 | 2단계(CLI · MCP) 전에 올린다. 아래 "보류" 절 |
| 5 | `feat/console-token-mediation` | 토큰 중개 백엔드 · HttpOnly 쿠키 | 콘솔 백엔드의 코드 교환 · 갱신 · 로그아웃 엔드포인트 | `node scripts/console-session.cjs` — 뜬 Chrome 에서 Google 로그인만 하면 쿠키 속성 · 회전 · 옛 쿠키 거절 · 로그아웃 폐기 · 세션 삭제를 스크립트가 본다 |
| 6 | `feat/oauth-cutover` | 리소스 서버의 검증 · 전환 | API 를 JWKS 검증으로, 프런트를 새 흐름으로, handoff · HS256 삭제 | 새로고침해도 로그인이 유지된다. 옛 HS256 토큰은 401 을 받는다 |
| 7 | (미정) | Google 로그인을 인가 서버 쪽으로 | `OidcUserService` · 성공 처리를 `authserver` 로 옮기고 `user` 포트를 뒤집는다. 동작은 바뀌지 않는다 | 전체 테스트 · 로그인 흐름이 그대로 |

## 아직 정하지 않은 것

- 완료 기준 한 문장 — AI 제안: "콘솔을 새로고침해도 로그인이 유지되고, handoff · HS256 코드가 저장소에서 지워졌다"
- 겹침 시간 숫자와 최신 쌍을 암호화하는 키의 설계 (보류 항목을 올릴 때). 접근 토큰 수명은 15분, 리프레시 토큰 수명은 14일로 정했다(PR 3)
- "스택 중간에는 배포하지 않는다" 의 남은 범위 — PR 1 ~ 3 은 12-04 에 머지되어 v2026.12.05(#142)에 들어갔다. AI 제안: PR 5 · 6 을 한 배포로 묶는 것만 남긴다 (PR 5 만 배포돼도 프런트가 부르지 않아 동작은 바뀌지 않는다)

## 구현하며 확인할 것 (PR #102 본문의 미검증 항목)

- Spring 의 JDBC 저장소가 토큰 값을 다시 꺼낼 수 있게 두는지 — 겹침 시간에 같은 쌍을 돌려주는 전제다 (PR 3 · 4)
- ~~콘솔 백엔드가 기동 중 자기 자신에게 메타데이터를 묻지 않도록 엔드포인트를 직접 적어야 하는지 (PR 5)~~ — 직접 적는다. 콘솔 백엔드는 Boot 의 클라이언트 등록(`issuer-uri` 로 메타데이터를 받아 오는 길)을 쓰지 않고, 경로를 `HttpAuthorizationServer` 가 갖는다
- ~~인가 서버의 보안 설정이 기존 `SecurityConfig` 와 충돌 없이 붙는지 (PR 1)~~ — 붙는다. 인가 서버 체인은 자기 엔드포인트만 받고, Google 로그인 시작 경로(`/oauth2/authorization/google`)는 그대로 로그인 체인으로 간다 (`AuthorizationServerMetadataTest`)

## PR 1 에서 정한 것

- 발급자는 Boot 의 표준 키 `spring.security.oauth2.authorizationserver.issuer` 가 `${workbench.auth.issuer}` 를 가리키게 한다. 새 설정 키와 `auth` 모듈 의존(코드)을 만들지 않으려는 것이다. 환경변수 `AUTH_ISSUER` 를 직접 가리키면 안 된다 — local 프로필은 환경변수 없이 `workbench.auth.issuer` 를 직접 정해, 자리표시자가 풀리지 않은 채 기동이 실패한다.
- 테스트 설정은 `application.yaml` 을 읽지 않는다. 그래서 `application.yaml` 의 자리표시자가 프로필에서 풀리는지는 테스트가 잡지 못하고, 직접 띄워야 드러난다.
- 서명 키는 RSA 개인키(PEM 파일) 하나이고 서명 방식은 RS256 이다(`authserver.signing-key` 에 파일 위치를 적는다). Spring Security 가 PEM 을 키로 바꿔 주는 것이 RSA 뿐이라, 이 길로 가면 키를 읽는 코드를 직접 두지 않는다. 처음에는 ES256 + JWK Set 한 줄이었다가 바꿨다 — 이유는 ADR 0005 의 대안 표에 있다.
  - 로컬은 `var/keys/authserver-signing-key.pem` 을 본다(로컬 프로필). 만드는 명령은 `docs/development.md` 에 있다. 워크트리마다 `var/` 가 따로라 키 파일도 따로 만든다.
  - 테스트는 `TestSigningKey` 가 실행할 때마다 키를 만들어 넣는다. 저장소에 개인키를 두지 않는다.
- 등록된 클라이언트는 아직 없다(`AuthorizationServerConfig` 의 빈 저장소). PR 2 에서 콘솔용 클라이언트로 바꾼다.
- 메타데이터는 내주기로 한 것만 알린다. 라이브러리 기본값은 쓰지 않는 grant(`client_credentials` · 토큰 교환)와 인증 방식 다섯 가지, 토큰 조회, DPoP · mTLS 까지 적는다. 내주는 것은 `AuthorizationServerConfig` 의 목록 두 개가 정하고, grant 를 더하는 PR 이 그 목록에도 더한다(PR 3 의 `refresh_token`).
- 토큰 조회 엔드포인트는 접근 규칙으로 막는다. 라이브러리에 끄는 설정이 없다. API 는 JWKS 로 직접 검증한다.
- 라이브러리가 기본으로 켜는 엔드포인트는 여섯이다 — 메타데이터 · JWKS · 인가 · 토큰 · 폐기 · 토큰 조회. 인가 요청 밀어 넣기(PAR) · 기기 인가 · 클라이언트 등록 · OpenID Connect 는 따로 설정해야 켜진다.
- DPoP 는 메타데이터에서만 뺐다. 기능 자체를 끄는 방법은 찾지 못했다. 2단계에서 CLI · MCP 클라이언트를 받기 전에 정리한다.

## PR 2 에서 정한 것

- 콘솔 클라이언트의 `client_id` 는 `workbench-console`, 인증은 `client_secret_basic`, grant 는 `authorization_code` 뿐이다(리프레시는 PR 3). 기밀 클라이언트지만 PKCE 를 요구한다.
- 콜백 주소는 `{발급자}/auth/session/callback` 이다. 로컬은 `http://localhost:8080/auth/session/callback`. 받는 엔드포인트는 PR 5 가 만든다 — 그때까지는 404 다.
- 접근 토큰의 `sub` 는 워크벤치 사용자 UUID 다. `WorkbenchOidcUser` 의 이름을 UUID 로 바꿔, 인가 서버가 `auth` 모듈의 타입을 모른 채 그 이름을 쓴다.
- `aud` 와 수명은 `workbench.auth.audience` · `workbench.auth.access-token-ttl` 을 가리킨다. 어느 쪽이 발급해도 토큰의 모양이 같다.
- 서명 방식과 `kid` 는 따로 정하지 않는다. 라이브러리의 기본이 RS256 이고, 인코더가 서명 키의 `kid` 를 토큰 머리말에 넣는다.
- 로그인 성공 처리(`OAuth2LoginSuccessHandler`)는 인가 엔드포인트로 가다가 온 로그인이면 그 요청으로 돌려보내고 세션을 남긴다. 그 밖에는 지금처럼 handoff 로 간다.
  - `auth` 모듈은 인가 서버 라이브러리를 볼 수 없다. 인가 엔드포인트의 경로는 `authserver` 가 공개한 `AuthorizationServerPaths` 로 안다.
  - Google 로그인(`OidcUserService` · 성공 처리)은 인가 서버의 로그인 단계라 `authserver` 쪽이 제자리다. handoff 가 없어지는 PR 6 에서 옮긴다. 그때 `user` 모듈의 포트는 `authserver` 가 선언한 인터페이스를 앱이 구현하는 방향으로 뒤집는다.
- 콘솔 백엔드(PR 5)는 인가 서버의 클라이언트라 `authserver` 에도 `auth` 에도 넣지 않는다. 새 모듈로 만든다(이름 미정 — 제안 `console`).
- 인가 서버의 발급 기록은 메모리에 있다(라이브러리 기본). 재기동하면 사라진다. PR 3 에서 DB 로 옮긴다.

## PR 2 에서 드러난 것

- 인가 서버는 GET 인가 요청의 파라미터를 쿼리 문자열에서만 읽는다. MockMvc 의 `param()` 은 쿼리 문자열을 만들지 않아 `response_type` 이 없다고 거절된다 — 테스트는 주소에 직접 싣는다.
- `redirect_uri` 의 `localhost` 는 거절되지 않는다(Spring Security 7.1.1, 일회용 테스트로 확인).
- 기존 토큰의 `name` 클레임(표시 이름)은 인가 서버가 발급한 토큰에 없다. 전환(PR 6) 전에 이 클레임을 읽는 곳이 있는지 본다.
- 인가 흐름에서는 로그인 세션이 남는다. 세션이 살아 있는 동안에는 Google 을 다시 거치지 않고 인가 코드가 나온다.

## PR 3 에서 정한 것

- 리프레시 토큰 수명은 14일이다(`authserver.refresh-token-ttl`, 환경변수 `AUTH_REFRESH_TOKEN_TTL`). 접근 토큰은 15분 그대로. 회전할 때마다 수명이 새로 시작하므로, 14일 동안 한 번도 쓰지 않으면 다시 로그인한다.
- 회전은 `TokenSettings.reuseRefreshTokens(false)` 가 켠다. 라이브러리의 기본은 `true` 라 켜지 않으면 같은 리프레시 토큰을 돌려쓴다.
- **발급한 인가의 저장소는 라이브러리의 JDBC 저장소가 아니라 직접 구현한다**(`JdbcAuthorizationService`, 테이블은 `V24__oauth2_authorization.sql`). 라이브러리 것은 토큰 원문 · 접근 토큰 · 로그인 정보를 JSON 으로 통째로 둔다.
  - 토큰은 SHA-256 해시로 둔다. 접근 토큰은 두지 않는다(API 는 서명만 검증하고, 접근 토큰을 조회하거나 폐기하지 않는다).
  - 인가 요청은 `redirect_uri` · PKCE 대조에 쓰는 값만 열로 둔다. 로그인한 사람은 이름(사용자 UUID)뿐이다.
  - 읽은 인가는 토큰 원문을 모른다. 라이브러리가 읽은 인가를 고쳐 다시 저장하므로, 읽을 때 값 자리와 토큰 메타데이터에 같은 해시를 두고, 저장할 때 **값이 메타데이터와 같을 때만** 이미 해시로 본다. 표시를 값에 붙이면 밖에서 같은 표시를 붙여 보낸 값도 해시로 믿게 된다. 라이브러리는 같은 종류의 새 토큰에 옛 메타데이터를 물려주므로(`TokenMetadataCarryOverTest`) 메타데이터만 보고 판단하지 않는다.
- **인가 코드는 리프레시 토큰과 같은 행에 해시로 둔다**(2026-11-21 결론). 다른 구현을 조사했다 — Keycloak 은 Infinispan 캐시(수명은 realm 의 코드 수명, 기본 1분)에 두고 `remove` 로 단일 사용을 보장하고, PingAM 은 토큰 저장소에 만료 속성과 함께 두고 reaper 가 지우고, Redis 기반 구현은 TTL 과 `GETDEL` 을 쓴다. 저장 위치는 갈리지만 **짧은 수명 · 원자적 단일 사용 · 만료된 것의 정리**는 공통이다. 단일 노드 홈서버에 저장소를 더하지 않고 DB 행을 유지하되, 아래 두 가지를 이 PR 에서 보강했다. Google · GitHub 같은 대형 서비스의 방식은 공개 자료를 찾지 못했다.
- **같은 인가를 동시에 고치지 못하게 낙관적 잠금을 건다.** 행에 `version` 열을 두고, 저장소가 읽을 때 버전을 인가의 속성에 실어 `save` 까지 가져간다. 저장은 `where id = ? and version = ?` 이고 갱신된 행이 0 이면 `invalid_grant` 로 거절한다. 인가 코드와 리프레시 토큰의 동시 사용을 모두 막고, 판정을 DB 의 한 문장이 하므로 앱 인스턴스가 여럿이어도 같다.
  - 비관적 잠금(`select ... for update`)을 쓰지 않은 이유: 라이브러리가 찾기와 저장을 따로 부르므로 그 사이를 한 트랜잭션으로 묶으려면 라이브러리 밖의 트랜잭션 경계를 바꿔야 한다. 충돌도 드물다(단일 사용자, 탭 두 개 정도). 또 줄을 세우면 정상 클라이언트의 중복 요청이 라이브러리의 "쓴 코드가 다시 오면 그 코드로 발급된 토큰을 무효로 한다" 규칙에 걸려 이긴 쪽의 토큰까지 무효가 된다.
- **만료된 인가는 `ExpiredAuthorizationCleaner` 가 한 시간마다 지운다.** 기준은 인가 코드와 리프레시 토큰 중 늦은 만료 시각이 지난 행이다. 리프레시 토큰은 갱신할 때마다 만료가 다시 시작하므로 쓰고 있는 인가는 남는다. 설정 키는 만들지 않았다.
- 등록된 클라이언트는 아직 메모리다(`InMemoryRegisteredClientRepository`). 코드에 고정된 하나라 DB 에 둘 이유가 없다.
- 테스트는 Flyway 를 켜지 않으므로 `application-test.yaml` 이 `V24__oauth2_authorization.sql` 을 스키마 초기화로 직접 실행한다(`if not exists` 라 컨텍스트마다 다시 돌아도 된다).

## PR 3 에서 드러난 것

- **ADR 의 검증 지점은 맞았다.** 인가 서버 라이브러리는 회전한 옛 리프레시 토큰을 기억하지 않는다. 옛 토큰을 다시 내면 `invalid_grant` 로 거절되지만 그 사실이 남지 않아 새 토큰은 계속 통했다(라이브러리의 JDBC 저장소 위에서 확인했다). 재사용 감지와 겹침 시간은 직접 만들어야 하고, 지금은 보류했다(아래 "보류" 절). ADR 의 설계는 바꾸지 않는다.
- 라이브러리의 JDBC 저장소로 인가를 DB 에 두면 로그인 정보(`Authentication`)가 JSON 으로 직렬화된다. 메모리 저장소는 하지 않아 PR 2 에서는 드러나지 않았다. `WorkbenchOidcUser` 는 직렬화 허용 목록에 없어 저장이 실패했고, 허용하면 Google 프로필이 DB 에 남는다. 직접 구현한 저장소는 이름 하나만 두므로 해당 없다.
- 라이브러리는 쓴 인가 코드를 지우지 않고 `invalidated` 로 표시한다. 그래서 한 번만 쓸 수 있다. 저장소도 같은 표시 열을 둔다.
- **쓴 인가 코드가 다시 오면 라이브러리가 그 코드로 발급된 토큰을 무효로 한다**(실제 서버에서 확인, 로그 `Invalidated authorization token(s) previously issued…`). 저장소가 그 표시(`refresh_token_invalidated`)를 저장하고 읽어 이후 갱신이 `invalid_grant` 가 된다. 리프레시 토큰의 재사용 감지는 보류 항목이다.
- Basic 인증의 클라이언트 아이디 · 비밀값은 **form 인코딩**해서 헤더에 싣는다(RFC 6749 §2.3.1). 서버가 디코드하므로 `+` · `%` 가 든 비밀값을 그대로 보내면 올바른 코드로도 401 이다. 확인 스크립트는 인코딩하고, 콘솔 백엔드(PR 5)가 토큰 엔드포인트를 부를 때도 같다.
- 라이브러리는 만료된 인가를 지우지 않는다(공개된 기능이 `save` · `remove` · `findById` · `findByToken` 뿐이다). 행은 로그인할 때마다 하나 늘고 갱신은 같은 행을 고친다. 정리는 `ExpiredAuthorizationCleaner` 가 맡는다.
- **같은 인가 코드를 동시에 보내면 전부 성공했다**(실제 서버와 테스트에서 재현: 8개 모두 200, 리프레시 토큰 8개 발급, DB 에는 마지막 저장분 하나). 찾기 → 유효 검사 → 저장이 별개 단계이고 저장이 무조건 덮어써서 생긴 check-then-act 경합이다. 낙관적 잠금으로 막았고 `ConcurrentUseTest` · `ConcurrentRefreshTest` 가 정확히 한 번만 성공하는지 본다. 같은 리프레시 토큰의 동시 갱신도 같은 구조였다(잠금을 끄면 성공이 2번이 되는 것을 확인했다).
- 앱 모듈의 테스트는 인가 서버 라이브러리의 클래스를 컴파일 경로에서 볼 수 없다(빌드 단위 분리의 결과). 저장소를 부르는 대신 SQL 로 테이블을 읽는다.

## PR 5 에서 정한 것 (2026-12-20)

- 콘솔 백엔드는 패키지 모듈 `console` 이다. `authserver` · `auth` 를 import 하지 않는다 — 인가 서버의 클라이언트일 뿐이다.
- 세션 엔드포인트는 `/auth/session` 아래 넷이다. 브라우저와 콘솔 백엔드 사이의 자체 계약이다.
  - `GET /login` — state 와 PKCE 원문(`LoginAttempt`)을 세션에 두고 `/oauth2/authorize` 로 보낸다(S256).
  - `GET /callback` — state 를 대조하고 코드를 토큰으로 바꿔 리프레시 쿠키를 굽고 `/` 로 보낸다. 실패는 모두 `/?login=failed`. **접근 토큰은 넘기지 않는다** — 프런트는 첫 로그인 뒤에도 새로고침 뒤에도 갱신을 불러 받는다(한 길).
  - `POST /refresh` — `{accessToken, tokenType, expiresIn}`(handoff 응답과 같은 모양 · camelCase). 쓸 수 없는 쿠키면 401 이고 **쿠키는 건드리지 않는다**(2026-12-21 수정). 탭 여럿이 같은 쿠키로 동시에 갱신하면 진 탭의 401 이 이긴 탭의 새 쿠키까지 지우기 때문이다(브라우저 재시작으로 탭이 여럿 복원될 때). 쓸 수 없는 쿠키는 다음 로그인이 덮는다. 진 탭은 프런트가 잠깐 뒤 한 번 더 갱신해 이긴 탭의 쿠키로 성공한다(PR 6).
  - `POST /logout` — 폐기 엔드포인트(RFC 7009)를 부르고 쿠키를 지운다. 쿠키가 없어도 204.
- 리프레시 쿠키 `wb_refresh` 는 HttpOnly · Secure · SameSite=Strict · `Path=/auth/session` · **14일 지속 쿠키**다(수명은 `authserver.refresh-token-ttl` 을 가리킨다). 갱신 · 로그아웃에 CSRF 토큰을 두지 않는 근거가 SameSite=Strict 다.
- **콜백에서 세션을 지운다**(성공 · 실패 모두). 인가 서버가 Google 로그인을 기억하던 것도 함께 지워져, 로그아웃 뒤 다시 로그인하면 Google 을 거친다.
- 인가 서버를 부르는 포트는 `console/domain/AuthorizationServer`, 구현은 `HttpAuthorizationServer` 다. `.claude/conventions.json` 에 포트 끝말 `AuthorizationServer` 와 구현 접두사 `Http` 를 더했다.
  - 토큰 · 폐기 엔드포인트는 서버끼리 부르는 주소(`workbench.console.authorization-server-uri`, 기본 `http://localhost:${server.port}`)로 부른다. 공개 주소로 부르면 바깥 입구를 돌아 들어온다.
  - 인가 엔드포인트는 브라우저가 가는 곳이라 상대 경로(`/oauth2/authorize`)다. ADR 이 떼어 내도 같은 호스트라고 정했다.
  - `invalid_grant` 는 `null`(다시 로그인), 그 밖의 실패(비밀값 · 서버 무응답)는 예외로 500 이다.
- 설정은 `workbench.console` 이고 새 환경변수 · Secret 이 없다. 비밀값 · redirect_uri · 쿠키 수명 · Secure 는 인가 서버와 `auth` 의 값을 가리킨다.
  - 무엇에 대한 값인지 묶음으로 나눈다 — `client`(인가 서버에 등록된 콘솔 클라이언트, `authserver.console` 과 짝) · `authorization-server-uri` · `refresh-cookie`. 콘솔 백엔드에 일이 늘면 묶음을 더한다(2026-12-21 결정).
  - 이름은 `ConsoleProperties` 다. `AuthClientProperties` 는 `auth` 모듈의 `AuthProperties` 와, 앱의 다른 OAuth 클라이언트(Google 로그인)와 헷갈리고, 쿠키 값은 클라이언트 설정이 아니다.
- 세션에서 시도를 두는 칸의 이름은 `LoginAttempt` 의 전체 이름이다. 세션은 Spring Security 와 함께 쓰는 Map 이라 패키지 이름 관례로 부딪침을 피하고, 문자열로 적지 않아 타입을 옮기면 따라간다.
- 테스트는 콘솔 백엔드의 HTTP 호출을 `MockMvcClientHttpRequestFactory`(`org.springframework.test.web.servlet.client`)로 같은 컨텍스트의 인가 서버에 보낸다(`SharedTestConfig`). 포트를 열지 않고 컨텍스트가 늘지 않는다.
- `document.cookie` 로는 HttpOnly 를 확인할 수 없다 — 쿠키 경로가 `/auth/session` 이라 HttpOnly 가 아니어도 `/` 에서는 보이지 않는다. 개발자 도구의 HttpOnly 열로 본다.

## PR 6 에서 정한 것 (2026-12-21, 시작 전)

- **범위는 전환만이다** — API 의 JWKS 검증, 프런트의 새 흐름, handoff · HS256 삭제. Google 로그인을 `authserver` 로 옮기고 `user` 포트를 뒤집는 일은 PR 7 로 뺐다. 큰 PR 에 동작이 바뀌지 않는 구조 이동이 섞이면 리뷰 · 되돌리기가 어렵다.
- **API 는 JWKS 를 HTTP 로 받는다**(`/oauth2/jwks`). ADR 의 "API 는 JWKS 로만 검증한다" 그대로이고, 나중의 MCP 서버(외부 리소스 서버)와 같은 방식이다. 같은 프로세스에서 공개키를 꺼내 쓰는 길은 `auth` 가 `authserver` 타입에 기대게 되어 택하지 않았다.
- **`AUTH_JWT_SECRET` 을 코드 · `application.yaml` · `.env.example` · `deploy/overlays/home/runtime.env.example` 에서 지운다**(사용자 확인). 홈서버 Secret 의 실제 값은 배포가 자리 잡은 뒤 영수님이 지운다.
- 옛 토큰의 `name` 클레임은 읽는 곳이 없다(확인). 비활성 사용자는 이미 요청마다 막힌다(`OwnerContextArgumentResolver`).
- 테스트 14개 클래스가 `TokenService` 로 HS256 토큰을 만든다 — 테스트 서명 키로 RS256 에 서명하는 도우미로 바꾼다. `scripts/dev-token.sh` 도 로컬 서명 키로 RS256 에 서명한다(개발 전용 엔드포인트를 두지 않는 원칙 그대로).
- 인가 요청 밖에서 들어온 Google 로그인(옛 북마크)은 `/auth/session/login` 으로 보낸다.
- 작업 자리는 `.claude/scripts/worktree.sh` 로 만든 워크트리 `oauth-cutover` 이고 base 는 `feat/console-token-mediation`(#143)이다.

## 보류 — 재사용 감지 · 겹침 시간 (2단계 CLI · MCP 전에 올린다)

리프레시 토큰의 재사용 감지(옛 토큰이 다시 오면 그 인가를 폐기)와 겹침 시간(회전 직후 같은 쌍을 다시 돌려줌), 최신 쌍을 암호화하는 키는 1단계 전환 뒤로 미룬다(2026-11-21 결정).

- **이유**: ADR 이 재사용 감지가 필요하다고 이유를 든 것은 *CLI · MCP 가 공개 클라이언트*라서다. 1단계의 클라이언트는 콘솔 백엔드(비밀값이 있는 기밀 클라이언트)이고 리프레시 토큰은 HttpOnly 쿠키에 있어 위협이 작다. 회전과 낙관적 잠금만으로 옛 토큰의 거절은 원자적으로 지켜진다.
- **알려진 한계**: 1단계 배포 뒤에는 서버가 리프레시 토큰의 탈취를 감지하지 못한다. 공격자가 먼저 갱신하면 그쪽 계열이 유지되고 서버는 알아채지 못한다.
- ADR 의 "클라이언트마다 동작을 다르게 두지 않는다" 와 일시적으로 어긋난다.
- 탭 두 개가 동시에 갱신하면 늦은 쪽이 한 번 `invalid_grant` 를 받는다. 감지가 없으니 인가는 폐기되지 않고, 첫 탭이 받은 새 쿠키로 다시 하면 된다. 콘솔 백엔드는 이때 쿠키를 건드리지 않고(PR 5), 프런트가 한 번 더 갱신한다(PR 6). 겹침 시간이 들어오면 이 재시도가 필요 없어진다.
- **올릴 때의 방향(잠정)**: 겹침 안에서는 서버가 방금 발급한 쌍을 다시 돌려준다. 클라이언트와 노드가 늘어도 한 곳에서 풀고, 계열이 한 줄이라 판정이 단순하다. 이를 위해 최신 쌍은 암호화해서 두고 물러난 토큰은 해시로 둔다(열을 더하는 마이그레이션). 그 전에 겹침 시간 숫자와 키 설계를 정한다.

## PR 2 에서 주의했던 것 (해결)

- `auth` 모듈의 `JwtEncoder` 빈(HS256)이 이미 있다. 인가 서버는 빈으로 등록된 `JwtEncoder` 를 찾아 토큰 서명에 쓰므로, 그대로 두면 접근 토큰이 HS256 으로 나간다. 토큰 인코더를 인가 서버가 직접 만들어야 한다.
- 로그인하지 않은 사람이 인가 엔드포인트에 오면 Google 로그인으로 보내는 진입점이 인가 서버 체인에 없다.
- 등록된 클라이언트가 없는 PR 1 의 메타데이터는 `authorization_code` 와 `client_secret_basic` 을 알린다. PR 2 가 등록하는 콘솔 클라이언트가 이 둘만 쓰게 한다.
- 로그인하지 않은 요청을 Google 로그인으로 보내는 것은 인가 엔드포인트뿐이다. 나머지는 401 로 답한다.

## 배포 전에 할 것

- ~~서명 키 파일을 홈서버 Secret 으로 만들어 파드에 파일로 붙이고, `AUTH_SIGNING_KEY` 에 그 위치를 적는다.~~ — #131 (2026-11-22)
- PR 5 는 새 환경변수 · Secret 이 없다. 콘솔 백엔드는 `AUTH_CONSOLE_CLIENT_SECRET` 을 인가 서버와 함께 쓴다.
- 홈서버 Secret(`runtime.env`)에 `AUTH_CONSOLE_CLIENT_SECRET` 을 넣는다. 없으면 기동이 실패한다.

## Progress

- [x] ADR 0005 머지 — PR #102, merge `e372c59` (2026-11-15)
- [x] 계획 · PR 1 워크트리 (2026-11-15)
- [x] PR 1 준비 — 의존성 한 줄, 확인 스크립트 `scripts/oauth-metadata.sh`
- [x] PR 1 구현 — `authserver` 모듈 뼈대 · RSA 서명 키 · 메타데이터 · JWKS
- [x] PR 1 직접 확인 — 서버를 띄워 `./scripts/oauth-metadata.sh` 로 메타데이터와 공개키를 봤다 (2026-11-16). `response_types_supported` 는 `code` 뿐이고 `code_challenge_methods_supported` 는 `S256` 뿐이다. JWKS 에 `d` 는 없다
- [x] PR 1 머지 — #106, merge `b184ca0` (2026-11-21). Codex P1 한 건은 "plan 의 진행 목록은 세션 메모" 라는 이유로 반영하지 않고 답글을 남긴 뒤 resolve 했다
- [x] PR 2 구현 — 콘솔 클라이언트 등록 · 접근 토큰 발급 · Google 로그인 뒤 인가 요청으로 복귀. 전체 테스트 통과 (2026-11-21)
- [x] PR 2 직접 확인 (2026-11-21) — 로컬 서버 + 임시 PostgreSQL, 실제 Google 로그인. 접근 토큰은 RS256 · `sub` 는 사용자 UUID · `aud` `workbench-api` · 수명 900초. 로그인 없는 인가 요청은 Google 로그인으로, 쓴 코드는 `invalid_grant`. `--wrong-verifier` 는 돌리지 않았다
- [x] PR 3 구현 — 리프레시 토큰 · 회전 · 해시로 두는 인가 저장소. 전체 테스트 통과 (2026-11-21)
- [x] PR 3 직접 확인 (2026-11-21) — 코드 → 토큰 200, 갱신 200(새 토큰이 이전과 다름), 옛 토큰 400, 새 토큰으로 다시 갱신 200. DB 는 로그인당 한 행이고 갱신은 같은 행의 해시를 덮어쓰며 토큰 원문이 없다
- [x] 동시 사용 틈을 재현하고 낙관적 잠금으로 막았다 · 만료된 인가 정리를 넣었다 (2026-11-21). 전체 테스트 통과. 실제 서버에서도 같은 코드 8개 동시 → 1개 성공, 같은 리프레시 토큰 8개 동시 갱신 → 1개 성공, `version` 2, 해시 일치
- [x] PR 2 · 3 머지 — #107 · #111 (2026-12-04). 배포 PR #142(v2026.12.05)에 들어갔다
- [ ] #107 · #111 본문의 "내 말로 정리" — 영수님이 쓴다
- [x] PR 5 구현 — `console` 모듈 · 세션 엔드포인트 넷 · 리프레시 쿠키 · `ConsoleSessionTest` (2026-12-20)
- [x] PR 5 테스트 — 전체 701개 통과 (2026-12-21)
- [x] PR 5 직접 확인 (2026-12-21) — 로컬 서버 + 임시 PostgreSQL, 실제 Google 로그인, `scripts/console-session.cjs` 20/20. 쿠키는 HttpOnly · Strict · `/auth/session` · 14일이고 경로 안의 페이지에서도 `document.cookie` 에 없다. 갱신마다 쿠키가 바뀌고 옛 쿠키 · 폐기된 토큰은 401, 다시 로그인하면 Google 로 간다. DB 는 로그인당 한 행(`version` 4, 해시만)
- [x] PR 5 열기 — #143 draft (2026-12-21)
- [ ] #143 본문의 "내 말로 정리" — Claude 초안이 있다. 영수님이 다시 쓴다
- [ ] PR 6 (PR 4 는 보류)
- [ ] `docs/roadmap.md` 의 "OAuth 인가 서버 … 구현은 아직" 을 PR 6(전환)에서 고친다 — 사용자가 보는 동작이 바뀌는 것은 그때다

## Resume Point

PR 1 ~ 3 은 main 에 머지됐다(#106 · #107 · #111). PR 5 는 브랜치 `feat/console-token-mediation`(base `origin/main` `05fdca3`)에서 구현했고, 작업 폴더는 orca 워크스페이스 `bluegill` 이다.
테스트와 직접 확인이 끝났고 #143(draft)을 열었다(2026-12-21). 다음 할 일: CI · 리뷰 확인 → "내 말로 정리"(영수님) → ready. PR 5 · 6 을 한 배포로 묶을지 정한다.
PR 4(재사용 감지 · 겹침 시간)는 보류했다 — 위 "보류" 절. PR 6 은 PR 5 의 엔드포인트를 프런트가 쓰게 바꾸고 handoff · HS256 을 지운다.

## Files

- INDEX.md — 이 문서
