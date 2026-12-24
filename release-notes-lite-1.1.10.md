# VeloMusic Lite v1.1.10

**온디바이스 추천 개선 4종(만족도 프록시 · 70/30 탐색 · 아티스트 다양성 · 시간대별 Daylist 믹스) · 한글↔영문 아티스트 검색(`시스템 서울` → `System Seoul`) · Wi-Fi 최고 음질(Opus `itag 251` → AAC `itag 140`) · `Luo Lei (Douyin Remix)` 재생 불가 수정 · IO_UNSPECIFIED 2회 시 대체 음원 · 다음 곡 간격을 첫 음 전에 세기 · 한글 곡 가사 영문 iTunes US 표기 폴백(`눈` → `Snow`) · `비슷한 아티스트` 실제 관련 아티스트만.** (`com.velomusic.lite`, 1.1.10 / versionCode 12)

## 1. 온디바이스 추천 시스템 개선 4종 (서버·비용 0원)

- **만족도 프록시 점수** (`data/Satisfaction.kt` 신규)
  - 재생 기록의 **30초 이상 청취(+0.5)**, **완청(+0.5 추가)**, 좋아요(**+2.0**), 내 플레이리스트 저장(**+1.0**)을 곡·아티스트 가중치에 더하고, **30초 미만 조기 스킵(−1.0)**을 뺍니다. 청취는 30일 반감기로 서서히 잊고, 좋아요·저장은 남습니다.
  - 앨범 커버·서버 호출·새 파일 없이 기기에 이미 있는 재생 기록·좋아요·플레이리스트만으로 계산합니다(`SatisfactionCenter`가 `TasteCenter`와 함께 갱신).
  - 홈 줄 순위(`Taste.orderTracks/orderSections`), 자동 대기열·라디오 순위(`ListenFlow.rank`, `Radio.rank`), `빠르게 선택`·`Daylist` 소재 정렬에 반영됩니다.
- **70/30 탐색 비율** (`data/ExploreMix.kt` 신규)
  - 홈 `빠르게 선택`(30곡)을 익숙한 취향(좋아요·최근·보관함·기억) **70%**(21곡) + 덜 들은 차트/새 곡 **30%**(9곡)으로 슬롯 단위(매 10칸 중 3·6·10번째)로 섞습니다.
  - 자동 대기열 리필(`PlaybackManager.refillNow`)도 기기의 좋아요·최근(만족도 순) 70% + 라디오의 새/유사 곡 30%로 섞습니다. 오프라인이거나 한쪽이 비면 있는 쪽으로 채웁니다.
- **동일 아티스트 다양성 캡** (`data/ArtistDiversity.kt` 신규)
  - 최근 **5곡 안에 같은 아티스트 1곡**, 한 줄/한 리필에서 **아티스트당 최대 3곡**.
  - `빠르게 선택`, `새로 들어보기`, `오늘의 선곡(DailyMix)`, `Daylist`, 자동 대기열 리필, 한 곡 탭 즉시 대기열(`instantQueue`)에 적용합니다.
- **시간대·요일별 미니 믹스 (`Daylist` 스타일)** (`data/Daylist.kt` 신규)
  - 기기 로컬 시간으로 **아침(5–11)·오후(12–17)·저녁(18–21)·심야(22–4) × 평일/주말 = 8가지** 슬롯을 고르고 홈에 한 줄 제목을 답니다(예: `목요일 아침 · 하루를 여는 가벼운 믹스`, `토요일 심야 · 주말 심야, 감성에 잠기는 믹스`).
  - 곡은 좋아요·최근 들은 곡 70% + 보관함의 나머지 곡 30%로 서버 호출 없이 기기 안에서 만들고, 같은 날 같은 시간대에는 순서가 그대로입니다(날짜+슬롯 시드). 로컬 곡이 4곡 미만이면 줄이 나오지 않습니다.

## 2. 한글 ↔ 영문 아티스트 검색 매칭 (`시스템 서울` 등)

- 사용자: **"영어로 된 아티스트를 한국어로 해도 나오게 해줘 예를 들면 시스템 서울 같은"**
- `data/ArtistAliases.kt` 신규:
  - 손으로 확인한 한글→영문 공식 표: `시스템 서울→System Seoul`, `뉴진스→NewJeans`, `르세라핌→LE SSERAFIM`, `아일릿→ILLIT`, `방탄소년단→BTS`, `트와이스→TWICE`, `블랙핑크→BLACKPINK`, `데이식스→DAY6`, `스트레이 키즈→Stray Kids`, `세븐틴→SEVENTEEN`, `에스파→aespa`, `아이브→IVE` 외 30여 개. 역방향(영문→한글)도 같은 표에서 만듭니다.
  - 표에 없는 한글 질의는 로마자 변환 질의를 보조로 만듭니다(원래 질의 결과가 비었을 때만 시도).
- `ITunes.search`: 한글 아티스트 이름이 표에 있으면 **원래 질의와 영문 별칭을 같은 라운드에 병렬로** 조회합니다(추가 대기 없음). 순수 아티스트 질의(`시스템 서울`)는 영문 행을 앞세우고 한국어 질의가 데려온 무관한 곡을 뺍니다. iTunes `artistSearch`/`hits`, `ArtistNames.querySet/matches`, `OfficialAudio.sameArtist/titleNamesArtist`, `CatalogueMerge.matchStore/webExtras`, 검색 화면의 `www.youtube.com` 보조 검색도 같은 표를 씁니다.
- 공식 목록 원칙 유지: 화면 목록은 여전히 iTunes/Deezer 공식 행만이고, 유튜브는 재생 `videoId` 매칭에만 쓰며 업로더는 아티스트로 노출되지 않습니다.

## 3. 오디오 음질 점검 — Wi-Fi 최고 음질 · `What Is Love?` 사례

- **원인**: `StreamResolver.chooseAudio`가 Wi-Fi/최고 음질에서도 **mp4(AAC) 풀만** 보고 `maxByOrNull { bitrate }`를 골라, YouTube가 주는 가장 좋은 음원인 **Opus `itag 251`(~160kbps)**을 아예 선택하지 못했습니다. `What Is Love?`처럼 251만 상위에 있거나 AAC가 낮은 비트레이트(140/139)로 떨어지는 곡에서 저음질로 들리던 원인입니다.
- **수정**: `bestAudio(pool)`가 **Opus `itag 251` 1순위 → AAC `itag 141`(256kbps, 있는 곡) → AAC `itag 140`(128kbps)** 순으로 고릅니다. Wi-Fi Auto와 최고 음질이 이 함수를 쓰고, 모바일 데이터/Saver의 48~64kbps 경량 선택은 그대로입니다.
- 오디오 sheet의 `자동`/`최고 음질`/`데이터 절약` 문구를 실제 규칙(251 → 140)으로 갱신하고, **음질을 바꾸면 캐시된 스트림 URL을 비워**(`StreamUrlCache.clear()`) 다음 곡부터 바로 새 음질로 해석하게 했습니다.
- **저음질 업로드 차단**: `저음질·저용량·low quality·128kbps·64kbps·96kbps` 같은 표식을 `playbackTier` 4순위/감점으로 내려, 공식 스튜디오 음원·가사 영상이 있으면 절대 선택되지 않게 했습니다.
- **`What Is Love?` 후보 실측**: 후보 `videoId`는 TWICE 공식 M/V `i0p1bmr0EmE`(3:44, tier 3)와 가사 영상 `ipOih_lghwo`(krystalized, 3:29, tier 1)이며, 픽은 기존대로 `ipOih_lghwo`입니다. 이 샌드박스에서는 YouTube `player` 엔드포인트가 HTTP 403으로 막혀 후보별 실제 `adaptiveFormats` 목록을 받아오지 못했습니다(같은 IP에서 검색·iTunes는 정상). 대신 YouTube 오디오 포맷 사다리(251 Opus 160k / 141 AAC 256k / 140 AAC 128k / 139 AAC 48k / 250 Opus 70k)로 단위 테스트를 구성해 251→140 선택을 검증했습니다. S26 실기기에서 `오디오` sheet·곡 정보 배지로 확인이 필요합니다.

## 4. `Luo Lei (Douyin Remix)` / `DJ XS` 재생 불가 수정

- **조사**: YouTube `WEB` 검색(2026-12-24)에서 이 곡은 공식 채널 업로드가 없고 팬 재업로드뿐입니다 — `6sRa2paEz74`(1:48, Brydid, "Luo Lei (Douyin Remix) - DJ XS | …"), `yXzF9ZzK-tU`(1:45, CryingAudio), `FDPLFuIW-8s`(1:46 "Chaotic Edit"), `jJj7KCRfkAk`(slowed+reverb), `PeBJeld2-0I`(speed up), `rBfVV61XuFY`(8D Audio, 1:46) 등. iTunes US는 `시스템 서울`류와 달리 이 곡을 `DJ XS` 명의로 갖고 있지 않았습니다.
- **원인 2가지**
  1. 목표 곡 제목 자체에 `Remix`가 있으면 `isRework`가 같은 단어를 버전 차이로 오인하는 호출 경로(자기 제목 대신 빈 문자열·검색어를 넘기던 곳)가 있었고, 팬 재업로드는 아티스트 불일치(`contradictedBy`) + `playbackTier` 4순위 필터로 전부 탈락해 매칭·재생할 `videoId`를 찾지 못했습니다.
  2. 이미 재생 중이던 `videoId`가 `ERROR_CODE_IO_UNSPECIFIED`를 내면 같은 `videoId`만 최대 3번 재시도한 뒤 다음 곡으로 넘어가 `0:00`/`-1:46`에 멈춘 것처럼 보였습니다.
- **수정**
  - `OfficialAudio.isVersionTitled(songTitle)`: 목표 곡 제목에 이미 `remix·acoustic·live·inst·instrumental·slowed·sped up·edit` 등이 있으면 그 단어는 차단하지 않습니다(원곡을 찾을 때만 `Remix` 영상을 차단). `isRework/isStage/isInstrumental`은 원래대로 목표 제목과 단어 수를 비교합니다.
  - `OfficialAudio.allowsVersionUpload(song, candidate)`: 버전 제목 곡은 공식 채널이 없으므로, **같은 버전의 재업로드**(추가 버전 단어 없음 + 아티스트 이름 명시 + 곡 제목 일치 + 길이 ±25초 + 저음질 아님)를 `ITunes.pick`/`OfficialSources.pick`/`contradictedBy`에서 허용합니다. slowed·8D·speed up·1시간·Chaotic Edit는 계속 거부합니다.
  - 자기 제목을 판정해야 하는 곳(`QuickPicks.isOfficialSong`, `OfficialMusic`, `SearchFill.isPlayableSong`, `OfficialSources.isOfficial`)에 목표 제목을 넘기도록 수정했습니다.
  - **IO_UNSPECIFIED 대체 음원**: 같은 `videoId`에서 `ERROR_CODE_IO_UNSPECIFIED`가 **2회 연속**이면 발급 클라이언트를 15분 강등(클라이언트 폴백)하고, `ITunes.matchAlternate(song, excludeIds)`로 **다른 업로드 `videoId`**를 찾아 대기열 행을 교체합니다. 대체가 없으면 같은 곡에 오래 머물지 않고 다음 곡으로 넘어갑니다.

## 5. 다음 노래 자동 재생 간격 — 첫 음 전에 세기

- 사용자: **"아직도 1초정도 끊기고 재생돼"**, **"그럼 노래가 나오기 전에 1초를 셔야지"**, **"라이트도"**
- 기존 `holdForGap()`은 다음 곡 전환 이벤트가 온 뒤 `pause()`를 걸어, 다음 곡 첫 소리가 나온 뒤 1초를 끊는 구조였습니다.
- Lite에는 `autoPlayGapSec` 설정(설정 > 재생: 0/1/2/3초, 기본 0)이 있었고, 이제 간격이 0보다 크면 ExoPlayer의 `pauseAtEndOfMediaItems`로 **현재 곡이 끝나는 지점(다음 곡 첫 음 전)**에 멈춰 `PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM`에서 조용히 `gap`초를 센 뒤 서비스 플레이어의 `play()`로 다음 곡을 0:00부터 한 번에 재생합니다. 수동 다음/이전·일시정지는 그대로 즉시 동작하고, 간격이 0이면 예전처럼 바로 이어집니다.

## 6. 한글 곡 가사 `가사 없음` 수정 — 영문 iTunes US 표기 폴백 (`눈` → `Snow`)

- 사용자 스크린샷: **`눈` / `릴타치 & 호치키스` (206초)** → LRCLIB·Netease·Kugou·QQ Music 전부 `가사 없음`. 라이브 실측: LRCLIB `눈 + 릴타치 & 호치키스` = 0건, `q=Lil tachi Snow` = 6건(`206.0s` 일치).
- **원인**
  1. 한글 제목·아티스트로만 가사 DB를 찾았고, `ITunes.alternateTitles`의 영문 별칭 조회가 한국 행에서 실패했습니다. 한국어로 로컬라이즈된 행은 `itunes:` id가 사라진 YouTube id로 들어오는데, US 스토어를 한국어 단어·한국어 아티스트로만 검색했고 `alternateNames`가 한글/영문 아티스트를 다른 사람으로 거부했습니다.
  2. `LyricsRepository.candidates`의 `add()`가 2글자 미만 제목을 버려 **한 글자 한글 곡명 `눈`은 후보가 아예 없었습니다.**
- **수정**
  - `ITunes.alternateTitles`: ① Apple id가 있으면 **US 스토어를 `country=us&lang=en_us`로 조회**해 영문 공식 제목·아티스트를 얻고, ② **아티스트명을 `&`·`,`·`feat.`/`ft.`로 분리**해(`Lil tachi & HOTCHKISS` → `Lil tachi`) 로마자 질의(`릴타치` → `riltachi`)로 US 스토어를 검색하며, **곡 길이 ±3초 안의 행만** 채택합니다. ③ 같은 Apple id 행은 영문 표기를 그대로 별칭으로, 다른 행은 한글/영문 스크립트가 다르면 길이 ±3초를 증거로 `alternateNames`가 받아들입니다.
  - `LyricsRepository.candidates`: 한 글자 한글 곡명(`눈`) 허용 + 협업 크레딧의 각 아티스트로도 후보 추가(`Snow / Lil tachi`, `Snow / HOTCHKISS`). 라이브 결과 `눈` → **`Snow / Lil tachi & HOTCHKISS`**가 첫 별칭으로 잡혔습니다.

## 7. `비슷한 아티스트` — 본인 청취 기록 제거, 실제 관련 아티스트만

- 사용자: **"이 추천 아티스트는 도대체 왜 못바꾸는거야"** (릴타치 페이지에 `아야츠노 유니`, `아일릿`, `이오몽`).
- **원인**: `ArtistCatalog.similarArtists`가 내 플레이리스트·좋아요·최근 들은 곡을 `함께 듣는 아티스트`로 끌어다 채우는 폴백이 있었습니다.
- **수정**
  - 그 폴백을 완전히 제거했습니다(라이브러리 데이터는 더 이상 추천 소스가 아님).
  - **① Deezer `/artist/{id}/related`** (`Deezer.relatedArtists`, 한글 이름은 로마자·분리 이름으로 아티스트를 찾음) → **② 해당 아티스트 곡·영상의 피처링/협업 아티스트**(`(feat. 기리보이)`, `릴타치 & 호치키스` → 호치키스; `ArtistCatalog.collaborators`) → **③ 기존 외부 관련/공식 곡에서 함께 나온 아티스트** 순서로만 채웁니다.
  - 관련 아티스트가 0건이면 목록이 비고 **섹션을 숨깁니다**(기존 `if (similar.isNotEmpty())`).
  - 라이브 확인: Deezer related(`Leellamarz`) = `pH-1`, `Penomeco`, `Giriboy`, `Sik-K`, `Code Kunst`. 유닛 테스트에서 좋아요·최근·플레이리스트에 `아야츠노 유니`·`아일릿`·`이오몽`이 있어도 결과에 절대 섞이지 않음을 검증했습니다.

## 검증

- 단위 테스트 **97건 통과** (실패 0): `VeloMusicLiteTest` 94건 + `ChunkedStreamDataSourceTest` 3건 (실제 iTunes US·Deezer·YouTube 라이브 확인 포함).
- 신규/갱신 테스트: 만족도 프록시(청취 30초·완청·좋아요·저장·조기 스킵·감쇠·홈/큐 순위), `ExploreMix` 70/30(30곡=21/9, 슬롯 위치, 한쪽 비었을 때), `ArtistDiversity`(5곡 내 1곡·전체 3곡), `Daylist`(8슬롯 경계·제목·결정적 순서·70/30·로컬 전용), 한글↔영문 별칭 표·`시스템 서울` 실 iTunes 조회(영문 행 선두)·공식 게이트/`CatalogueMerge` 매칭, Wi-Fi `itag 251 → 140/141`·저음질 업로드 차단, `Luo Lei (Douyin Remix)` 픽·거부 목록, `IO_UNSPECIFIED` 2회 대체 음원, 다음 곡 간격 첫 음 전 카운트, `눈` → `Snow / Lil tachi & HOTCHKISS` 영문 별칭과 분리 아티스트 가사 후보, `비슷한 아티스트` 실제 관계만 사용·청취 기록 비혼입.
