# VeloMusic 2.15.8 — 배터리 절전 근본 패치

민중님 제보: `"배터리를 너무 많이 잡아먹는데 어떻게 수정할 수 있을까"`, `"앱을 꺼도 많이 닳아"`.
갤럭시 배터리 화면: **VeloMusic 화면에 표시 8분 → 12.2%** (1위), YouTube 30분 3.6%, Roblox 11분 4.2%.

원인은 기능이 아니라 **일을 하지 않는데도 계속 깨어 있던 루프와 애니메이션**이었다. 재생·화면·설정 조건에 맞춰 각 루프를 멈추고 다시 켜도록 바꿨다. 기능·디자인·백그라운드 재생 품질은 그대로다.

## 1. 재생 엔진 루프 (`PlaybackManager.kt`)
- **2초 무한 루프 2개(워치독·청취 티커)** 는 서비스가 떠 있는 동안 일시정지·대기 중에도 영원히 돌았다.
  - 이제 `syncLoops()`가 서비스 플레이어의 `onIsPlayingChanged`·`onPlayWhenReadyChanged`·`onPlaybackStateChanged` 때마다 상태를 보고:
  - **워치독**은 `playWhenReady && (BUFFERING || IDLE)`일 때만(스트림이 조용히 죽었거나 버퍼링 중일 때만) 돈다. READY·일시정지·종료 시 즉시 취소.
  - **청취 티커**는 `isPlaying`일 때만 돈다. 멈추면 즉시 취소하고 그때까지 들은 시간을 라이브러리에 기록.
- **4초 세션 저장 루프**: 앱만 열어도 시작해 프로세스가 사는 내내 대기열 JSON을 4초마다 다시 썼다.
  - 이제 **화면이 앞에 있거나 음악이 실제 재생 중일 때만** 돈다(백그라운드 재생 중에는 15초 간격). 노래·행·재생 상태·초가 그대로면 파일을 쓰지 않는다(`persistSessionIfChanged`).
- 앱이 백그라운드로 가면 `PlaybackManager.onBackground()`가 화면 전용 루프를 정리한다.

## 2. 백그라운드 서비스·WakeLock (`PlaybackService.kt`)
- `setWakeMode(C.WAKE_MODE_NETWORK)`는 백그라운드 스트리밍 품질을 위해 유지한다. media3 `ExoPlayerImpl.updateWakeAndWifiLock`이 **`playWhenReady && (BUFFERING || READY)`일 때만** CPU WakeLock·Wi-Fi Lock을 잡고 일시정지·IDLE·ENDED에서 즉시 푼다.
- **`onTaskRemoved`**(최근 앱에서 스와이프 제거): 이제 실제로 소리가 나거나 첫 버퍼를 받는 중(`isPlaying || BUFFERING`)일 때만 서비스를 유지한다. 일시정지·정지 상태면 `pause()`·`stop()` 후 `stopSelf()`로 프로세스와 루프를 확실히 끝낸다.

## 3. Velo Connect 폴링 (`RemoteControl.kt`)
- 스위치가 꺼져 있어도, 로그아웃 상태여도 `while (true)`로 3.5초(전면)/20초(백그라운드)마다 계속 깨어났다.
- 이제 `PowerPolicy.remotePollNeeded`로 **스위치 켜짐 + 로그인 + (화면이 앞에 있음 || 음악 재생 중)** 일 때만 루프를 돌린다. 그 밖에는 루프 자체를 취소하고, 설정 변경·전면 복귀·재생 상태 변경(`reconcile`) 때 다시 판단한다.
- 백그라운드에서 일시정지하면 폴링이 완전히 멈춘다.

## 4. 팔로우 아티스트 소식 (`FollowNews.kt`)
- 프로세스 전체에 `while (true){ check(); delay(6h) }` 루프가 있던 것을 없앴다. 앱을 열거나 전면으로 올 때만 `checkNow`(6시간 간격 제한은 그대로)로 확인한다.

## 5. 업데이트 확인 (`UpdateWatcher.kt`)
- WorkManager 주기 **15분 → 6시간**. 제약에 **`setRequiresBatteryNotLow(true)`** 추가(네트워크 연결 조건 유지).
- `ExistingPeriodicWorkPolicy.UPDATE`로 바꿔, 기존 15분 작업이 남아 갱신되지 않는 문제도 막았다. 첫 실행 지연 10분.

## 6. 홈 위젯 (`VeloWidgets.kt`, `VeloApp.kt`)
- 위젯이 **하나도 설치되지 않았거나**, 앱이 백그라운드이고 **화면이 꺼져 있으면** `updateAppWidget`을 전혀 하지 않는다(`widgetCount`, `PowerPolicy.widgetRedrawNeeded`). 상태 읽기·RemoteViews 생성도 시작하지 않는다.
- 화면이 다시 켜지면 `ACTION_SCREEN_ON` 리시버가 위젯을 갱신한다(매니페스트 리시버 불가라 동적 등록).

## 7. UI / GPU 절전 (디자인·감성 유지, 낭비만 제거)
- **플레이어 배경 캔버스**: `rememberInfiniteTransition` 3개가 일시정지·백그라운드 중에도 매 프레임 돌던 것을, **곡이 재생 중이고 화면이 앞에 있을 때만** 프레임 시간으로 누적하는 방식으로 바꿨다. 멈추면 그 자리에서 얼었다가 이어서 움직인다.
- **MochySeekBar `mochySeekGlow`**: 재생 중일 때만 무한 트랜지션을 구성한다.
- **CanvasVideo**: 음소거 루프 영상이 백그라운드/화면 꺼짐에서도 디코딩되던 것을 화면 활성 조건으로 멈춘다. 400ms 폴링도 첫 프레임 준비까지만 돈다.
- **Position.kt** (재생바 시계): 일시정지 시 500ms 타이머가 백그라운드에서도 깨어나던 것을 화면 활성 시에만 돌게 했다.
- **실험실 공간 음향·서라운드 시각화**: 스위치가 꺼져 있을 때도 26초/40초 무한 회전하던 것을 활성일 때만 애니메이션한다.
- **Velo Connect 카드 재생 막대·홈 배너 자동 넘김·CastSheet 800ms 폴**: 현재 보이는 탭·화면일 때만 돈다.

## 공통 규칙
- `util/PowerPolicy.kt`: 워치독·청취 티커·세션 저장·Velo Connect 폴링·위젯 갱신·업데이트 주기를 순수 함수로 모아 테스트로 고정했다.

## 테스트
- 신규 `V2158Test` 추가, 기존 버전 단언 갱신, 전체 비네트워크 단위 테스트 통과.
- 버전 2.15.8 (versionCode 63).
