# Plan: 작업 내역 가독성 — 상태 · 날짜 · 템플릿 이름 · 이름 검색
Created: 2026-11-28
Status: active

콘솔 작업 내역 목록에서 같은 템플릿으로 보낸 요청이 앞부분이 같아 서로 구별되지 않는다.
사실 · 결정 · 설계는 SPEC.md.

## Progress
- [x] 문제 정리와 결정 D1~D6 (SPEC §2). 시안 두 장으로 확인
- [x] PR 1 (`feat/history`) — 상태 배지 하나로 합치기 · 날짜 묶음 · 처리 시간 툴팁. 로컬 커밋까지. 빌드 · 의존성 검사 · 브라우저 검사 50개 통과(모의 API), 데스크톱 · 모바일 다크 스크린샷 확인
- [x] PR 1 [#136](https://github.com/youngsu5582/personal-ai-workbench/pull/136) 머지
- [x] PR 2 설계 확정(SPEC §3, D7~D10)
- [x] PR 2 구현 (`feat/job-name`) — 서버 테스트 634개 · 브라우저 검사 55개(모의 API) 통과, 데스크톱 다크 캡처 확인
- [x] PR 2 콘솔 칸 이름을 "목록에 보일 이름" 으로, 채워질 모양 미리보기
- [x] PR 2 push (`feat/job-name`)
- [x] PR 2 [#138](https://github.com/youngsu5582/personal-ai-workbench/pull/138) 열기 · 걸어온 길에 번호
- [ ] #138 셀프 리뷰 · CI · 머지
- [ ] 배포 뒤 운영 콘솔에서 블로그 템플릿 4개에 작업 이름 틀 채우기(변수 이름은 그때 확인)
- [x] `docs/roadmap.md` 지금 표 갱신. 걸어온 길 한 줄은 PR 번호가 생긴 뒤

## Resume Point
#138 셀프 리뷰 · CI 뒤 머지. 그다음은 배포 뒤 운영 콘솔에서 블로그 템플릿에 목록에 보일 이름 채우기.

## Files
- SPEC.md — 확인한 사실, 결정, PR 2 설계
