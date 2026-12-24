# VeloMusic v2.15.12 (versionCode 67)

2026-12-24. 통합 업그레이드 — 크래시 2건, 공식 음원 목록, 라이브 무대 차단, 재생 불가 폴백, 간격 전환, 온디바이스 추천 4종, 한↔영 아티스트 검색, 고음질, 가사 영문 별칭.

## 1. 긴급 크래시 2건
- **앱 시작 NPE**: `MainViewModel`의 `init { bootHome() }`를 클래스 맨 끝으로 옮겨, `publishCachedHome()`가 아직 초기화되지 않은 `_home` StateFlow를 읽던 `NullPointerException`(앱 시작 `홈 발행` 단계)을 고쳤습니다.
- **대기열 중복 `up-` 키**: `QueuePlan.visibleUpcoming`이 같은 video id를 한 번만 담고, `QueueReorderList`가 `up-{id}-{rowIndex}`(+중복 시 슬롯) 키를 써서 `IllegalArgumentException: Key "up-…" was already used` 크래시를 막았습니다.

## 2. 공식 음원 목록 + 유튜브 id 매칭 전용 + 업로더 비노출
- 검색 목록(`MainViewModel.musicSearch`, 음원 DB 검색)은 **iTunes 공식 음원 DB(US `lang=ko_kr` + KR lookup 보정) → 0건 시 Deezer → 둘 다 0건일 때만 YouTube 폴백** 순서입니다.
- `www.youtube.com` WEB 검색 결과와 `WEB_REMIX` 결과는 검색 목록에 섞지 않고, 각 iTunes 행의 재생 가능한 `videoId`를 메모리에서 채우는 용도(`CatalogueMerge.matchStoreRows`)로만 씁니다.
- `웅키`·`알파`·`트렌디 TRENDY`·`krystalized` 같은 유튜브 업로더 채널명은 아티스트 칸·검색 아티스트 행·취향 랭킹·가사 조회에 노출되지 않습니다(`SearchFill.isUploaderCredit`, 공식 제목·아티스트·커버·앨범 표시, 같은 곡 1곡 병합).

## 3. 라이브·예능 무대 차단 확대
`OfficialAudio` 차단 목록에 `리무진서비스`, `잇츠라이브`, `it's live`, `킬링보이스`, `killing voice`, `딩고`, `dingo`, `더 시즌즈`, `the seasons`, `유희열`, `스케치북`, `온스테이지`, `onstage`, `the first take`, `first take`, `tiny desk`, `npr music`, `페스티벌`, `festival`, `콘서트`, `concert`, `직캠`, `fancam`, `쇼케이스`, `showcase`, `앵콜`, `encore`, `떼창`, `열창`, `무대`, `방송`, `m countdown`, `엠카`, `뮤직뱅크`, `music bank`, `인기가요`, `inkigayo`, `음악중심`, `music core`, `불후의 명곡`, `복면가왕`, `비긴어게인`, `begin again`, `노래자랑`, `열린음악회`, `가요대전`, `가요대축제`, `멜론뮤직어워드`, `mma`, `mama`, `골든디스크`를 추가했습니다. 라이브·무대 단어가 없는 `[고등래퍼 3]ㅣLyrics/가사` 같은 가사/스튜디오 음원 영상은 그대로 통과합니다.

## 4. `Luo Lei (Douyin Remix)` 재생 불가 + `ERROR_CODE_IO_UNSPECIFIED` 폴백
- 목표 곡 자체의 제목에 `remix`·`acoustic`·`live`·`inst`·`instrumental`·`slowed`·`sped up` 등이 있으면 그 단어는 버전 차이로 차단하지 않습니다(`isVersionTitled`, `allowsVersionUpload`, `OfficialAudio`·`ITunes`·`OfficialSources`의 게이트에 곡 자신의 제목 전달).
- 같은 `videoId`에서 `ERROR_CODE_IO_UNSPECIFIED`가 2회 연속 발생하면 클라이언트를 강등(`StreamResolver.penalizeAgent`)하고 **대체 `videoId` 후보**(`ITunes.matchAlternate`)로 폴백합니다. 대체가 없으면 다음 곡으로 넘어갑니다.

## 5. 다음 노래 자동 재생 간격(`TrackGap`) — 전환 전 쉬기
- 다음 곡으로 넘어간 **뒤** `pause()`하던 방식을 바꿔, 전환 순간 바로 볼륨을 0으로 잠그고 `playWhenReady = false` · `0:00`으로 되돌린 뒤 간격이 끝나면 0:00부터 한 번에 `play()`합니다. 소리가 잠깐 나온 뒤 끊기는 느낌이 사라집니다. (`TrackGap.shouldHold`, `RESTART_MS`)

## 6. 온디바이스 추천 시스템 4종 (서버·비용 0원)
- **만족도 프록시** (`Satisfaction.kt`): 30초 이상 청취·완청·좋아요·플레이리스트 저장(+), 30초 미만 조기 스킵(−), 30일 반감기. 홈·큐·라디오 정렬(`Taste`·`ListenFlow`·`Radio`)에 반영.
- **70/30 탐색 비율** (`ExploreMix.kt`): 빠르게 선택과 자동 대기열을 익숙한 취향 70% + 신규/차트 30%로 섞습니다.
- **동일 아티스트 다양성 캡** (`ArtistDiversity.kt`): 최근 5곡 안 같은 아티스트 금지, 한 줄/리필에 최대 3곡. 빠르게 선택·새로 들어보기·데일리 믹스·자동 대기열에 적용.
- **시간대·요일별 미니 믹스** (`Daylist.kt`): 기기 로컬 시계로 아침/오후/저녁/심야 × 평일/주말 8슬롯을 골라 `목요일 저녁 · 하루를 정리하는 저녁 믹스` 같은 홈 선반을 오프라인으로 만듭니다.

## 7. 한글 ↔ 영문 아티스트 검색
`ArtistAliases.kt` — `시스템 서울` → `System Seoul`, `뉴진스` → `NewJeans`, `르세라핌` → `LE SSERAFIM`, `아일릿` → `ILLIT`, `방탄소년단` → `BTS`, `트와이스` → `TWICE`, `블랙핑크` → `BLACKPINK`, `데이식스` → `DAY6`, `스트레이 키즈` → `Stray Kids`, `세븐틴` → `SEVENTEEN`, `에스파` → `aespa`, `아이브` → `IVE` 등. iTunes 검색·아티스트 검색·YouTube WEB 매칭·공식 음원 게이트·카탈로그 병합이 두 표기를 같은 아티스트로 봅니다. 표에 없는 한글 질의는 로마자 보조 질의로 묻습니다.

## 8. 오디오 음질 (itag 251 → 140) + 저음질 업로드 차단
- `StreamResolver.bestAudio`: **itag 251 (Opus ~128–160kbps) → 그 곡의 최고 비트레이트(141/140)** 순으로 선택합니다. 데이터 절약은 가장 가벼운 음원. 음질 설정을 바꾸면 캐시된 URL을 비웁니다.
- `저음질`·`low quality`·`128kbps` 같은 저음질 재업로드는 선택되지 않습니다.

## 추가
- **가사 영문 별칭 폴백**: 한글 곡의 가사가 한글 제목·아티스트로 0건이면 iTunes US의 영문 공식 제목·아티스트로 다시 찾습니다. `눈` / `릴타치 & 호치키스` (206초) → `Snow` / `Lil tachi & HOTCHKISS` (205.7초), 그리고 `&`·`,`·`feat.`로 아티스트를 나눈 `Lil tachi` 검색까지.
- **`비슷한 아티스트` 선반**: 본인 청취 기록(아야츠노 유니·아일릿 등)을 채워 넣던 폴백을 제거하고, Deezer `/artist/{id}/related` + 곡의 피처링/협업 아티스트 + YouTube Music related만 씁니다. 관련 아티스트가 없으면 선반을 숨깁니다.
