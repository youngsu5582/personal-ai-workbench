# Plan: 사용량 — Provider · 모델로 거르기
Created: 2026-12-05
Status: paused

## 결정 (2026-12-05)
- **하나 골라 거른다.** 고르면 그래프가 그것만 보여 준다. 모델별 선을 겹쳐 그리는 것은 하지 않는다 — 일별 응답의 모양이 바뀌는 결정이라 실제로 필요해질 때 한다
- **Provider 와 모델 둘 다로 거른다.** Provider 만 고르면 그 Provider 의 모든 모델 합계, 모델까지 고르면 그 모델만. 모델 이름은 Provider 끼리 겹칠 수 있어 모델은 Provider 와 함께만 받는다
- **서비스별(`/api/usage/daily`) 과 전체 합계(`/api/usage/total/daily`) 둘 다.** 일별 묶음 쿼리가 같은 모양이라 조건을 함께 건다

## 설계 초안
- 인자: 선택 `provider` · `model`. `model` 만 오고 `provider` 가 없으면 400 (요청 바인딩에서 거른다)
- 없는 Provider · 모델은 400 이 아니라 빈 `buckets` 다. 그 기간에 호출이 없었던 것과 같다
- 쿼리: `ProviderCallRepository` 의 native query 두 개에 `provider` · `model` 조건을 더한다
  - WHERE 의 앞 조건(`workspace_uuid` · `owner_user_uuid` + `called_at`)이 그대로라 기존 인덱스를 탄다. 새 인덱스는 `EXPLAIN ANALYZE` 를 보고 정한다
  - native query 에 null 인 인자를 넘기면 PostgreSQL 이 타입을 못 정한다(`could not determine data type of parameter`). `cast(:provider as varchar) is null or ...` 로 쓰거나 쿼리를 나눈다 — 미검증
- 콘솔: 사용량 화면에 Provider · 모델 고르는 칸. 고를 목록은 같은 기간의 `/api/usage` 응답 `byModel` 에서 만든다 (새 API 없음)

## 열린 질문 (구현 전에 정한다)
- **KPI 카드 · "지난 기간 대비" 도 거를까.** 그래프만 거르면 위 숫자와 아래 그래프가 어긋난다
  - 추천: `/api/usage` · `/api/usage/total` 에도 같은 인자를 더한다. 화면에서 `byModel` 을 골라 더하면 금액 덧셈이 JS 부동소수를 거친다(직전 plan 이 일별 묶음을 서버에서 한 이유와 같다)
  - 그러면 인자가 붙는 엔드포인트가 넷이 된다
- 모델 비용 비중 패널: 모델을 고르면 한 줄만 남는다. 숨길지 그대로 둘지
- 고른 값을 주소(쿼리 문자열)에 남길지 — 새로고침 · 링크 공유 때 유지

## Progress
- [x] 표시 방식 · 거르는 단위 · 범위 결정
- [ ] 열린 질문 정하기
- [ ] API · 테스트 (`UsageApiTest` — 거르기 · 모델만 오면 400 · 없는 값은 빈 결과 · 서비스 격리 유지)
- [ ] `EXPLAIN ANALYZE`
- [ ] 콘솔 · 브라우저 테스트
- [ ] 로드맵 "아직" 에서 걸어온 길로

## Resume Point
결정 셋은 끝났다. 구현을 시작할 때 "열린 질문" 셋을 먼저 정하고, 일별 API 에 인자를 더하는 것부터 한다.

## Files
- INDEX.md — 이 파일
