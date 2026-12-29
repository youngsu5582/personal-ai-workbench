# 로드맵

## 지금 어디까지

README 의 [이런 걸 하려고 해요](../README.md#이런-걸-하려고-해요)가 지금 어디까지 왔는지예요.

| 하려는 것 | 지금 |
|---|---|
| 🧩 어떤 AI 기능이든 요청 하나로 | 🚧 이미지(T2I · I2I) · 글(형식 없는 글 · JSON Schema · 이미지와 오디오 첨부 — 오디오를 받아 쓰는 STT 포함) · 음성(TTS) — 비디오는 아직 |
| ⏳ 맡겨두고, 결과는 나중에 | ✅ 비동기 처리 · 재시도 — 중복 요청 방지는 아직 |
| 💰 요청 하나하나의 비용까지 | 🚧 호출마다 단가표로 USD 비용 · 이번 달 조회 — 원화 환산 · 그룹별 조회는 아직 |
| 📦 급하지 않으면 더 싸게 | ⬜ |
| 📝 자주 하는 요청은 템플릿으로 | 🚧 글·이미지·판정·TTS 요청을 변수와 실행 때 받는 파일로 재사용(오디오를 받아 쓰는 STT 템플릿 포함) · 콘솔에서 글·이미지·TTS 템플릿 관리와 실행 · 변수 강조와 미리보기 · 작업 이름 틀 — 콘솔의 판정 템플릿 편집 · 워크플로는 아직 |
| 🔐 내 서비스들이 안전하게 연결 | 🚧 Google 로그인 · OAuth 2.1 인가 서버([ADR 0005](adr/0005-oauth-authorization-server.md))로 콘솔 로그인(인가 코드 + PKCE · 리프레시 토큰 회전 · 새로고침해도 유지) · 서비스 관리와 데이터 격리 · 서비스 API 키 발급과 키로 호출 — CLI · MCP 클라이언트의 연결은 아직 |
| 🖥️ 내 서비스의 작업과 결과를 콘솔에서 관리 | 🚧 작업 생성 · 서비스별 작업 목록과 상세(요청 · 참고 이미지 · 결과를 함께, 작업 이름 · 템플릿으로 찾기) · 사용량(기간 선택 · 일별 그래프) · 서비스와 키 관리 · 라이브러리(만든 이미지 · 오디오를 종류별로, 만든 날로 묶어 보기) — 라이브러리의 크게 보기 · 워크플로 · 비교 테스트는 아직 |

그다음에는 MCP 도구, Webhook 과 SSE 로 실시간 상태, 운영 통계, 멀티 모듈과 Kubernetes 를 보고 있어요.

## 걸어온 길

2026년, 머지된 PR 기준이에요.

| 언제 | 한 일 | PR |
|---|---|---|
| 09.13 | 사용자와 로그인 수단을 나누고, Google 로그인으로 자체 토큰을 발급 | [#2](https://github.com/youngsu5582/personal-ai-workbench/pull/2) [#3](https://github.com/youngsu5582/personal-ai-workbench/pull/3) [#4](https://github.com/youngsu5582/personal-ai-workbench/pull/4) |
| 09.14 – 09.19 | 첫 생성 — T2I 요청 접수부터 OpenAI 호출, 결과 보관, 진행 조회까지 | [#7](https://github.com/youngsu5582/personal-ai-workbench/pull/7) [#8](https://github.com/youngsu5582/personal-ai-workbench/pull/8) [#9](https://github.com/youngsu5582/personal-ai-workbench/pull/9) [#14](https://github.com/youngsu5582/personal-ai-workbench/pull/14) [#15](https://github.com/youngsu5582/personal-ai-workbench/pull/15) |
| 09.20 | 기반 다지기 — 스키마는 마이그레이션이, 테스트는 진짜 PostgreSQL 에서, PR 마다 CI | [#17](https://github.com/youngsu5582/personal-ai-workbench/pull/17) [#18](https://github.com/youngsu5582/personal-ai-workbench/pull/18) [#19](https://github.com/youngsu5582/personal-ai-workbench/pull/19) [#21](https://github.com/youngsu5582/personal-ai-workbench/pull/21) |
| 09.24 – 09.26 | Provider 호출마다 지출을 기록하고, S3 호환 보관소를 붙임 | [#31](https://github.com/youngsu5582/personal-ai-workbench/pull/31) [#32](https://github.com/youngsu5582/personal-ai-workbench/pull/32) [#33](https://github.com/youngsu5582/personal-ai-workbench/pull/33) [#35](https://github.com/youngsu5582/personal-ai-workbench/pull/35) |
| 10.05 – 10.12 | 직접 업로드 주소 발급, 이미지 투 이미지, 올린 이미지를 I2I 입력으로 | [#36](https://github.com/youngsu5582/personal-ai-workbench/pull/36) [#39](https://github.com/youngsu5582/personal-ai-workbench/pull/39) [#46](https://github.com/youngsu5582/personal-ai-workbench/pull/46) |
| 10.09 – 10.12 | 관례를 기계로 — 이름 · 자리 규칙을 테스트와 Claude Code Mod 가 강제 | [#40](https://github.com/youngsu5582/personal-ai-workbench/pull/40) [#41](https://github.com/youngsu5582/personal-ai-workbench/pull/41) [#43](https://github.com/youngsu5582/personal-ai-workbench/pull/43) |
| 10.18 | 호출마다 비용 — 기간이 있는 단가표로 USD 를 계산하고, 원장과 따로 붙임 | [#61](https://github.com/youngsu5582/personal-ai-workbench/pull/61) |
| 10.18 – 10.19 | 생성 종류를 결과물로 — 이미지는 `image-generate` 하나로 합치고, `text-generate` 로 글과 JSON Schema 를 따르는 답까지 | [#65](https://github.com/youngsu5582/personal-ai-workbench/pull/65) [#67](https://github.com/youngsu5582/personal-ai-workbench/pull/67) [#68](https://github.com/youngsu5582/personal-ai-workbench/pull/68) [#69](https://github.com/youngsu5582/personal-ai-workbench/pull/69) [#66](https://github.com/youngsu5582/personal-ai-workbench/pull/66) |
| 11.08 – 11.10 | 두 번째 Provider — 같은 `text-generate` 요청으로 Gemini 를 부르고, 0 인 칸을 빼고 보내는 사용량도 단가표로 계산 | [#115](https://github.com/youngsu5582/personal-ai-workbench/pull/115) [#116](https://github.com/youngsu5582/personal-ai-workbench/pull/116) [#114](https://github.com/youngsu5582/personal-ai-workbench/pull/114) |
| 11.21 | 글 생성에 파일 첨부 — 올린 오디오를 받아 쓰고(STT) 이미지를 함께 읽히며, 콘솔에서 첨부하고 재생 | [#118](https://github.com/youngsu5582/personal-ai-workbench/pull/118) [#119](https://github.com/youngsu5582/personal-ai-workbench/pull/119) [#120](https://github.com/youngsu5582/personal-ai-workbench/pull/120) [#121](https://github.com/youngsu5582/personal-ai-workbench/pull/121) |
| 11.22 | 결과물을 이미지 밖으로 — 결과물 메타를 종류로 가르고, TTS(`audio-generate`)로 글을 음성으로 만들어 콘솔에서 재생 | [#123](https://github.com/youngsu5582/personal-ai-workbench/pull/123) [#124](https://github.com/youngsu5582/personal-ai-workbench/pull/124) [#125](https://github.com/youngsu5582/personal-ai-workbench/pull/125) [#126](https://github.com/youngsu5582/personal-ai-workbench/pull/126) |
| 11.28 | 음성 결과를 콘솔 플레이어로 재생하고 내려받기 · 링크 복사, 목소리 특징 · 말투 예시로 음성 고르기 안내 | [#132](https://github.com/youngsu5582/personal-ai-workbench/pull/132) [#134](https://github.com/youngsu5582/personal-ai-workbench/pull/134) |
| 11.29 | 작업 내역을 이름으로 — 템플릿의 목록에 보일 이름으로 실행마다 이름을 남기고, 이름 · 템플릿으로 찾기 | [#136](https://github.com/youngsu5582/personal-ai-workbench/pull/136) [#138](https://github.com/youngsu5582/personal-ai-workbench/pull/138) |
