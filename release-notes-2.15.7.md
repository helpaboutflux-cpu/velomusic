# VeloMusic 2.15.7 — 빌런의 앨범 `Home Sweet Home` 오매칭 근본 수정 · 탐색 탭 가독성

민중님 제보: 빌런의 앨범 `Home Sweet Home`(원곡 `https://youtu.be/fcOUsen81d8`, 2:58)을 재생했는데 지드래곤 `HOME SWEET HOME`(3:31)이 나오고 가사에 `Arranged by : 24/Jumpa/NOS`가 떴다.

## 1. 근본 원인 — 업로더 채널의 아티스트 검증이 꺼져 있었다
- **어디서**: `InnerTube.officialSongSearch`가 YouTube Music 검색이 비어 있을 때 일반 YouTube 웹 검색(`webSearch`)으로 폴백한다. 이 행들은 모두 `sourceChannel`을 갖는다. `OfficialAudio.uploaderArtist(track)`은 Topic 채널이 아닌 모든 채널에 대해 **`""`를 돌려줬고**, `contradictedBy`는 업로더가 비면 이름을 비교하지 않고 길이 60초 차이만 봤다. 그래서 `OfficialGDRAGON` 채널의 `G-DRAGON - HOME SWEET HOME (Official Audio)`(212초)가 빌런의 앨범 곡(178초, 34초 차)을 통과했다.
- **tier 0 남용**: `OfficialAudio.sourceTier`는 채널이 누구든 제목에 `Official Audio`가 있으면 tier 0을 줬다. 그래서 그 후보가 실제 곡 `QOyq8u5FxH0`(tier 1, 점수 102)보다 tier만으로 앞섰다(자기 점수는 30).
- **왜 v2.15.4/5가 못 막았나**: 그때의 회귀 테스트는 YouTube Music 카탈로그 행(`sourceChannel == null`, artist = G-DRAGON)만 넣었다. 채널명을 아티스트로 넘기는 일반 YouTube 행은 테스트에 없었고, 코드에서 빈 문자열로 이름 비교를 건너뛰고 있었다.

### 수정
- `OfficialAudio.uploaderArtist`: Topic 채널은 기존처럼 `- Topic`을 떼고, **그 밖의 채널은 채널명 자체를 업로더 아티스트로 반환**.
- `OfficialAudio.isLabelChannel` 추가: 1theK·Stone Music·SMTOWN 등 유통사/레이블 채널은 가수를 말하지 않으므로 이름 비교에서 예외(기존처럼 길이만 봄).
- `OfficialAudio.contradictedBy`: Topic이 아닌 유통사 채널이면 길이만, 그 밖에는 채널명과 곡 아티스트를 `contradicts`로 비교.
- `OfficialAudio.sourceTier` / 신설 `ownedAudio`: `Official Audio` 등 제목의 음원 주장은 **그 가수의 채널·Topic 채널·레이블 채널·YouTube Music 카탈로그 행**에만 tier 0을 준다. 다른 가수 채널은 tier 1로 내려간다. `ITunes.pick`·`OfficialSources.pick`의 정렬 타이브레이크도 `ownedAudio`로 통일.
- `contradicts`: 같은 비라틴 문자권이라도 **길이가 60초 이상 벌어지면 다른 곡**으로 본다(`艾志恒Asen` 265초 같은 가사 DB 매칭 누수 차단). `sameArtistKnown`이 학습/표에 있는 한글-라틴 짝(BTS↔방탄소년단)을 인정하도록 보강.
- `OfficialSources`: 마이그레이션 `migrated_v9`/`forgotten_v9`로 잘못 굳은 기존 매핑을 한 번 비우고 새 규칙으로 다시 정착. `Entry.toTrack`이 `uploadArtist`를 유지.
- 결과: YouTube Music이 비어 일반 YouTube 검색으로 폴백해도 `ITunes.match`·`ITunes.pick`·`OfficialSources.resolve`·`OfficialSources.pick` 모두 `QOyq8u5FxH0`(빌런의 앨범 공식 업로드)을 고르고, 다른 가수 곡만 있으면 고르지 않고 원래 id를 유지한다.

## 2. 가사도 가수·길이로 검증
- `LyricsRepository.lyricsMatches(wantArtist, wantSec, gotArtist, gotSec)`: 다른 가수의 동명이곡 가사는 제목·길이가 맞아도 거절. 한쪽에 가수 이름이 없으면 **이름 없는 쪽끼리만 + 길이 15초 이내**일 때만 허용.
- 적용처: LRCLIB `/api/get`(exact)·검색(`pickBestScored`)·YouTube 뮤직 가사 폴백, Kugou `pickCandidate`, Netease `searchHit`, QQ Music `searchHit`. LRCLIB 검색에서는 후보 쌍에 가수가 비어 있어도 **곡의 아티스트**를 증인으로 넘긴다.
- 결과: 빌런의 앨범 `Home Sweet Home`에서 지드래곤 Kugou 가사(`Arranged by : 24/Jumpa/NOS`)와 LRCLIB의 카더가든·Masta Ace·槇原敬之, Netease의 艾志恒Asen 가사가 더 이상 표시되지 않는다(정상 곡의 가사는 그대로).

## 3. 보관함 재생 → 다음 곡 앞 1초 끊김 수정
민중님 제보: "보관함에서 노래를 틀고 다음 노래로 넘어갈때 앞에 1초정도 끊겨".
- **원인**: 보관함처럼 목록 전체를 한 번에 트는 재생(`single=false`, 라디오 없음)은 탭 순간 `prefetchAround`가
  다음 15곡을 한 번만 데워 두고, 그 뒤 곡이 바뀔 때는 다시 데우지 않았다(홈·검색은 라디오 응답 병합과
  리필이 매번 `prefetchAround`를 다시 불렀다). 게다가 `Prefetch`가 전역 세대 번호 하나만 써서, 탭 직후
  늦게 도착한 홈/첫 재생 워밍(`warmFirstPlay` 500ms, 홈 첫 줄 1200ms)이 **재생 대기열의 프리페치 스레드를
  끊었다**. 그러면 다음 곡은 스트림 URL과 첫 버퍼가 없는 채로 전환 순간에 열려, `resolveBlocking` +
  HTTP + ExoPlayer `bufferForPlaybackMs`(1.5초) 대기만큼 새 곡 앞이 조용해진다. 전환 직전에 도착한 커버
  `attachArtwork`의 `replaceMediaItem`(다음 곡 항목 재준비)과 `replaceTrack`도 같은 순간을 건드릴 수 있었다.
- **수정**: `Prefetch`를 **대기열 채널**(`warmQueue`)과 **선반 채널**(`warm`/`warmLater`)로 분리해 서로의 워밍을
  취소하지 않게 했다. 곡이 바뀔 때마다(`EVENT_MEDIA_ITEM_TRANSITION`) `prefetchAround`로 뒤 곡들을 다시
  데운다. `attachArtwork`는 전환이 4초 앞으로 온 곡(`TrackGap.nearEnd`)의 항목은 교체하지 않고,
  `replaceTrack`은 현재 재생 중인 항목을 절대 다시 만들지 않는다.

## 4. 탐색 세그먼트 탭 글자 안 보임 수정 (Velo UI 슬라이딩 탭)
민중님 제보: 탐색 검색바 아래 `| 유튜브 | 가사 | 플레이리스트`에서 선택된 탭이 빈 보라색 박스로만 보임.
- 다크 모드에서 알약과 선택 글자가 **둘 다 `VeloVioletDeep`**이라 글자가 보이지 않았다.
- `VeloSlidingTabs`(탐색 탭 바와 Moment 상단 전환 스위치가 함께 사용): 알약을 라이트 `VeloViolet`·다크 `VeloVioletDeep`으로 칠하고 **선택 글자를 항상 흰색(`Color.White`)**으로. 알약 `zIndex(0f)`, 글자 행 `zIndex(1f)`로 그리기 순서를 명시해 알약이 항상 글자 뒤에 그려진다. 다른 탭으로 전환해도 같은 규칙.

## 기타
- 버전 2.15.7 (versionCode 62). `V2157Test` 추가, 기존 버전 단언 갱신.
