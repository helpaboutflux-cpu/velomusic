# VeloMusic v1.5.1 (긴급 핫픽스)

## 실행 즉시 종료되던 크래시 수정
- **원인**: 1.5.0이 화면 전체를 Haze 블러 소스(`Modifier.haze`)로 감싸 놓고, 그 안에
  유리(블러) 바들을 두었습니다. Haze 1.1.0은 블러 효과 노드가 자기 소스 노드의
  자식이면 그리기 시점에
  `IllegalArgumentException: Layout nodes using Modifier.haze and Modifier.hazeChild
  can not be descendants of each other` 를 던집니다.
  - 폰: 하단 유리 내비게이션 바가 항상 그려지므로 첫 프레임에서 종료.
  - 태블릿 가로: 하단 바가 없어 살아 있었고, 세로로 돌려 폰 레이아웃이 되거나
    홈 커버가 채워지는 순간 종료.
  - 홈 커버의 재생 버튼도 자기 커버를 소스로 품고 있어 같은 예외가 났습니다.
- **수정**:
  - 블러 소스를 **스크롤 본문 영역에만** 지정하고, 미니 플레이어·하단 바·업데이트/내보내기
    배너·상단 블러 오버레이는 소스의 **형제**로 배치.
  - 홈/보관함 커버의 재생 버튼을 커버 소스 **바깥**으로 이동(커버 아트만 소스).
  - 블러는 그대로 동작합니다.

## 시작 경로 안전 가드
- `VeloApp`의 `LibraryStore`·`SettingsStore`·`Translate` 초기화를 각각 `runCatching`으로 감쌌습니다.
- `MainActivity`의 설정 로드 실패 시 라이트 테마로 계속 시작합니다.
- 시작 시 실행되는 `PlaybackManager`·`LyricsSync`·`VeloSync`·`UpdateCenter`·`YouTubeAuth`
  호출도 각각 실패를 격리했습니다. 구버전 저장 데이터가 남아 있어도 앱이 종료되지 않습니다.

## 검증
- `StartupRegressionTest` 신설: Haze 중첩 금지 규칙 재현 + 수정된 구조 그리기 + 실제
  액티비티를 폰 크기에서 1.4.x 저장 데이터로 12프레임 렌더.
- 전체 단위 테스트 **142건 통과**, versionCode 13 / versionName 1.5.1, 기존 키로 서명.
