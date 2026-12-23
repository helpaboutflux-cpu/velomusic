# VeloMusic Lite v1.1.4

**민트 틸(#14B8A6) 단일 테마 · 이중 보관 기간 스마트 캐시 · 네트워크 자동 음질 · 단어별 가사 100ms 페이드 · 공식 음원 우선순위 보강.** v1.1.2의 8/12/16dp `SpotCorners`·하단 바 통일·스포티파이 플레이리스트·`SpotMotion`·가사 박스 제거와 v1.1.3의 `750ms` `LoadControl`·요청 1회 종료·`StreamUrlCache`·공유 OkHttp 연결 풀은 그대로입니다. (`com.velomusic.lite`, 1.1.4 / versionCode 6)

## 1. 민트 틸(#14B8A6) 단일 테마 컬러 + 앱·스토어 아이콘
- 스포티파이 초록(`#1DB954`)과 옛 Velo 보라(`#7C3AED`·`#8465EC`) 포인트 컬러를 전수 제거하고 **민트 틸 한 계열**로 통일했습니다.
  - `MagazineColors`: `MINT_TEAL #14B8A6`(다크 포인트), `MINT_TEAL_DEEP #0F766E`(라이트 포인트·흰 글자 대비 5.6:1), `MINT_TEAL_LIGHT #5EEAD4`(다크 보조), `MINT_TEAL_SOFT #E6FAF6`, `MINT_TEAL_LINE #99F6E4`. `SPOTIFY_GREEN`·`DARK_ACCENT`는 `#14B8A6`을 가리킵니다.
  - 다크 배경 `#121212`/`#181818`/`#282828`은 그대로 유지.
  - `VeloUiKit`(`VeloViolet` → `VeloMint*`), `EntryMotion.VeloLogo.ACCENT`, 온보딩 그라데이션·아이콘 배경, `Palette.Default`, `Magazine` 라벤더 필드, 실험실 미리보기, 플레이어 커버 그림자, `themes.xml colorAccent`, 프로필 첫 팔레트(라벤더 → 민트 틸)까지 민트 틸 계열/중성 톤으로 정리.
- **런처 아이콘**: `ic_launcher_foreground.xml` 가운데 바 `#8465EC → #14B8A6`, 레거시 `mipmap-*` PNG 10장(`ic_launcher`·`ic_launcher_round`)의 가운데 바를 민트 틸로 리컬러. `ic_launcher_background`(크림 `#FDFCF9`)·`monochrome`(흰색)은 플레이트/테마 아이콘 그대로.
- **Velo Store**: `velo-store/icons/velomusic-lite.png`(256×256, 민트 틸 바)를 새 경로로 업로드하고 `velomusic-lite` 항목의 `icon`을 이 경로로 변경. 일반 `velomusic` 아이콘 파일은 그대로 둡니다.

## 2. 이중 보관 기간 스마트 자동 캐시 (7일 / 30일)
- **TTL 두 종류** (`CachePolicy`, `player/SmartCache.kt`):
  - **대기열 자동 프리캐시 곡(AUTO)**: 마지막 프리페치/저장 후 **7일** 지나면 자동 삭제.
  - **사용자가 실제로 들은 곡(USER, 검색·재생목록·대기열 자동 전환 포함)**: 7일이 지나도 유지하고 **마지막 재생 후 30일** 지나면 자동 삭제. 다시 들으면 30일 타이머 갱신.
  - 배치 저장: `filesDir/cache_ledger.json`(JSON 원자 쓰기), 음원 자체는 기존 media3 `cacheDir/media_cache`(`SimpleCache`+`CacheDataSource`, `velo://audio/{id}` 키) 그대로.
- **네트워크별 프리캐시** (`PrefetchPolicy`, `Prefetch.warmOn`):
  - **Wi-Fi**: 대기열 뒤 최대 **20곡**을 뒤에서 자동 캐시(곡당 최대 12MB — 가벼운 스트림은 통째로 EOF까지 받음). 동시 다운로드는 최대 2개 세마포어.
  - **모바일 데이터 기본**: 바로 다음 **1~2곡**만 384KB 가볍게 프리페치(`AUDIO_AHEAD = 2`, v1.1.3 유지).
  - 설정 > 저장 공간 > **`모바일 데이터에서도 대기열 미리 받기`** ON/OFF 토글(`SettingsStore.mobileQueuePrefetch`, 기본 OFF). ON이면 모바일에서도 Wi-Fi와 같은 20곡 대기열 프리캐시.
- **용량 상한·정리**: 스마트 상한 **500MB**(`CachePolicy.CAP_BYTES`), 초과 시 만료 항목 → 오래된 **AUTO** → 오래된 **USER** 순으로 정리. `LeastRecentlyUsedCacheEvictor(512MB)`는 최후 하드 실링으로 유지.
- **정리 시점**: 앱 시작 직후 `DeferredStart` `step("cache")` + 곡 재생 시작(탭·자동 전환) 직후 저우선순위 데몬 스레드 `velo-cache-sweep` 1회. 폴링·`WorkManager`·주기 작업 **0건**. `LoadControl`/`maxBufferMs 60_000` 등 v1.1.3 버퍼 튜닝은 **미변경**.
- 스트림 URL 캐시(`StreamUrlCache`), 오디오 디스크 캐시, `mqdefault` 썸네일(`Thumbs`) 그대로 재사용.

## 3. 네트워크 기반 음질 자동 조절
- `AudioQuality.Auto`(기본): **Wi-Fi → 그 곡의 좋은 음원(AAC 최고 비트레이트**, `Best`와 동일) / **모바일 데이터 → 48~64kbps 가벼운 음원**(AAC·Opus 포함 최저~중저, 없으면 최저 비트레이트).
- 수동 고정 유지: 플레이어 오디오 시트의 `자동` / `최고 음질` / `데이터 절약`(가장 가벼운 음원).
- `StreamResolver.refreshNetwork`가 `ON_RESUME`마다 `VideoQuality.onWifi`와 함께 `AudioQuality.onWifi`를 갱신하고, Wi-Fi↔모바일 전환 시 다른 비트레이트로 받은 `StreamUrlCache`를 1회 비웁니다. NewPipe 폴백(`chooseNpeAudio`)도 같은 기준.

## 4. 단어별 가사 하이라이트 100ms 빠른 페이드
- `LyricsSpec.WORD_FADE_MS = 100`(80~120ms 범위). 현재 하이라이트되는 단어가 바뀔 때 그 단어만 `dim(α 0.30) → lit` 색·투명도 `lerp` **100ms FastOutSlowIn** 페이드(`WordFade`, `activeWordIndex`, `rememberWordFade`, `buildSweep(..., fade)`).
- 이전 단어는 즉시 완전 밝게 유지, 다음 단어는 dim 유지. 33ms 스윕 스텝과 같은 AnnotatedString 경로. **블러·글로우·스케일·스태거 추가 없음**. 가사 페이지(`SyncedLyrics`)와 하단 가사 힌트(`LyricsHintLine`) 모두 적용.

## 5. 공식 음원 우선순위 점검에서 찾은 버그와 수정
1. **`isOfficialRecording` 업로더 == 아티스트 버그**: 일반 YouTube 행은 `artist`와 `sourceChannel`에 같은 업로더가 들어가는데, 이를 `isOfficialMusic(title, channel, artist)`에 넘겨 `channelIsArtist(channel, artist)`가 채널을 자기 자신과 비교 → **모든 업로드가 공식 음원으로 통과**하던 구멍. 게이트에 아티스트를 비워 넘기도록 수정(Topic/레이블/VEVO/제목이 오디오라고 표기한 경우만 통과). v2.15.7 아티스트·길이 차단 게이트(`contradictedBy`·`farApart`·`uploaderArtist`)는 그대로.
2. **`YouTubeSource.musicScore`의 같은 버그 + MV/리업로드 편향**: 공식 판정에 업로더를 아티스트로 넘겨 비공식 리업로드가 -80 감점을 못 받았습니다. 수정 후 `MUSIC_VIDEO_TYPE_ATV`/`MUSIC_AUDIO` **+60**, `- Topic` **+50**, `ownedAudio` **+14**, `Official Audio` 제목 **+24**, 반면 `OMV` **-14**, MV 제목 **-8**, Official MV **+8**(기존 +16에서 하향). Topic 공식 오디오 > 공식 MV > 비공식 리업로드 순서를 단위 테스트로 고정.
3. **YouTube Music `musicVideoType` 무시**: `InnerTube.musicSearch`가 OMV만 뒤로 미루는 수준이었는데, `musicVideoRank`(0=ATV/MUSIC_AUDIO, 1=기타, 2=OMV)로 정렬해 Art Track이 항상 선두. `OfficialAudio.sourceTierOf`(ATV=0, OMV≥1)와 `isArtTrackRow`/`isMusicVideoRow`를 `OfficialSources.pick`·`ITunes.pick` 정렬에 추가하고, `ITunes.matchScore`에 ATV **+30** / OMV **-18**, `OfficialAudio.score`에 MV **-12**.
4. **`OfficialSources.isOfficial`**: YouTube Music ATV 행을 공식으로 바로 인정(불필요한 재검색·교체 방지), OMV 행은 공식 오디오가 아니므로 ATV로 해석.
5. **추가 발견 — `OfficialAudio.romanize` ㅎ 받침 크래시**: 종성 테이블이 27개(index 0..26)뿐이라 `좋`·`놓`·`않`(종성 index 27)이 들어간 한국어 제목에서 `ArrayIndexOutOfBoundsException`. 종성 28번째 `"t"`를 추가해 제목 매칭 크래시 제거.

## 검증
- `VeloMusicLiteTest`: **45건 전부 통과** (v1.1.3의 기존 36건 중 바뀐 사양 3건 갱신 + v1.1.4 신규 9건: 민트 틸/잔재 0, 아이콘 PNG 민트 틸 픽셀, 이중 TTL 정책, 500MB 상한 정리 순서, 캐시 배선·무폴링, 네트워크·모바일 토글 프리페치, 네트워크 자동 음질, 100ms 단어 페이드, 공식 음원 우선순위·로마나이즈).
- 금지 모듈(`haze`, `gms/cast`, `WorkManager`, `VeloWidgets`, `CastOptionsProvider`, `VeloConnect`, `CanvasVideo`, `RemoteControl`, `FollowNews`, `UpdateWatcher`) 0건 유지.
