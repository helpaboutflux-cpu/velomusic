# VeloMusic v2.15.20 (versionCode 75)

2026-12-31. 실기기 스크린샷(`It's Me` - 아일릿) 제보 4건 + 추가 지시 2건(4B 하단 실시간 가사 미리보기 복원, 설정 오타) 수정.

## 1. 풀 플레이어(4B) 앨범 아트 — 위·양옆 꽉 차게 (`PlayerScreen.kt`, `PlayerFullBleed.kt`)
- v2.15.19의 앰비언트 워시 + 헤더 아래 정사각 아트 배치를 걷어내고, **앨범 커버가 화면 최상단(상태바 뒤 y=0)부터 좌우 0dp 여백 없이** 히어로 밴드(화면 높이 58% 규칙 그대로)를 `ContentScale.Crop`으로 가득 채웁니다. 아래쪽은 8단 페이드로 필드 색에 녹아듭니다.
- 상단 헤더(`∨` · `VeloMusic` · `⋮`)는 **흰 잉크 + 얇은 검정 상단 그라데이션 스크림**(`TOP_SCRIM_ALPHA 0.46` → 0.26 → 0)으로 밝은 커버·어두운 커버 모두에서 또렷하게 보입니다.
- 날아오는 커버(`FlyingCover`)도 같은 `FullBleedArt`를 그려 `WaterFlow.LANDED` 인계가 그대로입니다.

## 2. 플레이어 하단 컬러 — 앨범 커버 대표색 연동 + 라이트/다크 대응 (`PlayerField.kt` 신규, `Palette.kt`, `PlayerPalette.kt`, `PlayerScreen.kt`)
- 현재 재생 곡 커버의 대표 스와치(`Palette`) 색을 받아 `PlayerField`가 **색상(Hue)을 유지한 채** 필드 색을 만듭니다.
  - **라이트 모드**: 아주 밝고 부드러운 파스텔/틴트(명도 0.945, 채도는 원 색의 60%·최대 0.50) — 어두운 잉크와 대비 충분.
  - **다크 모드**: 검정 대신 커버 계열의 깊은 딥 톤(명도 0.115, 채도 원 색의 55%·최대 0.42) — 흰 잉크와 대비 충분.
- **하단 배경색, 8단 페이드 목표색, 하단 드로어(`위로 쓸어올려 가사 · 대기열`) 시트, 가사/대기열 페이지 배경**이 모두 이 필드 색을 쓰고(`PlayerPalette.copy(Field, FieldSheet)`), 곡이 바뀔 때 `animateColorAsState`(620ms)로 부드럽게 넘어갑니다.
- 커버가 없거나 대표색을 읽지 못하면 기존 기본 톤(`#F5F3EF` / `#0E0F13` 및 시트 `#F9F7F3` / `#17181D`)으로 폴백합니다. 재생 버튼·제목·아이콘·슬라이더 글자색은 기존 라이트/다크 잉크(`PlayerInk`) 그대로라 또렷합니다.

## 3. 가사(페이지) 화면 상단 작은 앨범 아트 잘림 (`PlayerScreen.kt`, `PlayerFullBleed.kt`)
- **원인**: 페이지 헤더 행이 60dp 높이에 위로 8dp 당겨져 있어(`offset(y = -8.dp)`) 72dp 터치 박스 안의 60dp 앨범 아트 윗부분이 상태바 위로 ~8dp 넘어가 잘렸습니다.
- **수정**: 음수 오프셋을 없애고 상태바 아래 **14dp 여백**(`PAGE_HEADER_TOP_DP`) + **72dp 행**(`PAGE_HEADER_HEIGHT_DP`)으로 바꿔 작은 앨범 아트(60dp)·제목·`♡`·`∨` 헤더 행 전체가 상태바와 겹치지 않게 했습니다.
- 48dp 터치 영역(`hitSize = 48.dp`)과 좋아요 동작은 그대로입니다.

## 4. 가사 크레딧 필터 보강 (`net/LyricMeta.kt`)
- `Produced by：The Wavys` / `Produced by : The Wavys`가 빠져나가던 문제: `… by …` 크레딧 정규식이 `by` 뒤의 콜론(전각 `：`·반각 `:`, 앞뒤 공백 무관)을 허용하도록 수정(`\s*[:：]?\s*`). 라벨형 크레딧도 콜론 앞뒤 선택적 공백을 허용합니다.
- `(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))` 같은 **괄호/슬래시 인명 목록 줄**을 별도 규칙(`isParenNameList`)으로, 그리고 **직전 줄이 크레딧 줄일 때 괄호로 감싼 연속 줄**도 함께 제거합니다.
- KuGou krc 크레딧 블록의 복합 역할 라벨(`Drum Programming：`, `Background Vocals：`, `Gang Vocals：`, `Vocal Arrangement：`, `Digital Editing：`, `Recording Engineers：`, `Mix Engineer：` 등)도 크레딧으로 인식합니다.
- 번역 대상(`translateTexts`)에서도 같은 규칙으로 빈 슬롯 처리해 번역문이 따라붙지 않습니다.
- 기존 v2.15.19 회귀(`You're Under Arrest - ILLIT` 헤더·`작사: …` 제거, 일반 가사 보존, 전부 메타일 때 폴백) 유지 + `Produced by : The Wavys`·`(Jack Brady/...)` 케이스 테스트 추가.

## 5. 4B 커버 하단 실시간 가사 미리보기 복원 (`PlayerScreen.kt`, `PlayerFullBleed.kt`)
- 4B 이전 플레이어 하단 필(pill)에 나오던 **현재 가사 줄**이 4B 개편(`v2.15.18`) 때 고정 문구(`위로 쓸어올려 가사 · 대기열`)로 대체됐던 것을 되살렸습니다.
- `Player4BDrawer` 핸들 아래에 `Player4BLyricPreview`를 넣어 **현재 싱크 줄(15sp Bold, 잉크 94%) + 다음 줄(12.5sp, 잉크 50%)**을 `AnimatedContent` 페이드/슬라이드(280ms)로 바꿔 보여 줍니다. 가사 첫 줄 시작 전에는 곧 나올 첫 줄을 보여 줍니다.
- 미리보기도 `LyricMeta.clean`을 거친 깨끗한 가사만 사용하고, 글자색은 `Velo.PlayerInk`(라이트 어두운 잉크 / 다크 흰 잉크)라 앨범색 연동 필드(파스텔/딥 톤) 위에서도 대비가 유지됩니다.
- 가사가 없거나 아직 로드 중·실패일 때만 `위로 쓸어올려 가사 · 대기열` 안내 문구로 폴백합니다. 미리보기는 드로어 박스 안의 평범한 텍스트(별도 터치 처리 없음)라 **탭·위로 쓸어올리기 제스처·페이지 점(`• • • •`)**과 겹치지 않고, 탭/쓸어올리면 기존처럼 가사 페이지가 열립니다.

## 6. 설정 오타 수정 (`SettingsPanels.kt`)
- 설정 › 테마 및 화면 › 실시간 유리 블러 설명: `스크롤이 끔리면 꺼 보세요` → **`스크롤이 끊기면 꺼 보세요`**.

## 검증
- 신규 `V21520Test`: 버전 핀, `PlayerField` 라이트/다크 색 계산·대비(파스텔은 밝고 어두운 잉크 대비 ≥ 7, 딥 톤은 흰 잉크 대비 ≥ 7)·회색 커버 중성 처리·폴백, `FullBleedArt` edge-to-edge 소스·헤더 스크림 스톱, 페이지 헤더 여백 상수, `LyricMeta` It's Me krc 크레딧 블록 전수 제거·일반 가사 보존·`translateTexts` 빈 슬롯, 하단 가사 미리보기·오타 수정 소스 확인.
- 기존 테스트 버전 핀 2.15.20/75 갱신, `V21518Test`·`V21519Test`의 헤더 스크림·앨범 아트 배치 핀을 새 규칙으로 갱신.
- 로컬에서 `:app:compileDebugKotlin`·`:app:compileDebugUnitTestKotlin` 통과. 단위 테스트 실행 결과 `V21520Test`·`V21519Test` 전부 통과. `V21518Test`의 두 테스트(`theHeroTakesFiftyEightPercentAndMeltsIntoTheField` — 830dp 화면의 58% 값이 바닥 규칙 480dp와 0.4dp 차이로 어긋나는 v2.15.18부터의 기존 실패, `koreanAndRomanisedLyricsAreNeverMachineTranslated` — 혼합 한/영 한국어 곡 skipPage 기대값, 기존 실패)는 이번 변경과 무관한 기존 실패입니다.
- 실기기 미측정: 실제 커버별 필드 색감(라이트·다크), 상단 스크림 두께, 가사 헤더 여백, 하단 가사 미리보기 줄 전환·높이(360×780 기기에서 드로어가 약 9dp 높아져 제목·가사 미리보기 간격이 줄어듦), 크레딧 필터 실기기 가사 화면.
