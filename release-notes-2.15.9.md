# VeloMusic 2.15.9 — 노래 로딩 속도·가사 점프·트랙 바뀜·검색 속도

민중님 제보: `"벨로 뮤직에서 노래 가져오는게 너무 느려 라이트가 아니고 그냥 벨로뮤직(라이트는 확실히 빨라)에서 그리고 노래가 대기중일때 가사 뒷부분을 누르면 다른 노래로 넘어가버려"`,
이어 `"일반 벨로뮤직도 이래 같이 수정해줘"`(하얀 그리움으로 화면이 바뀐 채 재생을 누르면 이전 곡이 재생되던 문제), `"응 해줘"`(검색 속도 개선).

일반 VeloMusic의 기능·디자인(보라 테마·Blur/Haze·Water Flow·MV/Loop·Cast·Velo Connect·위젯·v2.15.8 절전)은 그대로 두고, **Lite v1.1.3의 검증된 곡 로딩 속도 최적화와 v1.1.4의 안전한 공식 음원 수정**을 이식했고, 위 세 가지 버그·병목을 함께 고쳤습니다. (`com.velomusic.app`, 2.15.9 / versionCode 64)

## 1. 곡 로딩 속도 (Lite v1.1.3 이식)

### 1-1. 스트림 해석 체인이 첫 오디오 주소에서 멈춤 — 요청 4번 → 1번
- 곡 아이템은 오디오 전용(`velo://audio/…`)인데 `InnerTube.runPlayers`는 "오디오 주소 + 프로그레시브 비디오"(score 3)가 나와야만 클라이언트 탐색을 멈추지 않았습니다. ANDROID_VR이 오디오 주소를 바로 줘도 ANDROID·IOS·VISIONOS를 400ms 간격으로 더 물어봤습니다.
- 이제 오디오 아이템(`needVideo = false`)은 **첫 오디오 주소를 준 클라이언트에서 즉시 종료**(`enoughForPlayback`, `scoreOf`, `audioReady`). 영상 아이템(`velo://video/…`·`videoonly`·`merged`, `needVideo = true`)과 가사 캡처 폴백은 기존처럼 영상 가능한 응답(score 3)까지 확인합니다.
- `StreamResolver.player` 캐시도 오디오용 답과 영상용 답을 구분합니다(`videoReady`).
- `PlaybackManager.setVideoMode`·`App.kt` 영상 판별·`CanvasVideo`는 `needVideo = true`로 호출합니다.

### 1-2. 앱 시작 직후 쿠키 워밍업이 홈페이지 전체를 내려받던 것 — 헤더만
- `InnerTube.warmUp()`이 `https://www.youtube.com/`의 본문(스크립트 수 MB)을 끝까지 읽을 때까지 `@Synchronized` 락을 잡고 있었습니다. 이제 응답 **헤더만 받고 바로 닫습니다**(`Set-Cookie`는 OkHttp 쿠키 항아리에 이미 저장됨).

### 1-3. 탭의 player 호출이 백그라운드 워밍업 게이트에 막히던 것
- `InnerTube.playerGate`가 모든 player 호출을 400ms 간격으로 직렬화하며 락을 잡은 채 sleep했습니다.
- 이제 게이트는 **백그라운드 워밍업 스레드(`velo-prefetch*`)에만** 적용되고, 예약은 락 안에서·대기는 락 밖에서 합니다(`reservePlayerSlot`, `playerGate(interactive)`). 탭의 ExoPlayer 로딩 스레드는 기다리지 않고 바로 요청합니다.

### 1-4. 다음 곡 미리 해석 + 소량 선행 버퍼
- `Prefetch`는 다음 곡의 **스트림 주소까지 골라 `StreamUrlCache`에 넣습니다**(`StreamResolver.prefetch` → `StreamUrlCache.put`). 다음 곡/이전 곡 전환·자동 다음 곡에서 로딩 스레드가 InnerTube를 다시 기다리지 않습니다.
- 선행 오디오 청크는 가까운 2곡(`AUDIO_AHEAD = 2`)에만 **384KB**(기존 6곡 × 1.5MB). 실패는 조용히 버리며 폴링 루프는 없습니다.
- v2.15.7의 보관함 다음 곡 프리페치(`Prefetch.warmQueue` 채널 분리)는 그대로 유지됩니다.

### 1-5. ExoPlayer `LoadControl` 첫 소리 문턱 — 1.5초 → 0.75초
- `PlaybackTuning.newLoadControl()`: `bufferForPlaybackMs` 1500 → **750**, `bufferForPlaybackAfterRebufferMs` 3000 → **1500**, 창은 30s/120s → **15s/60s**.

### 1-6. 스트림 다운로드를 공유 OkHttp 연결 풀로
- `VeloDataSource`가 열 때마다 새 `HttpURLConnection`을 만들던 것을 `OkHttpDataSource`(`media3-datasource-okhttp:1.5.1`)로 교체하고, 앱의 공유 OkHttp 클라이언트(`Http.mediaClient`, `Http.client`와 같은 `ConnectionPool(8, 5분)`)로 읽습니다. keep-alive·HTTP/2·DNS 재사용, 미디어 요청은 `callTimeout=0`·읽기 30초. 쿠키는 나르지 않습니다.

## 2. 가사 탭 → 다른 노래로 넘어가던 버그

**원인**: `PlaybackManager.seekToPosition`은 플레이어에 미디어 아이템이 있으면(`mediaItemCount > 0`) 곧바로 `c.seekTo(target)`을 호출했습니다. 곡이 아직 로딩 중(`STATE_BUFFERING`, `duration == C.TIME_UNSET`)이거나 플레이어가 아직 이전 곡을 들고 있는 전환 중이면 `duration`을 모르니 클램프 없이 가사의 늦은 줄 시각(예: 3:30)이 그대로 들어갔고, 준비가 끝나는 순간 그 위치가 스트림 길이를 넘어 `STATE_ENDED`로 보고되어 종료 처리기(`handleEnded`)가 다음 곡으로 넘겼습니다.

**수정** (`player/LyricSeek.kt` + `PlaybackManager` + `PlayerScreen`):
- `LyricSeek.decide(...)`: **플레이어가 그 곡을 실제로 들고 있고(`mediaId == current track id`) `STATE_READY`이며 유효한 길이**가 있을 때만 즉시 이동합니다.
- 로딩/버퍼링/전환 중이면 **`pendingSeek = LyricSeek.Pending(trackId, targetMs)`로 예약**하고, 플레이어가 그 정확한 트랙으로 `STATE_READY`가 될 때 한 번만 적용합니다(`resolvePending`). 곡이 바뀌면 예약은 취소됩니다.
- 이동 위치는 항상 **`0 .. (실제 길이 - 1000ms)`**로 클램프합니다 — 마지막 가사 줄을 눌러도 곡이 끝나 다음 곡으로 넘어가지 않습니다.
- 가사 탭은 `PlaybackManager.seekToLyric(track?.id, …)`로 곡 ID를 함께 보내고, 화면이 이미 다른 곡으로 넘어간 뒤 도착한 탭은 무시합니다.

## 3. 화면 곡 ↔ 플레이어 곡 불일치 · 누르기 전 곡이 재생되던 버그

**원인**: `playTracks`가 공식 음원 조회가 필요한 곡을 누르면 `showPending`으로 화면 상태(`state.current`)만 새 곡으로 바꾸고 조회를 기다립니다. 그동안 실제 플레이어에는 **이전 곡이 그대로 로드·재생**되어 있었고, 재생 위치·길이도 `state.durationMs`(새 곡 3:01)와 플레이어의 `currentPosition`(이전 곡 2:58)이 섞여 표시됐습니다. 이 상태에서 재생 버튼을 누르면 `toggle()`이 플레이어의 이전 곡을 토글해 UI가 이전 곡으로 되돌아갔습니다.

**수정**:
- **`PlayRequestGate` (단조 `playGenerationId`)**: `showPending`·`play`마다 새 요청 ID를 발급하고, `App.kt`의 비동기 조회(공식 음원 찾기, 영상 판별, Loop 첫 영상)는 결과가 도착했을 때 그 ID가 아직 최신일 때만 `play(...)`/`notify`를 실행합니다. `play(..., requestId)`도 최신 요청이 아니면 무시합니다.
- **실패한 대기 정리** (`cancelPending`): 조회가 실패하거나 음원을 못 찾으면 대기 표시를 지우고 플레이어가 실제로 들고 있는 곡 상태로 되돌립니다.
- **재생 버튼은 화면의 곡을 시작** (`startDisplayed`, `PlayerDisplay.holdsOtherSong`): 화면 곡과 플레이어의 `currentMediaItem`이 다르면 이전 곡을 토글하지 않고, 화면의 대기 곡(또는 화면의 곡)을 바로 `play()`합니다. `playPause`도 같은 규칙을 먼저 거칩니다.
- **트랙 전환 시 위치·길이 초기화**: `refresh()`가 플레이어 아이템이 바뀐 순간(`switched`) `positionMs = 0`, `durationMs`는 새 곡 길이로 리셋합니다. `showPending`/`play`도 위치를 0으로 설정합니다.
- **UI 시계는 자기 곡의 위치만** (`PlaybackManager.positionFor`, `Position.kt`): 플레이어가 그 곡을 들고 있지 않으면 0:00을 보여줍니다.
- **오래된 비동기 작업 무시**: `applyVideoMode`(화면 모드 조회)는 곡이 바뀌었으면 아이템을 교체하지 않고, `maybeAutoRadio` 추천도 곡이 바뀌었으면 붙이지 않습니다.

## 4. 검색 속도 (탐색 탭)

- **아티스트 조회가 곡 검색을 막던 것**: `ITunes.artistSearch`를 `async`로 분리해 YouTube Music 카탈로그·iTunes 검색과 같은 라운드에서 병렬 실행합니다.
- **YouTube Music 결과 즉시 표시(점진 렌더링)**: `InnerTube.musicSearch`가 먼저 돌아오면 대기 중인 `UiState.Ready`로 곡 목록을 곧바로 보여주고, iTunes 결과·아티스트·플레이리스트는 도착하는 대로 합쳐 최종 상태로 반영합니다(같은 검색 job·쿼리·모드·방식 가드로 늦은 응답이 새 검색을 덮지 못함).
- **디바운스·타임아웃 단축**: 타이핑 디바운스 420ms → **220ms**, `InnerTube.musicSearch` 6.5/14/10s → **5s(+재시도 4s)**, `ITunes.search` 15s → **6s**(quick 5s), `artistSearch` 6s → **3.5s**, `Deezer` 7s → **4s**, 유튜브 대체 검색 15s → **8s**.
- **5분 인메모리 검색 캐시** (`data/SearchResultCache.kt`): `(mode, method, normalizedQuery)` 키로 `SearchPayload`를 5분·최대 20개(LRU) 보관해, 같은 검색을 다시 하거나 돌아오면 즉시 표시합니다. 쿼리는 trim·소문자·공백 축약으로 정규화합니다.

## 5. 공식 음원·로마자 안전 수정 (Lite v1.1.4 이식)
- `OfficialAudio.romanize`: 종성 배열에 마지막 ㅎ(좋·놓·않…) 인덱스가 빠져 있어 `ArrayIndexOutOfBoundsException`이 나던 크래시 수정(28개 항목).
- YouTube Music 카탈로그의 `musicVideoType` (ATV/`MUSIC_AUDIO` = Art Track, OMV = 뮤직비디오)으로 정렬·점수를 매겨 공식 오디오가 뮤직비디오보다 앞서게 함(`isArtTrackType`, `isMusicVideoType`, `isArtTrackRow`, `isMusicVideoRow`, `sourceTierOf`, `InnerTube.musicVideoRank`).
- 공식 업로드 게이트(`YouTubeSource.musicScore`, `OfficialAudio.isOfficialRecording`)에서 업로더를 가수의 이름으로 넘겨 채널을 자기 자신과 비교하던 구멍 수정.

## 공통
- 단위 테스트 `V2159Test` 추가(위 모든 순수 규칙 + 소스 배선), 기존 버전 단언 갱신. 전체 비네트워크 단위 테스트 통과.
- 버전 2.15.9 (versionCode 64).
