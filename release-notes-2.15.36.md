# VeloMusic v2.15.36 (versionCode 91)

2027-01-02. **Velo Connect → TV와 연결**: 이 폰이 `VeloMusic TV` (`https://velomusic-tv.pages.dev`)
웹 앱의 실시간 리모컨이 됩니다. 새 `VeloMusic TV`와 **같은 Supabase `soft-hub` Realtime Broadcast
프로토콜**을 그대로 씁니다 — 표·DB에는 아무것도 쓰지 않고, TV가 보여 주는 8자리 코드로 같은 채널에
들어갑니다. `MochySheet.kt`·`PlayerMotion.kt`·`WaterFlow` 수식·알약 유리 페이드인·아티스트 0ms
열림은 **한 줄도 건드리지 않았습니다.**

## TV와 연결 (나 탭 → Velo Connect)

- **입구**: 나 탭 → Velo Connect 시트 맨 위에 **`TV와 연결`** 카드. 상태에 따라
  `연결됨 · VeloMusic TV (LG webOS)` / `연결 중...` / `마지막 코드 ABCD-2345 · 다시 연결` 로 바뀝니다.
- **연결 화면**: 8자리 코드 입력 — `ABCD-2345`, `abcd2345`, 또는 TV의 QR이 가리키는
  `https://velomusic-tv.pages.dev/remote.html?code=XXXXXXXX` 링크를 붙여넣어도 됩니다
  (`TvRoomCode.normalize`). 마지막 연결 코드는 `velo_tv` SharedPreferences에 기억해 두고
  카드를 누르면 한 번에 다시 연결합니다. 연결 상태 배지(`연결됨 · …` / `연결 중...` / `연결 안 됨`)와
  **`연결 끊기`** 버튼이 있습니다.
- **리모컨 패널**: TV가 보내 주는 `state`로 지금 곡의 커버·제목·아티스트·대기열 수를 보여 주고,
  재생 위치 막대(놓으면 `seek`), **이전 · 재생/일시정지 · 다음 · 셔플 · 반복** 키,
  **볼륨** 막대(160ms 디바운스 후 `volume` 1회)를 둡니다. TV가 3초쯤마다 보내는 `state` 사이에는
  재생 위치를 폰에서 이어 굴려 표시합니다.
- **폰의 곡을 TV로**: **`현재 곡 TV로 보내기`** — 지금 폰에서 재생 중인 곡을 `play_track`으로 보내고
  (폰이 재생 중이었으면 일시정지해 소리가 겹치지 않게 합니다). **`대기열에 추가`**(`enqueue`)도 있습니다.
- **연결되면 바로 `ping`** → TV가 곧바로 현재 `state`로 답합니다.
- **프로토콜** (`data/TvProtocol.kt` · `data/TvConnect.kt`):
  - `wss://dgqagaiaykmrmmyxqtol.supabase.co/realtime/v1/websocket?apikey=<LkAuth.ANON_KEY>&vsn=1.0.0`
  - 토픽 `realtime:velo-tv:<ROOM>`, `phx_join` payload `{config:{broadcast:{self:false},presence:{key:""}}}`
  - 25초마다 `{"topic":"phoenix","event":"heartbeat",...}` (OkHttp 20초 ping도 함께)
  - `cmd` 봉투 `{"topic":"realtime:velo-tv:<ROOM>","event":"broadcast","payload":{"type":"broadcast","event":"cmd","payload":{...}}}`
  - `state` 수신은 `event == "broadcast"` && `payload.event == "state"`
  - 연결이 끊기면 1.8초 간격으로 2번 다시 시도하고, 그래도 안 되면 이유를 보여 주며 코드는 남겨 둡니다.

## iTunes 한국어 아티스트 이름 (artistId 조회)

- 미국 스토어 응답은 `ISEGYE IDOL`(artistId 1599900374)처럼 영문으로 오지만, 같은 artistId를
  한국 스토어에서 `lookup?id=<artistId>&country=KR&lang=ko_kr&entity=song&limit=1`로 물으면
  `이세계아이돌`을 돌려줍니다. 이 artistId 조회를 추가했습니다 (`ITunes.koreanArtistLookup`).
- artistId별로 캐시합니다 — 찾은 이름 6시간, 없는 이름 15분(양성/음성 TTL) — 같은 검색을 다시 해도
  추가 요청이 0번입니다. 조회는 1.5초 한도라 느린 스토어가 검색을 붙잡지 않습니다.
- 이름을 바꿔도 곡의 `id`·제목·artistId는 그대로이고, 두 철자를 `learnArtistPair`·`ArtistNames.learn`에
  가르쳐 같은 아티스트로 묶습니다. `artistSearch`는 KR 결과가 비면 US로 한 번 더 묻고 artistId로
  이름을 한글로 바꿔 칩이 하나(`이세계아이돌`)만 나오게 합니다.

## 대기열 → 재생목록에 추가

- `계속 재생` 대기열 헤더의 **`무한재생`** 키를 **`대기열을 재생목록에 추가`**(`PlaylistAdd` 아이콘)로
  교체했습니다. 무한 리필은 원래대로 항상 켜져 있습니다.
- 누르면 기존 `PlaylistPickerSheet`가 열리고, 고른 재생목록이나 새로 만든 재생목록(`CreatePlaylistSheet`)에
  **지금 재생 중인 곡 + 다가오는 대기열 전체**(track id 중복 제거)를 담은 뒤
  `"<재생목록>에 N곡을 추가했어요"` 알림을 보여 줍니다 (`QueuePlan.tracksForPlaylist`).

## 아티스트 페이지에서 나올 때 하단 바 색이 남던 문제

- 나 탭 하단 스크림(`BottomNavScrim`)은 `PageBottomScrim.tint`(아티스트 페이지의 종이색)를 그대로
  읽었는데, 아티스트 화면은 퇴장 애니메이션(약 200ms) 동안 계속 구성돼 있어 홈이 이미 어두워진
  뒤에도 장미색 스크림(과 그 위 유리 막대의 블러)이 남았다가 화면이 해제될 때 뚝 바뀌었습니다.
- 이제 셸이 자기 라우트로 판단합니다 — `PageBottomScrim.visibleTo(detail is Route.Artist)`. 뒤로
  누르는 같은 프레임에 tint가 사라지고, 색은 200ms(퇴장과 같은 길이) 동안 캔버스 색으로 글라이드합니다.

## 검증

- 단위 테스트 `V21536TvConnectTest` — TV 프로토콜(코드 정규화·명령 JSON·`state` 파싱·재연결/해제 전이),
  iTunes artistId 한국어 이름 조회·캐시 TTL·두 철자 하나의 아티스트, `QueuePlan.tracksForPlaylist`,
  하단 스크림 tint 전이.
- 라이브 `dgqagaiaykmrmmyxqtol.supabase.co` Realtime에 두 클라이언트를 붙여 `cmd` → `state`
  브로드캐스트 왕복과 하트비트 응답을 확인(standalone 스크립트, DB 쓰기 없음).
- **실기기 확인 필요**: Galaxy S26 ↔ LG TV(webOS)에서 실제 `VeloMusic TV` 웹 앱과의 페어링,
  재생/탐색 손맛, 폰→TV 곡 전송 후 폰 일시정지, 아티스트 페이지 진입·이탈 시 하단 바 색 전환,
  `이세계아이돌` 검색 시 아티스트 이름 통일.
