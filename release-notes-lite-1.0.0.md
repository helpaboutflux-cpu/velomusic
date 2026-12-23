# VeloMusic Lite v1.0.0

가볍게, 데이터·배터리를 아끼며 듣는 별도 앱 **VeloMusic Lite** (`com.velomusic.lite`, 1.0.0 / code 1). 기존 VeloMusic(v2.15.8)과 함께 설치·사용할 수 있습니다.

## 남긴 것
- **YouTube 음원 검색·오디오 재생**: `YouTubeSource.musicSearch` / InnerTube 음원 검색과 v2.15.7 아티스트·길이 검증 게이트를 그대로 유지. 검색은 음악·가사·플레이리스트만.
- **백그라운드 재생**: `PlaybackService`, 미디어 알림, 대기열·반복·셔플, `EndlessQueue` 리필.
- **보관함·재생목록·좋아요·최근 기록**, 오프라인 오디오 캐시(Media3 `SimpleCache`).
- **단어별 가사(플레인 텍스트 하이라이트)** + 줄별 가사 폴백. 글자별 스윕·소프트 그라데이션 없이 단어 단위로 색만 바뀝니다. 55ms 스태거·스프링 확대·심도 블러·글로우 제거.
- **LK 계정 로그인·동기화**(백그라운드 폴링 없음).
- Velo 퍼플 `#7C3AED` 포인트 컬러, 라이트/다크 모드.

## 뺀 것
- 일반 YouTube 영상 기능 전부: 영상 플레이어, 채널·쇼츠·댓글·구독·YouTube 계정 웹뷰 로그인·YouTube 플레이리스트 저장, YouTube 탭.
- `Loop`, 공식 MV, `CanvasVideo`(무빙 커버 루프).
- Haze 실시간 블러·글래스모피즘: 떠 있는 바는 불투명한 단색 면, 배경은 정지 그라데이션. 큰 `.blur(..)` 배경 레이어 제거.
- Water Flow 시작/확장 비행 애니메이션: 앱은 홈으로 바로 열리고 플레이어는 즉시 나타납니다. 파티클·컨페티·장식용 무한 애니메이션 제거.
- Chromecast(Google Cast SDK), `Velo Connect`, `RemoteControl` 폴링, `Moment`·`Moment Shelf`·타임머신, `FollowNews`, 홈 화면 위젯 5종.
- `UpdateWatcher` 15분/6시간 주기 작업(WorkManager): 업데이트 확인은 설정의 수동 확인만. Lite는 `lite-v*` 릴리스만 확인합니다.
- 의존성: Haze, Cast SDK, WorkManager, Media3 UI 제거.

## 데이터·배터리
- 썸네일은 320×180 `mqdefault`(폴백 `default`), 아바타·아트워크도 작은 크기로 요청.
- 기본 음원은 가장 가벼운 m4a 스트림(설정에서 '최고 음질' 선택 가능).
- 백그라운드 주기 폴링 0회, v2.15.8 `PowerPolicy` 규율 유지.
