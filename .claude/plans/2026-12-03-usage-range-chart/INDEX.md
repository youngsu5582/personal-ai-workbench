# Plan: 사용량 — 기간 선택과 일별 그래프
Created: 2026-12-03
Status: active

## 결정
- 화면: 캔버스 A 안 (https://claude.ai/artifact/N5AndwGrjTZASrJoGC6Y2Y#artboard-Main) — 기간 버튼(이번 달 · 7 · 30 · 90일 · 직접 선택) · 추이선 붙은 KPI 카드 · 성공/실패 쌓은 일별 막대 · 모델별 비용 비중
- 차트는 라이브러리 없이 SVG 로 직접 그린다
- 날짜 경계는 브라우저 시간대. 프론트가 `zone`(IANA) 을 보내고 서버가 그 시간대 날짜로 자른다
  - 브라우저가 UTC 시간 묶음을 날짜로 다시 더하지 않는 이유: 비용 덧셈이 JS 부동소수를 거친다 (`UsageController` 가 금액을 문자열로 내는 이유와 같다)
- 새 API: `GET /api/usage/daily` · `GET /api/usage/total/daily` (기존 `/api/usage` · `/api/usage/total` 의 짝)
  - `from` · `to` · `zone` 필수. `zone` 은 `ZoneId` 바인딩이라 잘못된 값은 400. `from >= to` · 92일 초과도 400
  - 응답: `{ from, to, zone, unit: "day", buckets: [{ start, calls, succeededCalls, failedCalls, costUsd(문자열), costKnownCalls, costComplete }] }`
  - `unit` · `buckets` · `start` 로 이름 지은 이유: 나중에 범위가 길면 서버가 월 단위로 묶어도 계약이 그대로다
  - 호출이 있던 날만 온다. 빈 날 채우기는 화면이 한다 (0 건 = 비용 0 확정)
- 쿼리: native query (HQL 에 파라미터 시간대 변환이 없다). `cast(called_at at time zone :zone as date)` 를 서브쿼리에서 만들고 바깥에서 group by
  - WHERE 는 원래 컬럼만 써서 `(workspace_uuid, called_at)` · `(owner_user_uuid, called_at)` 인덱스를 탄다
- DTO: `DailyUsageRow`(domain, 인터페이스 프로젝션) → `DailyUsageView`(application) → `DailyUsageResponse`(api). 모두 usage 모듈 안
- KPI 합계는 일별을 더하지 않고 기존 `/api/usage` 를 같은 `from`·`to` 로 부른다. "지난 기간 대비" 는 같은 길이 이전 구간으로 한 번 더 부른다
- 대시보드의 `UsagePanel` 은 "이번 달" 고정
- PR 하나, 커밋은 일별 API → 기간 선택 → 그래프

## Progress
- [x] 일별 API: Repository 쿼리 · Service · Controller · `UsageApiTest` (시간대 경계 · 미확정 비용 · 서비스 격리 · 400) — 전체 639 통과
- [x] `EXPLAIN ANALYZE` (70 만 건 · 서비스 200 · 90 일): 서비스 범위는 `idx_provider_calls_workspace_called`, 사용자 범위는 `idx_provider_calls_owner_called` 에 두 컬럼 다 Index Cond. 각 약 11~13ms → PR 본문
- [x] 테스트 스키마(ddl create-drop)에 workspace 인덱스가 빠져 있던 것 보충 (`ProviderCall` `@Table`)
- [x] 콘솔: 기간 선택 · 일별 막대 · KPI 추이선 · 직전 기간 대비 · 모델 비용 비중 — Codex 가 `frontend-spec.md` 로 구현, Claude 리뷰
- [x] 리뷰 반영: 금액을 소수 여덟 자리 그대로 보이던 것(기존 `UsagePanel` 포함)을 끝의 0 만 지워 보인다 · 경고 토큰 hex 로
- [x] 브라우저 테스트(모의 API) 60 통과 · 로드맵
- [x] 실서버 확인: 임시 DB 에 60 일치 호출을 넣고 bootRun + vite 로 30 일 화면 — 막대 30 · 콘솔 오류 0 · 응답 금액이 실제로 여덟 자리임을 확인
- [ ] 브랜치 이름 `feat/cost-usage` 로 바꾼 뒤 push · PR

## 나중에
- 합계 금액이 `$2.282785` 처럼 길다. 반올림 표기(문자열로)를 할지는 따로 정한다
- 범위가 92일을 넘으면 서버가 `unit: "month"`(또는 week) 로 묶어 보낸다. 화면은 단위별 빈 구간 채우기 · 축 이름표만 늘린다

## Resume Point
구현 · 확인 끝. 브랜치를 `feat/cost-usage` 로 바꿔 push · PR 하고 리뷰를 기다린다.

## Files
- INDEX.md — 이 파일
- frontend-spec.md — 콘솔 작업 명세 (Codex 용)
- design-a.png — 캔버스 A 안 스크린샷
