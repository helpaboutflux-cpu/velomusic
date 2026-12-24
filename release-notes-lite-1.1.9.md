# VeloMusic Lite v1.1.9

**검색 목록은 공식 음원 DB(iTunes)만 · 유튜브는 재생 음원 `id` 매칭 전용 · 공식 제목/아티스트/커버 · 라이브·예능 무대 차단 · 중복 키·`MainViewModel` 시작 NPE 크래시 수정.** (`com.velomusic.lite`, 1.1.9 / versionCode 11)

## 1. 검색 결과 목록 = 공식 음원 DB (사용자 확정)

- 사용자: **"아니 공식으로 받아와야된다니까 유튜브는 아닌게 많잖아"**
- `musicSearch`(`검색: 음악`)의 `ITUNES_MATCH` 경로를 정리했습니다.
  - **iTunes**(US `lang=ko_kr` + KR `lookup`으로 한글 제목·아티스트 보정) 결과가 있으면 **그 행들만** 목록에 표시합니다.
  - **`www.youtube.com` `webRows`는 목록에 추가하지 않고**, 각 iTunes 행의 재생용 `videoId`를 메모리에서 채우는 `CatalogueMerge.matchStoreRows(fromStore, webRows)`에만 사용합니다. `webExtras`로 유튜브 행을 끼워 넣던 동작과 `webCatalogue` 병합을 목록 경로에서 제거했습니다.
  - `웅키`·`알파`·`트렌디 TRENDY` 같은 팬 가사 업로더 채널은 **제목·아티스트·커버 어디에도 노출되지 않습니다.**
  - `WEB_REMIX`(공식 YouTube Music 카탈로그)와 취향(taste) 검색 결과도 목록에 행으로 추가하지 않고, 스토어 행의 아직 비어 있는 재생 `id`를 완성하는 `matchStoreRows(base, pool)` 용도로만 쓰입니다.
- **iTunes가 0건일 때**: 두 번째 공식 DB **Deezer**를 먼저 조회합니다.
- **iTunes와 Deezer가 둘 다 0건일 때만** YouTube 폴백(`WEB_REMIX` 또는 정제된 `webCatalogue` 행, 그다음 NewPipe 검색)을 사용합니다.
- 병렬 속도는 그대로: iTunes·`www.youtube.com`·선택적 `music.youtube.com`·taste를 같은 라운드에 동시에 호출합니다.

## 2. 공식 제목·아티스트·앨범·커버 매칭 (가사 연동)

- `CatalogueMerge`(v1.1.9):
  - `cleanCredit`: `아티스트 - 제목` 분리, `🖤…🖤 | ` 같은 감성 문구 훅 뒤의 곡 크레딧 사용, `[가사/Lyrics]`·`ㅣLyrics/가사`·`(Official Audio)`·`(2022 Remastered)`·언어 태그 같은 업로드 부제 제거.
  - `matchStore`: `SearchFill.baseTitleKey`가 같은지 + 아티스트 일치 또는 길이 ±5초 이내일 때만 같은 곡으로 매칭(같은 제목의 다른 가수 곡인 `거리에서` 여러 곡을 구분).
  - `officialTitle` / `officialArtist`: iTunes 공식 제목·아티스트 사용. iTunes가 영어 번역을 준 경우 업로드 제목의 한글 공식명(`성시경`, `김광석`, `거리에서 (feat. ASH ISLAND)`)을 살립니다.
  - 같은 공식 곡의 중복 가사 업로드(릴러말즈 `알파`·`웅키`·`트렌디 TRENDY` 등)는 `SongIdentity.key` 기준으로 1곡만 남기고, 공식 순수 음원(0순위) → 가사(1순위) 순으로 가장 좋은 재생 `id`를 선택합니다.
  - 매칭되지 않은 업로드 행은 제목을 정제하고 제목에서 파싱한 가수명만 표시합니다. `가수 - 제목`을 파싱할 수 없으면 **업로더 채널을 아티스트로 쓰지 않습니다.**
  - `🖤여태껏 쓴 곡이 모두 한 …`처럼 곡명·아티스트가 없는 감성 문구 제목은 매칭 불가 시 결과에서 제외합니다.
- 검색 화면이 이미 그려진 뒤 **비동기·경량 iTunes 보강**(`enrichSearchRows`): 매칭되지 않은 업로드 행(최대 6행)을 `ITunes.searchQuick(..., timeoutMs = 1_200L)`(캐시)로 공식 메타데이터로 보완합니다. 검색 응답을 절대 붙잡지 않습니다.
- 팬 가사 업로더 방지:
  - `SearchFill.isUploaderCredit`: `sourceChannel`과 `artist`가 같고 앨범이 없는 YouTube 업로드 행은 업로더 채널 크레딧으로 판별.
  - `SearchArrangement.artists`(검색 아티스트 행)와 `SearchFill.tasteKeys`(취향 랭킹)에서 제외 → 라이브러리 추천에 `웅키`/`알파`/`트렌디 TRENDY`가 아티스트로 섞이지 않습니다.
- 재생·가사 연동: 공식화된 행의 `title`/`artist`/`durationSec`/`thumbnail`이 그대로 `PlaybackManager.play`와 `LyricsSync` → `LyricsRepository.candidates`로 전달됩니다(예: `성시경 / 거리에서`, `릴러말즈 / 거리에서 (feat. ASH ISLAND)`, `김광석 / 거리에서 (2012 Remastered)`).

## 3. 유튜브 라이브·예능 무대 차단 (사용자 제보)

- 사용자: **"지금 공식으로 나오던게 유튜브 라이브로 나오는게 너무 많아"**
- `OfficialAudio` 차단 키워드 대폭 보강(`stageWords`·`stageChannelFragments`·`lyricBlockWords`):
  - `리무진서비스`, `잇츠라이브`, `it's live`, `킬링보이스`, `killing voice`, `딩고`, `dingo`, `더 시즌즈`, `the seasons`, `유희열`, `스케치북`, `온스테이지`, `onstage`, `the first take`, `first take`, `tiny desk`, `npr music`, `페스티벌`, `festival`, `콘서트`, `concert`, `직캠`, `fancam`, `쇼케이스`, `showcase`, `앵콜`, `encore`, `떼창`, `열창`, `무대`, `방송`, `m countdown`, `엠카`, `뮤직뱅크`, `music bank`, `인기가요`, `inkigayo`, `음악중심`, `music core`, `불후의 명곡`, `복면가왕`, `비긴어게인`, `begin again`, `노래자랑`, `열린음악회`, `가요대전`, `가요대축제`, `멜론뮤직어워드`, `mma`, `mama`, `골든디스크`.
  - 가사 영상 제목(`[가사/Lyrics]`)이라도 위 라이브·예능 표식이 있으면 가사/음원 순위에서 제외합니다.
  - `[고등래퍼 3]ㅣLyrics/가사`처럼 라이브·무대 단어가 없는 명확한 가사/스튜디오 음원 업로드는 계속 통과합니다.

## 4. 긴급 크래시 수정 (v1.1.8 S26 제보)

- **중복 Lazy 키 (`IllegalArgumentException: Key "up-k6vOOHIZhvw" was already used` · main)**
  - `QueuePlan.visibleUpcoming`: 대기열에서 같은 `id`가 제목·아티스트가 다른 행으로 두 번 들어와도 `seenIds`로 1개만 남깁니다.
  - `PlayerScreen.QueueReorderList`: `distinctBy { it.second.id }`로 입력을 한 번 더 정리하고, 키를 `up-<id>-<대기열 원래 위치>`(+ 진짜 중복일 때만 슬롯)로 만들어 어떤 경우에도 중복 키가 나지 않게 했으며, 드래그 중에도 키가 안정적으로 유지됩니다.
- **`MainViewModel` 시작 NPE (`publishCachedHome$1` / `getValue()` on null · main)**
  - `init { bootHome() }`가 클래스 맨 위에 있어 `Dispatchers.Main.immediate`로 즉시 실행된 `publishCachedHome()`이 아직 초기화되지 않은 `_home` StateFlow를 읽던 문제를, `init` 블록을 클래스 **맨 끝**(모든 프로퍼티 선언 뒤)으로 옮겨 수정했습니다.
  - 이제 크래시 시 첫 화면 전 캐시·세션을 비우는 복구(`stoppedBeforeFirstFrame`)도 정상 동작합니다.

## 검증

- 단위 테스트: `VeloMusicLiteTest` **84/84**, `ChunkedStreamDataSourceTest` **3/3** = **87건 통과**
  - 추가: 실제 "거리에서" 픽스처(김광석/성시경/릴러말즈-알파·웅키·트렌디 TRENDY) 공식 메타데이터 치환·중복 1건 합침·재생 `id` 유지, `LyricsRepository.candidates` 공식 가사 조회 확인, 매칭 불가 행 정제·업로더 비노출, `SearchArrangement.artists`/`tasteKeys` 업로더 제외, 공식 목록 = iTunes 행만·유튜브 `id` 매칭 전용 검증, 라이브·예능 20종 차단 + `[고등래퍼 3]ㅣLyrics/가사` 통과, `visibleUpcoming` 중복 `id` 제거·Lazy 키 고유성, `MainViewModel init` 위치 검증.
- `versionCode 10 → 11`, `versionName 1.1.8 → 1.1.9`, `com.velomusic.lite`, 기존 서명 키 유지, 금지 DEX 모듈 0건.
