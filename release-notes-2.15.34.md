# VeloMusic v2.15.34 (versionCode 89)

2027-01-01. 민중님이 v2.15.33 실기기 영상(`work/_vid_5681/f_12.jpg`, `f_19.jpg`, `sheet_1.jpg`)을 보내며 남긴
제보를 고친 버전입니다.

> **"더 이상해졌어 접힌 플레이어 배경이 없어지고 저번엔 펼칠때는 애니메이션이 끝까지 유지됐는데 접힐때도
> 여전히 이상해 왜 이 끝까지 가는 완벽한 모션을 만들지 못하는거야"**
> **"한 95프로 가다가 툭 끊긴다니까"**
> **"접힐때 애니메이션이 끝까지 가고도 접힌 플레이어의 배경 블러와 제목, 아티스트, 재생, 다음 버튼이
> 나타날때 페이드를 넣어줘"**
> **"아티스트도 여전히 느리게 열려 달라진 점이 있다면 예전엔 열자마자 사진이 뜨고 다른 사진으로 바뀌었는데
> 지금은 그 사진으로 고정된다는 점이야"** · **"아티스트 페이지 사진을 끝까지 불러와서 그런건지는 모르겠어
> 정상이었는데 이상해"**

## 1. 시트 레이어 순서(z-order) — 접힌 바가 배경에 파묻히던 문제

`MochyBottomSheet`(MochySheet.kt)의 드로잉 순서를 바로잡았습니다.

| | v2.15.33 (문제) | v2.15.34 (수정) |
|---|---|---|
| 그리기 순서 | `collapsedContent` → `background` → `sharedContent` → `content` → `overlayContent` | **`sharedContent` → `background` → `collapsedContent` → `content` → `overlayContent`** |
| p = 0.18 ~ 0.25 | 불투명 `AlbumBackdrop`이 아래의 미니 바를 덮고, 위의 페이지는 아직 `alpha = 0` → **거대한 빈 단색 사각형** | 앨범 배경 위에 **미니 바 줄(`1 - p/0.3`)이 그대로 보이며** 페이드, 페이지는 0.25부터 이어짐 |
| p = 0 | `MochyPillGlass`가 `alive || value > 0` 게이트에 막혀 **아예 없음** → 미니 바 배경 소실 | **항상 마운트**되어 유리 알약이 접힌 바의 배경 그대로 |

Mochy-Music 원본 `BottomSheet.kt`도 접힌 내용을 시트 레이어들보다 위에 그립니다(같은 순서).

## 2. 닫힘 스프링 — 95%에서 툭 끊기던 원인

- `MochySheet.springSpec()`에 Compose 기본 `visibilityThreshold = 0.01f`가 적용되어, 닫힘 `animateTo(0f)`가
  **p ≈ 0.01~0.05(800px 기준 8~40px 남은 지점)**에서 조기 종료되고 바로 다음 줄 `snapTo(0f)`가 꼬리를 잘라
  냈습니다.
- **`MochySheet.ARRIVAL_THRESHOLD = 0.0005f`**를 명시하고 `springSpec`과 드래그 릴리스 스프링 모두에 적용
  — 시트가 **0.4px 이내**까지 부드럽게 감속 도착한 뒤에만 `snapTo(0f)`가 이어집니다.
- 닫힘 `p = 0.05 → 0.000`을 0.001 스텝으로 검증: collapsed/page/backdrop/scrim/glass 어느 레이어도 점프 없이
  단조·연속입니다.

## 3. 접힌 바 페이드인 (배경 블러 + 제목·아티스트·재생·다음)

- `MochySheet.pillGlassAlpha(p)` 신규: **smoothstep** 곡선으로 `p ≤ 0.08`에서 1(기울기 0), `p = 0.21`에서 0.
  하드 마운트/언마운트(`if (mounted)`) 대신 이 알파로 페이드인되어 **p = 0에서는 100% 선명한 블러 유리**,
  도착 직전 프레임에 툭 튀지 않습니다.
- 제목·아티스트·재생·다음 버튼(`PhoneMiniBar` = `collapsedContent`)은 Mochy의 `(1 - p / 0.3)` 알파 그대로 —
  p가 내려올수록 매끄럽게 0 → 1로 나타납니다.
- `MochyPillGlass`에 알파 `graphicsLayer`를 `glass(...)` 앞에 적용.

## 4. 아티스트 페이지 — 여전히 느린 열림의 원인 제거

- **원인**: `openArtist` → `vm.loadArtist()`가 호출 스레드(메인)에서 `library.state.value` 전체(즐겨찾기·최근·모든
  플레이리스트 곡·다운로드)를 `ArtistCatalog.fromLibrary`로 두 번 순회했고, 첫 컴포지션에서도 곡 필터
  (`officialOnly`), 전체 플레이리스트 스캔, `similarArtists`가 메인 스레드에서 돌았습니다.
- `MainViewModel.loadArtist`: 동기 시드는 **캐시된 초상화 + 직전 백그라운드 스캔의 기기 곡(`localArtistRows`)**만
  읽고, 전체 라이브러리 순회는 잡 안의 **`withContext(Dispatchers.Default)`**로 이동. `ArtistPhotos.attach`
  (저장된 초상화 읽기)도 IO 레인으로.
- `ArtistScreen`: `songs`(officialOnly+distinctBy), `playlistsWith`, `similar`를 첫 컴포지션이 아니라
  **`LaunchedEffect` + `Dispatchers.Default`**로 계산(첫 프레임은 히어로·이름·버튼만). 페이지가 카탈로그
  답으로 갱신될 때 목록이 깜빡이지 않도록 상태를 유지합니다.
- **유지**: "열자마자 뜬 사진이 다른 사진으로 안 바뀌고 고정된다" — `knownFace` 우선(`page.banner ?: knownFace
  ?: page.avatar`), 시드의 `avatar = banner = knownFace`, 히어로는 `Thumbs.highRes` + `allowHardware(false)`.

## 5. 유지

- v2.15.33 Mochy 단일 시트 구조·수식(`collapsedAlpha`, `contentAlpha`, `backdropAlpha`), v2.15.32·31·30 아티스트
  변경(다크 대비 0.80/0.64/0.26, `PageBottomScrim`, 상태바 띠, `ArtistSurfaceCache`), 4B/클래식/바이닐 3스타일,
  `GlassBarStyle` 블러 통일, 백업/복구, 릴리스 서명 키.

## 6. 테스트

`V21534Test` 신규: 버전 핀 2.15.34/89, 시트 드로잉 순서(`sharedContent → background → collapsedContent →
content → overlayContent`)와 옛 순서 부재, 전 구간 빈 껍데기 없음(0.001 스텝 `shellAlpha ≥ 0.45`, 바/페이지가
0.45 미만인 구간은 backdrop이 불투명), p = 0 유리 마운트·`pillGlassAlpha = 1`(기울기 0)·유리 알파 배선, 스프링
`visibilityThreshold = 0.0005`(실제 감쇠 시뮬레이션으로 도착 잔차 ≤ 0.0005 = 0.4px·마지막 프레임 스텝 < 0.002),
닫힘 `0.05 → 0` 전 구간 연속·단조, 미니 바 패딩과 `miniCoverLocal` 0px, 아티스트 열림 경로의 메인 스레드
차단(동기 `fromLibrary`·`ArtistSeed`·`toSoftware`·`runBlocking`·`Mutex`·I/O) 부재와 사진 고정 유지,
V21519~V21533 회귀 핀 유지.

> 빌드 검증: GitHub Actions `Build VeloMusic APK` 성공(커밋 `4b6a488`). 단위 테스트(`V21534Test`)는 이
> 작업 환경의 2GB 데이터 세그먼트 한도로 로컬 Gradle JVM이 실행되지 못했고, 저장소의 CI 워크플로에는
> 테스트 단계가 없어(워크플로 파일 쓰기 권한 없음) 이 환경에서 실행하지 못했습니다.
