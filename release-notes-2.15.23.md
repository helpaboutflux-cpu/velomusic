# VeloMusic v2.15.23 (versionCode 78)

2026-12-31. 긴급 크래시 수정 + 2줄 가사 롤링 깜빡임 제거.

## 1. 긴급 수정 — 아티스트 페이지 크래시 (`ArtistAccent.kt`, `ArtistScreen.kt`, `Components.kt`)
- **원인**: v2.15.22 아티스트 히어로의 Coil `AsyncImage onSuccess`가 결과 비트맵을 곧바로 `Bitmap.createScaledBitmap` / `getPixels`로 읽었습니다. Android 8+에서 Coil은 기본으로 **`Bitmap.Config.HARDWARE`** 비트맵으로 디코드하는데, 하드웨어 비트맵에 이 호출을 하면 `IllegalArgumentException` / `IllegalStateException`으로 즉시 크래시합니다. 그래서 아티스트 페이지가 뜨고 히어로 사진이 도착하는 순간(약 1초) 앱이 홈으로 튕겼습니다.
- **수정**:
  - 아티스트 히어로 `rememberImageRequest`에 **`allowHardware = false`** 옵션 추가 — 색을 읽는 사진은 소프트웨어 비트맵으로 디코드.
  - 시드 추출을 전용 `ArtistSeed`로 이동: `toSoftware()`가 **하드웨어 비트맵을 소프트웨어 ARGB_8888로 복사**한 뒤에만 축소·`getPixels`를 수행하고, `sample()` · `fromBitmap()` · `fromDrawable()` · `pick()`의 모든 단계를 `runCatching`으로 감쌉니다. null · recycled · 0×0 · 너무 짧은 픽셀 배열 · 인덱스 오버플로까지 전부 안전하게 **null(중립 종이/잉크 폴백)** 을 돌려주고, 어떤 경우에도 예외가 화면으로 전파되지 않습니다.
  - `CoverSeed` / `Palette` / `BackdropArt` 등 기존 비트맵 추출 경로도 전수 점검(모두 `allowHardware(false)` + `runCatching` 확인, 변경 없음).
- 첫 사진 → 실제 프로필 사진(2차 로드) 교체 시 재추출·560ms 색 전환은 v2.15.22 그대로 동작합니다.

## 2. '2일 동안 팬이에요' 진행 막대의 보라색 점 제거 (`Confetti.kt`, `ArtistScreen.kt`)
- `FanDaysBar`가 앱 공용 `Velo.Accent`(프로필 색, 라이트에서 보라)를 쓰고 있어 아티스트 페이지에 보라 점이 하나 남아 있었습니다. 이제 **페이지의 `ArtistAccent` 포인트**를 받아 칠합니다(사진 색이 없으면 중립 잉크 — 보라 없음).
- 아티스트 화면에 남은 보라 하드코딩(`VeloViolet` / `0xFF7C3AED`) 없음 재확인.

## 3. 2줄 가사 롤링 '깜빡임' 제거 — 위쪽 안개 마스크 + 느린 페이드 + 1프레임 플래시 수정 (`PlayerStyles.kt` `LyricRollSpec`, `PlayerScreen.kt` `Player4BLyricPreview`)
- **창 위·아래 여유(안개)**: 38dp 창 위에 `FADE_TOP_DP 8dp`, 아래에 `FADE_BOTTOM_DP 5dp`의 여유를 두고 창 전체를 **`CompositingStrategy.Offscreen` + `BlendMode.DstIn` 수직 그라데이션 알파 마스크**로 그립니다. 가사는 마스크의 불투명 구간 안에서 항상 온전히 보이고, 위로 빠져나가는 줄은 하드 클립 경계에 잘리지 않고 **위쪽 안개 속으로 서서히 사라집니다**. 늘어난 창 높이(13dp)만큼 드로어 스페이서를 줄여 **드로어 전체 높이는 이전과 동일**합니다.
- **이전 활성 줄(outgoing)**: `CubicBezierEasing(0.35, 0, 0.25, 1)`의 **느린 출발 페이드**(`outgoingAlpha`, 전 구간 1→0)로 바꿔 초반 급락을 없앴습니다. 같은 동안 `scale 1.0 → 0.96`로 살짝 잦아들고, `Modifier.blur`는 **0 → 2 → 4 → 6dp 정수 단계**(`OUTGOING_BLUR_STEPS 3`)로만 커져 렌더 이펙트를 매 프레임 재생성하지 않습니다(Android 12 미만은 blur 없이 알파/스케일/마스크만).
- **1프레임 플래시 수정**: 줄이 바뀐 직후 `LaunchedEffect`가 시계를 0으로 되감기 전에 합성되는 첫 프레임은, 새 줄이 윗줄 자리에서 100% 잉크로 한 프레임 번쩍였다가 아랫줄로 되돌아갔습니다. 이제 `settled != shown`인 동안 롤 진행률을 **0으로 간주**해 처음부터 아랫줄(0.50 잉크·0.833 배율)로 그립니다.
- 승격되는 줄(`0.50→1.0`, `0.833→1.0`), 새 다음 줄(`+16dp→0`, `0→0.50`), 460ms·`CubicBezierEasing(0.22, 1, 0.36, 1)` 타임라인과 단어별 `DrawerWordLine` 스윕은 v2.15.22 그대로 유지됩니다.

## 검증
- 신규 `V21523Test`: 버전 핀, 히어로 `allowHardware = false`·`onSuccess`의 `ArtistSeed.fromDrawable` 경로·하드웨어→소프트웨어 복사·`runCatching` 가드 소스 단언, 소프트웨어/대형/회색/recycled/null 비트맵의 색 추출·무예외 동작(Robolectric), `FanDaysBar`의 `accent` 파라미터·`Velo.Accent` 제거, `LyricRollSpec` 안개 상수·스페이서 보정·`outgoingAlpha` 느린 출발(0.1에서 >0.90)·단조 감소·스케일 1→0.96·blur 정수 단계, `Player4BLyricPreview`의 Offscreen/DstIn 마스크·veil·`starting` 폴백 소스 단언.
- `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, `V21519Test`~`V21523Test` 통과. 기존 테스트 버전 핀 2.15.23/78 갱신.
