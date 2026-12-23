# VeloMusic Lite v1.1.3

**곡 불러오기 속도 개선 — 노래를 터치해서 첫 소리가 나올 때까지의 대기를 줄였습니다.** 디자인과 기능(v1.1.2의 8/12/16dp `SpotCorners`, 하단 바 통일, 스포티파이 플레이리스트, `SpotMotion`, 가사 박스 제거)은 그대로이고, 재생 시작 경로만 손봤습니다. (`com.velomusic.lite`, 1.1.3 / versionCode 5)

## 곡 로딩 병목과 수정

### 1. 스트림 해석 체인이 오디오에도 비디오를 찾고 있었음 — 요청 4번 → 1번
- Lite는 소리만 재생하는데, `InnerTube.runPlayers`는 "오디오 주소 + 프로그레시브 비디오"(score 3)가 나와야만 클라이언트 탐색을 멈추지 않았습니다. ANDROID_VR이 오디오 주소를 바로 줘도 ANDROID·IOS·VISIONOS를 차례로 더 물어봤고, 요청 사이에는 400ms 간격까지 있었습니다.
- 곡 아이템이 오디오 전용(`velo://audio/…`)이면 **첫 오디오 주소를 준 클라이언트에서 즉시 종료**(`enoughForPlayback`, `scoreOf`, `audioReady`). 비디오 모드(`needVideo = true`)와 가사 캡처 폴백은 기존처럼 전체 탐색을 유지합니다.
- `StreamResolver.player` 캐시도 오디오 응답과 비디오 응답을 구분해, 오디오용 답이 비디오 요청에 재사용되지 않게 했습니다.

### 2. 앱 시작 직후의 쿠키 워밍업이 홈페이지 전체를 내려받고 있었음 — 843ms → 87ms
- `InnerTube.warmUp()`이 `https://www.youtube.com/`의 본문(스크립트 수 MB)을 끝까지 읽을 때까지 `@Synchronized` 락을 잡고 있었습니다. 그 사이 첫 곡의 player 호출이 통째로 대기했습니다.
- 이제 응답 **헤더만 받고 바로 닫습니다**(`Set-Cookie`는 OkHttp 쿠키 항아리에 이미 저장됨). 측정: 843~920ms → 87~145ms.

### 3. 탭의 player 호출이 백그라운드 워밍업 게이트에 막히고 있었음
- `InnerTube.playerGate`가 모든 player 호출을 400ms 간격으로 직렬화하며 락을 잡은 채 sleep했습니다. 다음 곡 워밍업이 돌고 있으면 탭한 곡은 최대 400ms를 그 뒤에 기다렸습니다.
- 게이트는 이제 **백그라운드 워밍업 스레드(`velo-prefetch*`)에만** 적용되고, 예약은 락 안에서·대기는 락 밖에서 합니다(`reservePlayerSlot`, `playerGate(interactive)`). 탭의 ExoPlayer 로딩 스레드는 기다리지 않고 바로 요청합니다.

### 4. 다음 곡 미리 해석 + 소량 선행 버퍼
- `Prefetch`는 다음 곡의 **스트림 주소까지 골라 `StreamUrlCache`에 넣습니다**(`StreamResolver.prefetch` → `StreamUrlCache.put`). 다음 곡/이전 곡 전환·자동 다음 곡에서 로딩 스레드가 InnerTube를 다시 기다리지 않습니다.
- 선행 오디오 청크는 **가까운 2곡(`AUDIO_AHEAD = 2`)에만 384KB**(기존 6곡 × 1.5MB). `CacheWriter`로 앞부분만 디스크 캐시에 채우고, 나머지는 재생하며 스트리밍합니다. 데이터·배터리 절약을 유지하고, 실패는 조용히 버리며 폴링 루프는 없습니다.
- 403/410으로 거부된 클라이언트의 주소는 캐시에 넣지 않고, 기존 `StreamResolver.invalidate`·`rejectAgent`·demotion 흐름은 그대로입니다.

### 5. ExoPlayer `LoadControl` 첫 소리 문턱 낮춤 — 1.5초 → 0.75초
- `PlaybackTuning.newLoadControl()`: `bufferForPlaybackMs` 1500 → **750**, `bufferForPlaybackAfterRebufferMs` 3000 → **1500**, 창은 30s/120s → **15s/60s**. 가벼운 m4a에서 750ms는 수 KB 수준이라 시작만 빨라지고, 재생 중 완충 여지는 15초를 유지합니다.
- 오디오 전용 트랙이라 비디오 디코더는 트랙이 없어 할당되지 않습니다(기존과 동일).

### 6. 스트림 다운로드를 공유 OkHttp 연결 풀로
- `VeloDataSource`가 열 때마다 새 `HttpURLConnection`을 만들던 것을 `OkHttpDataSource`(`media3-datasource-okhttp:1.5.1`)로 교체하고, 앱의 공유 OkHttp 클라이언트(`Http.mediaClient`, `Http.client`와 같은 `ConnectionPool(8, 5분)`)로 읽습니다. keep-alive·HTTP/2·DNS 캐시를 재사용하고, 미디어 요청은 `callTimeout=0`·읽기 30초로 긴 곡 재생에도 끊기지 않습니다. 쿠키는 나르지 않으며 googlevideo 주소가 발급 클라이언트의 User-Agent에 묶이는 규칙은 그대로입니다.

## 측정 (로컬 · 데이터센터 IP)
- `warmUp` 본문 읽기 → 헤더만: **843~920ms → 87~145ms**
- player 요청 1회 왕복: 약 **94~101ms** (연결 재사용), `StreamUrlCache` 히트: **약 1.2µs**
- 한계: 이 머신의 IP는 YouTube player 응답을 "로그인하여 봇이 아님을 확인하세요"로 거부해, 실제 재생 가능한 스트림 주소로의 전/후 시간 측정은 불가했습니다. 정상 네트워크에서의 예상 효과는 위 1·3번(4요청+3×400ms → 1요청)과 5번(750ms)에 근거합니다. 실기기 확인 필요.

## 유지된 Lite 원칙
- `com.velomusic.lite` 패키지·기존 서명 키·`lite` 브랜치 그대로.
- v2.15.7 아티스트·길이 오매칭 게이트, `OfficialSources`·`ITunes` 로직 무변경.
- 금지 모듈(`haze`, `gms/cast`, `WorkManager`, `VeloWidgets`, `CastOptionsProvider`, `VeloConnect`, `CanvasVideo`, `RemoteControl`, `FollowNews`, `UpdateWatcher`) 미도입.
- 단위 테스트 `VeloMusicLiteTest` 36건(기존 30 + 신규 6) 전부 통과.
