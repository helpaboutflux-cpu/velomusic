# VeloMusic v2.15.26 (versionCode 81)

2026-12-31. v2.15.25 실기기 영상에서 잡힌 플레이어 모핑의 거대 배너·L자 궤적을 **처음부터 끝까지 한 직선 대각선 모핑**으로 되돌리고, 클래식 스타일의 중복 가사 필·곡 제목 누락을 고쳤습니다.

사용자 지시 — **"애니메이션은 기존처럼 해줘, 지금은 아래에서 위로 올라오는 엄청 단순한 애니메이션을 사용하는거 같아. 끝날 때도 굳이 맨 밑으로 내려가서 왼쪽으로 옮겨지잖아. 그냥 처음부터 대각선으로 내려갔다 올라갔다 하면 되지"**

## 1. 커버·카드: 처음부터 끝까지 한 직선 대각선 모핑 (`WaterFlow.kt`, `PlayerScreen.kt` `FlyingCover`)
- **원인 (v2.15.25)**: 4B 커버가 카드 전체 너비를 채우도록 잠그는 `fullBleedCoverRect`(최대 가로 배너)를 넣으면서, 닫힘 중 커버가 카드와 함께 **수직으로만 내려오다가 마지막 `p = 0.15 → 0` 구간에서 순식간에 44dp 미니 썸네일로 왼쪽으로 꺾이며 쪼그라드는 L자 궤적**이 됐습니다.
- **수정**: `fullBleedCoverRect` / `FULLBLEED_COVER_LOCK`를 제거하고, **모든 스타일(풀블리드·클래식·바이닐)에서 `WaterFlow.coverFlightRect(miniCover, fullCover, p)`가 단 하나의 `lerpRect(miniCover, fullCover, p)`**가 됩니다.
  - `left`·`top`·`width`·`height`를 `p ∈ [0, 1]` 전 구간에서 선형 보간 → 커버 중심점 `(cx, cy)`가 미니 타일 중심과 착지 사각형 중심을 잇는 **정확한 직선 위**를 움직입니다 (`WaterFlow.coverDiagonalErrorPx == 0`).
  - `cornerRadius = lerp(10dp, 스타일별 착지 모서리, p)` — 4B `0dp`, 클래식 `26dp`, 바이닐 원(반지름).
  - `FlyingCover` 1장, 불투명(`alpha = 1`, 첫 `0 → 0.04`만 미니 바 타일과 인계), `ContentScale.Crop`.
- **카드**: 카드 사각형도 같은 `p`로 `lerpRect(miniCardRect, screenRect, p)` — 대각선으로 함께 커지고 작아집니다. 불투명 프로스티드 글래스 + 앨범 대표색 틴트(뒤 화면 글자 비침 0).
- **내부 내용**: 미니 행(텍스트·버튼)은 `0 → 0.10`에서만 사라지고, 풀 플레이어 제목·컨트롤은 `0.25 → 0.60`에서만 나타납니다. 두 창이 겹치지 않고 그 사이(0.10 ~ 0.25)는 비어 있어, 비행 중에는 카드와 커버만 보입니다.
- **속도·곡선**: `420ms`, `CubicBezierEasing(0.22f, 1f, 0.36f, 1f)` (v2.15.24부터 유지).
- **착지점 게이트 유지**: `WaterFlow.restingDockRect` — 미니 바의 카드·커버 사각형은 도크가 휴지 상태(`expand <= 0.0005`)일 때만 기록하므로, 시스템 내비게이션 바 아래로 추락하던 v2.15.24 버그는 재발하지 않습니다. 하단 플로팅 캡슐 바는 `translationY` 슬라이드 아웃 그대로입니다.

## 2. 클래식 스타일 버그 2건 (`PlayerScreen.kt` `PhonePlayer`·`ClassicCoverPage`)
- **가사 필 버튼 2개 중복 → 1개**: 플레이어 하단의 페이지 전환 필(`PlayerHintPill`)이 클래식 전용 하단 블록과 페이지용 `else` 블록 양쪽에서 렌더링되고 있었습니다. 페이지용 블록을 `else if (view != PhoneView.Player)`로 좁혀 클래식 커버에서는 필이 **1개만** 표시됩니다.
- **곡 제목·아티스트·좋아요 하트 줄 누락 복원**: 중복 필이 하단 블록을 90dp 이상 키워 상단 `weight(1f)` 영역이 줄어들었고, 그 결과 커버 아래 `ClassicTitleRow`(제목 + 음질 배지 · 아티스트 · 좋아요 하트 · 노래 정보 · 닫기)가 클리핑 경계 아래로 밀려 통째로 잘렸습니다. 중복 필 제거로 여유 공간이 돌아와 **커버 → 제목/아티스트/좋아요 → 시크바 → 재생 컨트롤 → 가사 필 1개** 순서로 정상 표시됩니다.

## 검증
- `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin` 성공.
- 신규 `V21526Test`: 버전 핀(2.15.26/81), 세 스타일 모두 `coverFlightRect == lerpRect(miniCover, target, p)`·중심점 직선 공선 오차 `< 0.5px`(실제 0)·단계별 중심 이동량 일정(직선 대각선)·모서리 lerp·카드 사각형 `lerpRect(cardFrom, screen, p)` 공선성, `fullBleedCoverRect`/`FULLBLEED_COVER_LOCK` 제거 소스 단언, `420ms`·`cubic-bezier(0.22,1,0.36,1)` 값 검증, 내용 창(미니 `0→0.10`, 풀 `0.25→0.60`, 겹침 0), `cardAlpha` 불투명 인계, `restingDockRect` 게이트 유지, 클래식 `PlayerHintPill` 호출 2곳(클래식 하단 1 + 페이지용 `view != PhoneView.Player` 1)·중복 분기 제거·`ClassicCoverPage`의 `PlayerCoverArt → ClassicTitleRow(제목·아티스트·ClassicLikeButton)` 순서 단언.
- 기존 테스트 버전 핀 2.15.26/81 갱신, 내용 창·`coverFlightRect` 시그니처 변경에 맞춰 `V174Test`·`V250Test`·`V21524Test`·`V21525Test` 단언 갱신.
