# VeloMusic Lite v1.1.5

**고화질 커버 복원 · 일반 VeloMusic 단어별 가사 · 공개 YouTube 플레이리스트 불러오기 수정 · 옛 라벤더 프로필 색 정리.** v1.1.4의 민트 틸(#14B8A6) 단일 테마·이중 TTL 스마트 캐시·자동 음질·공식 음원 우선순위와 v1.1.2의 8/12/16dp `SpotCorners`·하단 바·스포티파이 플레이리스트·가사 박스 제거는 그대로입니다. (`com.velomusic.lite`, 1.1.5 / versionCode 7)

## 1. 이미지 화질 개선 — 큰 곳은 고화질, 작은 행은 가볍게
- **`ui/Thumbs.kt`를 두 단계 해상도(`Thumbs.Tier.LARGE` / `LIST`)로 나눴습니다.**
  - **LARGE (아티스트 히어로 배너, 플레이리스트 큰 커버, 앨범 아트, 플레이어 큰 커버, 알림·잠금화면 아트워크)**
    - YouTube 썸네일: `maxresdefault` (1280×720) → 404/실패 시 `sddefault` (640×480) → `hqdefault` (480×360) 사다리.
    - Google 사진 CDN(`lh3.googleusercontent.com` 등): `=w1080-h1080-l90-rj` (실패 시 512 → 240 → 원본).
    - 채널 아바타(`yt3.googleusercontent.com`·`yt3.ggpht.com`): `=s1080-c-k-c0x00ffffff-no-rj` (실패 시 512 → 240).
  - **LIST (행 44~58dp·작은 카드)**: YouTube는 `hqdefault` (480×360, 실패 시 `mqdefault`), 아바타는 `=s240` / `=w240-h240-l90-rj`. 화질은 유지하고 데이터는 아낍니다.
- **아티스트 히어로 배너**: `ArtistScreen` 히어로가 더 이상 160px 아바타를 화면 가득 늘려 뿌옇게 보이지 않습니다. 1080px 원본을 `ContentScale.Crop`(가로 꽉 채우고 세로만 중앙 크롭, 비율 왜곡 없음)으로 290dp 띠에 그립니다. 88~104dp 원형 아티스트 카드는 LIST(240px)로 가볍게.
- **큰 커버 적용처**: 아티스트 히어로·트랙/앨범 타일(146~150dp)·영상/뉴스 와이드 카드·아티스트 플레이리스트 카드(140dp) / 플레이리스트 상세 큰 커버(PlaylistCover 포함) / 플레이어 큰 커버(곡 전환 커버·태블릿 커버·모프 커버) / TOP 100 커버 / 앨범 커버(118·132dp) / 홈 큰 정사각 카드(140~164dp) / 탐색·무드 와이드 카드 / 매거진 히어로 / 라이브러리·브라우즈 카드.
- **캐시 키 분리**: `Thumbs.cacheKey(url, tier)`가 티어별 주소를 그대로 Coil `memoryCacheKey`·`diskCacheKey`로 넘겨, 작은 행에서 받은 저화질 썸네일이 히어로·커버 자리에 재사용되지 않습니다. v1.1.4의 `mqdefault`·`=s160`·`=w320` 캐시 항목은 새 주소와 키가 달라 자연히 버려집니다. 실패 사다리도 티어별로 분리(`Thumbs.ladder(url, tier)`).
- **플레이리스트 4분할 콜라주**(`PlaylistCover`/`PlaylistCollage`)도 같은 사다리·캐시 키를 쓰도록 통일하고, 큰 커버에서는 LARGE로 그립니다.
- **알림/미디어 세션**(`ArtworkCache`)은 기본 LARGE 사다리(1280px·1080px)를 사용합니다.

## 2. 단어별 가사 — 일반 VeloMusic 형식으로 복원
- v1.1.0 Lite의 "단어 단위 점등"을 걷어내고 일반 `VeloMusic`(`main` v2.15.8) `PlayerScreen.kt`의 단어별 가사 렌더링을 그대로 복원했습니다.
  - **스윕**: `buildSweep`의 문자 단위 소프트 엣지 스윕(`softEdge`·`appendChar`, `lerp(base, lit, local)`, 단어 길이 대비 진행률 `(at - start) / span`, 시작 전 글자 dim 유지).
  - **현재 줄 강조**: 활성 줄 `ACTIVE_SCALE 1.15f` 스프링(`dampingRatio 0.78 / stiffness 320`), 줄별 알파 `tween(420ms)`.
  - **전환**: 55ms 스태거 웨이브(`wave`, `riseStaggerMs`·`riseDp`), 흐름(flow) 모드의 도착 슬라이드(`arrive`, 520ms), 줄 간 드리프트(`LINE_DRIFT_DP 3.5`).
  - **깊이·그림자**: 원근 블러(`blurRadius` → `Modifier.blur`), 활성 줄 다크 테마 소프트 섀도(`Shadow 18f`). `haze` 등 금지 모듈은 여전히 0건(Compose 기본 `Modifier.blur`만 사용).
  - 줄 간격(`54dp`), 글자 크기(27sp/행간 33sp), `WORD_LEAD_MS 120ms`, 하단 가사 힌트(`LyricsHintLine`)의 같은 스윕, 번역 줄 스타일 모두 본앱과 동일.
- v1.1.4의 100ms 단어 페이드(`WordFade`, `WORD_FADE_MS`, `rememberWordFade`, `activeWordIndex`)는 본앱 스윕으로 대체되어 제거했습니다.
- **테마**: 색은 전부 `Velo.PlayerInk`(민트 틸 단일 테마 토큰) — 보라 `#7C3AED`·초록 `#1DB954` 재도입 0건.
- **가사 뒤 단색 라운드 박스 제거 상태 유지**(`LyricsView` 배경 없음, 단어별/줄별 토글·전체 화면·정보 키 그대로).

## 3. 공개 YouTube 플레이리스트 불러오기 수정 (아티스트 페이지 `ILLIT ON AIR` 오류)
- 증상: 아티스트 페이지의 공개 YouTube 플레이리스트를 열면 `나 · 비어 있음` / "재생목록을 불러오지 못했습니다…"가 떴습니다.
- **`InnerTube.playlistTracks(playlistId, limit)` 재구성**
  1. **`VL` 접두사 정규화**: `plainPlaylistId()`(앞 `VL` 제거) / `playlistBrowseId()`(`VL` 한 번만 붙임) — 이미 `VL`로 시작하는 ID가 `VLVL…`로 깨지지 않습니다.
  2. **www.youtube.com browse**(로그인 쿠키 포함) → `playlistVideoRenderer` + `lockupViewModel` 파싱(`parseWebPlaylistPage`), 이어짐(continuation) 페이지 최대 6장까지 `limit`까지.
  3. **0건이면 music.youtube.com browse(WEB_REMIX, 로그인 시 인증)** → `musicPlaylistShelfRenderer` 안의 **`musicResponsiveListItemRenderer`**를 `musicItemToTrack`으로 파싱(`parseMusicPlaylistPage`), 이어짐 페이지도 추적(`playlistTracksMusic`).
  4. **그래도 0건이면 NewPipe / `YouTubeSource.playlist` 추출기 폴백**(`https://www.youtube.com/playlist?list=<id>`).
  - 세 소스의 시도 순서는 `playlistTracksFrom`으로 분리해 단위 테스트에서 검증합니다.
- **플레이리스트 상세 페이지**: 로그인 여부와 관계없이 `InnerTube.playlistTracks` 체인을 먼저 타고, 그래도 비면 기존 `YouTubeSource.playlist`로 폴백합니다.

## 4. 제작자 표시 · 옛 라벤더 프로필 색 정리
- **공개 YouTube 플레이리스트 헤더**: 제작자 행이 더 이상 로컬 프로필 `나`가 아니라 업로더/채널명(페이지가 알 때) 또는 **`YouTube`**를 민트 틸 원형 재생 마크와 함께 표시합니다. 내 플레이리스트(`LocalPlaylist`·저장본)는 기존처럼 프로필 아바타·이름을 유지합니다.
- **옛 라벤더 프로필 색 → 민트 틸**: v1.0.0~v1.1.3이 저장해 둔 첫 프리셋 색(`#D9CDFF-#F8D8F2`, 본앱 시절 라벤더 그라데이션)이 v1.1.4의 팔레트 개편 뒤에도 "사용자 지정 색"으로 남아 아바타가 연보라색이었습니다. `Profiles.LEGACY_PAIRS`로 민트 틸 그라데이션(`#CCFBF1→#F0FDFA`, 포인트 `#14B8A6`)에 매핑해 아바타·링·브러시·강조색이 민트 틸로 그려지게 했습니다. 단색 옛 보라(`#7c3aed`) 매핑과 현재 8색 팔레트는 그대로입니다.

## 검증
- `VeloMusicLiteTest`: **51건 전부 통과** (기존 45건 중 사양 변경 3건 갱신 + v1.1.5 신규 6건: 티어별 고화질 선택, 티어 캐시 키 분리·적용, 히어로·큰 커버 배선, 본앱 단어별 가사 형식·금지 모듈 0, `VL` 정규화·`musicResponsiveListItemRenderer` 파싱·web→music→extractor 폴백, 공개 플레이리스트 제작자 표시·옛 라벤더 색 민트 틸 매핑).
- 금지 모듈(`haze`, `androidx.work`, `gms/cast`, `VeloWidgets`, `CastOptionsProvider`, `VeloConnect`, `CanvasVideo`, `RemoteControl`, `FollowNews`, `UpdateWatcher`) 0건 유지.
