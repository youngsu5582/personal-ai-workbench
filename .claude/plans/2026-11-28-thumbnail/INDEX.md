# Plan: 결과 이미지 썸네일
Created: 2026-11-28
Status: active — 브랜치 `feat/thumbnail` (워크트리 feat-library 재사용)

## 결정
- 방식: **생성 시점에 미리 만든다(A)**. 요청 시 생성하는 이미지 서버(imgproxy, B)는 아래 신호가 오면 분리
- 엔진: libvips CLI `vipsthumbnail` 을 subprocess 로. JDK 21 유지(vips-ffm 은 JDK 23+). sharp 는 Node 라 제외
  - subprocess 인 이유: 네이티브 처리가 멈추거나 메모리를 먹어도 JVM 이 아니라 그 프로세스만 죽는다. 시간 제한을 프로세스 단위로 건다(Wikimedia Thumbor 와 같은 이유)
- 출력: WebP(투명 지원 → 형식 분기 없음), **짧은 변** 512px, 키우지 않음, 품질 ~80(실측으로 조정)
- 저장: 보관소에 `BlobKey.of(…, sha256(미리보기), "image/webp")` 로 put. DB 는 `generated_files.previews jsonb NULL` 에 `{ "512": {storageKey,width,height,mimeType,fileSize} }` — 같은 INSERT, UPDATE 없음
- 계약(#139 리뷰 중 변경): 크기(짧은 변)를 축으로 `/api/files/{sha256}/previews/{size}` · 응답 `file.previews = [{size,url,previewUrl,width,height}]`. 정해 둔 크기(`FilePreviews.SIZES = [512]`)만, 밖의 크기는 404. 쓰임새 이름 · 식별자 맨 뒤 경로는 버림(ADR 0007 대안 표)
  - 새 행(GeneratedFile)으로 넣지 않는다: 결과 목록 · 공개 해시에 섞인다
  - 쓰임새는 Map 키가 아니라 필드(`FilePreviews(thumbnail)`). 작은 값(blurhash · 파형)은 `metadata`, 변환본(압축 오디오)은 previews 아님
- 코드: domain `ImageResizer` 포트 + infrastructure `VipsImageResizer`. `.claude/conventions.json` 에 `Resizer` · `Vips` 규칙 추가
- 실패: 썸네일 실패해도 Task 성공. 콘솔은 원본으로 폴백. 옛 행 백필 안 함
- API: `FileResponse.Image.thumbnail = { url, previewUrl, width, height } | null`, 앱 경로 `/api/files/{sha256}/thumbnail`
- 설치: Dockerfile 런타임 `apt-get install libvips-tools`, CI 동일, 로컬 `brew install vips`(docs/development.md). 없으면 오류 메시지가 설치를 안내

## 분리(B) 신호
- 크기 2~3개 이상(display · srcset) / 외부 서비스가 임의 크기 요청
- 옛 결과에도 썸네일 필요(요청 시 생성이면 백필 불필요)
- 업로드 파일도 썸네일 필요(모듈 둘이 한 서버 공유)
- 워커 CPU · 메모리 압박(비디오 포스터 등)

## 분리를 싸게 두는 경계
- 콘솔은 받은 주소로만 그린다 / 주소 발급(소유권 확인)은 우리 API 만 / 엔진은 포트 뒤

## Progress
- [x] 마이그레이션 V23 `previews jsonb`(main 의 V22 와 겹쳐 옮김) + `FilePreviews` + 영속성 테스트
- [x] `ImageResizer` 포트 · `VipsImageResizer`(한 번에 하나 · 10초 제한) · conventions.json `Resizer`/`Vips`
- [x] `VipsImageResizerTest` 통과 — brew libvips 8.18.7 · 운영 기반 이미지(eclipse-temurin:21-jre, amd64) libvips 8.18.0 에서 같은 결과
- [x] 워커 연결(실패해도 Task 성공) + 응답 `thumbnail` + `/api/files/{sha256}/thumbnail`
- [x] 콘솔 라이브러리 · 작업 내역 아이콘이 썸네일 사용(없으면 원본)
- [x] Dockerfile · build.yml 에 libvips-tools (사용자 확인). 기반 이미지 336MB → 481MB
- [x] 지표 `workbench.thumbnail.resize` (outcome)
- [x] 라이브러리 plan Status completed
- [x] 실측(2048² 노이즈 PNG, 최악): 0.16초 · 최대 RSS 66MB · 5.5MB → 200KB → PR 본문
- [x] ADR 0007
- [x] PR [#139](https://github.com/youngsu5582/personal-ai-workbench/pull/139)
- [x] 계약을 크기 축으로 변경(`/previews/{size}`)
- [ ] 리뷰 · 머지 → 배포 준비(운영 DB 백업 · 배포 PR)
- [ ] 이후: 워커 재설계 plan — TTS 를 바로 처리하는 게 목적
  - 지금: 스케줄러 스레드 1개가 `claim(4)` → 가상 스레드 4개 → `allOf().join()`. **배치 장벽**이 TTS 지연의 주범(이미지 하나가 배치 전체를 붙잡음). 썸네일 몫은 ~0.2초
  - 방향: 접수 이벤트로 깨우기(테이블이 진실, 폴러는 복구용) · 자리가 비면 바로 집기 · 종류별 자리(TTS / 이미지) 세마포어 · 429 백오프
  - 먼저 알아낼 것: Gemini TTS 모델의 RPM(요금제) · 운영 로그 `대기=` 값 · 429 가 재시도 실패로 분류되는지(`FailureKind`) · claim 쿼리 잠금(SKIP LOCKED)
  - 곁가지: 스케줄러 스레드가 1개면 `CostPoller` 도 배치 동안 밀린다(설정 없음 — 기본값 추정)
  - `batchSize` 만 올리는 것(예: 40)은 하지 않는다 — 장벽은 그대로고 요청 한도 · 메모리 · RUNNING 고착 범위만 커진다
- [ ] 이후: 부하 테스트 plan

## Resume Point
#139 리뷰 · 머지 대기. 머지 뒤 배포 준비 — `deploy/README.md` 를 읽고 운영 DB 백업(V23) → 배포 PR.

## Files
- INDEX.md — 이 파일
