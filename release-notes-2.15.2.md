# VeloMusic 2.15.2 — 모드 및 루틴 바로가기, 검색 오류 수정

## 삼성 모드 및 루틴 · 앱 바로가기 3종
- 길게 누르기 바로가기와 삼성 **모드 및 루틴 → 앱 동작 실행**에 VeloMusic의 세 가지 동작이 추가됐습니다.
  - **프로필 변경**: 앱이 열리며 프로필 선택 화면이 바로 뜹니다. 고르면 그 프로필로 전환됩니다.
  - **오늘의 믹스 재생**: 오늘의 믹스를 불러 즉시 재생합니다. 오늘의 믹스가 아직 없으면 만들어서
    이어서 재생하고(최대 20초 대기), 앱이 이미 열려 있어도 `onNewIntent`로 바로 동작합니다.
  - **검색**: 탐색 탭의 검색 화면으로 이동하며 검색 입력란에 포커스와 키보드가 올라옵니다.
- 정적 바로가기는 `res/xml/shortcuts.xml`에 선언하고 `AndroidManifest.xml`의 `android.app.shortcuts`
  메타데이터와 `velomusic://action/...` 라우팅으로 연결했습니다. 같은 동작은
  `com.velomusic.app.action.PROFILE` / `TODAY_MIX` / `SEARCH` 액션과 `velo_action` 엑스트라로도 실행됩니다.
- 한 번 처리한 바로가기 인텐트는 action/data를 비워, Activity가 다시 만들어져도 같은 동작이 중복 실행되지 않습니다.
- 미디어 버튼(이어폰·블루투스·루틴)을 받을 `androidx.media3.session.MediaButtonReceiver`(`MEDIA_BUTTON`)를
  매니페스트에 보강했습니다. 기존 `MediaSessionService`·`MEDIA_PLAY_FROM_SEARCH`·`APP_MUSIC` 등록은 유지됩니다.

## 검색 중 `"w0 was cancelled"` + 다시 시도 오류 수정
- 새 검색이나 글자 변경으로 이전 검색 Job이 취소될 때, 코루틴의 `CancellationException`이
  `runCatching`/`onFailure`에 잡혀 R8 난독화된 Job 이름(`w0`)이 검색 오류 메시지로 화면에 뜨던 문제를
  고쳤습니다.
- `runCatchingCancellable`(util/Cancellable.kt)을 추가해 `withTimeout` 초과는 기존처럼 실패로 처리하되
  코루틴 자체의 취소는 그대로 다시 던집니다. 검색(`scheduleSearch`, `searchLyrics`, `youtubeMusicSearch`,
  `youtubeSearch`, 매칭·현지화), `InnerTube.officialSongSearch`·`webSearch`·`searchShorts`,
  `ITunes`(`koreanFor`, `match`, `chart`), `LyricsSearch`의 관련 블록에 적용했습니다.
- 차트·TOP 100·인기 영상·YouTube 보관함의 오류 상태 처리에도 취소 예외를 다시 던지도록 보강했습니다.

## 홈 배너 `처음 듣는 곡 12곡` → `InnerTube browse 400` 수정
- 홈 배너의 `처음 듣는 곡 N곡`(새로 들어보기) 카드는 `fresh:`라는 앱 내부 키를 쓰는데,
  카드 라우팅이 이를 YouTube browse id로 오인해 `InnerTube.musicBrowse("fresh:")`를 호출하고
  `browse 400` 오류를 띄우던 문제입니다.
- `Route.Fresh`를 추가해 배너 카드와 `새로 들어보기 전체 보기`가 같은 홈 섹션의 곡 목록을
  플레이리스트 상세 화면으로 정상 표시하고 재생·셔플되도록 고쳤습니다. 카드 키 매핑은
  `routeForCard()` 하나로 통일했습니다.

## 오늘의 믹스가 날짜마다 보관함에 자동으로 쌓이던 문제 수정
- **보관함에 저장**을 누른 날짜의 믹스만 그 날짜의 스냅샷(`오늘의 믹스 (12월 O일)`)으로 한 번
  저장됩니다. 이후 날짜의 믹스가 자동으로 추가되지 않습니다.
- 플레이리스트 화면의 `오늘의 믹스` 줄은 **오늘의 믹스 한 개만**(아직 저장하지 않았을 때만) 표시하고,
  이전 날짜의 생성형 믹스(`12월 15일의 선곡`, `12월 16일의 선곡` …)는 나열하지 않습니다.
- 새 날의 믹스를 만들 때 이전 날의 생성형 믹스는 정리(`DailyMix.stale(..., keep = 1)`)하며,
  사용자가 저장한 스냅샷 플레이리스트는 그대로 남습니다.

## 버전
- `versionCode 57`, `versionName 2.15.2`
