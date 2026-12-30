# VeloMusic v2.15.17 (versionCode 72)

2026-12-30. 오프라인 보관함 JSON 내보내기/가져오기 · 보관함 복구 v2(서버 스냅샷·원격 축소 금지 가드·복구 진단) · 유튜브 "목록은 뜨고 재생만 안 됨" 수정 · 아티스트 페이지 영상 UI 버그 2건.

## 1. 오프라인 안전 보관함 JSON 내보내기 / 가져오기
- 위치: **나 탭 → LK 계정 카드 → `보관함 백업 파일`**. 로그인·동기화가 꺼져 있어도, 비행기 모드여도 항상 보이고 동작합니다(네트워크를 전혀 쓰지 않음).
- **내보내기**: Android SAF `ACTION_CREATE_DOCUMENT`로 `velomusic-backup-YYYYMMDD-HHmm.json`(`application/json`). `format`/`formatVersion`/`exportedAt`/앱 버전/(로그인 시) 계정 이메일 + **보관함 전체**(좋아요·재생목록·기록·팔로우·앨범·취향·차단·대기열·최근 재생·다운로드 기록·가사 보정/고정·신곡 감시)를 담습니다.
- **가져오기**: SAF `ACTION_OPEN_DOCUMENT` → JSON 파싱·스키마 검증(모르는 키는 무시, 다른 형식/더 새 형식은 이유와 함께 거절) → **먼저 지금 보관함을 기기 안 자동 스냅샷**(`files/backups/library-before-import-*.json`, 최근 5개 보관)으로 저장 → 인라인 미리보기(가져온 건수·저장 시각·앱 버전·계정) → **`기존에 합치기`**(동기화와 같은 합집합, 지우는 행 없음 + `lostRows` 검사) 또는 **`전체 덮어쓰기`**(버튼 2회 확인). 팝업 없이 카드 안에서 끝납니다.
- 가져온 뒤 로그인 상태라면 다음 동기화에서 계정에도 반영됩니다.

## 2. 보관함 복구 v2 — 서버 스냅샷 · 원격 축소 금지 가드 · 복구 진단
- **서버 스냅샷**: `velomusic:v1` 행을 덮어쓰기 직전에 지금 값을 같은 표의 `velomusic:v1:snap:<yyyyMMdd-HHmmss>`(UTC)로 먼저 복사합니다. 사용자당 최근 6개만 유지(오래된 행은 DELETE), 120KB를 넘는 값은 복사하지 않으며, 내용이 그대로면 만들지 않습니다. 스냅샷 저장 실패가 본 저장을 막지는 않습니다.
- **원격 축소 금지 가드**: PUT 직전 `SyncProfiles.remoteShrinkLoss`가 (a) 계정에 있는 이 프로필 몫의 행 중 새 문서에서 사라지는 행(좋아요·재생목록/곡·팔로우·앨범·기록, 삭제 표시 제외)과 (b) `profileData`의 다른 프로필 몫 키 누락/행 감소를 검사합니다. 하나라도 잃으면 저장을 거부하고 카드에 `계정의 보관함이 줄어드는 저장을 막았습니다 · …`를 표시합니다.
- **무음 return 제거**: `보관함 복구`/`복구 진단`을 로그아웃·동기화 중에 눌러도 카드에 이유가 뜹니다(로그인 안내에는 "백업 파일로는 로그인 없이 복구" 안내 포함).
- **복구 진단(인라인, 읽기 전용)**: 계정 이메일 · `velomusic:v1` 최근 저장 시각·문서 버전·기기 · 맨 위(flat)/default/다른 `profileData` 몫별 행 수 · 서버 스냅샷 목록(스탬프·시각·행 수). 다른 프로필 몫이나 스냅샷에 행이 있으면 **`이 몫 합치기`/`이 시점 합치기`**로 이 프로필 보관함에 더하기만 합니다(같은 안전 경로로 계정에도 저장, 저장 전 현재 값은 스냅샷으로 남음).

## 3. 유튜브 "목록은 뜨고 재생만 안 됨" 수정
- **Y1 구조적 결함**: `StreamResolver.videoPlaybackUri`가 `height>0`의 `chooseVideo` 결과로만 `velo://video`를 고르고, adaptive-only면 `velo://merged/{id}`를 씁니다(답이 아직 없을 때도 `merged` 기본). `velo://video`라도 답에 progressive가 없고 videoOnly+audio가 있으면 `VeloMediaSourceFactory`가 그 자리에서 `MergingMediaSource`로 승격합니다. `pick()`은 host와 무관하게 progressive → picture-only 순으로 해석합니다.
- **Y2 영상 체인 재조정**: `needVideo=true`에서 첫 클라이언트가 adaptive-only(3점)면 최대 1개 클라이언트만 더 물어 muxed(progressive)를 우선 채택하고, muxed를 받으면 **score 4**로 즉시 종료합니다. 거절이면 영상은 900ms 재시도 패스·로그인 webClient 재시도를 생략합니다.
- **Y3 실패 가시화**: `VideoScreen`의 오류/안내를 LazyColumn의 `error`/`notice` item이 아니라 **영상 스테이지 위 하단 배너**로 즉시 표시합니다. `PlaybackLog.note("영상", …)`에 클라이언트별 OK score/거절 사유/요청 실패 메시지/URL 수, 선택 URI·itag·mime·화질, ExoPlayer 오류 코드·HTTP 상태를 기록합니다.
- **Y4/Y5 루프 가드**: 모든 클라이언트가 이미 skip이면 `InnerTube.playerBlocking`은 `playerClients`로 되돌아가지 않고 즉시 refusal을 반환합니다. `ensureVideoItem`은 아이템별 1회만 재바인딩합니다(그 후엔 오디오 유지 + 안내).
- **merged 오디오 호환**: `velo://mergedaudio/{id}` 새 host로 mp4 picture에는 AAC(141/140) 우선(`chooseAudio(data, preferMp4)`), webm picture에는 Opus. `chooseVideoOnly`는 H.264(avc1/mp4) → VP9 → AV1 순으로 선호합니다.
- `playVideos`는 사전 lookup이 `hasVideo=false`여도 오디오 체인·NewPipeExtractor까지 한 번 더 확인한 뒤에만 오디오로 내려갑니다(거절 쿨다운이면 그 안내를 스테이지에 표시).

## 4. 아티스트 페이지 영상 UI 버그 2건
- `ArtistHero`의 `Box`에 `clipToBounds()`를 추가하고 이미지의 120dp 여유분·`translationY` 패럴랙스를 없앴습니다 → 스크롤 중 `구독자 · 노래 N곡` 아래와 `재생·셔플·♡` 버튼 사이로 사진 조각이 삐져나오던 버그 제거(중심 상단 기준 소폭 확대 패럴랙스).
- 목록 `contentPadding`의 `bottom`에 `WindowInsets.navigationBars` 하단 패딩을 더했습니다 → 하단 `모든 노래 (N)`·곡 제목이 시스템 내비게이션 바 뒤로 겹치던 버그 제거.

## 검증
- 신규 `V21517Test`: 버전 핀(2.15.17/72), 백업 문서 왕복(`build`→`parse`)·모르는 키 무시·형식 거절·합치기 union, `SyncProfiles.remoteShrinkLoss`, `SyncRecovery.diagnose`의 몫/스냅샷 요약, `videoPlaybackUri`(progressive→video, adaptive→merged, cached 없음→merged), `codecRank`/`chooseAudio(preferMp4)`, `scoreOf` muxed=4·adaptive=3, `playerBlocking` 전원 skip 시 refusal, `ensureVideoItem` 1회 가드, `VeloMediaSourceFactory` 승격, `VideoScreen` 스테이지 배너, `ArtistScreen` clipToBounds·navigationBars.
- 기존 테스트의 버전 핀(2.15.16/71)을 2.15.17/72로 갱신, `V21516Test`의 muxed score 기대값만 4로 갱신.
