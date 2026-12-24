# VeloMusic Lite v1.1.7

**재생 파이프라인(1 MiB 청크 Range·캐시 무결성·오류 복구) · 곡 중간에 다음 곡으로 넘어가던 문제 수정 · 검색 속도/누락/연속 검색·한국 네트워크(no VPN) 대응 · "What Is Love" 공식 음원 선택 · 유튜브 동영상·쇼츠·유튜브 재생목록 LK 동기화 차단.** v1.1.6의 기능과 v1.1.5·v1.1.4의 민트 틸(#14B8A6) 테마·이중 TTL 스마트 캐시는 그대로입니다. (`com.velomusic.lite`, 1.1.7 / versionCode 9)

## 1. 재생 파이프라인 (Mochy Music 분석 기반, Lite 경량 구현)

- **`player/ChunkedStreamDataSource.kt` 신규 — 1 MiB 순차 Range 읽기**
  - `googlevideo.com` / `*.googlevideo.com` URL에서 `clen` 파라미터나 확정 길이(`Format.contentLength`)를 알 수 있으면 **1 MiB(`1024 * 1024L`) Range 요청**을 순서대로 보냅니다(`bytes=start-end`, 마지막 범위는 파일 끝에서 잘라 416이 나지 않게 처리).
  - **범위 경계를 EOS로 오인하지 않음**: 한 청크가 끝나면 `position`에서 다음 1 MiB 범위를 이어서 열고, 파일 끝(`position >= totalLength`)에서만 `-1`을 반환합니다.
  - **중간 연결 끊김 이어받기**: 읽는 도중 `IOException`/짧은 응답으로 끊기면 현재 재생 바이트(`position`)에서 다시 연결해 이어서 읽습니다(최대 3회 `MAX_RESUMES`). 3회를 넘으면 EOF로 끝내지 않고 `IOException`을 던져 플레이어 재시도(같은 위치 `seekTo`)로 넘깁니다.
  - 길이를 모르거나 `position > total`이면 기존 pass-through 경로를 그대로 씁니다(`VeloDataSource.openUpstream`).
  - `VeloDataSource.resolveTarget`이 `velo://audio/{id}`에서 해석한 `itag`·확정 길이를 함께 넘깁니다.
- **캐시 무결성 (`CacheIntegrity`, `SmartCache`, `PlaybackCache`, `VeloDataSource`)**
  - 스트림을 열기 전에 `SmartCache` 원장에 기록된 **itag·파일 길이·완료 여부**와 지금 해석한 스트림을 비교합니다: 다른 itag(모바일 저음질 ↔ Wi-Fi 최고 음질)나 다른 길이면 캐시 바이트를 버리고, 완료 표시된 항목의 바이트가 모자라면(truncated) 버립니다(`holdsWhole`/`isTruncated`). 서로 다른 itag 바이트가 한 `velo://audio/{id}` 키에 섞이지 않습니다.
  - 스트림을 끝까지 읽으면 `SmartCache.markCompletedIfWhole`로 완료를 표시하고, 전체 prefetch가 끝나도 표시합니다.
  - `SmartCache` 엔트리에 `itag`, `contentLength`, `completed` 필드를 추가했습니다(기존 엔트리는 기본값 0/false로 읽힘).
- **오류 복구 (`player/PlaybackErrors.kt` 신규, `PlaybackManager.handleFailure`, `VeloDataSource`)**
  - **HTTP 416(Range Not Satisfiable)**: 범위/캐시가 어긋난 것 → 해당 곡 캐시 바이트 삭제 + URL 재해석 후 같은 위치에서 재시도. `VeloDataSource`에서도 416을 만나면 캐시를 지우고 다시 해석합니다.
  - **HTTP 403/410(만료 URL)**: URL 캐시·플레이어 응답을 버리고 새 URL로 재시도.
  - 곡당 재시도 상한 **`MAX_RETRY_PER_SONG = 3`**, 간격 **1초(`RETRY_DELAY_MS = 1000`)**, `performAggressiveCacheClear`(URL 캐시 + 해당 곡 캐시/원장 삭제 후 강제 URL 재해석). 재시도를 다 쓰면 기존 `PlaybackGuard`(다음 곡/재생목록 재적재/중지)로 넘어갑니다.

## 2. 곡이 끝나지 않았는데 다음 곡으로 넘어가던 문제

- **`EarlyStop`**: 정상 길이(30초 이상) 곡에서 재생 위치 기준 **남은 길이가 10초 초과(`MIN_REMAINING_MS = 10_000`)**일 때 `STATE_ENDED`가 오면 곡이 끝난 것이 아니라 스트림이 잘린 것으로 판정합니다.
- 이때 다음 곡으로 넘기지 않고 **같은 위치로 다시 재생**합니다: 해당 곡의 URL/캐시 정리(`performAggressiveCacheClear`) → `prepare()` → `seekTo(at)` → `play()`, 곡당 최대 3회까지. 끊긴 스트림에 맞춰 1 MiB 청크 리더도 중간 지점에서 이어받습니다(§1).

## 3. 검색 속도·UX 최적화 (검색 가이드 기반, `SearchPipeline.kt` 신규)

- **디바운스 분리 + 이전 요청 즉시 취소**: 로컬 필터 `0ms`, 자동완성 `120ms`, 외부 API 본 검색 `180ms`(기존 220ms 하나). `SearchScheduler`가 새 입력마다 이전 검색 코루틴을 취소하고, HTTP 호출을 `enqueue + Call.cancel` 기반 코루틴(`Http.getSuspend`/`postJsonSuspend`)으로 바꿔 취소 시 소켓도 닫힙니다. 배경 매칭/한글화 작업(`matchJob`, `localizeSearchJob`)도 새 검색 시 즉시 취소합니다.
- **Stale UI 가드 (`SearchGuard`)**: `SearchPayload.forQuery`와 현재 검색어가 다르면 늦게 도착한 응답이 화면을 덮지 않습니다(`SearchScreen`의 `SearchGuard.gate`).
- **탭·검색어별 인메모리 뷰 상태 (`SearchViewStates`) + 5분 `SearchCache`**: 검색어를 다시 입력하거나 돌아오면 즉시 복원 + 스크롤 위치 복원.
- **조기 페이지네이션 프리페치 (`PagerPrefetch`)**: 검색 결과는 20개 페이지로 그리고, 하단 4개 아이템이 보이기 시작하면 다음 페이지를 미리 펼칩니다.
- **썸네일 RGB_565**: 리스트 썸네일(`Thumbs.Tier.LIST`)만 `RGB_565` + 디스크 캐시 강제, 큰 커버/투명 아이콘은 `ARGB_8888` 유지.

## 4. 검색 누락·연속 검색 느려짐·한국 네트워크(no VPN) 대응

- **일부 곡 누락 원인 수정**: iTunes 응답이 있으면 www.youtube.com 검색을 아예 쓰지 않던 흐름을 고쳐, **iTunes Search API + www.youtube.com InnerTube를 병렬 primary**로 쓰고 `CatalogueMerge.matchStoreRows`(가게 행에 공식 업로드 id 메모리 매칭) + `CatalogueMerge.webExtras`(가게에 없는 곡 보완; 한글 한 음절 "눈" 같은 검색어도 유지)로 합칩니다.
- **연속 검색 1→2→3회차 느려짐 원인 수정**: ① 기존 `InnerTube.musicPost`가 블로킹 `execute()`라 취소가 먹지 않아 `music.youtube.com` 호출이 소켓/스레드를 20초씩 점유·누적 → 모든 요청을 취소 가능한 suspend 호출로 전환하고 OkHttp `Dispatcher`(maxRequests 64 / **host당 16**)를 지정, ② `localizeSearchJob`·`matchJob`이 새 검색에서 취소되지 않던 문제 → 즉시 취소, ③ 백그라운드 매칭 상한 축소(`MATCH_TOP = 12`, 동시 2곡, phrase당 2.5초), ④ 메인 검색에서 `music.youtube.com`을 await하던 것을 제거.
- **VPN 없는 한국 네트워크**: `music.youtube.com`은 한국 제한이므로 **의존하지 않습니다**. `www.youtube.com` InnerTube + iTunes Search API(KR→US 상점, `lang=ko_kr`, `hl=ko`/`gl=KR`)가 주력이고, `music.youtube.com`은 짧은 예산(1.2초 `MUSIC_CATALOGUE_BUDGET_MS`)과 **실패 시 10분 브레이커**(`InnerTube.musicAllowed`/`noteMusicFailure`/`noteMusicSuccess`, 열려 있으면 즉시 빈 결과) 뒤에서만 선택적으로 시도합니다. `officialSongSearch`(정확 매칭)도 www.youtube.com 먼저, music은 1.2초 예산으로만.
- IPv4 우선/폴백은 별도 코드 변경 없이 기존 OkHttp DNS(path)를 그대로 씁니다(검토 결과: 시스템 DNS가 제공하는 순서대로 IPv4/IPv6를 모두 시도하므로 강제하지 않음).

## 5. "What Is Love"가 공식 음원이 아니던 문제

- 원인: TWICE "What Is Love?" 검색에서 JYP 공식 M/V가 뮤직비디오 감점(-12)과 임계값(26) 미달로 밀려, 같은 아티스트의 **Dance Video**가 선택됐고, 랜덤 채널의 `[MP3 Audio]`도 걸러지지 않았습니다.
- 수정: `ITunes.normalize`/`SongIdentity.rawTitleKey`에 `?`·따옴표 구두점 정규화 추가, `OfficialAudio.stageWords`에 `dance video`, `dance practice`, `performance video`, `choreography video` 등 추가, 라벨/아티스트가 보증하는 공식 M/V는 감점 대신 **+6**(그 외 M/V는 -12 유지). 이제 JYP 공식 `i0p1bmr0EmE`가 선택됩니다.

## 6. 유튜브 동영상·쇼츠·유튜브 재생목록은 Lite에서 동기화하지 않음 (`data/LiteSyncFilter.kt` 신규)

- **동기화 자체를 차단**: LK 계정(`velomusic:v1`)에서 유튜브 동영상(`VIDEO`)·쇼츠(`SHORT`) 행과 유튜브 재생목록(`pl_yt_…` 미러, `ytPlaylists` 필드)을 **pull·병합·로컬 저장·push 모두에서 제외**합니다.
- **로컬 정리**: 이전 Lite 빌드가 로컬에 저장한 유튜브 동영상·쇼츠 행, 유튜브 재생목록을 `LibraryStore` 로드/`replaceAll` 시 `LiteSyncFilter.clean`으로 제거하고 1회 다시 저장합니다. 보관함의 `유튜브 플레이리스트` 섹션과 유튜브 계정 동기화(`syncYouTubePlaylist`, `loadYouTubeLibrary`)도 제거/비활성화했습니다.
- **클라우드 원본 보존**: Lite가 push할 때 계정의 기존 share에서 출발해 **음악 필드만 병합**합니다(`mergeIntoCloud`). 일반 VeloMusic의 유튜브 동영상·쇼츠·유튜브 재생목록(`pl_yt_…`), `ytPlaylists`와 Lite가 모르는 키는 절대 삭제·덮어쓰지 않습니다. "보관함 비우기"(`wipeMusic`) 때도 음악 목록만 비우고 클라우드의 유튜브 원본은 남습니다.
- **일반 음악 동기화 유지**: 사용자가 만든 플레이리스트, `Reels에서 가져옴`, `Pure Audio에서 가져옴`, 좋아요, 감상 기록, 보관 앨범, 팔로우는 그대로 동기화됩니다. 음악 플레이리스트 안에 섞여 있던 동영상/쇼츠 행은 동기화·표시에서 빠집니다.

## 검증

- 단위 테스트: `VeloMusicLiteTest` **70/70 통과**, `ChunkedStreamDataSourceTest`(Robolectric, 실제 청크 읽기·중간 끊김 이어받기) **3/3 통과** — 합계 **73건**
- `versionCode 8 → 9`, `versionName 1.1.6 → 1.1.7`, 같은 서명 키(`d1aa01e6…`), `com.velomusic.lite`
- VeloMusic Lite 규칙 유지: 민트 틸(#14B8A6), 금지 모듈(haze·gms/cast·WorkManager·VeloWidgets·VeloConnect·CanvasVideo·RemoteControl·FollowNews·UpdateWatcher) DEX 0건
