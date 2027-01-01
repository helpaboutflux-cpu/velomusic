# VeloMusic v2.15.31 (versionCode 86)

2027-01-01. v2.15.30 실기기 피드백 두 가지를 다듬었습니다 — **"열때는 괜찮은거 같은데 닫을때 접힌 플레이어의 요소 위치보다 더 가 안맞고 마지막에 페이드로 바껴"**, **"색을 못불러올때거 있어"**(아일릿 아티스트 페이지 캡처 `attachments/2027-01-01/6366-863502ae790d46b8a56b0da436d5b3ee.jpg`).

## 1. 닫힘 곡선 (`WaterFlow.kt` · `PlayerScreen.kt` · `Components.kt`)
- **원인**: 닫힘은 열림과 같은 `cubic-bezier(0.22, 1, 0.36, 1)`을 `1 - E(x)`로 돌렸습니다. 이 곡선은 앞 160ms 만에 `p`를 0.04 아래로 떨어뜨려(0.2에서 0.326, 0.4에서 0.083) 남은 60%의 시간을 카드가 거의 다 접힌 채 `cardAlpha` 페이드 구간에 갇혀 보내는 — "마지막에 유령처럼 페이드로 바뀌는" — 원인이었습니다.
- **닫힘 전용 곡선 `CLOSE_FLOW_EASE = cubic-bezier(0.25, 0.55, 0.40, 1)`** 추가. `closeProgress(x) = 1 - C(x)` 샘플: `t=0 → 1`, `0.2 → 0.566`, `0.4 → 0.256`, `0.6 → 0.092`, `0.8 → 0.019`, `0.95 → 0.0011`, `1.0 → 0`. 40% 시점에도 `p`가 0.256 남아 카드가 물리적으로 계속 내려오고, 마지막 10%는 0.0045만 움직이며, `p < 0.005` 구간은 전체의 10.6%(약 44ms)로 줄었습니다(이전 32%). 열림은 기존 `PLAYER_FLOW_EASE` 그대로.
- **`CARD_HANDOVER_FLOW = 0.04 → 0.005`**: 실제 미니 바와의 교차 페이드를 끝 프레임 한 번(약 1프레임)으로 줄여 긴 페이드 잔상을 제거했습니다. 드래그로 닫을 때(`MiniPlayer` 세로 드래그, `PlayerOverlay` 닫힘)도 같은 닫힘 곡선을 씁니다.

## 2. 접힌 미니 바 실측 좌표 (`PlayerScreen.kt` · `Components.kt` · `WaterFlow.kt`)
- **제목·아티스트 `Column` 실측**: `WaterFlow.miniTextRect` 어림 계산 대신 실제 `MiniPlayerRow`의 제목/아티스트 `Column`에 `onGloballyPositioned { boundsInRoot() }`를 달아 `FlowBounds.miniText`로 저장합니다. `restingDockRect`와 같은 정지 게이트(도크가 슬라이드 중일 때 측정값 무시)를 적용하고, `MorphingMiniRow`의 `p = 0` 좌표로 1:1 사용합니다(어림값은 콜드 스타트 전에만 폴백). 실측 제목 블록 기준 `p = 0` 오차 1px 미만.
- **폰/태블릿 `FlowBounds` 분리**: `FlowBounds`가 폰 바(44dp 타일)와 태블릿 바(86dp·58dp 커버)의 `card`/`cover`/`text` 슬롯을 따로 보관합니다. `App.kt`가 `FlowBounds.tabletLayout = tablet`으로 현재 레이아웃을 알리고, `miniCard`/`miniCover`/`miniText` 읽기·쓰기는 현재 레이아웃의 슬롯만 다룹니다 — 창 크기를 바꿔도 서로의 측정값을 덮어쓰지 않습니다.
- **하나의 진행도 `p`**: `coverFlightRect`에서 `coverProgress`(항등 함수) 경유를 제거하고 `clamp01(p)`를 직접 사용해 카드(`lerpRect`)·커버(`coverFlightRect`)·제목(`carrierTitleRect`)이 모두 같은 `p`로 1:1 연속 보간됩니다.

## 3. 아티스트 색·상단 앱바 (`ArtistAccent.kt` · `ArtistScreen.kt`)
- **흰색 폴백의 근본 원인**: 히어로 `AsyncImage`는 `crossfade(140)`로 로드되는데, Coil은 `onSuccess`에 `CrossfadeDrawable`(TransitionDrawable — [투명 색 레이어, 사진 레이어])을 넘기고 그 시점 사진 레이어는 아직 alpha 0입니다. `drawable.toBitmap()`으로 그린 비트맵이 전부 투명이라 seed·하단 엣지가 모두 null → 흰 종이 폴백 + 중립 잉크가 됐고, URL을 처리 완료로 표시해 다시 시도하지도 않았습니다. 메모리 캐시 히트(재진입)에서는 plain `BitmapDrawable`이라 정상이었기 때문에 "가끔" 색을 못 불러온 것입니다.
- **수정**: `ArtistSeed.bitmapOf(drawable)`가 `TransitionDrawable`/`LayerDrawable`/`DrawableWrapper`를 실제 사진 레이어까지 풀어 소프트웨어 비트맵을 얻습니다(`allowHardware(false)` 유지). 한 번의 안전한 패스로 **seed·하단 18% 엣지(`bottomColor`)·상단 18%(`topColor`)**를 뽑는 `sampleFromBitmap/sampleFromDrawable`을 추가했습니다. 드로어블을 읽지 못하면 `imageLoader.execute(request)`(crossfade 없는 software 요청)로 한 번 더 추출하는 폴백이 있습니다.
- **`ArtistSurfaceCache`**: URL별 샘플을 세션 메모리에 LRU(64개)로 기억해 재진입 시 첫 프레임부터 실제 색이 적용됩니다(흰 종이 깜빡임 제거).
- **상단 앱바 자동 명도**: `ArtistField.barInk(top, fallback)` — 상단 이미지가 어두우면(아일릿) `←`·`아티스트`·🔍·⋮가 **흰색 `#F5F5F7`**, 밝으면(태연) **검정 `#111116`**. 베일도 잉크에 반대로(검은 상단 → 옅은 검정, 밝은 상단 → 옅은 흰색). 스크롤해 `compact` 종이 헤더가 되면 표면 잉크(`pageInk`)로 부드럽게 전환됩니다.

## 유지되는 이전 수정
- `restingDockRect`/`restingCoverRect` 게이트, 한 방향 대각선 커버 비행, 420ms `PLAYER_FLOW_EASE`(열림), `pageLayerAlpha`(0.55→0.90), `carrierTitleRect` 0px 겹침 보장, `flightFrostAlpha`(0.187/0.299), `fieldBackdropAlpha`(0.55→0.94), 4B 상단 스크림 6스톱(156dp), 가사 핑크 하트·리플 제거, 아티스트 히어로 y=0 풀블리드·하단 엣지 색·명도별 본문 잉크.
