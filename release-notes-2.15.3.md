# VeloMusic 2.15.3 — 가사 출처 표시 복원 (Apple Music만 숨김)

## 가사 출처 표시 복원 — Apple Music만 제외
- `v2.15.1`에서 가사 화면의 제공처 이름·출처 고정·소스 목록을 **전부** 없앴는데, 민중님이 원한 건
  **Apple Music 출처만** 숨기는 것이었습니다. `v2.15.0`의 출처 표시를 그대로 되돌리고 Apple Music만 숨깁니다.
- **가사 정보 패널**: `가사 제공처` 헤더에 실제 제공처 이름(LRCLIB, Netease, KuGou, QQ Music, lyrics.ovh,
  YouTube 자막·뮤직 등)이 다시 표시됩니다. Apple Music(Better Lyrics의 단어별/라인별 가사)일 때만
  `v2.15.1`처럼 `가사` / `준비됨`으로만 표시됩니다.
- **소스 목록·출처 고정**: `소스` 섹션(`자동 (제공처)`, 기본 제공처 4종, `다른 출처` 접기 목록)과
  `출처 고정` 버튼이 다시 나옵니다. Apple Music은 이 목록에서 빠지고, 자동 선택이 Apple Music일 때는
  `자동`으로만 표시됩니다.
- **태블릿 가사 스트립**: 왼쪽에 제공처 이름과 `고정` 버튼이 다시 표시되며, Apple Music일 때는 `가사`로 표시됩니다.
- **싱크 없는 가사 안내**: `시간 정보가 없는 가사입니다 · LRCLIB`처럼 제공처 이름이 다시 붙습니다
  (Apple Music은 이름 없이).
- **가사 페이지 헤더**: 아티스트 이름 옆에 작게 붙던 제공처 이름도 `v2.15.0`처럼 다시 표시됩니다(Apple Music은 이름 없이).
- 판정 로직은 `LyricsRepository.hidesSource` / `visibleSource` / `visibleSources`로 분리했습니다.

## 버전
- `versionCode 58`, `versionName 2.15.3`
