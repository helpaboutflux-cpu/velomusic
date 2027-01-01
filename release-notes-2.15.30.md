# VeloMusic v2.15.30 (versionCode 85)

2027-01-01. v2.15.29 실기기 영상(`attachments/2027-01-01/6350-f882ca7d607f430eb5cd7b068bd8865d.mp4` → `work/_vid_6350` · `work/vm21530_frames`)과 추가 캡처 2장에서 사용자가 짚은 네 가지를 다듬었습니다 — **"애니메이션에서 일단 컨트롤 버튼은 굳이 움직이지 않아도 돼 애니메이션 닫을때를 한번 봐바 위치가 중구난방이야"**, **"단순화를 하는게 문제가 아니라 접혔을때 가 위치까지 애니메이션이 가게하면 안되는건가"**, **"여기 어두운 부분 부드럽게 나타나게 해줘"**, **"아티스트 저 이미지가 맨 위부터 제목 정도까지 이미지로 채우고 그 이미지의 밑에 쪽 색상을 아래로 이어서 채워줘"**.

## 1. 접힘: 컨트롤 버튼은 제자리에서 페이드만, 카드·커버는 실제 접힌 미니 바 좌표까지 1:1 (`WaterFlow.kt` · `PlayerScreen.kt` · `App.kt`)
- **원인**: v2.15.29의 캐리어가 제목·아티스트뿐 아니라 재생·다음 키까지 카드 발끝 → 페이지 앵커로 날아다녔고(`carrierKeyRect`), 그 사이 페이지 자신의 키는 `pageTitleReveal` 게이트로 먼저 사라졌습니다. 그래서 닫힘 중간 프레임(`work/_vid_6350` f_01·0020~0024)에서 키는 카드 오른쪽 아래, 제목은 커버 아래, 페이지 잔상은 제자리에 흩어져 있었습니다. 또 도크가 닫힘 중에도 아래에서 위로 슬라이드(`dockExit`)해 실제 미니 바가 안착 좌표에 없었습니다.
- **컨트롤 버튼 이동 제거**: 캐리어는 이제 **제목·아티스트(단어)만** 운반합니다(`MorphingMiniRow`). 재생·다음 키는
  - 풀 플레이어 쪽: `PlayerTransport` / `ClassicTransport`의 다섯 키가 모두 제자리에 있고 페이지 레이어 페이드(`pageLayerAlpha`, 0.55→0.90)로 함께 사라집니다(조기 게이트 `pageKeyOwn` 제거).
  - 미니 바 쪽: 실제 `MiniPlayer`의 버튼이 제자리에서 `miniBarHandover = 1 − cardAlpha`(p < 0.04)로만 나타납니다. 두 구간이 겹치지 않아 같은 순간 두 곳에 키가 그려지지 않습니다.
- **정확 착지**: 카드는 실제 측정된 `restingDockRect`(미니 바 전체 `left/top/width/height`, `containerRadiusDp(0)=24dp`)와 화면 사이의 단일 연속 `lerp`(`WaterFlow.foldCardRect` = `lerpRect(cardFrom, screen, p)`, `FlowBounds.miniCard`는 정지 중 측정만 기록), 커버는 실제 `restingCoverRect`(정지 중 측정한 44dp 썸네일 정사각형)에서 각 룩의 착지 사각형까지의 연속 `lerp`(`coverFlightRect`)입니다. `p = 0.00`에서 카드·커버 네 변 모두 실제 바·썸네일과 **0.01px 미만** 차이입니다.
- **닫힘 좌표계 오염 제거**: 도크의 `translationY` 슬라이드는 **열 때만** 적용합니다(`val exit = if (playerOpen) WaterFlow.dockExit(playerExpand.value) else 0f`). 닫힘 중에는 실제 미니 바가 제자리(안착 좌표)에 있고 카드가 그 위로 정확히 내려와 마지막 0.04에서 같은 픽셀끼리 교차 페이드됩니다. `MiniPlayer` 안쪽의 `translationX`는 스와이프가 없으면 0입니다.
- **커버 비율**: 커버는 작은 정사각형(1:1)에서 착지 사각형 비율까지 단조롭게만 변해, 착지 사각형보다 더 길쭉한 중간 프레임이 생기지 않습니다(V21530Test 단언).

## 2. 4B 상단 스크림: 경계선 없는 다단계 감쇠 (`PlayerFullBleed.kt` · `PlayerScreen.kt`)
- 사용자 캡처(`attachments/2027-01-01/6354`): 헤더 높이만큼(상태바+52dp)이던 3스톱 스크림의 아래 경계가 밝은 민트 커버 위에 가로선으로 끊겼습니다.
- 스크림 높이를 **156dp**로 키우고(`TOP_SCRIM_HEIGHT_DP`) 알파 스톱을 `0.00→0.46 · 0.25→0.28 · 0.50→0.14 · 0.75→0.04 · 0.90→0.01 · 1.00→0.00`의 **이차 감쇠**로 바꿔 어떤 프레임에도 가로 경계가 보이지 않습니다. 흰 `VeloMusic`·`∨`·`⋮` 가독성은 그대로(상단 0.46).
- 열고 닫을 때 `WaterFlow.topScrimAlpha = smoothstep(0.55, 1.00, p)` 곡선 유지.

## 3. 가사 화면 다듬기 2건 (`PlayerScreen.kt`)
- **좋아요 하트 색 통일**: 페이지 헤더(가사·대기열 등)의 하트가 기본 잉크(검정)였던 것을 풀 플레이어와 같은 핑크(`0xFFE0577C`)로 통일했습니다(좋아요 활성 시).
- **현재 가사 줄 회색 사각 띠 제거**: 가사 줄 `clickable`의 기본 리플 표시가 줄 전체 폭의 회색 직사각형으로 퍼졌던 것이 원인이었습니다(`work/_vid_6350` f_04, 프레임 0165~0169에서만 나타나던 띠). `indication = null`로 리플을 없애고, 활성 줄은 더 진한 잉크(알파 1, ExtraBold)와 1.15 스케일, 이웃 줄의 자연스러운 블러(거리별 0.5/1.3/2.2dp, 알파 0.42/0.30/0.22)로만 강조합니다.

## 4. 아티스트 페이지: 이미지 풀블리드 + 하단 엣지 색 잇기 (`ArtistAccent.kt` · `ArtistScreen.kt` · `Magazine.kt`)
- **이미지가 화면 맨 위(y=0)부터**: 히어로 위에 덮고 있던 종이색 상단 스크림 박스를 제거해 아티스트 이미지가 상태바와 `←`/`🔍`/`⋮` 앱바 뒤까지 그대로 채웁니다. 앱바는 투명하게 이미지 위에 뜨고(`ArtistTopBar`), 가독성을 위한 아주 옅은 상단 그라데이션 베일(0.26→0.11→0.03→0)만 남겼습니다. 스크롤로 히어로가 지나가면 앱바에 종이 배경이 부드럽게 페이드 인됩니다.
- **하단 엣지 색 추출**: `ArtistSeed.bottomColor(pixels, width, height)`가 이미지 최하단 18% 행의 불투명 픽셀 평균색을 계산합니다. **검정·진회색도 그대로 사용**합니다(아일릿 로고처럼 어두운 하단이면 페이지 배경이 어두워지고 잉크가 자동으로 밝게 전환). `edgeFromBitmap` / `edgeFromDrawable`은 v2.15.23의 안전 처리(`allowHardware=false` + `toSoftware()` ARGB_8888 복사 + `runCatching` 이중 방어)를 그대로 통과하며 어떤 입력에도 null을 돌려주고 던지지 않습니다.
- **연속 배경**: 히어로 하단은 9스톱 그라데이션으로 그 하단 색에 경계선 없이 녹아들고(`paper = surface.background`), 그 색이 제목·구독자·재생/셔플·팔로우 하트·인기곡·디스코그래피·모든 섹션·`SectionBar` 배경까지 이어집니다(`ArtistField.surface`).
- **명도에 따른 잉크**: `ArtistField.inkOn(bg)`이 어두운 잉크(`#111116`)와 밝은 잉크(`#F5F5F7`) 중 WCAG 대비가 높은 쪽을 고르고, 보조 잉크(0.64/0.44/0.14)도 그 잉크에서 파생됩니다. 포인트 컬러(버튼·공식 체크마크·팔로우 하트)는 이미지에서 뽑은 선명한 색(seed)을 쓰되 표면이 어두우면 밝은 톤, 밝으면 깊은 톤으로 자동 선택합니다. 색이 없으면 중립 대비색입니다.

## 유지되는 이전 수정
- `GlassBarStyle`(36dp/0.92/0.32–0.62/0.8dp@0.14), `restingDockRect` 게이트, 한 방향 대각선 커버 비행, `flightFrostAlpha`(0.187/0.299), `fieldBackdropAlpha`(0.55→0.94), `backdropAlpha/Scale`, `behindScale/Alpha`, `dockAlpha`, 420ms `PLAYER_FLOW_EASE`, `pageTitleReveal`(커버가 지나가는 동안 페이지 제목 숨김), `carrierTitleRect`(제목↔커버 0px 겹침).
