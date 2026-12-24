# VeloMusic 2.15.11 — 한국어 곡 검색 수정("눈", "거리에서") + 가사/음원 영상 우선 (M/V·라이브 뒤로)

민중님 제보: v2.15.10에서 "오 일단 검색은 확실히 빨라졌어" 확인 직후 **"응 근데 일부 노래를 못찾아 눈이나 거리에서 같은"**.
이어서 스크린샷(`릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사`, 알파)과 함께
**"라이브 무대나 뮤직 비디오는 안되게 해야될거야 차라리 가사가 있는 유튜브가 나을 수 있어 이런 영상 처럼"**,
**"유튜브 뮤직은 한국에서 아예 안된다니까"**, **"최대한 확실하고 정확하게 해줘"**.

기존 v2.15.10 기능(Mochy 청크 파이프라인·캐시 무결성·416/403/410 복구 3회·조기 ENDED 가드, 디바운스 0/120/180ms, 취소 가능한 OkHttp·호스트당 16, `forQuery` stale 가드·`viewStateMap`·조기 페이지 프리페치·`RGB_565`·`ChunkedStreamDataSource`, `What Is Love` 공식 ATV 우선, `www.youtube.com` WEB_REMIX 우선)과 디자인은 그대로입니다. (`com.velomusic.app`, 2.15.11 / versionCode 66)

## 1. 원인
- `SearchFill.mergeCatalogue`의 정확 일치 판정이 `titleKey == typedKey` 하나뿐이어서, `릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사`·`Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]`·`성시경 - 거리에서 [가사/Lyrics]`·`김광석 - 거리에서 (Official Audio)`처럼 **아티스트 크레딧·괄호 부제·Lyrics/가사 설명이 붙은 곡**은 exact가 아니라 `related`로 밀려 iTunes US 50곡 뒤로 떨어졌습니다. `MAX_EXACT_HEAD=6`, `MAX_CATALOGUE_ROWS=14` 상한도 한국어 카탈로그 곡을 잘랐습니다.
- iTunes KR은 0건, iTunes US는 `SNOW (feat. Lee Moon Sae)`·`Winter`·`EYE`·`On the street` 같은 영어·로마자 제목만 돌려줍니다.
- 한국에서는 YouTube Music(WEB_REMIX, `music.youtube.com`)이 막혀 있어, 검색이 `InnerTube.musicSearch`(WEB_REMIX)에만 기대면 공식 카탈로그가 통째로 비고 일반 `www.youtube.com` 검색의 라이브 무대·M/V만 남습니다.
- 자동 음원 매칭(`ITunes.pick`, `OfficialSources.pick`, `InnerTube.officialSongSearch`, `YouTubeSource.musicScore`)은 일반 `www.youtube.com` WEB 검색의 가사/음원 영상을 "공식 채널이 아님"으로 감점·탈락시키고, 공식 채널의 M/V·6~7분짜리 영상을 골랐습니다.

## 2. 수정 — 노래 제목의 핵심(`baseTitleKey`)과 순서
- `SearchFill.baseTitleKey(title)`: `"아티스트 - "` 앞의 크레딧, `(feat. …)`·`(Prod. by …)`·`(with …)`·`(ft. …)`·`(Remastered…)`·`(Ver. …)` 괄호 부제, `[가사/Lyrics]`·`[HAN|ROM|ENG Color Coded Lyrics]`·`ㅣLyrics/가사` 설명을 걷어낸 **곡의 본이름**.
  - `눈 (Feat. 이문세) (feat. 이문세)` → `눈`, `눈 (Prod. by 기리보이)` → `눈`, `거리에서 (feat. ASH ISLAND)` → `거리에서`
  - `릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사` → `눈`, `Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]` → `눈`
  - `성시경 - 거리에서 [가사/Lyrics]` → `거리에서`, `김광석 (Kim Kwang Seok) - 거리에서 (On the Street) (Official Audio) (2022 Remastered)` → `거리에서`
  - `(Inst.)`·`(Live)`·`(Cover)`·`(MR)`는 괄호를 걷기 전에 `OfficialAudio.isSearchableSong`이 거부하므로 exact로 승격되지 않습니다.
- `SearchFill.mergeCatalogue` 재작성:
  - 검색 카탈로그 추가 행에서 라이브/방송/오디션/댄스/커버/리믹스/반주/음원반주/모음/플레이리스트/뮤직비디오(`OfficialAudio.isMusicVideoRow`)는 제외.
  - 순위: **0 공식 순수 음원**(Topic, `MUSIC_VIDEO_TYPE_ATV`, YouTube Music 카탈로그 행, Official Audio/Official Music 청구 업로드) → **1 가사/음원 영상**(스튜디오 길이 60~480초) → 2 그 외 공식 → 3 확인 불가. 앞의 두 순위이면서 곡 이름이 정확/시작 일치인 행이 먼저 `head`로, 나머지는 스토어 행 뒤 `related`로.
  - `MAX_EXACT_HEAD = 20`, `MAX_CATALOGUE_ROWS = 30`.
  - `SearchFill.rankCatalogue(query, rows)`로 조기 행·WEB 폴백도 같은 순서.

## 3. 수정 — 가사/음원 영상은 2순위, 라이브·M/V는 뒤로 (`OfficialAudio` / `ITunes` / `OfficialSources` / `YouTubeSource` / `InnerTube`)
- `OfficialAudio.isLyricAudioVideo(title, channel, durationSec, songTitle)`:
  - 통과: 제목에 `Lyrics`/`가사`/`Color Coded`/`번역` 또는 `Audio`/`음원`이 있고, 길이가 정상 스튜디오 음원(60~480초)이며, 라이브·방송·오디션·댄스·커버·노래방·MR·Inst·리믹스·슬로우/스피드업/나이트코어·8D·베이스부스트·모음/플레이리스트·뮤직비디오가 아닌 영상.
  - `(Inst.)`/`(Live)`/`(Cover)`/`(MR)`/`(Remix)`/`(Slowed)`/`(Sped Up)`/`(Nightcore)`/`(8D)`/`(Bass Boosted)`/`(Music Video)`/`(뮤직비디오)` 거부.
  - `[고등래퍼 3]ㅣLyrics/가사`처럼 **가사가 명시된** 음원 가사 영상은 통과하되, `schoolrapper 3 … @1차팀대항전`·`[SMTM11]` 같은 방송 클립은 거부(`isBroadcastClip`).
  - `OfficialAudio.lyricWithinSong(durationSec, songDurationSec)`: 곡 길이를 알면 **±20초** 이내만 2순위.
  - `OfficialAudio.titleNamesArtist(artist, title)`: 가사 채널(알파·웅키·krystalized)은 가수가 아니므로 제목에서 아티스트 토큰(양 스크립트·`soundsAlike`)을 확인해 동명곡 오매칭을 막음.
- `OfficialAudio.isOfficialPureAudio(row, songTitle)` / `searchPriority(row, songTitle)` / `orderCandidates(query, rows)`: 0 공식 순수 음원 > 1 가사/음원 영상 > 2 기타 공식 > 3 확인 불가 > 4 뮤직비디오. `isOfficialAudioUpload`도 "Official Audio/Audio Only/Official Music" 청구 업로드·Topic/Art Track만 공식으로 보고, 랜덤 채널의 `[MP3 Audio]`·`(Audio)`는 가사/음원 영상(2순위)으로 둡니다.
- `ITunes.matchScore`: 가사/음원 영상이면 공식 아님 -70·가사 -18·다른 아티스트 -140 감점을 적용하지 않고 제목의 아티스트 토큰 +18, 가사/음원 소점, 길이 근접 보너스.
- `ITunes.pick`·`OfficialSources.pick`: 가사/음원 영상 후보를 받아들이고 `searchPriority`로 정렬(릴리즈 음원 > 가사/음원 영상 > 기타 공식 > M/V). `contradictedBy`는 가사/음원 영상에 대해 제목 아티스트 검증으로 대체.
- `YouTubeSource.musicScore`: 가사는 감점(-26) 대신 가산, M/V는 감산(-30). Topic/Art Track 공식 음원은 여전히 최상위.
- `OfficialSources.isOfficial`: 가사/음원 영상은 탭 즉시 재생. `entryFor`: 기억된 가사/음원 영상은 제목 아티스트로 허용, 기억된 **M/V는 폐기**하고 다시 찾음(이전에 저장된 `What Is Love` M/V 등). `isOfficialRecording`: 가사/음원 영상 매칭 결과를 라디오에서도 허용.

## 4. 수정 — 한국에서 WEB_REMIX가 비어도 일반 `www.youtube.com` WEB 검색으로 검색
- `InnerTube.webSongSearch(query, limit)` / `songRowsFromWeb`: 일반 `www.youtube.com/youtubei/v1/search`(WEB, `hl=ko`, `gl=KR`)의 `videoRenderer`/`lockupViewModel` 결과를 노래 행으로 변환. 질의 단어 관련성(`SearchFill.isRelevant`), `OfficialAudio.isSearchableSong`, 뮤직비디오 제외, 45초~10분 길이 필터, `kind = MUSIC`, `SearchFill.rankCatalogue` 정렬.
- `MainViewModel.scheduleSearch` (`ITUNES_MATCH`):
  - `MUSIC_CATALOGUE_FAST_MS = 2_000L`: WEB_REMIX는 **짧은 첫 대기**만 하고 늦으면 취소(`catalogue.cancel()`).
  - 비면 즉시 `WEB_CATALOGUE_TIMEOUT_MS = 4_000L` 안에 `InnerTube.webSongSearch(q, 25)`(취소 가능)로 폴백 → `publishEarly` → iTunes 스토어와 `mergeCatalogue`. 그래도 비면 기존 `MUSIC_CATALOGUE_RETRY_MS` 재시도(4초) → 기존 Deezer/YouTube 폴백.
  - `InnerTube.officialSongSearch`: WEB_REMIX를 `MUSIC_SEARCH_SHORT_MS = 2_500L`만 기다리고, 일반 WEB 검색 결과를 `orderCandidates`(공식 음원 → 가사/음원 영상 → … → M/V)로 정렬.
  - `InnerTube.musicSearchPage`: `isSearchableSong` 추가 필터(반주·커버·리믹스·모음 제외).

## 5. 검증 (2026-12-24, 실제 일반 `www.youtube.com` WEB 응답 — 비-WEB_REMIX)
- 샘플: `app/src/test/resources/v21511_web_samples.json` (실제 `videoRenderer` 행, "눈" 20 · "거리에서" 19 · "What Is Love" 19).
- **"눈"** (WEB): 20행 중 **9행**이 후보로 남고(라이브·방송·M/V·뉴스·55분 영상·질의 무관 11행 제외), 상위 가사/음원 영상:
  1. `u9Hr8g7cKzc` 릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사 · 알파 · 3:26
  2. `X9UTOEcO-1s` Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics] · 웅키 · 4:01
  3. `Vu0gReIaqBk` 던말릭 (DON MALIK) - 눈 (EYE) … [쇼미더머니 11 Episode 3]ㅣLyrics/가사 · 알파 · 3:55
  - 탈락: `fiGSDywrX1Y`(Zion.T M/V, YG), `tC7S9REcDGE`/`67KfXKU3OAw`(SMTM11, Mnet TV), `QpP03dxjJTg`(schoolrapper, Mnet TV), `Xrbb07-89mw`(TJ 노래방), `RhV3khg_gYA`(Live Clip), `dcQKIMXzxfE`(KBS 뉴스), `0Gyj5S469ts`(EBS 55:52).
  - `mHe3amVvtVo`(EXO 첫 눈, 웅키, 3:29)는 다른 곡으로 보고 관련 행(스토어 뒤)에 유지.
  - iTunes US 50곡(`SNOW` Zion.T, `Snow` Lil tachi & HOTCHKISS, `Winter` SE SO NEON, `EYE` DON MALIK, `Snow (Instrumental)`…)보다 모두 앞.
- **"거리에서"** (WEB): 19행 중 **10행**이 후보로 남고(무대·커버·M/V·노래방 등 9행 제외), 상위 4행 모두 스토어 앞:
  1. `oy9BSiKIY4E` 김광석 (Kim Kwang Seok) - 거리에서 (On the Street) (Official Audio) (2022 Remastered) · 김광석 · 5:46 — 공식 순수 음원
  2. `fuz2F8GGQKI` Leellamarz - 거리에서 (feat. ASH ISLAND) [Official Audio] · Ambition Musik · 3:30 — 공식 순수 음원
  3. `XEfle_XvYiw` 릴러말즈 (Leellamarz) - 거리에서 (Feat. ASH ISLAND) [거리에서]ㅣLyrics/가사 · 알파 · 3:30 — 가사
  4. `8WYz-UEcLks` 성시경 - 거리에서 [가사/Lyrics] · 웅키 · 4:40 — 가사
  - 탈락: `qx4xDFP2WDU`(성시경 M/V), `7pz-sl0-OVw`(KBS 콘서트7080), `pV9n-8UDmQg`(불후의 명곡), `hH2DHxxrfPA`(더 시즌즈), `Deqmx6ndOn4`(윤가연 COVER), `MKf9CK1Y2-s`(TJ 노래방), `S_y1kP-Suu4`(SBS 열창).
- **"What Is Love"** (WEB): `i0p1bmr0EmE` JYP M/V(3:44)는 카탈로그에서 제외, `ipOih_lghwo` TWICE (트와이스) - What is Love? [HAN|ROM|ENG Color Coded Lyrics] · krystalized · 3:29가 **1순위**로 선택(`ITunes.pick`·`OfficialSources.pick` 모두). `ZBkSqlUz4OM`(웅키 가사, 3:29) 유지, `WhHEQ-W3x5Y`(Dance Video)·`_pcI1dvoL-k`(Dance Practice)·`IKaVCpWKLMk`(LIVE)·`z3mzvJiUZao`(Remix)·`rFmGxGUaqZc`(Dance Compilation) 거부. WEB_REMIX 보너스가 있으면 Art Track `w4nihuYVTW0`(ATV)이 여전히 최우선.
- **한국 IP 실측 미확인**: 이 실행 환경(해외 IP)에서는 `www.youtube.com` + `WEB_REMIX`가 응답했지만, 한국 일반 네트워크(S26)에서 `music.youtube.com`/WEB_REMIX가 막히는 경우는 실기기로 확인하지 못했습니다. 그래서 이번 검증은 **WEB_REMIX를 쓰지 않은 일반 `www.youtube.com` WEB 검색 응답**만으로 수행했고, 한국에서 WEB_REMIX는 응답하면 보너스로만 쓰고 2초 안에 없으면 버립니다.
- 단위 테스트: `V21511Test` 8건 추가(WEB 샘플 파싱·순서·차단·길이 ±20초·아티스트 토큰·ATV/M/V 폴백·화면 연결부). 비네트워크 전체 스위트 통과 확인.
