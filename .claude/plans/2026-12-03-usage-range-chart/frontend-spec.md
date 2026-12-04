# 콘솔 사용량 — 기간 선택과 일별 그래프 (프론트 작업 명세)

이 문서만 읽고 작업할 수 있게 쓴다. 백엔드는 끝났다(커밋 `9ec7135` · `c151bc6`). **백엔드 · DB 는 건드리지 않는다.**

- 디자인 참고: `design-a.png` (같은 폴더). 원본 캔버스: https://claude.ai/artifact/N5AndwGrjTZASrJoGC6Y2Y#artboard-Main
  - PNG 의 숫자는 지어낸 것이라 서로 맞지 않는다. **배치 · 위계 · 색의 역할만 참고하고, 문구와 동작은 이 문서를 따른다.**
  - PNG 의 "샘플 데이터" 배지와 맨 위 "VARIANT A" 머리말은 목업 표시라 만들지 않는다.
- 저장소 규칙: `CLAUDE.md` · `.claude/skills/workbench-console/SKILL.md` · `docs/workbench-console.md` · `frontend/.dependency-cruiser.cjs`.

## 하지 않는 것

- 차트 라이브러리 · 날짜 라이브러리 등 **새 의존성을 넣지 않는다.** 차트는 SVG 로 직접 그린다.
- 화면별 CSS 파일을 만들지 않는다. 색은 `design-system.css` 토큰(Tailwind 클래스 `bg-accent` · `text-danger` 등)만 쓴다. 다크 · 라이트 둘 다 맞아야 한다.
- **금액 문자열을 JS 숫자로 더하지 않는다.** 합계는 늘 서버가 준 값을 쓴다. `parseFloat` 는 막대 높이 · 비중 막대 폭 · 증감률처럼 *그리기 위한 비율*에만 쓴다.
- 비용을 모르는 것(`costUsd: null`)을 0 으로 그리거나 쓰지 않는다.

## 쓰는 API

모두 `request()` (`frontend/src/api.ts`) 로 부른다. 범위가 "현재 서비스" 면 `workspace` 를 넘기고, "전체 서비스" 면 넘기지 않는다(기존 `UsagePanel` 과 같다).

| 용도 | 현재 서비스 | 전체 서비스 |
|---|---|---|
| 기간 합계 · 모델별 (기존) | `GET /api/usage?from&to` | `GET /api/usage/total?from&to` |
| 일별 (새것) | `GET /api/usage/daily?from&to&zone` | `GET /api/usage/total/daily?from&to&zone` |

- `from` · `to` 는 ISO instant 문자열(`Date.prototype.toISOString()`). `from` 포함 · `to` 미포함.
- `zone` 은 `Intl.DateTimeFormat().resolvedOptions().timeZone` (예: `Asia/Seoul`).
- 일별 API 는 `from >= to` · 92 일 초과 · 잘못된 `zone` 에 400 을 준다. 화면이 그런 요청을 만들지 않게 막는다(아래 직접 선택).

일별 응답 — `api.ts` 에 타입을 더한다:

```ts
export type DailyUsage = {
  from: string; to: string; zone: string;
  /** 지금은 늘 "day". 다른 값이 오면 그래프 대신 "지원하지 않는 단위" 안내를 보인다. */
  unit: string;
  /** 호출이 있던 날만, 날짜순. */
  buckets: {
    start: string;            // "2026-12-03" — zone 기준 날짜
    calls: number; succeededCalls: number; failedCalls: number;
    costUsd: string | null;   // 그날 아는 비용만 더한 값. 하나도 모르면 null
    costKnownCalls: number;
    costComplete: boolean;    // false 면 그날 비용은 전체가 아니다
  }[];
};
```

기존 `Usage` 타입의 `byModel[]` 에 서버가 이미 주는 `succeededCalls` · `failedCalls` · `costKnownCalls` 를 더해도 된다(모델 행의 "실패 n" 에 쓴다).

## 어디에 무엇이 바뀌나

`UsagePanel` 은 세 곳에서 쓴다. **사용량 페이지만** 새 화면이 된다.

| 쓰는 곳 | 바뀌는가 |
|---|---|
| `main.tsx` 의 `page === "usage"` | 새 화면: 기간 선택 · KPI 추이선 · 일별 그래프 · 모델 비중 |
| `features/dashboard/dashboard.tsx` | **그대로** (이번 달 고정, 그래프 없음) |
| `features/services/services.tsx` | **그대로** |

방법은 자유지만 예: `UsagePanel` 에 `detailed?: boolean` 을 두고 사용량 페이지만 `detailed` 로 부른다. 기존 두 곳의 화면 · 요청이 지금과 같아야 한다.

새 코드는 `frontend/src/features/usage/` 아래에 둔다. 날짜 계산 같은 순수 함수는 별도 파일(예: `usage-range.ts`)로 떼면 좋다. 다른 기능이 쓰지 않으면 `shared/` 로 옮기지 않는다.

## 1. 기간 선택 (커밋 1)

### 머리 영역

- 제목은 고른 기간을 따른다: `이번 달 사용량` · `최근 7일 사용량` · `최근 30일 사용량` · `최근 90일 사용량` · `선택한 기간 사용량`.
- 오른쪽 배지: `11. 4 – 12. 3 · Asia/Seoul` 처럼 **실제 날짜 범위 + zone**. 지금의 "이번 달 · UTC" 고정 문구는 없앤다. 끝 날짜는 `to` 바로 전의 날(포함 끝)로 쓴다.

### 기간 버튼

`Segmented` (`shared/ui/segmented.tsx`) 로 `이번 달 | 7일 | 30일 | 90일 | 직접 선택`. 기본값은 **이번 달**. "현재 서비스 | 전체 서비스" 는 같은 줄 오른쪽에 둔다(좁으면 아래로 감긴다).

모든 경계는 **브라우저 시간대의 자정**이다. `to` 는 프리셋이면 지금 시각.

| 버튼 | from | to |
|---|---|---|
| 이번 달 | 이번 달 1 일 00:00 | 지금 |
| N일 (7 · 30 · 90) | 오늘 00:00 에서 (N − 1) 일 전 00:00 — 오늘을 포함해 막대 N 개 | 지금 |
| 직접 선택 | 시작일 00:00 | 종료일 **다음 날** 00:00 |

날짜 더하기 · 빼기는 `setDate()` 로 한다. 24 시간 × ms 로 계산하면 서머타임이 있는 시간대에서 자정이 어긋난다.

### 직접 선택

- "직접 선택" 을 고르면 버튼 줄 옆(좁으면 아래)에 시작일 · 종료일 입력과 `적용` 버튼이 나온다. 입력은 `shared/ui/field.tsx` 의 `Input` 에 `type="date"`, 라벨은 `Label` 로 붙인다.
- 처음 열면 지금 보고 있던 기간으로 채운다.
- `적용` 을 눌러야 조회한다(입력 중에는 부르지 않는다).
- 막는 조건 — 적용 버튼을 끄고 입력 아래에 이유를 보인다:
  - 시작일 > 종료일 → `시작일이 종료일보다 늦어요.`
  - 포함 일수 > 90 → `한 번에 90일까지 볼 수 있어요.`
  - 종료일이 오늘보다 뒤 → 허용하지 않는다(`max` 를 오늘로).

### 상태

- 기간 · 범위(현재/전체)가 바뀌면 이전 값을 지우고 다시 불러온다(`useLoad` 가 이미 그렇게 한다).
- 서비스를 바꾸면 `key={workspace}` 로 다시 만들어지므로 기간도 기본값으로 돌아간다. 그대로 둔다.
- 로딩 · 오류 · 빈 상태 문구는 지금 `UsagePanel` 의 것을 그대로 쓴다.

## 2. 그래프와 KPI (커밋 2)

### 불러오는 것

기간이 정해지면 **세 요청을 함께** 보낸다.

1. 기간 합계 · 모델별: `/api/usage(/total)?from&to`
2. 일별: `/api/usage(/total)/daily?from&to&zone`
3. 지난 기간 합계: 같은 길이의 바로 앞 구간 `[from − (to − from), from)` 으로 1 과 같은 API

3 이 실패해도 화면은 그린다(증감만 숨긴다). 1 · 2 가 실패하면 오류 문구.

### 빈 날 채우기

일별 응답은 호출이 있던 날만 준다. 화면은 `from` 의 날짜부터 `to` 직전의 날짜까지 **하루에 막대 하나**를 만들고, 응답에 없는 날은 `calls 0 · succeededCalls 0 · failedCalls 0 · costUsd "0" · costComplete true` 로 채운다(호출이 0 건이면 비용 0 은 확정된 사실이다). 날짜 키는 응답의 `start` 문자열(`YYYY-MM-DD`)과 같은 형식으로 브라우저 시간대에서 만든다.

`unit` 이 `"day"` 가 아니면 그래프 자리에 `이 기간은 아직 그래프로 볼 수 없어요.` 를 보인다.

### KPI 카드 4 개

PNG 의 순서와 모양을 따른다. 큰 숫자는 늘 **1 번(기간 합계) 응답**에서 온다.

| 카드 | 큰 숫자 | 아래 문구 | 추이선(일별) | 증감(지난 기간 대비) |
|---|---|---|---|---|
| 총 비용 | `$` + `costUsd`, null 이면 `—` | `costComplete` 면 `비용 집계 완료`, 아니면 `일부 호출 비용 미확정` (경고 색) | 그날 `costUsd`. **`costComplete: false` 인 날은 선을 끊는다** | 두 기간 모두 `costComplete` 일 때만 |
| 전체 호출 | `calls` 건 | `선택한 기간의 전체 호출` | `calls` | 늘 |
| 성공률 | `succeededCalls / calls` %, 소수 한 자리. calls 0 이면 `—` | `성공 n건` | 그날 성공률, 호출 0 인 날은 끊는다 | 표시하지 않는다 |
| 실패 | `failedCalls` 건 | `실패한 호출` | `failedCalls` | 늘 |

- 증감: `+18%` · `-12%` 처럼 정수 %, 옆에 `직전 같은 기간 대비`. 지난 기간 값이 0 이면 숨긴다.
  - PNG 와 달리 **무채색**(`text-muted-foreground`)으로 쓴다. 호출이 는 것이 좋은지 나쁜지는 화면이 판단할 수 없다.
- 추이선은 높이 32px 정도의 작은 SVG `polyline`. 장식이므로 `aria-hidden`.
- 비용이 미확정이면 지금처럼 카드 아래에 경고 줄을 보인다(기존 문구 유지).

### 일별 호출 막대그래프

- 제목 `일별 호출`, 설명 `성공과 실패를 쌓아서 보여요.`, 오른쪽 범례 `성공` · `실패`.
- 막대 하나 = 하루. 아래에 성공(`accent`), 위에 실패(`danger`)를 쌓는다. 호출 0 인 날은 빈 칸.
- Y 축: 최댓값을 보기 좋은 수로 올림해 눈금 4~5 개, 점선 격자. X 축: 막대 수에 따라 대략 6 개 이름표(`11/4` 형식), 마지막 날은 늘 보인다.
- 폭은 부모를 꽉 채운다(`viewBox` + `width="100%"`). 90 개여도 막대가 보여야 한다. 모바일 폭에서도 깨지지 않게.
- 막대 위에 올리면(포인터) 그 날을 강조하고 툴팁을 보인다:
  - `2026. 11. 21` (날짜) · `성공 58건` · `실패 9건` · `비용 $1.163` — 비용은 `costUsd` 문자열 그대로, `costComplete: false` 면 `비용 미확정`(아는 금액이 있으면 `$0.40 + 미확정`).
- 접근성: SVG 에 `role="img"` 와 요약 `aria-label`(`최근 30일 일별 호출, 최대 12월 3일 58건` 정도), 그리고 같은 데이터를 담은 **`sr-only` 표**(날짜 · 성공 · 실패 · 비용)를 둔다. 색만으로 성공/실패를 가르지 않도록 범례 · 툴팁에 글자가 있다.

### 모델별 사용량

지금 목록에 PNG 처럼 **비용 비중 막대**를 더한다.

- 정렬: 비용이 큰 순, 비용을 모르는 모델은 뒤로(그 안에서는 호출 수 순).
- 비중 막대 폭 = 그 모델 `costUsd` / 1 번 응답의 `costUsd` (그리기용 비율). 아래에 `비용의 81%`. 모델 `costUsd` 가 null 이거나 전체 `costUsd` 가 null 이면 막대 · 문구를 숨긴다.
- 오른쪽: 금액, 그 아래 `312건 · 실패 9`.
- 아바타 · 제공자 이름 표기는 지금 것을 유지한다.

## 확인

`frontend/` 에서:

```bash
npm ci
npm run build
npm run check:architecture
npm run test:architecture
npx playwright install chromium   # 처음 한 번
npm run test:browser
```

### 브라우저 테스트 (모의 API) — 추가

`frontend/browser-tests/` 에 추가한다(기존 `console.spec.ts` 의 `prepare` 를 참고하거나 새 파일).

**주의:** `console.spec.ts` 의 `page.route("**/api/usage**")` 는 `/api/usage/daily` 도 잡아 합계 모양을 돌려준다. 일별 요청은 URL 로 갈라 일별 모양을 돌려주도록 고친다. 기존 테스트가 계속 통과해야 한다.

최소 시나리오:

1. 사용량 페이지에서 `7일` 을 누르면 일별 요청의 `zone` 이 브라우저 시간대이고, 막대가 7 개 그려진다(응답에는 2 일치만 줘서 빈 날이 채워지는지 본다 — 막대 수는 `sr-only` 표의 행 수로 세도 된다).
2. `직접 선택` 에서 91 일 범위를 넣으면 `적용` 이 꺼지고 `한 번에 90일까지 볼 수 있어요.` 가 보인다.
3. 비용이 미확정인 날이 있으면 경고 줄이 보이고, 툴팁/표에 `미확정` 이 나온다.
4. 대시보드의 사용량 카드는 일별 API 를 부르지 않는다.

시간대가 결과를 바꾸는 테스트는 Playwright 의 `timezoneId` 를 고정해 쓴다.

화면을 한 번 띄워 다크 · 라이트, 모바일 폭(390px)에서 깨지지 않는지 스크린샷으로 확인한다.

## 커밋

`feat:` · `docs:` 접두사 + 한글 제목, 본문은 **왜** 를 3~4 항목 이내. 관심사 단위로 나눈다.

1. `feat:` 기간 선택 (프리셋 · 직접 선택 · 제목 · 배지)
2. `feat:` 일별 그래프 · KPI 추이선 · 지난 기간 대비 · 모델 비용 비중 · 브라우저 테스트
3. `docs:` `docs/roadmap.md` 의 콘솔 행에 "사용량(기간 선택 · 일별 그래프)" 반영 — 진행 상태는 이 파일에만 쓴다

푸시 · PR 은 하지 않는다. 끝나면 무엇을 확인했고 무엇을 못 했는지 적어 남긴다.
