# VeloMusic 2.9.3

백그라운드에서 앱이 꺼지던 **진짜 원인**을 실기기 로그에서 확인해 고치고, 저장·검색·보관함
정렬과 첫 재생 속도를 손본 업데이트입니다. `versionCode 40`.

로그(2026-12-09 18:54:42, 스레드 `main`, `VeloMusic v2.9.2`):

```
android.app.ForegroundServiceStartNotAllowedException
```

## 1. 백그라운드에서 앱이 꺼지던 원인 — 포그라운드 서비스 시작 제한

### 원인 (코드에서 확인)
- `PlaybackManager.play()`는 어떤 경로로 불리든 `ensureController()`로 재생 서비스를 깨웁니다.
  서비스가 아직 없으면 media3가 곡이 시작되는 순간 서비스를 **포그라운드로 승격**하는데,
  Android 12부터는 앱이 백그라운드일 때 이 승격이
  `ForegroundServiceStartNotAllowedException`으로 던져집니다. 이 예외는 main 스레드에서
  서비스 내부로 올라와 **앱을 그대로 종료**시켰습니다.
- 백그라운드에서 이 경로를 타는 곳이 실제로 있었습니다.
  - `RemoteControl`의 폴링 루프가 **다른 기기의 Velo Connect 명령**(next·jump·transfer·play·pause·toggle)을
    받아 `PlaybackManager.play/playPause`를 실행.
  - 홈 위젯(`WidgetActions`)의 재생 키 — 앱이 백그라운드이거나 프로세스가 새로 뜬 상태.
  - `DownloadService`/`ExportService`의 `startForegroundService`.
- 즉 “노래 듣다가 앱이 꺼짐”은 재생이 아니라 **백그라운드에서 서비스를 새로 깨우는 순간**이었습니다.

### 수정
- **`PlaybackService.onUpdateNotification()` 오버라이드**: 포그라운드 승격을 직접 감싸고
  `IllegalStateException`(= `ForegroundServiceStartNotAllowedException`의 부모)·`SecurityException`을
  잡아 **진단 로그에 남기고 재생은 계속**합니다. `onStartCommand`도 같은 방식으로 감쌌습니다.
- **시작 게이트(`StartGate`, `AppForeground`)**: 화면이 앞에 있거나(`ActivityLifecycleCallbacks`)
  서비스가 이미 살아 있으면 시작 허용, 둘 다 아니면 **시작하지 않고 보류**합니다. 보류된 재생은
  안내 문구(“앱을 열면 바로 이어서 재생합니다”)로 남기고 다음에 앱이 앞으로 나올 때
  `PlaybackManager.onForeground()`가 그대로 실행합니다. 위젯·Velo Connect 키가 앱을 죽이지 않습니다.
- **컨트롤러 바인딩 방어**: `MediaController.Builder(...).buildAsync()`를 try/catch로 감싸고,
  백그라운드 + 서비스 없음이면 애초에 붙이지 않습니다.
- **저장 서비스 방어(`ServiceStart`)**: `DownloadService`/`ExportService`의 시작과 `startForeground`를
  감싸, 거부되면 저장 행을 `실패`로 표시하고 안내를 남깁니다(‘저장 중’에서 멈추지 않음).
- **서비스 생존**: `android:stopWithTask="false"`를 추가하고, `onTaskRemoved`에서 **재생 중이면
  서비스를 유지**(정지 상태일 때만 종료)하도록 다시 확인했습니다. 최근 앱에서 밀어도 음악이
  끊기지 않고, 유지된 서비스는 새로 깨울 필요가 없어 위의 제한을 아예 만나지 않습니다.

## 2. 노래·플레이리스트 저장은 한 탭

- **검색 결과의 곡**: 각 행에 하트 키를 붙였습니다. 누르면 그 자리에서 보관함(좋아요)에 저장되고
  하트가 채워지며 토스트가 뜹니다. 메뉴를 열 필요가 없습니다.
- **플레이리스트**: 검색 결과의 목록 행과 ‘다른 사람이 만든 플레이리스트’ 카드에 **저장 키**를
  붙였습니다. 누르면 `MainViewModel.savePlaylistNow()`가 **이름·출처·시각을 즉시 기록**해
  보관함 맨 위에 올리고, 곡 목록만 백그라운드에서 같은 id로 채웁니다
  (`LibraryStore.savePlaylist` → `fillPlaylist`). 같은 목록은 두 번 저장되지 않습니다.
- 계정의 유튜브 재생목록 가져오기(`importPlaylist`)도 같은 방식으로 **즉시 생성 → 곡은 뒤이어**.

## 3. 검색 결과에서 저장해도 사라지지 않음

- 검색 결과 목록은 보관함 내용으로 거르지 않습니다. 저장한 곡은 하트가 채워진 채 **그 자리에
  그대로** 남습니다.
- 보관함의 자체 검색(`LibraryOrder.matches`)이 제목·아티스트·앨범에 더해 **`alias`(저장 당시의
  원문 표기)와 `match`(음원 검색어)** 까지 찾습니다. 검색에서 저장한 곡을 나중에 다른 표기로
  검색해도 찾힙니다. 저장한 플레이리스트도 이름과 수록곡으로 검색됩니다.

## 4. 보관함 최신순 — 추가한 플레이리스트도 위로

- 원인: `Playlist.isSynced`가 `sourceId`만 보고 참을 돌려줘서, **TOP 100·큐레이션·검색에서 저장한
  플레이리스트가 ‘유튜브에서 온 목록’으로 분류**됐습니다. 그래서 `내 재생목록`(음악 탭)에서 빠지고
  유튜브 탭으로 밀려나며, 보관함 검색에도 나오지 않았습니다.
- 수정: 계정 미러는 `pl_yt_` id뿐입니다(`LibraryOrder.isMirror`). 출처를 기억하는 저장 목록은
  **내 재생목록**에 속하고, `createdAt`/`updatedAt` 중 최신 시각으로 정렬해 **저장하자마자 맨 위**에
  옵니다(`LibraryOrder.own/newestFirst`). 나중에 들어온 곡으로 갱신될 때도 시각이 올라가 유지됩니다.

## 5. 첫 재생 속도

- 콜드 스타트 직후 복원된 세션의 **현재 곡 + 다음 2곡**을 `PlaybackManager.warmFirstPlay()`가
  미리 해석·버퍼링합니다(앱이 뜬 뒤 0.5초).
- 홈의 첫 섹션이 도착하면 그 **앞 3곡**을 `prefetchLater()`로 조용히 데워 둡니다(1.2초 뒤).
- 재생 엔진(`ensureController`)은 첫 프레임 직후(오프닝 모션과 동시에) 붙이고, 워밍은 그 뒤에
  겹쳐 돌아 첫 탭에서 서비스 연결·음원 조회를 기다리지 않습니다.

## 6. 추천·대기열 자동 프리페치

- `prefetchAround`가 `index + 1` 한 곡만 데우던 것을 **다음 4곡**으로 넓혔습니다(`Prefetch.AHEAD`).
- 카탈로그 행(음원 미해결)도 포함해, `resolveTrack`으로 **iTunes 매칭 → 스트림 해석 → 첫 1.5MB
  디스크 캐시**까지 미리 합니다. 한 개의 조용한 스레드에서 **순차 + 180ms 간격**으로만 요청해
  유튜브 주소 차단(봇 체크)을 부르지 않습니다. 기기 파일·중복·현재 곡은 제외합니다.

## 7. 배터리 최적화 바로가기 · 진단 로그 · `- Topic`

- 설정 > 재생 > **백그라운드 재생**에 “백그라운드 재생 보호”를 추가했습니다.
  `PowerManager.isIgnoringBatteryOptimizations` 상태를 보여주고(제한 없음/최적화됨), 누르면
  `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`(거부하는 기기는 앱 설정 화면)로 이동합니다.
  삼성 One UI가 오래 쓰지 않은 앱을 잠재워 생기던 끊김을 직접 해제하는 길입니다.
- **재생 진단 로그가 파일(`playback_log.txt`)에도 기록**됩니다. 서비스 시작/종료·최근 앱 제거·
  포그라운드 승격 거부·오디오 포커스 상실·크래시가 즉시 남고, 앱이 꺼졌다 켜져도 **직전 실행의
  마지막 14줄**이 로그 맨 위에 복원됩니다. 240줄로 자동 정리, 기기 밖으로 나가지 않습니다.
- 오디오 포커스(통화·다른 앱)와 이어폰 분리로 멈춘 경우도 로그에 구분해 남깁니다.
- 미디어 알림 채널(`velo_playback`, IMPORTANCE_LOW)을 직접 만들고 알림 id를 고정했습니다.
- **`- Topic` 꼬리표**: 저장/세션 복원 행의 아티스트가 `Mad Clown - Topic`처럼 유튜브 자동 채널
  이름으로 남던 것을 `Track.fromJson`에서 `ArtistNames.display()`로 정리합니다(미니 플레이어·알림 포함).

## 검증

- 단위 테스트 **556건 / 44개 클래스 통과, 실패 0 · 오류 0 · 건너뜀 0** (`V293Test` 12건 신규:
  보관함 분류·최신순, 한 탭 저장, 검색, 프리페치 선정, 시작 게이트, 승격 거부, 로그 파일, `- Topic`,
  배터리 문구).
- `assembleRelease` → `signing/velomusic-release.jks` 서명 → `apksigner verify` **Verifies** (v2).
- APK: `VeloMusic-v2.9.3.apk` · 14,468,736바이트 ·
  SHA-256 `bf1dbb2c039cf993069f3a518e47c9d10ff5e15e6f10ec0b94cc610df6b711e7`.
