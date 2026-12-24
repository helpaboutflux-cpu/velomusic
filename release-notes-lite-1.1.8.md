# VeloMusic Lite v1.1.8

**한국어 곡 검색 누락("눈", "거리에서") 수정 · `www.youtube.com` WEB_REMIX 우선 · 기본 제목(`baseTitleKey`) 병합 · 가사/음원 영상 > 뮤직비디오·라이브 우선순위.** v1.1.7의 재생 파이프라인(1 MiB 청크·캐시 무결성·오류 복구)·검색 속도/취소·한국 네트워크(no VPN)·유튜브 동영상·쇼츠·유튜브 재생목록 LK 동기화 차단·민트 틸 테마는 그대로입니다. (`com.velomusic.lite`, 1.1.8 / versionCode 10)

## 1. 일부 한국어 곡을 못 찾던 문제 ("눈", "거리에서")

- **원인**
  - Lite의 `InnerTube.musicPost`는 여전히 `music.youtube.com`만 직접 호출해, 한국에서 제한되는 호스트가 timeout/실패하면 10분 브레이커가 열려 공식 한국 카탈로그(`WEB_REMIX` `SONGS`)를 아예 받지 못했습니다. (일반 VeloMusic v2.15.10에는 이미 `www.youtube.com` 우선 `musicHosts()`가 들어가 있었습니다.)
  - `SearchFill.mergeCatalogue`의 exact 판정이 `title == typedKey`라서 `눈 (Feat. 이문세)`, `눈 (Prod. by 기리보이)`, `거리에서 (feat. ASH ISLAND)` 같은 괄호 부제 곡이 exact로 오르지 못했고, `MAX_EXACT_HEAD = 6`·`MAX_CATALOGUE_ROWS = 14` 상한에 잘렸습니다.
  - iTunes KR은 음악 카탈로그가 없어 0건, US 상점은 `SNOW (feat. Lee Moon Sae)`, `Snow`, `Winter`, `The First Snow` 같은 영어 제목 50개를 먼저 돌려줘 한국어 공식 곡이 뒤로 밀렸습니다.
- **수정**
  - `InnerTube.musicHosts() = listOf("www.youtube.com", "music.youtube.com")` 도입: 모든 `WEB_REMIX` 호출을 `www.youtube.com`에 먼저 보내고 `music.youtube.com`은 폴백으로만 사용합니다. 브레이커는 양쪽 호스트가 모두 실패했을 때만 열립니다.
  - `SearchFill.baseTitleKey`: `(feat. …)`, `[feat. …]`, `(Prod. by …)`, `(with …)`, `(ft. …)`, `(Remastered…)`, `(Ver. …)`, 번역·`[가사/Lyrics]` 같은 괄호 부제를 벗긴 기본 제목으로 exact를 판정합니다. `(Inst.)`/`(Instrumental)`/`(MR)`/`(Live)`/`(Cover)`/`(Remix)`/`(Acoustic)`는 벗기지 않고 키에 남겨 exact·승격 대상에서 제외합니다(`hasProtectedTag`).
  - `mergeCatalogue`: 한국어 검색(`containsHangul`)이면 기본 제목이 정확히 같거나(`EXACT`) 시작 일치(`PREFIX`, "눈이 오잖아")하는 행을 먼저, 이어서 제목에 검색어가 단어로 든 공식 카탈로그 행(`WORD`)을 배치합니다. 공식 순수 음원 > 가사 영상 > 오디오 업로드 순이며, 뮤직비디오·라이브·커버·리업로드는 승격하지 않습니다. 상한은 `MAX_EXACT_HEAD = 20`, `MAX_CATALOGUE_ROWS = 30`.
  - `CatalogueMerge.webCatalogue` 신규: `www.youtube.com` 일반 `WEB` 검색 결과 중 공식 순수 음원(0)·가사 영상(1)·아티스트/레이블의 오디오 업로드(2)만 검색 답으로 인정하고, `MainViewModel`의 병합 목록(`musicRows + webCatalogue + extra`)에 넣습니다. `WEB_REMIX`가 비거나 막혀도 일반 `WEB` 가사/공식 곡이 상단에 섭니다.
  - `MAX_EXACT_HEAD`/`MAX_CATALOGUE_ROWS` 상향, `webExtras` 상한 12.

## 2. 가사/음원 영상 > 뮤직비디오·라이브 (사용자 지시)

- **우선순위 3단계** (`OfficialAudio.playbackTier`, `ITunes.pick`, `OfficialSources.pick`):
  1. **공식 순수 음원** — `MUSIC_VIDEO_TYPE_ATV`/`MUSIC_AUDIO`, `- Topic`, 아티스트·레이블의 `Official Audio`, YouTube Music 카탈로그 행.
  2. **가사/음원 유튜브 영상** — `Lyrics`, `가사`, `Color Coded Lyrics`, `Lyrics/가사`, `[가사/Lyrics]`, `[고등래퍼 3]ㅣLyrics/가사` 같은 업로드. `Live`, `Stage`, `직캠`, `fancam`, `Cover`, `커버`, `노래방`, `MR`, `Inst.`, `Remixed`, `Sped up`, `Slowed`, `1시간`, `교대편집`, `M/V` 등이 제목에 있으면 제외하고, 곡 길이가 `60~600초`인 정상 스튜디오 범위만 인정합니다.
  3. **그 아래** — 레이블·아티스트의 공식 M/V(마지막 수단), 그리고 라이브 무대/방송/직캠/커버/리업로드는 선택하지 않음.
- **정확도 보강**
  - 목표 곡 길이를 알면(±15초 우선, 최대 ±20초) 가사/음원 영상의 길이가 그 안에 들어야 2순위로 인정합니다. 21초 이상 벗어난 가사 영상(예: What Is Love 3:27 vs 228초)은 탈락합니다.
  - 가사/음원 영상은 업로더 채널이 팬 채널(웅키·알파·krystalized 등)이라 채널로 아티스트를 확인할 수 없으므로, **제목에 아티스트 이름이 있어야**(`titleNamesArtist`, 한글·영문·별칭) 통과합니다. 같은 제목의 다른 가수 곡(할아웃 "What Is Love", 릴러말즈 vs 성시경)은 제목·길이로 걸러집니다.
  - `contradictedBy`: 가사/오디오 업로드는 제목의 아티스트 이름과 길이로 판정하고, `Official Audio` 제목이 아티스트 이름을 담은 업로드(소규모 레이블 채널)도 길이로만 판정합니다.
  - `stageWords`에 방송/오디션·커버 표식 추가: `스테이지`, `쇼미더머니`, `고등래퍼`, `불후의 명곡`, `콘서트7080`, `팀대항전`, `본선`, `원곡`, `smtm`, `show me the money`, `schoolrapper`, `immortal songs`, `kcon` 등. 가사 영상은 이 표식이 있어도 통과합니다(`isSearchableSong`·`refineMusic`의 가사 예외).
  - `YouTubeSource.musicScore`: 가사 영상 +20(기존 -26 감점 제거), M/V -24/-20, 라이브 -30, 직캠 -30.
  - `ITunes.matchScore`: 가사/오디오 영상 +2(기존 -18 감점 제거), 제목의 아티스트 이름 +22, `OfficialAudio.score`에 길이 인자 추가.

## 3. 실측 (2026-12-24, `www.youtube.com` InnerTube, `hl=ko`/`gl=KR`)

- **`WEB_REMIX` `SONGS` (www.youtube.com, 해외 IP)**: "눈" **25곡**(`눈 (Feat. 이문세)` 자이언티, `눈 (Prod. by 기리보이)` 강현준·김호진, `눈이 오잖아` 이무진, `첫 눈 The First Snow` EXO…), "거리에서" **20곡**(`거리에서` 성시경, `거리에서 (feat. ASH ISLAND)` Leellamarz, `거리에서` 김광석…).
  - **한국 IP에서의 `WEB_REMIX` 응답은 실측 미확인입니다** — 한국에서도 `www.youtube.com` + `WEB_REMIX`가 응답할 수 있으나, 막히면 짧은 예산(1.2초) 뒤 브레이커로 빠지고 일반 `WEB` 검색이 주력으로 동작합니다.
- **일반 `www.youtube.com` `WEB` 검색 결과 수**
  - "눈": 20행 중 검색 게이트 통과 → 가사 영상 3곡: `u9Hr8g7cKzc`(릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사, 알파, 3:26), `X9UTOEcO-1s`(Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics], 웅키, 4:01), `Vu0gReIaqBk`(던말릭 - 눈 (EYE) … [쇼미더머니 11]ㅣLyrics/가사, 알파, 3:55). YG M/V(`fiGSDywrX1Y`, 7:14)는 뮤직비디오로 제외, Mnet·SMTM·schoolrapper·TJ노래방·Live Clip 제외.
  - "거리에서": 19행 중 공식 오디오 2곡(`fuz2F8GGQKI` Leellamarz - 거리에서 [Official Audio], Ambition Musik, 3:30; `oy9BSiKIY4E` 김광석 - 거리에서 (Official Audio), 김광석, 5:46) + 가사 영상 4곡(`XEfle_XvYiw` 릴러말즈 [Lyrics/가사], `8WYz-UEcLks` 성시경 [가사/Lyrics], `YV0oAeRoVbc`, `He8K2zlYOO4`). 소리바다 M/V(`qx4xDFP2WDU`), KBS 콘서트7080·불후의 명곡·열창·TJ노래방·커버 제외.
- **실제 일반 `WEB` 기준 선택**
  - "눈" 자이언티(4:01) → `X9UTOEcO-1s` (가사 영상). YG M/V는 7:14로 길이 불일치, 릴타치 가사 영상은 다른 아티스트.
  - "거리에서" 성시경(4:40) → `8WYz-UEcLks` (가사 영상). 소리바다 M/V·콘서트 클립 탈락. 김광석(5:46) → `oy9BSiKIY4E` (공식 오디오, 아티스트 채널). Leellamarz(3:30) → `fuz2F8GGQKI` (레이블 Official Audio).
  - "What Is Love" TWICE(228초) → `ipOih_lghwo` (Color Coded Lyrics, krystalized, 3:29). JYP M/V(`i0p1bmr0EmE`, 3:44)는 가사 영상이 있는 이상 선택하지 않으며, 댄스·Stage mix·댄스 연습·Music Bank·M COUNTDOWN·직캠·일본어 버전·팬 [MP3 Audio]는 모두 탈락. 가사/음원 영상이 하나도 없을 때만 M/V가 최종 수단입니다.

## 검증

- 단위 테스트: `VeloMusicLiteTest` **77/77**, `ChunkedStreamDataSourceTest` **3/3** = **80건 통과**
  - 추가: `musicHosts()` 순서·브레이커, 실측 `WEB_REMIX` JSON 파싱(눈 25·거리에서 20), WEB_REMIX 병합 시 한국 곡 상단 배치, 일반 WEB만으로 한국 가사 영상 상단 배치 + `WEB` 샘플 pick(눈·거리에서·What Is Love), `baseTitleKey`·`(Inst.)/(Live)` 미승격, 이전 "What Is Love = JYP M/V" 단언 갱신.
- 실측 JSON 픽스처: `app/src/test/resources/fixtures/` (`webremix_nun/geori`, `web_nun/geori/whatislove`).
- `versionCode 9 → 10`, `versionName 1.1.7 → 1.1.8`, `com.velomusic.lite`, 기존 서명 키 유지, 금지 DEX 모듈 0건.
