# VeloMusic v2.15.22 (versionCode 77)

2026-12-31. 실기기 요청 5건 + 모션 보정 2건을 한 빌드에 반영.

## 1. 플레이어를 길게 눌러 3종 디자인 전환 (`PlayerStyles.kt`, `PlayerStyleUi.kt`, `PlayerScreen.kt`, `SettingsStore.kt`)
- 커버(작품/배경)를 **길게 누르면**(햅틱) 팝업 다이얼로그 없이 플레이어 안에서 **플레이어 스타일 시트**가 스프링으로 올라옵니다. 미리보기 카드 3장 중 하나를 탭하면 즉시 전환 + `SharedPreferences` `playerStyle` 키로 영구 저장. 배경 스크림 탭·뒤로가기·선택 시 닫힘.
- 설정 › 화면·모션 › **플레이어 스타일**에도 같은 3장 카드를 추가.
- 3종:
  - **풀블리드(기본)** — v2.15.21의 4B edge-to-edge 풀블리드 커버 + 앨범색 필드 + 단어별 가사 미리보기.
  - **클래식** — v2.15.17 플레이어 복원: 상단 드래그 핸들, 여백 있는 큰 정사각 커버(그림자·일시정지 6% 수축), 제목 행(품질 배지 · ♥ 48dp · 노래 정보 · 닫기 라운드 글래스 키 3개), 남은 시간(`-2:13`) 시크 라인, 56/78/56dp 클래식 버튼 배치, 하단 가사 힌트 필.
  - **바이닐** — 블랙 LP 레코드판(동심원 그루브 16겹 + 고정 광택 웨지), 중앙 앨범 아트 라벨, **재생 중 노래 위치에 맞춰 천천히 회전(16초/1회전, 일시정지 시 정지 — 추가 시계 없음, `graphicsLayer` 안에서 재생 시계만 읽음)**, 노래 진행에 따라 안쪽으로 들어가는 깔끔한 토ーン암, 앨범색 필드, 4B 하단 컨트롤 + 가사 미리보기.
- 3종 모두 공통 보장 유지: 앨범 커버 대표색 기반 라이트/다크 `PlayerField`, 좋아요 48dp 터치 + `hiddenLikeTimes` LWW, 단어별 가사 미리보기(`DrawerWordLine`), 위로 쓸어올려 가사·대기열, 가사 페이지 상단 14dp/72dp 여백, 가사 크레딧 필터, 4탭 플로팅 바 + 22dp 인디케이터(5dp 아래).
- 플라잉 커버가 스타일별 착지 지점(풀블리드 히어로 / 클래식 정사각 / 바이닐 라벨 — 레코드가 `onGloballyPositioned`로 보고)에 정확히 내려앉도록 `FlyingCover` 확장.

## 2. 하단 2줄 가사 미리보기 — 롤링 승격 전환 (`LyricRollSpec`, `Player4BLyricPreview`)
- 두 줄 크로스페이드를 **하나의 고정 높이(38dp) 클립 창 안 3행 롤**로 교체: `activeIndex`가 넘어가면
  - 이전 가사는 위로 20dp 밀리며 페이드아웃,
  - 기다리던 아랫줄이 **같은 인덱스(`key`) 노드로** 윗줄 자리까지 20dp 상승 + `scale 0.833→1.0` + `alpha 0.50→1.0` 승격,
  - 새 다음 줄이 아래에서 16dp 올라와 `alpha 0→0.50`.
- 이징 `CubicBezierEasing(0.22, 1, 0.36, 1)` · 460ms. 진행률은 각 행의 `graphicsLayer` 안에서만 읽어 프레임당 리컴포지션 0. 도착 즉시 단어별 `DrawerWordLine` 스윕 그대로 동작. 풀블리드·바이닐 공용.

## 3. 하단 플로팅 바 더블 탭 → 전체 메뉴 패널 (`App.kt` `FloatingNavBar`·`NavMenuPanel`)
- 캡슐 바를 **280ms 안에 두 번 탭**하면 열림/닫힘 토글. 더블 탭은 Initial 패스에서 소비 없이 관찰만 해 **단일 탭 전환은 지연 0** 그대로, 22dp 인디케이터·스크림·검색 원형 키 유지.
- 하단 바 바로 위에서 스프링(`dampingRatio 0.86 / stiffness 380`) + `slideInVertically`로 펼쳐지는 **프로스티드 글래스(`navGlass`) 패널**(팝업/다이얼로그 아님, 28dp 라운드, 48dp 이상 터치 셀):
  - 화면: `홈` · `탐색` · `보관함` · `유튜브` · `나`
  - 바로가기(실제 Route만): `좋아요`(SavedList liked) · `재생목록`(Playlists) · `기록`(SavedList history) · `통계`(Stats) · `Moment`(MomentHome) · `백업 · 복구`(BackupRestore) · `저장 공간`(Storage) · `로컬 파일`(LocalFiles) · `설정`(Settings)
- 배경 스크림 탭, 항목 탭, 시스템 뒤로가기, 바 다시 더블 탭 모두 부드럽게 닫힘. 라이트/다크 대비 유지.

## 4. 플레이어 닫힘 → 미니 플레이어 '탁' 스냅 · 블러 '팍' 수정 (`WaterFlow.kt`, `PlayerScreen.kt`, `App.kt`, `Components.kt`)
- 원인: 닫힘 끝에서 오버레이 카드의 불투명 표면(`miniSurfaceAlpha`가 0.02 아래에서 다시 1)과 플랫 글래스가 미니 플레이어를 덮은 채 **오버레이가 한 프레임에 제거**되어, 실시간 유리 블러와 커버가 동시에 스냅. 플라잉 커버도 타일과 교대 없이 사라졌음.
- 수정: 마지막 구간(flow `0..0.22`)을 **오버레이 카드 ↔ 실제 미니 플레이어 크로스페이드**로 통일(`WaterFlow.playerHandover` / `miniBarHandover`, `CubicBezierEasing(0.22, 1, 0.36, 1)`). 카드의 표면·글래스·배경·페이지·바 행 알파에 `playerHandover`를 곱하고, 실제 미니 플레이어 래퍼 알파 = `miniBarHandover`(graphicsLayer alpha만 사용, RenderEffect 재생성 없음).
- 커버는 `0..0.05` 구간에서 플라잉 커버(`flyingCoverHandover`)와 미니 타일(`miniTileHandover`)이 정확히 상보 크로스페이드. 열림 방향도 동일해 공백/스냅 없음.

## 5. 아티스트 페이지 — 프로필 색 기반 동적 배경 · 보라 제거 · 하트 통일 (`ArtistAccent.kt`, `ArtistScreen.kt`)
- 히어로 사진이 실제로 로드된 비트맵(Coil `AsyncImage onSuccess`, 96px로 축소)에서 `CoverSeed.pick`으로 대표색 추출. **로드된 URL이 바뀔 때마다 재추출**(썸네일 → 실제 프로필 사진 교체 시 실시간 전환), `animateColorAsState` 560ms `CubicBezierEasing(0.22,1,0.36,1)`.
- `paper` = `PlayerField.field`(라이트 밝은 틴트 L0.87 / 다크 깊은 톤 L0.17), `accent` = 같은 색상의 깊은 톤(라이트 L0.30) / 밝은 톤(다크 L0.80), `onAccent` 대비 ≥ 9:1, 종이 대비 ≥ 7:1. 색이 없으면 중립 종이/잉크(보라 없음).
- 아티스트 페이지의 `#7C3AED` 보라 포인트 전부 제거: 재생 필 버튼·공식 배지·팔로우 하트·재생 중 웨이브·현재 곡 제목 → `accent`/`onAccent`.
- 팔로우 하트: 찌그러지던 모션 하트 대신 **플레이어와 동일한 `VeloIcons.Heart/HeartOutline` 벡터를 1:1 `Modifier.size(21.dp)`**로, 탭 시 0.78→1 스프링 바운스. 터치 48dp.

## 검증
- 신규 `V21522Test`: 버전 핀, `PlayerStyle` 3종·기본값·저장 키 `playerStyle`, `PlayerStyleSheetPanel`/`PlayerStyleSection`/`PlayerStylePreview` 소스, 길게 누르기(`rememberStyleLongPress`, `detectTapGestures(onLongPress`)·3종 페이지 카피, 클래식 지오메트리(36dp·`CLASSIC_COVER_TOP_DP`), `VinylSpec` 회전/그루브/바늘 진행 계산, `LyricRollSpec` 롤 보간(0→1 연속성·스케일 0.833→1·알파 0.50→1·상승/하강량), `Player4BLyricPreview` 롤 소스(고정 높이 클립·`key(shown)`·`graphicsLayer` 안 `roll.value`·`LaunchedEffect(shown)`), 플로팅 바 더블 탭(`NavSpec.DOUBLE_TAP_MS`, `PointerEventPass.Initial`, 비소비), `NavMenuPanel` 실제 Route 9종·5탭, `WaterFlow.playerHandover/miniBarHandover/flyingCoverHandover/miniTileHandover` 상보·연속성, `ArtistField` 종이/포인트/대비(≥4.5:1)·보라 미사용, 아티스트 페이지 소스(`onSuccess`, `rememberArtistField`, `ArtistFollowHeart(following = following, accent = accent)`, `Modifier.size(21.dp)` 하트, `VeloViolet` 미사용).
- 기존 테스트 버전 핀 2.15.22/77 갱신, `V21520Test` 프리뷰-롤 단언 갱신, `V21518Test` 플라잉 커버 알파·`V21516Test` 아티스트 포인트 단언 갱신.
- `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, `V21522Test`·`V21521Test`·`V21520Test`·`V21519Test` 통과.
