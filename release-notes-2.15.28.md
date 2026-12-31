# VeloMusic v2.15.28 (versionCode 83)

2027-01-01. v2.15.27 실기기 녹화 영상(`work/_vid_5648/f_15.jpg` · `f_39.jpg` · 30fps 원본 n=49~64, n=144~165)에서 확인된 **커버가 제목을 덮어 잘라 버리는 결함**과 **비행 중 빈 어두운 갈색 박스 + 허공의 키**를 고치고, 사용자가 짚은 **맨 마지막 접히는 순간의 스냅**과 **열릴 때 상단 어두운 부분의 팍 등장**을 부드럽게 다듬었습니다.

사용자 지시 — **"블러 강도는 통일이 됐어"**, **"아니 세세하게 볼 필요가 없어 그냥 마지막 부분 접히는걸 봐바"**, **"맞아 그리고 열릴때도 위에 어두운 부분 있잖아 그게 부드럽게 나타나게 해줘"**.

## 1. 커버 ↔ 제목 겹침 0px (`WaterFlow.kt` · `PlayerScreen.kt`)
- **원인**: `MorphingMiniRow`의 제목 블록(`clusterTextRect`)이 미니 행의 `x`에서 페이지 제목 자리로 왼쪽·위로 이동하는 동안, 커버는 오른쪽으로 훨씬 빠르게 자라 제목 앞부분을 덮었습니다(`f_15`·`f_39`의 `"...tmas Is You"`, 닫힘 꼬리 `f_16`의 `"Want for Christmas Is You"`). 또 페이지 자신의 제목 줄(`Player4BTitleRow`/`ClassicTitleRow`)은 `fullLayerAlpha`(0.25→0.85)로 이미 거의 다 나타난 뒤에도 커버의 아래 모서리가 지나가며 `f_14.jpg`처럼 글자를 반으로 잘랐습니다.
- **모핑 미니 제목**: 새 `WaterFlow.clusterTitleRect(base, cover, gapPx)` — 제목 왼쪽은 항상 `cover.right + 12dp` 이상, 오른쪽은 자기 이동 오른쪽 끝에서 잘림. `p = 0`에서는 커버 오른쪽 + 12dp가 미니 바 제목의 왼쪽과 정확히 같아 실제 바 픽셀에서 시작하고, 커버가 자라는 만큼만 밀려납니다.
- **미니 클러스터 조기 퇴장**: 새 `WaterFlow.morphExit(p) = 1 - smoothstep(0, 0.22, p)`를 `miniInfoAlpha`·`miniButtonAlpha`에 곱해, 제목과 `|| >|` 키가 **p = 0.22 이전에 함께** 사라집니다. (미니 바 근처 `p ≤ 0.18`에서만 제목이 보이고, 그동안에도 커버와 0px.)
- **페이지 제목 줄**: 새 `WaterFlow.pageTitleReveal(p, coverFrom, coverTo, title, gapPx)` — 커버가 제목 블록(+12dp 여백)과 조금이라도 겹치는 동안은 **0**, 커버가 완전히 지나간 진행도(`WaterFlow.coverClearProgress`, 4B 0.967 / 클래식 0.970 / 바이닐 0.453)부터 나머지 구간의 90%에 걸쳐 1로 이어집니다. `Player4BTitleRow`(4B·바이닐)와 `ClassicTitleRow`가 자기 `boundsInRoot`를 측정해 이 알파를 씁니다(태블릿 플레이어는 그대로 1).
- **불변식**: `V21528Test`가 `p = 0.00, 0.05, …, 1.00` 전 샘플(및 0.002 스텝 전 구간)에서 제목 `alpha > 0.02`일 때 `rectsOverlap(coverRect, titleRect) == false`를 세 스타일 모두 단언합니다. v2.15.27의 보정 없는 사각형은 같은 샘플에서 실제로 겹쳤음도 함께 단언합니다.

## 2. 비행 중 "빈 어두운 갈색 박스" 제거 (`flightFrostAlpha`)
- **원인**: 카드에는 이미 블러 앨범 필드가 깔려 있었지만(`backdropAlpha` 0.18에 고체) 그 위 글래스 프로스트가 계속 0.78(다크)/0.88(라이트)라서 앨범 색은 22%만 비쳤습니다(`f_15`의 (40,29,35) 갈색).
- **수정**: 새 `WaterFlow.flightFrostAlpha(p, dark, tintAlpha)` — 바에서는 접힌 미니 플레이어의 유리 그대로(다크 0.60 · 라이트 0.92), 시트가 바를 떠나면 0.22까지 빠르게 얇아져 **다크 0.78×0.24 = 0.187, 라이트 0.88×0.34 = 0.299**의 옅은 베일만 남습니다. 페이지 자신의 필드는 기존대로 `fieldBackdropAlpha(0.55→0.94)`가 덮습니다.
- 키는 제목과 함께 `morphExit`로 빠지므로 빈 영역에 홀로 남지 않습니다.

## 3. 닫힘 꼬리의 스냅 제거 + 닫힘 감속 안착
- 닫힘은 `animateTo(0f, tween(420ms, cubic-bezier(0.22,1,0.36,1)))` → **`p(x) = 1 - E(x)`** (새 `WaterFlow.closeProgress(x)`). 거리 E(x)가 시작에서 가파르고 끝에서 평평하므로 **닫힘도 도착점에서 감속**합니다: 첫 10% 시간에 0.401을, 마지막 10%에는 0.00016만 움직입니다(단위 테스트로 단계가 줄어드는지 확인).
- `f_16 → f_17`에서 "All I "가 훅 나타나던 스냅은 커버에 잘려 있던 제목이 원인이었으므로, 1의 `clusterTitleRect`로 사라집니다.

## 4. 열릴 때 상단 어두운 부분이 부드럽게 (`topScrimAlpha` · 헤더 레이어)
- **원인**: 4B 헤더와 검은 스크림이 페이지 레이어(커버 아래)에 있어, 비행 중에는 커버가 가리고 `LANDED`에서 한 프레임 만에 함께 튀어나왔습니다(30fps n=160 밝은 커버 → n=161 어두운 띠 + `VeloMusic` 헤더).
- **수정**: `Player4BHeader`를 `PlayerOverlay`로 올려 **`FlyingCover` 위에** 그리고(카드 클립은 유지, `(1 - header.value) × fullLayerAlpha × cardAlpha`), 스크림 곡선을 **`WaterFlow.topScrimAlpha = smoothstep(0.55, 1.00, p)`**로 늦추고 완만하게 했습니다. 헤더는 `playerStyle == FullBleed`에서만 그립니다.

## 검증
- `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin` 성공.
- 신규 `V21528Test`: 버전 핀(2.15.28/83), 전 샘플 zero-overlap 불변식 + 옛 기하의 재현, 모핑 클러스터 조기 퇴장·`p=0` 연속성, `coverClearProgress`/`pageTitleReveal`(4B 0.967·클래식 0.970·바이닐 0.453, 임의 사각형 그리드), `flightFrostAlpha`(0.60→0.187 / 0.92→0.299), `closeProgress` 샘플 표와 단조 감속, `topScrimAlpha`(0.55→1.00)와 헤더가 `FlyingCover` 뒤에 호출되는 소스 단언, 이전 수정 유지.
- 기존 `V21519~V21527Test` 통과(버전 핀 2.15.28/83 갱신, `V21527Test`의 상단 스크림 창·헤더 호출 위치 단언만 새 곡선에 맞춤).
