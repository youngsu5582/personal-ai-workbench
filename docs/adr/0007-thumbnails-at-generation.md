# ADR 0007. 결과 이미지의 썸네일을 생성 시점에 libvips 로 만들어 같은 행에 적는다

- 상태: 제안
- 범위: `generation` 의 워커 · 결과 행 · 조회 응답 · 내려받기 경로 · 앱 이미지
- 관련 결정: [ADR 0001](0001-upload-content-sha256.md) — 내용 주소 저장 · [ADR 0006](0006-generated-file-kinds.md) — 결과물 종류

## 결정

- 이미지 결과의 **썸네일을 워커가 결과를 보관하는 시점에 만든다.** 요청이 올 때 만들지 않는다.
- 엔진은 **libvips** 다. 같은 컨테이너의 명령어 프로그램(`vipsthumbnail` · `vipsheader`)을 실행해 부른다 — `VipsImageResizer`. 부르는 쪽은 포트(`ImageResizer`)만 안다.
- 썸네일은 **짧은 변 512px · WebP** 다. 원본보다 키우지 않고 비율은 원본 그대로다.
- 보관소에는 원본과 같은 규칙(`BlobKey`, 내용 주소)으로 쓰고, DB 는 **원본과 같은 행**의 `generated_files.previews` jsonb 에 적는다.
  - `{"thumbnail": {"storageKey", "width", "height", "mimeType", "fileSize"}}`
  - 쓰임새는 필드로 가른다(`FilePreviews.thumbnail`). 쓰임새가 늘면 필드를 더한다.
- **썸네일 실패는 결과를 막지 않는다.** 결과는 성공으로 남고 `previews` 는 비며, 화면은 원본으로 그린다. 이 칸이 생기기 전의 행도 채우지 않는다.
- 조회 응답의 이미지 파일에 `thumbnail = {url, previewUrl, width, height}` 를 싣는다(없으면 칸째 없음). `url` 은 `/api/files/{sha256}/thumbnail` 이고, 원본의 내려받기와 같은 두 길(서명 주소로 넘김 · 직접 내보냄)과 같은 인가를 탄다.

## 문제와 사용자 영향

- 라이브러리 격자와 작업 내역의 아이콘이 원본(1024² 기준 약 2MB)을 받아 줄여 그린다. 한 페이지 24칸이면 수십 MB 다. 모바일 데이터에서 처음 열기가 느리다.
- 서명할 수 없는 보관소에서는 칸마다 원본을 인증 요청으로 받아 화면 밖 칸까지 한꺼번에 받는다.

## 제약 조건

- 앱은 Kotlin · JDK 21 이다. JDK 의 `ImageIO` 는 WebP 를 읽지도 쓰지도 못한다. libvips 의 JVM 바인딩(`vips-ffm`)은 JDK 23 이상이다.
- 결과물 바이트는 받은 그대로 둔다(ADR 0001). 썸네일은 원본을 고치지 않는 다른 바이트다.
- 앱은 컨테이너 하나 · 레플리카 하나로 돌고, 메모리 한도를 JVM 과 그 안에서 실행하는 프로그램이 나눠 쓴다.
- 결과 행을 쓰는 곳은 워커 하나다(`TaskStateWriter.succeed`). 결과 컬럼은 쓴 뒤 고치지 않는다(`updatable = false`).

## 선택한 해법

```text
TaskWorker.store()
  ① 원본 put                              BlobKey(원본 해시)
  ② ImageResizer.resize(원본, 512)  ──▶   VipsImageResizer: vipsheader → vipsthumbnail → vipsheader
  ③ 썸네일 put                            BlobKey(썸네일 해시, image/webp)
  ④ TaskStateWriter.succeed  ── INSERT generated_files (…, previews = {"thumbnail": {…}})
                                 ②③ 실패 → previews = null, 결과는 성공

GET /api/files?kind=image · GET /api/jobs/{uuid}
  file.thumbnail = {url: /api/files/{sha256}/thumbnail, previewUrl, width, height}
```

- **생성 시점인 이유:** 지금 쓰임새는 격자 하나 · 크기 하나다. 결과가 만들어지는 곳이 워커 하나라, 만드는 김에 하나 더 만들면 이미지 서버 · 캐시 · 주소 서명을 새로 두지 않는다.
- **프로그램 실행인 이유:** 네이티브 처리가 멈추거나 메모리를 먹어도 JVM 이 아니라 그 프로세스만 죽고, 시간 제한을 프로세스 단위로 건다. JDK 를 올리지 않는다. 위키미디어의 썸네일 서버(Thumbor)도 같은 이유로 이미지 처리를 subprocess 로 한다.
- **한 번에 하나만 실행하는 이유:** 메모리 한도를 JVM 과 나눠 쓴다. 워커가 여러 Task 를 함께 끝내도 프로세스가 겹쳐 뜨지 않게 한다. 한 장이 짧아 줄을 서도 결과가 늦어지지 않는다.
- **짧은 변인 이유:** 격자는 정사각 칸을 채워 잘라 그린다(`object-cover`). 칸을 채우는 것은 짧은 변이다. 긴 변을 맞추면 16:9 원본의 짧은 변이 칸보다 작아 흐려진다.
- **WebP 인 이유:** 투명을 담아 원본에 따라 형식을 가르지 않는다. 같은 화질에서 JPEG 보다 작다.
- **같은 행인 이유:** 썸네일을 결과 행으로 넣으면 Task 의 결과 목록 · 라이브러리 · 공개 해시 조회에 결과로 섞인다. 썸네일은 결과가 아니라 결과를 보여 주는 방법이다.
- **jsonb 인 이유:** 이 값으로 행을 찾거나 집계하지 않고 행과 함께 읽는다. 결과를 기록할 때 한 번 쓰고 고치지 않는다. 쓰임새가 늘어도 칸을 바꾸지 않는다. `metadata`(원본 바이트에서 나온 사실)와는 칸을 나눈다 — 이 칸은 우리가 만든 다른 파일을 가리킨다.

## 선택하지 않은 대안

| 대안 | 하지 않은 이유 |
|---|---|
| 요청이 올 때 만드는 이미지 서버(imgproxy · Thumbor) + 캐시 | 크기가 하나라 미리 만든 한 장으로 충분하다. 서버 · 원본을 읽을 권한 · 우리 API 의 주소 서명을 새로 설계해야 한다. 다시 검토할 조건이 오면 이쪽으로 옮긴다 |
| JDK `ImageIO` 로 줄인다 | WebP 를 읽지도 쓰지도 못한다. WebP 원본 · WebP 썸네일이 필요하다 |
| libvips 를 JVM 안에서 부른다(`vips-ffm`) | JDK 23 이상이다. 네이티브 처리의 실패가 JVM 을 함께 멈출 수 있다 |
| sharp | Node.js 라이브러리다. 앱이 JVM 이라 별도 Node 서비스가 필요하다 |
| `webp-imageio`(JNI 로 libwebp 동봉) | 포크가 여럿으로 갈라져 있고, 동봉된 네이티브 라이브러리가 어느 플랫폼을 지원하는지 분명하지 않다 |
| 썸네일을 `generated_files` 의 새 행으로 넣는다 | 결과 목록 · 라이브러리 · 공개 해시 조회에 썸네일이 결과로 섞인다. 막으려면 모든 조회가 원본인지 걸러야 한다 |
| `preview_key` 컬럼 하나 | 쓰임새가 하나만 담긴다. 크게 보기 · 비디오 포스터가 오면 마이그레이션으로 옮겨야 한다 |
| `generated_file_previews` 표 | 지금 쓰임새가 하나라 표 · 엔티티 · 조회가 늘 이유가 없다 |
| 썸네일을 `metadata` 에 넣는다 | `metadata` 는 원본 바이트에서 나오는 사실만 담는다 |
| 기존 행을 백필한다 | 화면이 원본으로 그리면 같은 결과를 얻는다. 요청 시 생성으로 옮기면 백필이 필요 없다 |

## 검증 근거

- `vipsthumbnail --size WxH>` 는 상자 안에 맞춰 줄이고 `>` 는 줄이기만 한다. 짧은 변을 맞추려면 긴 변 쪽 상자를 막지 않는다(`100000x512>` · `512x100000>`).
- WebP 는 RIFF 컨테이너이고 알파 채널을 담는다.
- 위키미디어 Thumbor 는 이미지 처리를 subprocess 명령으로 하고, 그 이유를 자원 · 시간 제한의 통제로 든다 — [The journey to Thumbor, part 2](https://phabricator.wikimedia.org/phame/post/view/80/the_journey_to_thumbor_part_2_thumbnailing_architecture/).
- 요청 시 생성하는 이미지 서버의 선례 — [imgproxy](https://github.com/imgproxy/imgproxy)(libvips) · [Discord Media Proxy](https://discord.com/blog/how-discord-resizes-150-million-images-every-day-with-go-and-c).

## 명시적으로 하지 않는 것

- 기존 결과의 백필
- 크기 여러 개 · `srcset`
- 올린 파일(`uploaded_files`)의 썸네일
- 비디오 포스터 · 오디오 파형
- 썸네일 설정 키(크기 · 품질 · 시간 제한). 상수로 둔다

## 다시 검토할 조건

- 크기가 두세 개 이상 필요하다(크게 보기 · `srcset`), 또는 외부 서비스가 임의 크기를 요청한다 → 요청 시 생성하는 이미지 서버로 옮긴다
- 옛 결과에도 썸네일이 필요하다 → 백필보다 요청 시 생성을 먼저 본다
- 올린 파일도 썸네일이 필요하다 → 두 모듈이 한 이미지 서버를 쓰는 쪽을 본다
- 썸네일 때문에 워커의 메모리 · CPU 가 모자란다(비디오 포스터 등) → 컨테이너를 나눈다
- 생성이 빨라져(수 초 안팎의 모델이 주력) 결과 시간에서 썸네일의 몫이 커진다 → 결과를 먼저 기록하고 썸네일을 뒤에 붙이거나, 요청 시 생성으로 옮긴다
- JDK 를 23 이상으로 올린다 → 구현을 `vips-ffm` 으로 바꿔 프로세스 실행 비용을 없앤다

## 관찰할 metric과 log

- `workbench.thumbnail.resize` (outcome=success · failure) — 만들고 보관하는 데 걸린 시간. 한 번에 하나만 돌아 기다린 시간도 든다
- 실패는 `썸네일을 만들지 못했다` 경고로 남긴다. 사유에 엔진의 출력이 든다(프로그램 없음 · 시간 초과 · 읽을 수 없는 형식)
