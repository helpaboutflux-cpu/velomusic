# VeloMusic Lite v1.1.6

**재생 중 곡 뒤바뀜·위치 승계 수정 · 하단 내비게이션 바 겹침 정리 · 다음 순서로 재생 수정 · 검색 속도 개선 · LK 계정의 일반 VeloMusic 유튜브 플레이리스트 동기화 표시.** v1.1.5의 고화질 커버·일반 VeloMusic 단어별 가사, v1.1.4의 민트 틸(#14B8A6) 단일 테마·이중 TTL 스마트 캐시, v1.1.3의 속도 최적화는 그대로입니다. (`com.velomusic.lite`, 1.1.6 / versionCode 8)

## 1. 재생 중 곡 뒤바뀜 · 이전 곡 위치 승계 · 재생 버튼이 이전 곡을 재생하던 문제 (긴급)

**증상 (실기기 화면 녹화):** `Ling Ling`이 `0:13 / 3:49`에서 일시정지된 상태에서 화면이 갑자기 `하얀 그리움`으로 바뀌며 **`0:13 / 3:01`**로 표시됐고, 재생 버튼을 누르면 `하얀 그리움`이 아니라 **이전 곡 `Ling Ling`이 `0:14 / 3:49`부터 재생**됐습니다. (`2:55 → 2:58 / 3:01`도 같은 증상) — "재생을 눌러도 안 나와 누르기 전 곡이 재생되고든"

**원인**
- 검색 결과의 `정확한 결과` 카드처럼 아직 음원(YouTube 영상)을 찾지 못한 카탈로그 행을 누르면 `PlaybackManager.showPending()`이 화면 상태만 새 곡으로 바꿨습니다. 이때 ① `positionMs`를 초기화하지 않아 이전 곡의 재생 위치(`0:13`, `2:58`)가 그대로 남았고, ② 플레이어(ExoPlayer)에는 이전 곡(`Ling Ling`)이 그대로 남아 있었습니다.
- 화면의 시계(`rememberPlayhead`)는 `PlaybackManager.currentPosition()`을 읽는데, 이 값이 플레이어가 들고 있는 **이전 곡의 `currentPosition`**을 그대로 돌려줘 승계된 위치가 표시됐습니다.
- 재생/일시정지 버튼(`toggle()`)은 화면에 보이는 곡이 아니라 **플레이어에 남아 있는 이전 곡의 MediaItem**을 그대로 토글해 `Ling Ling`이 재생됐습니다.
- 음원 찾기에 실패하면 화면은 해결되지 않은 새 곡에 그대로 머물렀고(플레이어에는 이전 곡), 플레이어 이벤트가 오면 `refresh()`가 화면 곡을 다시 이전 곡으로 덮어썼습니다.

**수정 — 단일 기준 + 세대(generation) 토큰 (`player/PlayRequestGate.kt` 신규, `PlaybackManager.kt`, `ui/App.kt`)**
- 모든 재생 요청에 **단조 증가 `playGeneration`**을 부여합니다. `showPending()`은 새 세대를 만들고 `Pending` 요청을 보관합니다.
- `play(..., requestGeneration)` / `resolvePending()` / `abandonPending()`은 **그 세대가 아직 최신일 때만** 플레이어·대기열·화면을 건드립니다. 늦게 도착한 이전 탭의 음원 찾기 결과는 통째로 버려집니다.
- `App.playTracks`는 새 곡을 누르는 즉시 이전 음원 찾기 코루틴(`resolveJobRef`)을 **취소**하고, 세대를 넘겨 받아 결과를 `resolvePending()`으로 넘깁니다. 음원을 못 찾으면 `abandonPending()`이 실제 플레이어가 들고 있는 곡으로 화면을 되돌리고 안내를 띄웁니다(이전 곡을 재생하지 않음).
- `showPending()`은 **이전 곡을 즉시 일시정지**하고, 상태를 `positionMs = 0:00` · 새 곡의 `durationMs`로 맞춥니다. 플레이어 이벤트가 와도 `refresh()` / `restoreFromController()` / `onEvents`가 대기 중인 새 곡을 이전 곡으로 덮어쓰지 않습니다.
- `currentPosition()`은 플레이어가 화면과 다른 곡을 들고 있으면 **상태의 위치(=대기 중이면 0:00)**를 돌려줍니다. `seekToPosition()`·`next()`·`previous()`도 대기 중에는 이전 곡을 움직이지 않습니다.
- `toggle()`(재생 버튼)은 `PlayRequestGate.decidePlay(화면 곡, 플레이어가 들고 있는 곡)`으로 판단합니다.
  - 화면이 대기 중인 곡 → 이전 곡을 토글하지 않고 그 곡의 음원 찾기를 다시 진행
  - 화면 곡과 플레이어 곡이 다름 → 플레이어의 옛 곡이 아니라 **화면에 있는 곡을 새로 시작**
  - 둘이 같음 → 평소 재생/일시정지
- 곡 전환 시 위치·길이도 `PlayRequestGate.switchedState/pendingState/positionAfterSwitch/durationAfterSwitch`로 항상 새 곡 기준으로 초기화합니다.

## 2. 하단 3버튼 내비게이션 바 뒤에 겹쳐 보이던 막대 정리

- **확인 결과:** f02 화면 아래 `하얀 그리움` 막대처럼 보인 것은 두 번째 미니 플레이어가 아니라, **탐색 검색 결과의 `곡 20개` 목록 첫 행(`하얀 그리움 fromis_9 0:00` + 하트·추가·⋮ 아이콘)**이 투명한 3버튼 시스템 내비게이션 바 영역까지 그려진 것이었습니다. 앱 안에는 `LiveMiniPlayer` 1개·`FloatingNavBar` 1개만 있습니다(단일 미니 플레이어 유지).
- 탭 화면(`TabHostFrame` 래퍼)과 상세 페이지(`AnimatedContent`)에 `navigationBarsPadding()`을 적용해 **콘텐츠가 시스템 내비게이션 바 위에서 끝나도록** 했습니다. 플로팅 미니 플레이어·탭 캡슐은 원래 자체 `navigationBarsPadding()`을 유지합니다.

## 3. "다음 순서로 재생"이 동작하지 않던 문제

- **원인:** 검색 결과의 곡 행 대부분은 iTunes 카탈로그 행(`needsMatch`, 아직 YouTube 영상 id 없음)이라 `playNext()`가 맨 앞의 `if (!QueuePlan.isPlayable(track))`에서 바로 `"이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다"`로 거절했습니다. 재생 중 곡이 없는 첫 재생도 `play(...)`가 아니라 거절됐습니다. 또한 셔플 모드에서는 `seekToNextMediaItem()`이 셔플 순서를 따라 삽입한 곡을 건너뛸 수 있었습니다.
- **수정 (`player/QueueNext.kt` 신규, `PlaybackManager.playNext/next`):**
  - `QueueNext.plan()`으로 화면 행 번호와 플레이어 타임라인 인덱스를 구분해 새 곡을 **현재 곡 바로 뒤**에 삽입하고, 이미 대기열에 있으면 **그 자리로 이동**합니다.
  - 카탈로그 행은 `resolveTrack`으로 **음원을 먼저 찾은 뒤** 다음 순서로 넣습니다. 찾는 중에는 "다음 곡을 준비하는 중…" 안내, 실패 시에만 못 찾음 안내.
  - 삽입·이동 후 `prefetchAround()`로 다음 곡 스트림을 미리 데웁니다.
  - `pinnedNextId`로 "다음 순서로 재생"한 곡을 고정: **Next 버튼**은 타임라인에서 그 곡을 찾아 바로 재생(셔플 중에도)하고, **자동 다음 곡 전환** 때도 고정된 곡이 아니면 그 곡으로 이동합니다.

## 4. 검색 속도 개선 (`MainViewModel.scheduleSearch`, `SearchCache.kt` 신규)

- **아티스트 검색을 병렬로**: `ITunes.artistSearch`를 `async`로 옮겨 곡 검색(YouTube Music 카탈로그·iTunes)이 끝나기를 기다리게 하지 않습니다.
- **점진적 표시(progressive rendering)**: YouTube Music 카탈로그 응답이 도착하면 **바로 `UiState.Ready`로 곡 목록을 먼저 표시**하고, iTunes 가게 병합·정확한 결과 보완·분위기 정렬·아티스트 행은 이어서 같은 화면을 갱신합니다. 가게 응답이 느려도 스피너에 갇히지 않습니다.
- **디바운스/타임아웃 조정**: 입력 디바운스 `420ms → 220ms`. YouTube Music 5초, iTunes 가게 6초, 아티스트 3.5초, Deezer 4초, 플레이리스트 6초, 취향 패스 3초, 일반 YouTube 폴백 8초. 길게 이어지던 `14s → 10s → 7s → 15s` 체인을 없앴습니다.
- **5분 인메모리 검색 캐시**: `(mode, method, 정규화된 검색어)` 키로 `SearchPayload`를 5분간 보관(최대 20개, LRU). 같은 검색을 다시 하면 네트워크 호출 없이 즉시 결과가 나옵니다. 대소문자·앞뒤/중복 공백은 정규화합니다.

## 5. LK 계정 로그인 시 일반 VeloMusic의 유튜브 플레이리스트 동기화 표시

- **원인:** 일반 VeloMusic은 유튜브 계정의 재생목록을 보관함에 `pl_yt_…`(나중에 볼 동영상은 `pl_yt_WL`) 행으로 미러링해 두고, 이 행들은 `velomusic:v1`(v3 `profileData`, `playlists`)로 똑같이 동기화됩니다. Lite는 보관함에 `내 재생목록`만 그리는 화면(`LibraryOrder.own`)만 있어서, **동기화로 들어온 유튜브 플레이리스트가 데이터에는 있지만 화면에 보이지 않았습니다.**
- **수정:**
  - `LibraryOrder.searchMirrored(playlists, query)` 추가 — 미러(`pl_yt_…`) 목록을 검색어로 거릅니다.
  - `LibraryScreen`의 `전체`·`음악` 보관함에 **`유튜브 플레이리스트` 섹션**을 추가(`youtubePlaylistShelf`, `SavedYouTubePlaylistRow`)해 일반 VeloMusic의 유튜브 플레이리스트(`Reels에서 가져옴` 등)와 나중에 볼 동영상이 그대로 보이고 열립니다.
  - `SyncProfiles.toPayload`는 이 프로필의 기존 share와 최상위 문서에서 **Lite가 모르는 필드도 그대로 보존**합니다(`copyMissing`). `playlists`·`sourceId`·`videoType`·`sourceChannel` 등 행 정보는 `SyncMerge.mergePlaylists` 왕복에서 유지되며, 일반 VeloMusic의 `velomusic:v1` 데이터(다른 프로필 share 포함)를 지우거나 덮어쓰지 않습니다.
  - Lite가 다시 계정에 쓸 때도 유튜브 플레이리스트가 `playlists`·`profileData.default`·최상위 문서에 그대로 남습니다.

## 검증

- 단위 테스트: `VeloMusicLiteTest` **58/58 통과** (v1.1.5의 51건 + v1.1.6 신규 7건: 재생 세대 폐기, 0:00/길이 초기화, 화면 곡 기준 Play 버튼, 미니 플레이어 단일·내비게이션 바 인셋, 다음 순서 삽입·Next 고정, 검색 캐시/TTL/키 정규화·병렬/점진 검색, LK 동기화 유튜브 플레이리스트 왕복)
- `versionCode 5 → 8`, `versionName 1.1.5 → 1.1.6`, 같은 서명 키(`d1aa01e6…`), `com.velomusic.lite`
- VeloMusic Lite 규칙 유지: 민트 틸(#14B8A6), 금지 모듈(haze·gms/cast·WorkManager·VeloWidgets·VeloConnect·CanvasVideo·RemoteControl·FollowNews·UpdateWatcher) 0건
