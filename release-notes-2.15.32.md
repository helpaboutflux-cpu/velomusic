# VeloMusic v2.15.32 (versionCode 87)

2027-01-01. v2.15.31 실기기 영상(`attachments/2027-01-01/5675-...mp4` → `work/_vid_5675`)에서 남은 마감 세 가지를 고쳤습니다 — **"일단 아티스트 페이지를 들어갈때 1초정도 딜레이가 있어"**, **"플레이어를 닫을때 … 애니메이션이 끝나도 탁 한번 끊기면서 끝나잖아 그냥 처음부터 끝까지 완벽하게 접힌 플레이어에 정확히 맞게 해야돼"**, **"플레이어를 펼칠때 위쪽에 흐림 효과가 아직도 부드럽게 나타나지가 않아"**.

## 1. 아티스트 페이지 즉시 진입 (`MainViewModel.kt` · `ArtistScreen.kt` · `App.kt` · `ArtistAccent.kt`)

**원인** — 영상 22.5→24.7s:
- 아티스트를 탭하면 `openArtist`가 `Route.Artist(name)`만 바꿨고 `loadArtist`는 아티스트 화면의 `LaunchedEffect`에서야 시작했습니다. 게다가 `loadArtist`는 기기 곡 목록(`fromLibrary`)조차 `viewModelScope.launch` 안에서야 `UiState.Ready`로 올렸고, 그 첫 페이지는 `avatar = null`이었습니다. 그래서 히어로(400dp)는 0.6초 가까이 **그림 없는 흰 종이**로 남아 있었고(22.6~23.2s), YouTube Music 답이 와서 사진이 뜬 뒤에도 배경색은 흰색에서 사진 색까지 560ms를 굴러갔습니다(전체 완성 ~1.2s).
- 히어로 그림은 `page?.banner ?: page?.avatar`였는데, 채널 초상화(`ArtistPhotos`, 홈 "자주 듣는 아티스트"가 이미 그린 바로 그 그림, 디스크에 저장됨)는 무시했습니다. 게다가 1차 발행은 YouTube Music 아바타(후드 사진), 1.4초 뒤 2차 발행은 `banner = channelHit.thumbnail`(W 로고)로 그림이 **한 번 더 바뀌며** 색이 또 560ms 애니메이션됐습니다(24.5s).
- 색 추출(`ArtistSeed.sampleFromDrawable`)은 `onSuccess`에서 **메인 스레드에서 동기 실행**됐고, 페이지 표면 보간은 560ms였습니다.

**수정**:
- `openArtist` 헬퍼(`App.kt`): 아티스트 페이지로 가는 모든 진입로(홈·검색·보관함·플레이어·아티스트 화면 내부)가 `detail`을 바꾸기 **전에** `vm.loadArtist(name)`을 호출합니다.
- `loadArtist`: 네트워크 코루틴을 띄우기 **전에 호출 스레드에서 동기로** 첫 페이지를 발행합니다 — 기기 보관곡 + 이미 아는 채널 초상화(`ArtistPhotos.get(key)`). 그래서 화면 첫 프레임에 이름·그림·곡이 이미 있습니다.
- `ArtistScreen`: 이전 아티스트의 `UiState.Ready`는 이름이 일치할 때만 사용합니다(오진입 방지). 히어로 그림은 `banner → ArtistPhotos의 채널 초상화 → avatar` 순서라, 방금 탭한 카드와 같은 얼굴이 첫 프레임부터 뜨고 뒤늦게 다른 얼굴로 바뀌지 않습니다.
- 색 추출은 `Dispatchers.Default`(폴백 로더는 `IO`)에서 비동기로 돌리고, 표면 보간은 **280ms**(`rememberArtistSurface`). `ArtistSurfaceCache`에 있는 URL은 첫 프레임부터 실제 색으로 시작합니다.
- **어두운 표면 대비**: `ArtistField.surface`가 어두운 종이에서만 muted 톤을 올립니다(`muted 0.64→0.80`, `muted2 0.44→0.64`, `line 0.14→0.26`). Alan Walker의 검정/갈색 종이에서 구독자 줄, `셔플` 외곽선 필(테두리·비활성 글자), `모든 노래` 칩, `전체보기`, 하트 테두리가 4.5:1 이상으로 읽힙니다.
- **하단 흰색 끊김**: 플로팅 도크 뒤의 `BottomNavScrim`이 앱 캔버스(`Velo.Bg`, 흰색)로 페이드되어, 어두운 아티스트 페이지가 미니 플레이어 뒤에서 **흰색으로 끊겼습니다**(영상 26.5~27.5s). 이제 아티스트 페이지가 `PageBottomScrim.show(owner, paper)`로 자기 종이색을 알려 스크림이 그 색으로 이어지고, 상태바 띠도 같은 종이로 칠합니다.

## 2. 닫힘 끝의 "탁" 제거 — 접힌 플레이어에 처음부터 끝까지 (`WaterFlow.kt` · `PlayerScreen.kt`)

**원인** — 영상 0.67→1.23s를 30fps로 분해:
- v2.15.30에서 이동하던 캐리어 키를 지워, 닫힘의 **p 0.55→0.005 구간(닫힘의 약 78%)에 컨트롤 키가 아예 없었습니다**. 페이지의 트랜스포트 키는 `pageLayerAlpha`(0.55→0.90)와 함께 사라지고, 실제 미니 바의 재생/다음 키는 `miniBarHandover = 1 - cardAlpha(p)`라 **p < 0.005(마지막 2~3프레임)**에서야 들어옵니다. 영상에서 1.200s까지 키가 없다가 1.233s에 `❚❚`·`⏭`가 **툭 튀어나옵니다** — 이것이 "탁".
- 카드가 바에 닿는 마지막 순간의 **표면 차이**: 오버레이 카드에는 바의 유리 테두리(rim)가 없었고, 앨범 워시(`backdropAlpha`)가 p≈0.05까지 ~30% 남아 카드가 회색이었다가 마지막 두 프레임에 흰색으로 바뀌었습니다(1.033s 회색 → 1.067s 흰색).

**수정**:
- `WaterFlow.barKeyRect` + `barKeyAlpha`: 접힌 미니 바의 두 키(IconAction 40dp 박스, 재생 중심 카드 오른쪽에서 72dp·다음 32dp, 카드 아래에서 32dp = 바 중심선)를 카드 좌표 안에 그대로 정의합니다. p=0이면 카드가 곧 바라서 **0px**.
- `PlayerScreen.MorphingBarKeys`: 그 두 키(24dp/22dp `VeloIcons.Pause·Play`·`Next`, `Velo.Text`)를 이동 내내 오버레이 카드 위에 그립니다. 불투명도는 `cardAlpha × (1 - pageLayerAlpha)` — 페이지 키가 나가는 만큼 정확히 보완되어 **끊기는 구간이 없고**, 마지막에는 실제 바의 키가 같은 픽셀에서 `miniBarHandover`로 교차합니다. 되돌리기·열기 모두 같은 페어.
- 카드 `drawWithContent`에 바와 같은 헤어라인 rim(`GlassBarStyle` 0.8dp·0.14, p<0.12에서만)을 그려 마지막 프레임의 카드가 바와 같은 테두리를 가집니다.
- `backdropAlpha = rise × smoothstep(0.04, 0.18, p)`: 앨범 워시가 바에 닿기 전에 완전히 걷혀, 마지막 프레임의 카드는 이미 바의 흰 프로스트입니다.

## 3. 펼칠 때 상단 스크림이 전 구간에서 부드럽게 (`WaterFlow.kt` · `PlayerScreen.kt`)

**원인**:
- `topScrimAlpha = smoothstep(0.55, 1.00, p)`인데 열림 곡선 `cubic-bezier(0.22,1,0.36,1)`은 x=0.15에서 이미 p=0.554, x=0.40에서 p=0.917입니다. 즉 p 0.55→1 구간이 열림 420ms 중 **약 63~170ms**에 몰려 있어 어두운 띠가 100ms 남짓에 확 올라왔습니다. 거기에 `Player4BHeader`의 스크림이 페이지 레이어(`pageLayerAlpha = smoothstep(0.55, 0.90, p)`) 안에 있어 이중으로 후반에 몰렸습니다.
- Z-order 팝: 스크림은 페이지 레이어(플라잉 커버 **아래**)에 있는데, 커버는 p=0.999(`LANDED`)에서야 사라지고 그 순간 페이지 히어로가 켜집니다. 밝은 커버에서는 비행 중 보이지 않던 검은 띠가 **착지 프레임에 히어로 위로 통째로 나타났습니다**.

**수정**:
- `TOP_SCRIM_START = 0.05f`, `TOP_SCRIM_END = 0.98f` — `topScrimAlpha = smoothstep(0.05, 0.98, p)`로 **p 0→1 전 구간**에 걸쳐 완만하게 올라갑니다.
- `FlyingCover`(4B)가 비행 내내 같은 그라데이션(`PlayerFullBleed.topScrimStops()` 156dp, 6스톱)을 자기 위에 얹고 `topScrimAlpha(flow)`로 페이드합니다. 이제 어두운 상단은 밝은 커버 위에서 열림 초반부터 함께 자라고, 착지 프레임에는 페이지 레이어의 같은 스크림이 **같은 픽셀**에서 이어받아 화면에 아무 변화가 없습니다.

## 테스트
- 신규 `V21532Test`: 아티스트 동기 시드·알려진 얼굴 우선·오진입 가드·`Dispatchers.Default` 샘플링·280ms 보간·어두운 표면 muted 대비 ≥4.5:1·`PageBottomScrim`·닫힘 키 0px(재생 72dp/다음 32dp/아래 32dp)·`barKeyAlpha` 연속성(페이지 키와 겹침 0·p=0에서 1)·rim·워시 종료·상단 스크림 전 구간 단조/완만 + FlyingCover 스크림 소스·버전 핀 `2.15.32 / 87`.
