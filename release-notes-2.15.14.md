# VeloMusic v2.15.14 (versionCode 69)

2026-12-25. 유튜브 탭 전면 개편 + 다음 추천 영상이 썸네일만 뜨던 긴급 버그 수정.

## 0. 긴급 버그 수정 — 다음 추천 영상이 재생돼도 화면이 안 나오고 썸네일만 뜨던 문제
- **원인**: 영상 재생이 끝나 다음 추천으로 넘어가는 순간 `PlaybackManager`의 전환 처리(`uiListener.onEvents`)가 `videoMode`를 `false`로 꺼 버렸습니다(Loop 피드만 예외). 그러면 앱의 `LaunchedEffect(shellPlayer.videoMode)`가 동영상 화면을 닫고 오디오 플레이어를 열어, 다음 영상은 소리만 나오고 플레이어에는 앨범 아트(썸네일)만 보였습니다. 같은 시점에 `maybeRefill`도 `videoMode=false`를 보고 음악 추천(라디오)으로 대기열을 채웠습니다.
- **수정**:
  - `PlayerState.videoContext`(유튜브 영상 대기열 여부)를 추가. 유튜브 탭/동영상 화면에서 시작하거나 `setVideoMode(true)`로 영상을 켜면 `true`, 음악 탭 재생은 `false`.
  - 전환(`onMediaItemTransition`/`onEvents`)에서 `videoContext`(또는 Loop)면 `videoMode`를 끄지 않고 유지합니다. `refresh()`도 URI가 아니라 `videoContext`와 사용자의 "오디오로 듣기" 선택(`videoAudioOnly`)으로 화면 모드를 계산합니다.
  - 다음 추천 항목은 영상 대기열에서 항상 영상+오디오 아이템(`velo://video|merged`)으로 만들어지고, 혹시 오디오 아이템으로 들어와 있으면 전환 순간 `ensureVideoItem()`이 그 자리에서 영상 아이템으로 다시 붙여 재생합니다(`replaceMediaItem`+`prepare`).
  - 동영상 화면에서 추천 항목을 탭(`seekTo`)할 때도 대상이 오디오 아이템이면 영상 아이템으로 바꾼 뒤 이동합니다. `enqueue`/`playNext`도 영상 모드에서는 영상 아이템으로 넣습니다.
  - "오디오로 듣기"로 끈 뒤에는 같은 영상 대기열에서도 화면을 다시 켜지 않고, 다시 영상을 켜면 대기 중인 추천 항목들도 `convertPendingToVideo()`로 모두 영상 아이템으로 바꿉니다.
- **회귀 테스트**: `V21514Test`가 `videoContext` 유지, 전환 시 `videoMode`를 끄지 않는 분기, 추천 항목의 영상 아이템 생성(`appendQueue`·`seekTo`·`ensureVideoItem`)을 소스/순수 함수로 검증합니다.

## 1. 유튜브 탭 검색 제목이 한국어로
- `YouTubeSource.init()`가 NewPipeExtractor에 `Localization("ko","KR")`뿐 아니라 **`ContentCountry("KR")`**까지 넘깁니다. 예전에는 content country가 빠져 `gl=US`로 요청이 나갔습니다.
- `NpeDownloader`가 모든 추출기 요청에 `Accept-Language: ko-KR,ko;q=0.9,en-US;q=0.3`을 기본으로 붙이고, `Http` 기본 헤더도 같은 값으로 맞췄습니다. InnerTube `webHeaders`/`remixHeaders`에도 같은 헤더를 붙였습니다.
- 유튜브 탭 검색(전체/영상)은 같은 검색어를 `InnerTube.webSearch`(WEB, `hl=ko`, `gl=KR`)로도 함께 물어, 같은 video id 행의 제목을 한국어 WEB 응답 제목으로 덮어씁니다(`YouTubeSource.koreanize`). 업로더·길이·채널은 그대로 유지합니다.

## 2. 유튜브 탭에서 영상 재생 시 기본 동영상 플레이어
- 유튜브 탭·유튜브 검색 결과·채널 페이지에서 영상을 탭하면 `playVideos`가 `showPending(video=true)` → `play(videoItemIndex=0)`으로 곧바로 동영상 화면을 엽니다(기본 동영상 모드).
- 음악 탭의 곡 재생(`playTracks`)은 기존처럼 오디오 플레이어가 기본이고, 동영상 화면의 "오디오로 듣기"로 언제든 전환됩니다.

## 3. 다음 추천 대기열 = YouTube 알고리즘 동영상
- `InnerTube.nextRelatedVideos`/`watchMeta`가 실제 `/youtubei/v1/next`의 `watchNext`/`secondaryResults`를 `hl=ko`/`gl=KR`로 불러 `compactVideoRenderer`·`lockupViewModel`을 파싱합니다. 현재 영상·쇼츠·믹스/라디오(`RD…`/`VL…`/`PL…`)·프리미어/예약·광고/유료/멤버 배지·중복·비공개/삭제 제목을 거르고 조회수·게시 시점·길이·채널 URL을 함께 읽습니다.
- `Radio.relatedVideos`가 `/next` 연관 동영상을 먼저 쓰고, 응답이 비었을 때만 기존 NewPipe watch-page 추천을 폴백으로 사용합니다.
- `PlaybackManager.refillNow`는 `videoContext`일 때 YouTube 연관 동영상만 채웁니다. 기기 보관함·iTunes 차트·음악 라디오는 영상 대기열에 절대 섞이지 않습니다. 실패 시 빈 결과를 반환하고 동영상 화면이 다시 시도합니다.

## 4. 새 유튜브 채널 페이지
- `ChannelScreen`을 유튜브 채널 페이지로 확장했습니다: 배너·아바타·채널명·**`@handle`**·구독자 수·설명(접힘/펼침), **동영상**(16:9 썸네일·한국어 제목·조회수·게시일·길이 배지) / **쇼츠**(2열 세로 그리드) / **재생목록** 탭.
- `InnerTube.channelHeader`가 채널 `/browse`의 `pageHeaderViewModel`·`channelMetadataRenderer`에서 핸들·구독자·배너·설명을 읽습니다(`YouTubeSource.channelDetails`에 `handle`·`channelId` 추가). 주소 없이 채널명만 있는 카드는 채널 검색으로 페이지를 찾습니다.
- 유튜브 탭 추천/검색 결과 동영상 카드의 **채널명**, 동영상 플레이어의 **채널 행**을 누르면 기존 음악 아티스트 페이지가 아니라 이 유튜브 채널 페이지로 이동합니다(`Track.channelUrl` 추가, `VideoCard.onChannelClick`).
- 쇼츠 탭 항목을 누르면 기존 쇼츠 플레이어로 재생합니다.

## 5. YouTube 모바일 스타일 동영상 플레이어
- `VideoScreen` 전면 개편: 상단 **16:9 풀폭 영상**(상태바 아래 edge-to-edge) + 탭 시 오버레이(닫기·PIP·10초 뒤로/앞으로·재생/일시정지·전체화면·오디오로 듣기·**빨간 시크바**와 시간).
- 영상 정보: 굵은 제목(2줄, 탭 시 설명 펼침)·조회수·게시 시점.
- **채널 행**(원형 아바타·채널명·구독자 수) → 탭 시 새 유튜브 채널 페이지.
- 가로 스크롤 **액션 칩 행**: 좋아요(실제 좋아요 토글)·담기·댓글(CommentsSheet)·공유(안드로이드 공유 시트)·오디오로 듣기·MP3·MP4(실제 저장)·더보기. 가짜 버튼 없음.
- 아래 **"다음 동영상"** 피드: YouTube 알고리즘 추천을 16:9 큰 썸네일 카드 + 제목·채널명·조회수·길이 배지로 나열, 탭 시 즉시 그 영상으로 전환하고 새 추천을 갱신합니다.
- 전체화면: 가로 회전 + 시스템 바 숨김(나가면 원복).

## 6. 가사 타이포그래피 가독성 개선
- 제보: "가사에 쓰는 폰트를 바꾸고 싶어 은근 가독성이 떨어져 좀 글자끼리 붙어있고 굵게".
- `LyricText`(전체 가사·싱크 가사·단어별 싱크 가사·번역 줄 공통)에 Pretendard `VeloFont`(Regular/Medium/SemiBold)를 명시하고, 재생 중인 줄은 **SemiBold(600)**, 비활성 줄은 **Normal(400)**로 계층을 낮췄습니다.
- 자간: 재생 줄 `-0.85sp` → **`+0.3sp`**, 번역 줄 `-0.35sp` → **`+0.2sp`**.
- 행간: 가사 줄 `33sp`(1.22×) → **`38sp`(1.41×)**, 번역 줄 `18sp` → **`22sp`(1.47×)**, 번역 줄 굵기는 항상 **Normal(400)**.
- 단어별 싱크 스위프(`buildSweep`)·타이밍·색·애니메이션·스크롤은 그대로입니다.

## 7. 검색 결과의 플레이리스트가 재생되지 않던 문제 (Lite v1.1.5 체인 이식)
- 원인: 메인 빌드는 로그인 상태에서만 `InnerTube.playlistTracks`를 먼저 시도하고, 로그아웃 상태에서는 곧바로 NewPipe 추출기로 갔습니다. 검색 결과의 YouTube Music 공개 플레이리스트(예: `ILLIT ON AIR` 류)는 웹 페이지가 빈 목록을 주고, 추출기·웹만으로는 곡이 비어 "눌러도 음악이 안 뜨는" 상태였습니다.
- Lite에서 정상 동작하던 3단 체인을 그대로 이식했습니다(`InnerTube.playlistTracksFrom` → `playlistTracksWeb` → `playlistTracksMusic`(WEB_REMIX `musicPlaylistShelfRenderer` 파싱) → `YouTubeSource.playlist` 추출기). `VL` 접두 정규화(`plainPlaylistId`/`playlistBrowseId`)도 포함합니다.
- `CollectionScreen`의 `YtPlaylist` 로딩도 로그인 여부와 상관없이 InnerTube부터 시도하고 추출기를 마지막 폴백으로 씁니다.

## 8. "KISS N TELL" 같은 곡이 일본 업로드로 나오던 문제
- 원인: aespa의 `KISS N TELL` 검색에서 SMTOWN의 일본 업로드 `aespa エスパ 'KISS N TELL' MV`(히라가나·가타카나 제목/채널)가 곡 제목과 아티스트를 모두 포함해 1순위로 뽑혔습니다.
- `OfficialAudio.japaneseStylingPenalty` 추가: 곡명·아티스트가 가나가 아닌데 후보 제목이나 채널에 가나가 있으면 `-70` 감점합니다. `OfficialAudio.score`(→ `ITunes.matchScore`·`OfficialSources.pick` 공통)와 `SearchFill.rankCatalogue` 정렬에 반영해 검색 목록·재생 매칭 모두에서 한국/영어 원본이 앞섭니다. 가나가 들어간 일본 곡 요청은 그대로 일본 업로드를 찾습니다.

## 9. Velo Soft 리브랜딩 런처 아이콘
- 흰 배경(`#FFFFFF`) + 클라인 블루 `#0000F6` 막대 2개 + 골든 옐로우 `#FECB02` 가운데 막대.
- `drawable-nodpi/ic_launcher_fg_glow.png`(432×432, 컬러 그림자 포함)를 `mipmap-anydpi-v26/ic_launcher.xml`·`ic_launcher_round.xml`의 foreground로 연결하고, `drawable/ic_launcher_background.xml`·`ic_launcher_foreground.xml` 벡터 색, `mipmap-*/ic_launcher(.png / _round.png)`, `values/colors.xml`의 `velo_icon_bg`도 같은 색으로 갱신했습니다. 앱 내부 테마·디자인은 그대로입니다.

## 검증
- 신규 `V21514Test`(버전 핀 2.15.14/69, 한국어 로케일 설정, `/next` 연관 동영상 파싱·필터, 채널 헤더/채널 탭 파싱, 영상 컨텍스트 유지·영상 아이템 재바인딩, 플레이어 UI 마커) 포함 `:app:testDebugUnitTest` 전체 통과.
- 릴리스 APK 서명·zipalign, GitHub Release `v2.15.14`, Velo Store `apps.json` 동기화.
