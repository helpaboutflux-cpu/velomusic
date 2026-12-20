# VeloMusic 2.15.5 — 플레이어 글래스 버튼 · 가사 가독성 · 아티스트·빌보드·재생 안정화

## 1. 플레이어 버튼 배경 통일 (하트의 반투명 톤)
민중님 제보: "플레이어 버튼들을 저기 하트 아이콘의 배경과 통일해줘 지금은 너무 하얀색이야" / 밝은 배경 곡 스크린샷: "밝은 배경에서는 하트까지 포함한 모든 원형 버튼이 흰색으로 떠서 배경과 대비가 약해진다"
- `PlayerControl` 토큰 신설(라이트: 잉크 12% `0x1F0D0D12`, 다크: 흰색 12% `0x1FFFFFFF`), `PlayerPanel`(라이트 52% 화이트 / 다크 15% 화이트) 추가.
- 플레이어 시트의 모든 컨트롤(`하트`·`⋮`·`⌄`·`⏮`·재생/일시정지·`⏭`·대기열 도구·하단 알약·스와이프 힌트)을 같은 글래스 톤으로 통일하고 0.8dp 잉크 14% 헤어라인 테두리를 더해 밝은 앨범 위에서도 버튼 경계가 또렷하게 보이게 함. 재생/일시정지 메인 키의 단색 흰 배경·어두운 아이콘 제거. Velo UI 탭 모션 유지.
- 가사 설정/출처/싱크 패널·안내 토스트는 `PlayerPanel` 글래스로 복원, `다른 출처` 펼침 시 화면 높이 48%(220~430dp) 안에서 끝까지 스크롤.

## 2. 가사 타이포그래피
민중님 선택: "Pretendard 유지하고 자간·줄간격만 좁히기" + "볼드도 적용해줘"
- 가사 줄 `FontWeight.Bold`, `letterSpacing -0.85sp`, `lineHeight 33sp`(기존 38sp), 줄 간 세로 여백 축소.
- 번역 줄 `letterSpacing -0.35sp`, `lineHeight 18sp`, 번역 간격 40% 축소.

## 3. 중국어 가사 크레딧 한글화
민중님 제보: "그리고 저 중국어는 어떻게 못바꾸나" (Kugou `词 : 정중식 / 曲 : 정중식 / 编曲 : 우주비`)
- `LyricCredits.ko`: 줄 시작 크레딧 라벨(`词·作词·曲·作曲·编曲·制作·混音·母带·吉他·贝斯·鼓·和声·录音·人声·弦乐·钢琴·键盘…`, 번체 포함, `/` 조합 포함)을 한국어(`작사·작곡·편곡·프로듀싱·믹싱·마스터링·기타·베이스·드럼·코러스·녹음…`)로 치환. Kugou LRC/KRC·QQ·NetEase LRC 파싱에 적용, 가사 본문은 그대로.

## 4. 가사 싱크 조절 길게 누르기
- `-0.5 / -0.1 / +0.1 / +0.5` 칩을 누르고 있으면 즉시 1회 + 300ms 뒤부터 100ms 간격 연속 반복, 손을 떼면 정지.
- 근본 원인이던 stale `userOffset` 캡처를 `LibraryStore.nudgeLyricOffset`으로 수정.

## 5. 대기열 드래그 순서 변경 수정
민중님 영상 제보: Celebrity를 위로 끌면 BiiiG와 겹친 채 멈추고 순서가 바뀌지 않음
- 드래그 중에는 LazyColumn 슬롯을 바꾸지 않고 `graphicsLayer.translationY`로만 행을 따라 이동, 손을 놓을 때 `QueuePolicy.targetSlot`·`reordered`로 한 번에 재배치 + `PlaybackManager.moveQueueItem`. 드래그 핸들의 pointerInput이 끊기던 문제와 `moveQueueItem`이 호출되지 않던 문제를 함께 해결.

## 6. 스크롤이 탭으로 오인되던 문제
민중님 제보: "스크롤 하는데 잘못 인식해서 탭하는 경우가 많아"
- ArtistScreen·Magazine·MusicHomeScreen·MeArtistSections·대기열 행의 `detectTapGestures`를 표준 `tapOrLongPress`(`combinedClickable`/`clickable`, 터치 슬롭·소비 규칙)로 교체.

## 7. 아티스트 페이지 (YouTube Music 우선)
- `InnerTube.artistChannelId` + `musicArtist`: YouTube Music 아티스트 페이지에서 인기곡·앨범·영상·관련 아티스트·공개 재생목록을 한 번에 읽어 즉시 표시하고, `VLOLAK5uy_…` '모든 노래' 플레이리스트로 전체 곡 목록(예: 24kGoldn 93곡)을 이어서 채움. 다른 아티스트를 누르면 진행 중이던 이전 요청을 취소.
- 비슷한 아티스트는 YouTube Music `팬이 좋아할 만한 다른 아티스트`를 최우선(`ArtistCatalog.similarArtists(related=…)`), 공개 재생목록 섹션은 YouTube Music 재생목록으로 복원. 스토어(iTunes) 응답은 느릴 때 뒤에서 보강.

## 8. 빌런의 앨범 `Home Sweet Home` 저장 매핑 수정
- 기억된 공식 음원에 실제 후보의 크레딧(`Track.uploadArtist`, `Entry.credited`)을 저장하고, 크레딧 없는 구버전 엔트리는 무시. 마이그레이션 `migrated_v8`/`forgotten_v8`으로 기존 매핑을 비움.

## 9. 앱 업데이트 후 LK 계정 로그아웃 수정
- `LkAuth.token()`: 서버가 refresh token을 명시적으로 거부(400/401/403)한 경우에만 세션 삭제. 네트워크 오류·타임아웃·429·5xx는 세션을 지우지 않고 다음 시도에 갱신. 대기 시간 15초로 확대, refresh token 미회전 시 기존 값 유지.

## 10. 빌보드 HOT 100 차트
- `ChartSource.Billboard` 추가, 공개 주간 JSON 피드(`mhollingshead/billboard-hot-100/recent.json`) → `billboard.com/charts/hot-100/` 폴백 파서. 1~100위를 iTunes 아트워크·재생시간으로 짧은 예산 안에서 보강.
- TOP 100 화면 우상단 출처 라벨을 탭하면 멜론 → Apple Music → 빌보드 순환. 설정에서도 선택 가능.

## 11. 나 탭 설정 아이콘 복원
- `HeaderCircleButton(..., classicGlyph = true)`: v2.15.3까지 쓰던 톱니바퀴(`VeloIcons.Settings`) 원본 벡터로 되돌림.

## 12. 플레이어 스와이프 커버 상승 모션
- 편집한 페이지 순서와 방향에 관계없이 플레이어에서 어느 페이지로 넘어가도 커버가 헤더로 위로 올라가는 모션이 시작되도록 `previousView` 기준으로 재정리.

## 13. 탭하면 즉시 재생
- 이미 재생 가능한 YouTube Music 카탈로그 행은 매칭을 기다리지 않고 즉시 재생. `ITunes.koreanForQuick`(1.2s)·`searchQuick`(7s) 하드 타임아웃으로 스토어 지연이 재생을 막지 않게 함. `PlaybackManager.pendingAutoPlay`로 준비되면 반드시 play 시작, 버퍼링 중 재생 상태 표시 고정.

## 14. 공식 음원 우선 (뮤직비디오 배제)
- `OfficialAudio.isMusicVideo` 신설, VEVO·유통사 비-오디오 업로드는 tier 1, 공식 오디오와 동일 tier에서 뮤직비디오는 후순위. YouTube Music `SONGS` 검색은 `ATV`(공식 음원) 행을 `OMV`(뮤직비디오)보다 우선.

## 15. "음원 DB가 응답하지 않아" 검색 폴백 보강
- YouTube Music 검색 1회 실패 시 재시도, iTunes 하드 타임아웃 재시도, Deezer 공개 검색 API(`net/Deezer.kt`)를 공식 카탈로그 폴백으로 추가한 뒤에만 일반 YouTube 검색으로 내려감.

## 테스트
- `V2155Test` 추가, 전체 비네트워크 단위 테스트 통과, 버전 `2.15.5`(60) 단언 갱신.
