# VeloMusic v2.15.15 (versionCode 70)

2026-12-28. LK 계정 동기화 수정 + 이전 앱 아이콘 복구.

## 1. 앱 아이콘을 v2.15.13의 아이콘으로 되돌림
- v2.15.14에서 바꾼 흰 배경 + `#0000F6`/`#FECB02` 글로우 아이콘을 걷어내고, v2.15.13까지 쓰던 **미색(`#FDFCF9`) 배경 + `#22252C` 막대 두 개 + `#8465EC` 가운데 막대** 아이콘을 그대로 되돌렸습니다.
- `drawable/ic_launcher_background.xml`(`#FDFCF9`), `drawable/ic_launcher_foreground.xml`(`#22252C`×2, `#8465EC`×1), `mipmap-anydpi-v26/ic_launcher.xml`·`ic_launcher_round.xml`(foreground → `@drawable/ic_launcher_foreground`), `mipmap-{mdpi..xxxhdpi}/ic_launcher(.png / _round.png)`, `values/colors.xml`(`velo_icon_bg` `#FDFCF9`)를 v2.15.13 상태로 복원하고 `drawable-nodpi/ic_launcher_fg_glow.png`는 삭제했습니다.
- v2.15.14의 유튜브 탭·가사 타이포·버그 수정은 그대로입니다.

## 2. LK 계정 동기화가 조용히 실패하던 문제 (Haze v1.1.1과 같은 코드·같은 수정)
- **원인 A — 실패를 "계정에 문서가 없다"로 읽었습니다.** `LkAuth.queryRows`가 HTTP 오류(401 만료 토큰, 403/42501 권한, 5xx, 타임아웃, JSON 오류)를 전부 `runCatching{…}.getOrDefault(emptyList())`로 삼켰습니다. 그래서 `fetchState()`는 실패와 "아직 문서 없음"을 구분하지 못했고, `syncOnce`는 아무것도 당겨오지 못한 채 이 폰의 보관함을 계정에 덮어썼습니다. 이어서 `LkAuth.putState(payload)`의 Boolean 반환값도 무시해서 **읽기·쓰기가 모두 실패해도 카드에는 "기록 N건이 계정과 맞춰졌습니다"가 떴습니다.**
- **원인 B — 401을 다시 시도하지 않았습니다.** 저장된 만료 시각이 아직 미래여도(프로젝트 서명 키 회전, 다른 기기에서의 세션 종료 등) REST가 401을 줄 수 있는데, `token()`은 새 토큰을 한 번 받아 재시도하는 경로가 없었습니다.
- **수정**
  - `LkAuth.RowResult`(`Ok`/`Failed(status, message)`)를 도입. `queryRowsResult`/`getRows`와 `putRowResult`/`sendRow`가 HTTP 상태와 메시지를 그대로 돌려줍니다. `RowResult.Failed(0, …)`은 네트워크 오류입니다.
  - `queryRowsResult`·`putRowResult`는 401이면 `LkAuth.renew()`(강제 토큰 갱신)로 한 번 새 토큰을 받아 다시 시도합니다. 갱신 토큰까지 거부된 경우에만 로그아웃됩니다.
  - `VeloSync.syncOnce`는 **읽기 실패 시 아무것도 병합·저장하지 않고** `SyncFailed`를 던져, 계정 카드에 `계정에서 보관함을 읽지 못했습니다 (코드) 메시지`를 표시합니다. `putStateResult`가 실패하면 `계정에 저장하지 못했습니다 (코드) 메시지`로 표시합니다. 계정 `user_id`가 비어 있는 세션은 쓰지 않고 다시 로그인하라고 안내합니다.
  - 동기화 버튼·자동 동기화는 실패해도 `lastAt`(마지막 성공)을 바꾸지 않습니다.
- **2차 수정 — 문서 맨 위(평평한 옛 필드)는 첫 프로필(`default`)의 몫.** `SyncProfiles.toPayload`가 마지막으로 쓴 프로필의 내용을 `savedAt = now`로 맨 위에 복사했습니다. VeloMusic Web 1.6.0은 `맨 위 savedAt > profileData.default.savedAt`이면 맨 위를 `default`로 접어 넣기 때문에, 다른 프로필이 저장할 때마다 그 프로필의 보관함이 `default` 몫에 섞였습니다. 이제 맨 위에는 `default`의 몫(없으면 쓴 프로필의 몫)을 복사하고, 봉투의 `savedAt`도 그 몫의 값과 같아 접힘이 일어나지 않습니다.
- **VeloMusic 전용 — LK 웹 로그인(LemonCloud) 세션 키.** `LkWebLogin`의 localStorage 수확 코드는 supabase-js가 쓰는 `sb-dgqagaiaykmrmmyxqtol-auth-token`만 읽었는데, 실제 LK 로그인 페이지(`auth.html`)는 LemonCloud로 **`lemon_cloud_session`**에 세션을 씁니다. 웹 로그인 창은 로그인됐는데 앱은 계속 "로그인 중"으로 남던 것이 이 때문입니다. 이제 `lemon_cloud_session`을 먼저 읽고(만료 시각 ms/초 모두 처리) `sb-…-auth-token`은 폴백으로 둡니다.

## 검증
- 신규 `V21515Test`: 실패한 읽기가 빈 목록으로 바뀌지 않음(`RowResult.Failed`), 401 강제 갱신·재시도, 읽기 실패 시 병합·쓰기 전 중단, 쓰기 실패 보고, 문서 맨 위 = `default` 몫(웹 `legacyRoot` 접힘 방지), 옛 평평한 문서의 `default` 승계, 두 폰 사이 플레이리스트 왕복, `lemon_cloud_session` 수확.
- `V21514Test` 아이콘 검사는 v2.15.13 아이콘(`#FDFCF9`·`#22252C`×2·`#8465EC`×1, 글로우 파일 없음)을 고정하도록 갱신.
- 기존 테스트의 버전 핀(2.15.14/69)을 2.15.15/70으로 갱신.
