# VeloMusic v2.15.27 (versionCode 82)

2026-12-31. `Mochy-Music`(`realidkroo/Mochy-Music`, GPL-3.0 — **원리·구조만 클린룸 참고**)의 실제 플레이어 모션 코드를 읽고, 실기기 영상(`f_55.jpg`)에 남아 있던 **닫힘 중간의 빈 어두운 초록색 사각형과 희미한 이중 잔상 버튼**을 없앴습니다. 사용자 지시 — **"아직 좀 어색하잖아 mochy music코드를 참고해볼래"**, **"속도 숫자가 아니라, mochy가 어떻게 하는건지 원리를 봐바"**, **"플레이어 열릴때 위쪽에 어둡게 하는거도 페이드 효과를 넣어줘"**, **"하단 바랑 접힌 플레이어 배경 블러 강도가 다른거같은데? 접힌 플레이어의 강도로 통일해줘"**.

## Mochy-Music에서 읽은 원리 (실제 소스 `BottomSheet.kt` · `MorphingCover.kt` · `MainActivity.kt`)
1. **하나의 시트 + 하나의 공유 모핑 레이어** — Mochy는 미니 바와 풀 플레이어를 별도 복사본으로 날리지 않습니다. 바닥에 고정된 **하나의 시트**가 `progress`로 잘린 모서리 사각형(좌우 인셋·높이·모서리 lerp)만 바꾸고, 그 안의 `sharedContent = MorphingCover`가 **커버 1장·제목 1개·재생/다음 버튼 1쌍**을 각자의 미니 좌표 ↔ 풀 좌표 `lerp`로 매 프레임 배치합니다(`artRect`, `morphLayout`). 복사본이 없으니 이중 잔상이 생길 수 없습니다.
2. **미니 클러스터는 사라지지 않고 풀 위치까지 날아가며 사라집니다** — `MiniSongInfo`는 `alpha = 1 - p/0.5`, 텍스트 박스는 미니↔풀 제목 박스의 left/top/width lerp. `MiniPlayerButton`은 `scale = 1 + p`, `alpha = 1 - p/0.5`로 풀 재생/다음 버튼 자리로 이동합니다. 그래서 풀 페이지 내용(`(progress - 0.25)/0.60` → **0.25~0.85**)이 같은 자리에서 페이드인되며 자연스럽게 만납니다.
3. **풀 페이지는 비행 중 보이지 않습니다** — Mochy의 열린 페이지 배경은 시트의 `SheetBackdrop`(블러 앨범, `scale = 1.10 - 0.10p`, `FastOutSlowIn(p / 0.18)`에 0.18에서 고체)뿐이고, 커버는 `Landed` 전까지 `MorphingCover`의 한 장이 페이지 히어로 위에서 그대로 그려집니다. 페이지의 불투명한 필드가 비행 중에 드러나지 않으므로 "빈 초록색 반쪽"이 없습니다.
4. **뒷화면 줌아웃** — `MainActivity.BackgroundZoomOnExpand`: 앱 뒤 화면을 `scale = 1 - 0.06p`, `alpha = (1 - p)/0.25`(Offscreen 레이어, 열림의 마지막 1/4에서 사라짐)로 물러나게 하고, 하단 바는 `translationY = 높이 × p`, `alpha = 1 - p/0.6`으로 퇴장시킵니다.
5. 표고 스크림·반사·페이드 창은 모두 `smoothstep` / 곡선 기반의 연속 함수이고, 스프링 수치(`0.96 / 80`)는 참고만 했습니다. 이번 버전은 **v2.15.24부터 사용자가 확정한 420ms `cubic-bezier(0.22,1,0.36,1)` 시계는 그대로 두고**(속도 숫자가 아니라 구조를 이식), 속도 슬라이더 연동(`playerFlowMs(flowSpeed, …)`)도 유지합니다.

## VeloMusic에서 바꾼 것
### 1. 미니 행 → 모핑 클러스터 (`PlayerScreen.kt` `MorphingMiniRow`, `WaterFlow.kt`)
- 기존 `SheetBarRow`(0→0.10에 아래로 10dp 흐르며 통째로 사라짐) 제거.
- 새 `MorphingMiniRow`: 미니 바의 실제 레이아웃과 같은 픽셀에서 시작(`WaterFlow.miniTextRect` / `miniPlayCenterX` / `miniNextCenterX` — 12dp 인셋, 44dp 타일, 12dp 간격, 40dp 키 2개)해, `MorphBounds.fullTitle / fullPlay / fullNext`(열린 페이지가 `onGloballyPositioned`로 직접 보고하는 제목 블록·재생 키·다음 키 사각형)까지 `lerp`로 이동합니다. 키는 중앙 기준 `scale = 1 + p`, 클러스터 전체는 `alpha = 1 - p/0.5`(`miniInfoAlpha`·`miniButtonAlpha`)로 반개방에서 사라집니다. 텍스트는 `WaterFlow.clusterTextRect`(left/top/width lerp, 높이는 미니 행 높이 유지 — Mochy `MiniSongInfo`).
### 2. 풀 페이지가 비행 중 비치지 않도록 (빈 초록 박스 제거)
- `WaterFlow.fullLayerAlpha` 창을 Mochy의 `(p - 0.25)/0.60`에 맞춰 **0.25 → 0.85**(smoothstep)로. 페이지 내용은 제자리에서 페이드인하고 **16dp 상승(`fullLayerRise`) 제거**.
- 열린 페이지의 불투명 필드(`Velo.Field`)는 새 `WaterFlow.fieldBackdropAlpha = smoothstep(0.55, 0.94, p)`로 늦게 들어옵니다(4B(`PhonePlayer` 4B 블록의 내부 레이어)·클래식·바이닐 공통).
- 페이지 자신의 커버 아트는 기존대로 `fullCoverAlpha`(LANDED에서만 1) — 비행 중 카드에는 **블러 앨범 백드롭 + 글래스 틴트 + 단일 `FlyingCover` + 모핑 미니 클러스터**만 보입니다.
- `AlbumBackdrop`은 Mochy `SheetBackdrop`처럼 `WaterFlow.backdropScale(1.10 → 1.00)`로 숨을 쉬고, `backdropAlpha`는 `FastOutSlowIn(p / 0.18)`로 0.18에 고체.
### 3. 상단 어두운 스크림 페이드 (`Player4BHeader`)
- 4B 헤더의 검은 그라데이션(`topScrimStops`, 상태바 뒤까지 덮음)을 자체 레이어로 분리해 `alpha = WaterFlow.topScrimAlpha(flow.value)` — `smoothstep(0.30, 0.95, p)`. 열고 닫을 때 팍 켜지거나 꺼지지 않고 `progress`에 맞춰 페이드인/아웃합니다. (헤더 키·제목은 페이지 레이어의 0.25→0.85 페이드를 따릅니다.)
### 4. 뒷화면 줌아웃 + 도크 퇴장 (`App.kt`)
- 콘텐츠 레이어: `WaterFlow.behindScale(1.00 → 0.94)`·`behindAlpha = (1 - p)/0.25`·진행 중 `CompositingStrategy.Offscreen`(Mochy `BackgroundZoomOnExpand`).
- 하단 도크(미니 바·캡슐·검색 키): 기존 `dockExit` 슬라이드에 더해 `alpha = WaterFlow.dockAlpha = 1 - p/0.6`(Mochy `barMotion`).
### 5. 하단 바 ↔ 접힌 미니 플레이어 유리 재질 통일 (`Glass.kt` `GlassBarStyle`)
- 접힌 미니 플레이어의 강도를 기준으로 고정: **블러 36dp, 틴트 라이트 0.92 / 다크 0.32~0.62, 테두리 0.8dp·0.14**(라이트는 0.7배).
- `Modifier.glass()` 기본값과 `navGlass`(하단 캡슐 + 원형 검색 키, 기존 30dp·0.90·1dp·0.18)가 모두 `GlassBarStyle` 하나를 읽습니다. `GlassBarStyle.BLUR_RADIUS_DP == 36f` 등 값은 `V21527Test`가 고정합니다.
### 유지한 것
- `restingDockRect` 게이트(도크 이동 중 측정값 무시 — 시스템 내비 바 아래 추락 0), v2.15.26 클래식 `PlayerHintPill` 1개·`ClassicTitleRow` 배치, v2.15.23 아티스트 크래시 수정·보라 점 제거·가사 롤링 안개, v2.15.22 3종 스타일·더블 탭 전체 메뉴, 420ms 곡선·속도 슬라이더, `FlyingCover`의 단일 대각선 `coverFlightRect = lerpRect`.

## 검증
- `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin` 성공.
- 신규 `V21527Test`: 버전 핀(2.15.27/82), `GlassBarStyle` 상수와 두 바의 공유 단언, 미니 클러스터 알파(1→0 @0.5)·스케일(1+p)·`clusterTextRect` lerp·미니 행 기하(68dp/160dp/right-72/right-32), Mochy 창(클러스터 0→0.5, 페이지 0.25→0.85, 필드 0.55→0.94)과 겹침 수렴, `backdropScale` 1.10→1.00·`backdropAlpha` 0.18 고체, `topScrimAlpha` smoothstep과 `Player4BHeader` 소스, `behindScale/behindAlpha/dockAlpha`와 `App.kt` 소스, `MorphingMiniRow`·`MorphBounds` 앵커·`SheetBarRow`/`fullLayerRise` 제거, 이전 수정 유지.
- 기존 `V21519~V21527Test` 전부 통과(창·소스 단언은 새 구조에 맞춰 갱신).
