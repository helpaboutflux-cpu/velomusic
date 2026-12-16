# VeloMusic 2.14.9 (versionCode 54)

2026-12-16 · `com.velomusic.app` · R8 release (`isMinifyEnabled`, `isShrinkResources`, `proguard-android-optimize.txt`)

## 제보

"그냥 좀 버벅거려" → "처음 키면 괜찮은데" → "앱을 껐다가 다시 들어가면 버벅거려"

첫 실행에서는 데이터가 비어 있어 가볍지만, 사용 후에는 라이브러리·홈 캐시·취향 프로필이
가득 차 있어 **재실행/재진입 때마다 같은 무거운 계산을 처음부터 다시** 하거나, 같은
프로세스에서 Activity가 다시 만들어질 때 이전 요청·이전 홈 빌드가 그대로 재실행되는 것이
원인이었습니다. 진단에서 밝혀진 7가지를 모두 고쳤습니다.

## 바꾼 것

### 1. 단어 판별 핫패스 — 정규식 1회 컴파일 + 결과 메모

- `net/OfficialAudio.kt`: 영문 단어 판별(`countWord`)이 호출마다 `Regex(...)`를 새로 만들던
  것을 **object 초기화 시 1회 컴파일한 `Map<String, Regex>`**(`latinWordRegex`) 조회로 교체.
  트랙 한 줄이 `isOfficialMusic`을 통과할 때마다 100개 안팎의 정규식을 컴파일하던 비용이
  사라집니다. `titleShape`·`albumShape`·`isBilingualTitle`·`channelIsArtist`·`nameShape`·
  `sharesWord` 등 주변의 임시 정규식도 모두 `private val`로 미리 컴파일.
- `isInstrumentalRow`/`isOfficialMusic` 결과를 `(title|channel|artist[|songTitle])` 키로
  `ConcurrentHashMap`에 메모(상한 4,096, 넘으면 비움). 같은 행을 여러 단계·여러 재진입에서
  다시 판정하지 않습니다. 판정 규칙과 결과는 그대로입니다(동일성 테스트로 고정).
- `MainViewModel.recSections`: 섹션마다 한 번만 걸러 결과를 기억(`IdentityHashMap` 캐시)해
  `publish()`마다 페이지 전체를 다시 거르지 않습니다.
- `MainViewModel`의 `publish()`(취향 정렬·병합·필터)와 `quickPickSongs`/`freshPickSongs`를
  `withContext(Dispatchers.Default)`로 내려 메인 스레드는 결과 게시만 합니다.
- `data/Taste.kt`: `normalize`의 `Regex("\\s+")`를 1회 컴파일로 교체. `orderTracks`는 비교자
  안에서 점수를 반복 계산하던 것을 **트랙별 점수 사전 계산(DoubleArray)** 정렬로 바꿈.
- `ui/MusicHomeScreen.kt`의 `similarTracks`: artist 정규화 키를 미리 만들고, 아티스트
  선호도는 `HashMap` 조회 + 일치할 때만 한 번 계산하도록 변경.

### 2. `AppIntents` 일회성 요청 소비 후 초기화

- `MainActivity.kt`의 `AppIntents`에 `consume*` 함수를 추가하고 `ui/App.kt`의 9개
  `LaunchedEffect`(설정 열기·업데이트·Cream 가져오기·신고·Moment·YouTube Music 링크·오디오
  파일·음성 검색·위젯 재생)가 요청을 처리한 직후 값을 비웁니다(더 새로운 요청이 들어와
  있으면 건드리지 않음).
- 같은 프로세스에서 `MainActivity`가 재생성될 때 이전 링크가 다시 재생되거나 설정/업데이트
  화면이 다시 열리던 문제가 사라집니다. 작업이 중단(suspend)되는 두 처리(업데이트 대기,
  Cream 가져오기)는 컴포지션 스코프에서 실행해 값 초기화로 작업이 취소되지 않게 했습니다.

### 3. 홈 캐시 레이스 · 재진입 중복 재빌드

- `publishCachedHome`/`loadHome`이 각자 `cacheChecked` 플래그를 보고 캐시를 읽던 레이스를
  없앴습니다. 이제 둘 다 **하나의 `cacheJob`(Deferred)** 을 await하고, 캐시가 `_home`에
  반영되기 전에는 placeholder를 게시하지 않습니다.
- `data/HomeSession.kt`: 이 프로세스가 방금 만든 홈 페이지와 차트를 **90초 / 5분** 동안
  기억해, `MainActivity` 재생성 시 첫 프레임부터 그 페이지를 보여주고 네트워크 재빌드
  (차트·장르 믹스·빠른 선택·새로 들어보기·추천 검색)를 건너뜁니다. 강제 새로고침(`force=true`)
  은 기존대로 다시 빌드합니다.
- `loadCurationCards`: 홈 빌드와 `onForeground()`의 `refreshCuration`이 추천 플레이리스트
  검색을 **한 번만 공유**(진행 중이면 같은 Deferred, 15초 내 결과 재사용)하도록 통합.
- `data/ArtistPhotos.kt`: 아티스트 채널 초상(최대 200명)과 "이미 찾아본 이름" 집합을
  SharedPreferences(`velo_artist_photos`)에 영속화. 다음 콜드 실행에서 10명의 YouTube 채널을
  순차 재검색하지 않습니다. 답을 못 찾은 이름은 다음 실행에서 다시 시도합니다.
  (`VeloApp` 시작 스레드/`warmArtistPhotos`/`loadArtist`에서 attach)
- `VeloSync.start()`는 같은 프로세스에서 45초 안에 다시 호출되면 `syncNow()`를 반복하지
  않고, `PlaybackManager.warmFirstPlay()`는 60초 안의 재호출을 건너뜁니다.

### 4. `HomeCache` 무한 누적 방지

- `HomeCache.MAX_SECTIONS = 16` 상한을 두고 `save`에서 상한까지만 저장합니다.
- `HomeMerge.fill(shown, incoming, limit = MAX_SECTIONS)`은 새 응답이 이름을 더 이상 부르지
  않는 오래된 선반을 뒤쪽부터 먼저 버리고, 이번 응답의 선반은 항상 남깁니다.

### 5. 미니플레이어 10Hz 불필요 재컴포지션 제거

- `ui/Components.kt` `MiniPlayer`에서 쓰지도 않으면서 컴포지션에서 delegate를 읽던
  `rememberPlaybackPosition`과 사용하지 않는 `duration` 줄을 제거(일시정지 중 500ms 바인더
  호출 포함).
- `ui/App.kt` `LiveMiniPlayer`는 `PlaybackManager.state` 전체 대신 곡·재생 여부·길이만으로
  만든 `MiniBar` 플로우(`map` + `distinctUntilChanged`)를 구독해, 재생 중 1초마다 바뀌는
  `positionMs` 틱에 재컴포지션되지 않습니다. 화면 모습과 글래스 블러는 그대로입니다.

### 6. `StatsMemo.lastMonth` 동기 계산 제거

- `lastMonth`는 캐시가 없으면 빈 `MonthDigest()`를 돌려주기만 하고, 실제 계산은
  `rememberMonth`의 `LaunchedEffect` + `Dispatchers.Default`에서만 일어납니다. 새 프로세스
  첫 프레임에서 라이브러리 전체를 메인 스레드로 집계하던 경로가 사라졌습니다.

### 7. `PlaybackManager.detach()` 정리

- `detach()`에서 `watchdog`·`listenJob`·`sessionJob`을 취소하고 null로 되돌립니다. 서비스가
  끝난 뒤에도 2초 watchdog, 2초 청취 티커, 4초마다 30곡 대기열 JSON 직렬화+파일 쓰기를
  계속하던 잡들이 멈춥니다. 다시 attach/ensureController되면 새로 시작합니다.

## 유지한 것

- 썸네일 디코딩 크기/해상도는 건드리지 않았습니다.
- 유리 블러(`GlassBlurScale = 0.6f`, `realtimeBlur` 기본값 ON)와 디자인·기능은 그대로입니다.
- R8 최적화 빌드 설정(`proguard-android-optimize.txt`)과 서명 키(`CN=VeloMusic`)도 그대로.

## 검증

- 새 `V2149Test` 14건: 단어 규칙 동일성·정규식 1회 컴파일·행별 메모, `AppIntents` 소비 초기화,
  홈 캐시 await 레이스, `HomeSession` 재사용 창, `HomeCache` 상한·오래된 선반 정리,
  미니플레이어 playhead 제거, `lastMonth` 비동기화, `detach` 잡 취소, artist 사진 영속화,
  버전 2.14.9 고정.
- 기존 테스트 포함 전체 744건을 클래스 묶음으로 나눠 실행해 모두 통과했습니다.
  (이 작업 환경은 프로세스/스레드 상한이 빡빡해 큰 묶음에서 간헐적 `unable to create native
  thread`가 났고, 작은 묶음으로 나눠 재실행하면 모두 통과했습니다. 실시간 스트림 테스트 5개
  클래스도 이번에는 네트워크가 열려 통과.)
- APK 빌드·서명 검증 결과는 아래 배포 기록 참고.
