# VeloMusic Web 1.2.0 — Velo Connect, 아티스트 페이지, 광고 로딩/음소거

2026-12-06. 라이브: https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/

## 1. Velo Connect (기기 간 원격 재생)

안드로이드 v1.7.3의 `RemoteControl.kt` / `VeloSync.kt`와 **같은 규격**으로 웹에 넣었다.

- 같은 soft-hub Supabase(`dgqagaiaykmrmmyxqtol`)의 `user_sync_data`에 두 종류의 행을 쓴다.
  - `velomusic:now:<deviceId>` — 이 기기가 트는 곡. v2 payload: `deviceId`, `device`,
    `trackId`, `title`, `artist`, `thumbnail`, `playing`, `pos`, `queue`, `queueIndex`,
    `queueList[{id,title,artist,thumbnail,dur}]`, `at`.
  - `velomusic:cmd:<deviceId>` — 그 기기 앞으로 누른 키. `{id, action, from, at, index?}`.
- 각 기기는 자기 행만 쓴다(서로 덮어쓰지 않음). 웹은 12초마다 자기 행을 쓰고,
  9초마다 다른 기기 행(`key=like.velomusic:now:*`)을 읽어 3분 안의 최신 행을 카드로 보여 준다.
- 버튼: `toggle`, `play`, `pause`, `next`, `previous`, `jump(index)`. 명령은 90초 안의 것만
  1회 실행하고, 실행한 기기가 같은 id로 `action:''`을 되써서 두 번 실행되지 않게 한다.
- 받은 `jump`의 index는 그 기기가 마지막으로 게시한 `queueList`의 행 번호로 해석해
  자기 대기열의 실제 위치로 옮긴다(`C.published`).

UI:
- 홈 화면 **맨 위**에 `Velo Connect` 카드(첫 자식). 커버·제목·아티스트·진행 시간,
  이전/재생·일시정지/다음, 그리고 **기본으로 접힌 재생 대기열**(펼치면 행 목록, 행을 누르면
  그 기기가 그 곡으로 이동).
- `나 → 설정 → Velo Connect`: **Velo Connect 사용**과 **홈 화면 카드 표시** 두 스위치.
  현재 연결된 기기(이 기기/다른 기기)와 로그인 안내를 함께 보여 준다.

## 2. 아티스트 페이지 — 곡이 비던 문제

증상: `아야츠노 유니`만 곡이 뜨고 `아일릿` 등 대부분 아티스트 페이지가 비었다.
원인: 페이지가 `API.itunes.search(name)` 한 곳에만 의존했고, iTunes Search API가
레이트 리밋(403)이나 빈 응답을 주면 곧바로 빈 목록이 됐다.

수정:
- **보관함 먼저**: 좋아요·최근·재생목록·기록에서 이 아티스트 곡을 즉시 표시(네트워크 전).
- **두 출처 병렬**: iTunes(아티스트 id 조회 → `lookup?entity=song` 디스코그래피, 없으면 이름
  검색)와 유튜브 `"<이름> topic"` 아트트랙 선반(제목이 곡명 그대로, 채널이 아티스트)을
  동시에 불러 도착하는 대로 화면을 채운다. 유튜브는 Worker InnerTube(`/yt/search`)를 쓴다.
- **한영 별칭**: `API.artistNames()`가 `아일릿/ILLIT`, `아이유/IU` 등 50여 쌍의 표기를 함께
  검색하고, 같은 곡은 표기가 달라도 한 행으로 합친다(`artistMerge`의 정규화 키).
- 유튜브 결과는 `Official MV`/`가사`/`4K`/아티스트 접두어를 걷어내고, 15분 초과(모음집)는
  버리며, 아티스트 본인 채널 행을 커버 채널보다 앞에 둔다.
- 페이지 부제에 `아티스트 · ILLIT · 10곡`처럼 별칭과 곡 수를 표시.

## 3. 광고 소리/로딩 — 선제 음소거(pre-mute)

증상: 광고가 나올 때 소리가 잠깐 새고 "로딩 중"이 안 떴다. 기존 로직은 광고를 **감지한
뒤**(2틱) 음소거해서 첫 0.5초가 그대로 들렸다.

수정(선제 음소거 + 본곡 확인 후 해제):
- `playYouTube()`/영상 모드 로드에서 `loadVideoById` **직전에** `mute()` + `hold` 상태 진입,
  UI는 `"로딩 중…"`(미니 플레이어·플레이어 상태줄).
- 250ms 틱마다 `holdCheck()`: `getPlayerState`, `getVideoData().video_id`, `getDuration`,
  `getCurrentTime`으로 판정.
  - video_id가 다르거나 비어 있으면 광고 → 계속 음소거·로딩 유지
  - `getDuration()`이 본곡 길이보다 4초 이상 **짧으면**(5/15/30초 광고) 광고 → 계속 유지
  - `PLAYING(1)` + video_id 일치 + 시계 진행(`t>0.2`)이면 그때만 `unMute()` + 사용자 볼륨 복원
- 광고가 끝날 때 오는 `BUFFERING(3)`/`UNSTARTED(-1)`/`ENDED(0)`는 곡 시작 전까지 무시
  (예전엔 광고의 ENDED가 다음 곡으로 넘겨 버릴 수 있었다).
- 45초 동안 본곡이 확인되지 않으면 안전하게 해제. 중간 광고(미드롤)는 기존 `adSignal`이
  계속 맡되, video_id 불일치·짧은 길이는 **첫 틱에** 음소거하도록 강화.

## 검증

`test_connect.py` (Playwright, 모든 외부 서비스 모킹: LK 저장소, Worker, iTunes 403, 이미지)

- 홈 최상단 카드: `.page`의 첫 자식이고 히어로보다 위, 커버/제목/아티스트/시간, 대기열 3행 접힘
- 대기열 클릭 → 펼침(행 3개), 다시 클릭 → 접힘
- 버튼 4종이 `velomusic:cmd:phone001`에 `toggle`/`next`/`previous`/`jump(index=1)`를 씀
- 폰발 `next` 명령이 웹 재생 위치를 옮기고, 웹이 자기 `velomusic:now:web…` 행을 게시하며
  명령 행을 빈 action으로 되씀
- 설정 두 스위치 존재·동작(카드 OFF → 카드만 사라지고 연결 유지, 다시 ON → 카드 복귀)
- 아티스트: `아일릿` 8곡(별칭 ILLIT), `아이유` 6곡(별칭 IU), iTunes 403 상태에서도 채워짐
- 한영 표기가 다른 같은 곡이 한 행으로 합쳐짐
- 광고: load 이전 mute → 광고 중 유지 → video_id 일치해도 15초 길이면 유지 → 본곡 길이+시계에서 해제·unmute
- 플레이어 상태줄 `로딩 중…` 표시, `pageerror 0`

추가 스모크: 홈·검색·보관함·유튜브·나·설정·통계·Moment·TOP100·아티스트·재생목록·로그인·
대기열·플레이어 14개 경로 렌더 확인, `pageerror 0`.

## 배포

- `velomusic` `web` 브랜치, `gh-pages`의 `velomusic-web/` 복사. `index.html` `?v=129`,
  `sw.js` `CACHE = velomusic-v23`(새 `js/connect.js` 포함).
