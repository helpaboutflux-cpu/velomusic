# VeloMusic v2.15.33 (versionCode 88)

2027-01-01. 민중님이 v2.15.32의 닫힘·펼침 영상(`work/_vid_5680/sheet.jpg`)을 보내며 —
**"도대체 왜 고치지 못하는걸까 MOCHY MUSIC코드를 그래도 사용해봐"** — 라고 직접 지시한 버전입니다.
그동안의 카드/캐리어/키 덧대기를 버리고, **Mochy-Music 원본의 단일 `BottomSheet` 시트 구조를
VeloMusic에 그대로 옮겨 심었습니다.**

## 1. 하나의 BottomSheet 컨테이너 (`MochySheet.kt` · `PlayerScreen.kt`)

`work/mochy-ref`(`realidkroo/Mochy-Music`)의 실제 코드를 직접 읽고 값·수식·제스처를 그대로 씁니다.

| Mochy 원본 | 가져온 것 (값·수식) | VeloMusic v2.15.33 |
|---|---|---|
| `ui/component/BottomSheet.kt` L95-98 | `PlayerSheetAnimationSpec = spring(dampingRatio = 0.96f, stiffness = 80f)` | `MochySheet.SPRING_DAMPING/STIFFNESS`, `springSpec()` (설정 배속은 stiffness×pace²) |
| BottomSheet.kt L100-124 | `SheetSwipeCommit 8dp`, `SheetCloseFlick 900dp/s`, `SheetCloseFlickTravel 12dp`, `SheetReleaseSpeed 300dp/s`, `SheetCloseTravel 36dp`, `SheetOpenTravel 36dp`, `SettleOmega 8.94`, `MaxSettleOmega 42` | `MochySheet` 상수 + `closesOnRelease/opensOnRelease/releaseOmega` |
| BottomSheet.kt L388-392 | pill 클립: `left/right/corner = lerp(pill, 0, p)`, `visibleHeight = lerp(pillHeight, expandedBound, p)` | `clipLeft/clipRight/clipCorner/clipHeight` — 결과는 pill→전체 화면의 단순 lerp와 0px 동일 |
| BottomSheet.kt L155-157 | `translationY = expandedBound - value` | `MochySheet.translationY(p, pillTopPx) = pillTopPx * (1 - p)` |
| BottomSheet.kt L666-675 | 배경 `scale = 1.10 - 0.10 * p` | `backdropScale()` — 앨범 블러 필드 |
| BottomSheet.kt L716-721 | 확장 콘텐츠 `alpha = ((p - 0.25) / 0.60).coerceIn(0, 1)` | `contentAlpha()` |
| BottomSheet.kt L737-744 | 접힌 콘텐츠 `alpha = (1 - p / 0.3).coerceIn(0, 1)` | `collapsedAlpha()` — 실제 미니 플레이어 바(`PhoneMiniBar`) |
| BottomSheet.kt L937-966 | `hold()/dragHeld()/release()`: 손가락 1:1, 놓을 때 `omega = max(8.94, toward/distance) ≤ 42`, 임계감쇠 스프링 | `dragProgress()`, `releaseOmega()`, `MochyBottomSheet` 제스처 |
| BottomSheet.kt L540-708 | `detectSheetDrag`(슬롭 8dp, 가로 스와이프 `shouldChangeSong`: 50px+2px/ms 또는 폭 1/3) | `MochyBottomSheet` 드래그·가로 스킵 |
| `ui/player/MorphingCover.kt` L1762-1763, L1834-1914 | `SheetBackdrop`: `FastOutSlowIn((p / 0.18).coerceIn(0,1))` 뒤 불투명 | `backdropAlpha()` — 닫힘 끝의 회색 잔류 0% |
| MorphingCover.kt L1756-1757, L1766-1831 | `SheetPillGlass`: 0.19 아래 마운트·0.21 위 언마운트, 클립 모양으로 늘어난 막대 유리 | `MochyPillGlass()` (`GlassBarStyle` 36dp/0.8dp/0.14 그대로) |
| MorphingCover.kt L264-306 | `coverGrowth/coverTravel/artRect`: 가장자리 스타일은 p, 박스형(클래식·바이닐)은 `LateGrowFrom = 0.7` 늦은 성장 + `1-(1-p)²` 이동 | `MochySheet.artRect()` · `PhoneCoverLayer` — 커버 하나가 처음부터 끝까지 |
| MorphingCover.kt L253, L943-945 | 코너 `lerp(ThumbnailCornerRadius, expanded, coverGrowth)` | `artCornerDp()` |
| `ui/player/MorphingSongInfo.kt` | `sheetFade(p) = ((p-0.25)/0.60)` | (같은 창) |

- **`collapsedContent` = 실제 미니 플레이어 바**(`PhoneMiniBar` — 실제 `MiniPlayerRow`, 커버 자리는 모핑 커버가 그림)가 시트 컨테이너 안에 살고 `1 - p/0.3`으로 사라집니다. 도크(App.kt)에는 바를 그리지 않고 **자리(64dp)만 재서** 시트 클립의 p=0 위치를 알려줍니다 — 복사본·교차 페이드 없음.
- **`expandedContent` = 실제 플레이어 페이지**(`PhonePlayer`)가 시트의 `content` 슬롯에서 `((p-0.25)/0.60)`으로 나타납니다(기존 0.55~0.90 창 제거).
- **위에 얹던 덧대기 삭제**: `MorphingMiniRow`(캐리어 제목), `MorphingBarKeys`(카드 발 키), `FlyingWords`, `FlyingKeys`, `FlyingCover`, `morphPlace` 전부 제거. 커버는 `MochySheet.artRect`로 움직이는 **단 하나**.
- **제스처**: 접힌 시트 탭 = 열기, 위로 끌면 시트가 손가락 1:1로 따라 열림(36dp/300dp·s 규칙), 아래로 끌면 접힘, 가로 스와이프 = 이전/다음 곡. 열린 페이지의 커버를 아래로 끄는 접기도 같은 progress(`dragProgress`)를 씁니다.
- 태블릿은 도크의 지금 듣는 바와 기존 오버레이(`LegacyTabletOverlay`)를 그대로 씁니다.

## 2. 상단 스크림 — 단일 progress로 처음부터 끝까지

- 4B 상단 스크림을 **시트의 한 층**(`PhoneCoverLayer`, 커버·페이지 위)으로 옮겨 `WaterFlow.topScrimAlpha(p) = smoothstep(0.05, 0.98, p)` 하나만 씁니다. 페이지 헤더(`Player4BHeader`)의 두 번째 스크림은 제거 — 비행 중 이중 어두움도, 착지 프레임의 층 교체도 없습니다. 페이지가 열릴 때(`header → 1`)는 함께 사라집니다.

## 3. 아티스트 페이지 — 0ms에 먼저 열고 로딩은 뒤에서

> "아티스트 페이지가 느리게 뜨는게 로딩이 다 끝나야 뜨는거같아 그냥 뜨고 뜬 뒤에 로딩이 돼도 괜찮을거같아"

- `MainViewModel.loadArtist`: 모르는 아티스트라도 **항상 호출 스레드에서 즉시 `UiState.Ready`**를 발행(이름 + 아는 초상화 + 기기 곡). `UiState.Loading`으로 빈 화면을 잡던 분기 제거. `artistLoading` 플래그 추가(끝나면 해제), 진입로의 사전 `loadArtist` 뒤 화면의 `LaunchedEffect`가 같은 로드를 취소·재시작하지 않도록 가드.
- `ArtistScreen`: 전 화면 스피너(`LoadingBox`) 제거. 페이지(히어로·이름·아는 그림·기기 곡)는 첫 프레임부터 그리고, 아직 비어 있으면 목록 아래에 작은 스켈레톤(`ArtistLoadingHint`, "불러오는 중" + 3줄)만 보여 줍니다.
- v2.15.32 유지: `openArtist` 사전 로드, `ArtistPhotos` 채널 초상화 우선, 다크 표면 muted 톤(0.80/0.64/0.26), `PageBottomScrim`, 상태바 띠 종이색.

## 4. 유지

- 클래식 중복 가사 필·4B/클래식/바이닐 3스타일, `GlassBarStyle` 블러 강도 통일, 백업/복구 JSON, 재생 파이프라인(1.0x 정속), VeloMusic 서명 키.

## 5. 테스트

`V21533Test` 신규: 버전 핀 2.15.33/88, Mochy 상수 원문 값, 시트 클립 = pill→화면 lerp(0px)·p=0에서 바와 0px, p=0 회색 잔류 0%·점프 0건(0.001 스텝 단조·미분 연속), collapsed/expanded 전환 연속(빈 프레임 없음), `artRect`(4B 직선 대각선·박스형 늦은 성장·코너), 드래그/릴리스 규칙·오메가, 배선(단일 시트·실제 바 접힘 콘텐츠·옛 덧대기 부재·단일 스크림·도크 자리 측정), 아티스트 0ms 진입·v2.15.32 회귀.
