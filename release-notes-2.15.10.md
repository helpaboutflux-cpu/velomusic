# VeloMusic 2.15.10 — Mochy 파이프라인·검색 최적화 + 검색 누락·연속 검색 지연·"What Is Love" 공식 음원 수정

민중님 제보: `"검색 속도 개선 및 일부 곡을 찾지 못하는 문제"`, `"업데이트 직후 첫 검색('눈')만 빠르고 그 이후 검색부터 다시 느려지는 현상"`,
`"What Is Love가 공식 음원이 아닌 현상"`, `"모치뮤직의 검색이 vpn없이 가능하게 해야 해"`, `"유튜브 뮤직은 우리나라에서 안되잖아"`.

기존 v2.15.9 기능(로딩 속도·`LyricSeek`·`PlayRequestGate`·검색 병렬화/캐시·Art Track·로마자 `ㅎ`)과 디자인(보라 테마·Water Flow·MV/Loop·Cast·Velo Connect·위젯·v2.15.8 절전)은 그대로입니다. (`com.velomusic.app`, 2.15.10 / versionCode 65)

## 1. 재생 파이프라인 (Mochy Music 기반)

### 1-1. `ChunkedStreamDataSource` — 1 MiB 청크 Range 읽기
- `player/ChunkedStreamDataSource.kt` (신규): `googlevideo.com` / `*.googlevideo.com` URL에서 `clen` 파라미터나 확정 길이를 알 수 있을 때 **1 MiB(`1024 * 1024L`) 순차 Range 요청**으로 읽습니다. `ChunkedRange` 순수 규칙(`totalFromUrl`, `useChunking`, `chunkLength`, `specEnd`, `hasMoreAfterChunk`, `openLength`).
- **청크 경계는 EOS가 아닙니다**: 청크가 끝나고 스펙 길이/전체 길이가 남아 있으면 다음 Range를 열어 이어 읽고, 스펙 끝(또는 `clen`)에 닿았을 때만 `RESULT_END_OF_INPUT`을 반환합니다.
- 길이를 모르거나 `position > total`이면 기존 pass-through(단일 응답) 폴백. `VeloDataSource.openUpstream`이 청크 소스로 위임하고 403/410은 기존 클라이언트 폴백 루프가 계속 처리합니다.

### 1-2. 캐시 무결성과 `itag` 섞임 방지
- `PlaybackCache.holdsWhole(context, key, contentLength)`: `SimpleCache` 스팬 합계가 `contentLength`보다 작으면 **잘린(truncated) 캐시 엔트리로 보고 삭제**합니다 (`CacheIntegrity.holdsWhole` / `isTruncated`).
- `PlaybackCache.dropStaleCachedBytes(context, key, itag, contentLength)`: `StreamResolver.onResolved` 훅으로 방금 해석된 `itag`/길이를 받아, 이전에 같은 키에 캐시된 포맷과 다르면 기존 바이트를 **선제 삭제**합니다(`CacheIntegrity.formatChanged`). 다른 itag/포맷 바이트가 한 캐시 엔트리에 섞이지 않습니다.

### 1-3. 오류 복구·폴백 강화 (`onPlayerError`)
- `PlaybackRecovery`(신규): HTTP **416**(Range Not Satisfiable) → `RANGE_NOT_SATISFIABLE`, HTTP **403/410**(만료 URL) → `EXPIRED_URL`, 네트워크 오류 → `RETRYABLE_NETWORK`, 그 외 → `FATAL`. `httpStatusOf`는 예외 cause 체인에서 `InvalidResponseCodeException.responseCode`를 찾습니다.
- `PlaybackManager.handleFailure`: 416/403/410(및 비-HTTP 네트워크 오류)은 **`MAX_RETRY_PER_SONG = 3`**, **`RETRY_DELAY_MS = 1000L`** 상한으로 재시도하며, 매번 `performAggressiveCacheClear(mediaId)`(메모리 URL 캐시 `StreamUrlCache` + 해당 곡 `media_cache` + 리졸버 플레이어 캐시 삭제 후 강제 재해석)를 먼저 수행합니다. 상한을 넘으면 기존 다음 곡/대기열/정지 복구로 넘어가고, `STATE_READY`에서 재시도 카운트를 초기화합니다.

## 2. 검색 속도 & UX 최적화

- **디바운스 분리 + 이전 요청 즉시 취소**: `SearchDebounce` — 로컬 필터 `0ms`, 자동완성(타이핑 중 미리보기) `120ms`, 외부 API 본 검색(제출) `180ms`. 새 입력·새 검색 시 이전 `searchJob`·`matchJob`·`localizeSearchJob`을 즉시 취소합니다.
- **실제로 끊기는 네트워크 취소**: `Http.postJsonCancellable` / `Http.getCancellable`(OkHttp `enqueue` + `suspendCancellableCoroutine`, 취소 시 `call.cancel()`). `withTimeout`이 끝나도 20초짜리 blocking HTTP가 살아남는 문제를 없앴습니다.
- **Stale UI 가드**: 검색 상태에 `_searchForQuery`(`searchForQuery` StateFlow) + `SearchPayload.forQuery`를 두고, `SearchQueryGate.isCurrent(forQuery, currentQuery)`가 아닌 응답·화면은 그리지 않습니다(`SearchScreen`의 `visibleState`).
- **탭·쿼리별 인메모리 뷰 상태 캐싱**: `SearchViewStates` (`viewStateMap`) — 기존 5분 `SearchResultCache`와 연계. 탭을 바꾸거나 직전 검색어로 돌아올 때 0ms 즉시 복원(`setMode`에서도 복원 후 재조회).
- **조기 페이지네이션 프리페치**: `PaginationPrefetch.shouldPrefetch(lastVisibleIndex, totalItems)` — 하단 4개 아이템이 보이기 시작하면 `MainViewModel.prefetchNextPage()`가 `InnerTube.musicSearchPage(continuation)`로 다음 페이지를 미리 붙입니다. `SearchScreen`의 `listState` `snapshotFlow`에서 호출합니다.
- **썸네일 경량 디코딩**: `ArtImage`/`rememberImageRequest(lightweight = true)`가 리스트 썸네일을 **`RGB_565`**로 디코딩합니다. Coil 디스크 캐시(128MB)는 그대로이며, 큰 히어로 화면은 `lightweight = false`로 전체 색을 유지합니다.

## 3. 추가 제보 3건 — 원인과 수정

### 3-1. 일부 곡을 찾지 못하는 문제
- **원인**: ① `SongIdentity.rawTitleKey`가 `?` 등 문장부호를 지우지 않아 `"What Is Love?"`와 `"What Is Love"`가 다른 곡 키가 됐고, `SearchFill.exactTitle`/`mergeCatalogue`의 정확 일치 판정에서 빠졌습니다. ② `InnerTube.musicSearch`의 방송/무대 필터가 **가수(artist) 열을 채널처럼** 넘겨, 아티스트 이름이 방송 채널 조각과 겹치면 정상 곡을 걸렀습니다. ③ 한국에서 `music.youtube.com`이 비어/지연되면 YouTube Music 공식 카탈로그 행이 통째로 빠지고 일반 검색의 영상만 남았습니다.
- **수정**: `SongIdentity.rawTitleKey`·`ITunes.normalize` 문장부호(`?`, `&`, `×`, 곡선 따옴표 등) 정규화, `musicSearchPage`는 `sourceChannel.orEmpty()`로 채널을 판정, `musicPost`/`musicPostCancellable`이 `www.youtube.com`을 먼저 씁니다(§3-3). 일반 검색 폴백에서도 `OfficialAudio.isOfficialAudioUpload`로 Official Audio 업로드를 앞에 세웁니다.

### 3-2. 업데이트 직후 첫 검색만 빠르고 그 이후 검색이 느려지는 현상
- **원인**: 검색은 `withTimeout(5s/6s)`으로 감쌌지만 내부 `Http` 호출은 blocking `execute()`였습니다. 타임아웃이 나도 소켓은 `callTimeout`(20초)까지 살아남아 OkHttp 기본 **호스트당 5개** 슬롯을 점유했습니다. 게다가 첫 결과 직후 `startMatching`이 최대 20곡을 4개씩 병렬로 `music.youtube.com`/`www.youtube.com`에 질의하고, 검색마다 `music.youtube.com` 재시도 호출이 하나 더 남아, 첫 검색 뒤부터 슬롯이 포화 → 다음 검색의 iTunes/YouTube Music 요청이 줄을 서다 타임아웃 → 결과 누락·지연으로 이어졌습니다.
- **수정**: `Http` 공유 `Dispatcher(maxRequests = 96, maxRequestsPerHost = 16)` + 모든 검색 경로(`InnerTube`의 `postCancellable`/`musicPostCancellable`, `ITunes.fetch`)를 **호출 취소가 소켓에 전달되는** `postJsonCancellable`/`getCancellable`로 전환, `ITunes.match` 문구 루프에 `ensureActive()`, 새 검색 시 배경 `matchJob`/`localizeSearchJob` 즉시 취소. 연속 3회 검색 취소·일관성 단위 테스트 추가.

### 3-3. `What Is Love`가 공식 음원이 아닌 현상 + 한국에서 VPN 없이 검색
- **원인**: 공식 Art Track(`w4nihuYVTW0`, `MUSIC_VIDEO_TYPE_ATV`)은 YouTube Music(WEB_REMIX) 검색 응답에만 있습니다. 그런데 앱은 `music.youtube.com`에만 질의했고, 한국에서는 이 사이트가 막혀/비어 있어 `officialSongSearch`가 일반 `www.youtube.com` 검색으로 폴백했습니다. 일반 검색에는 Topic/Art Track이 없고 M/V만 있어 `ITunes.pick`이 JYP의 M/V(`i0p1bmr0EmE`)를 고를 수밖에 없었습니다. 또한 `"What Is Love?"`/`"What Is Love"` 키 불일치(§3-1)로 기억된 공식 음원이 다른 행에 닿지 않았습니다.
- **수정**: `InnerTube.musicHosts() = listOf("www.youtube.com", "music.youtube.com")` — **같은 WEB_REMIX InnerTube 검색을 `www.youtube.com`에 먼저 질의**합니다(실측 2026-12-24: `www.youtube.com/youtubei/v1/search`에 WEB_REMIX 컨텍스트로 요청 시 `music.youtube.com`과 동일한 ATV 결과, 0.45s; `FEmusic_home` 브라우즈도 동작). `music.youtube.com`은 폴백일 뿐 검색이 이 호스트에 의존하지 않습니다. 프로필/설정의 외부 프록시(`musicProxyBase`)는 비어 있을 때만 직접 연결이며, 외부 제한 프로바이더(JioSaavn·Monochrome 등)나 `.mochypck`에 의존하지 않습니다. `hl=ko`, `gl=KR` 컨텍스트 유지. 오디오 재생 URL 해석은 기존대로 `www.youtube.com` InnerTube player + NewPipeExtractor 폴백입니다.
- **문장부호/우선순위**: `"What Is Love?"`와 `"What Is Love"`를 같은 곡 키로, Art Track(ATV)을 M/V(OMV)·웹 검색 M/V보다 먼저(`musicVideoRank`, `sourceTierOf`, `isMusicVideoRow` 가점/감점), 단위 테스트에 라이브 응답 기반 `"What Is Love"` 케이스 추가.

## 4. 검증
- 신규 `V21510Test`: ChunkedRange 경계/EOS·폴백, CacheIntegrity(truncated/보유/포맷 변경), PlaybackRecovery(416/403/410/네트워크/치명 + 재시도 3회 + 공격적 캐시 초기화 배선), SearchDebounce/SearchQueryGate/SearchViewStates/PaginationPrefetch, RGB_565, 문장부호·필터·공식 음원 폴백, 취소 가능 HTTP·Dispatcher 16, 연속 3회 검색 취소·일관성 하네스, `"What Is Love"` ATV 선택, 버전 2.15.10/65.
- 기존 버전 단언 갱신 및 `V2159Test` 디바운스 단언 2건을 새 `SEARCH_DEBOUNCE_*` 상수에 맞춤. 비네트워크 전체 스위트 통과 확인(보고 참조).
- 릴리스 노트 `release-notes-2.15.10.md`.
