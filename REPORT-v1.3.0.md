# VeloMusic Web 1.3.0 — 가사·Connect·공식음원

2026-12-06. 앱(v1.7.5)의 가사 파이프라인을 웹에 그대로 옮기고, 가사 탭 이동, 첫 실행
광고 차단 안내, Velo Connect v1.8.0 규격 정합, 아티스트 공식 음원 필터를 넣었습니다.

## 1. 가사 — 앱과 같은 제공처, 단어별까지

| 제공처 | 웹 1.2.0 | 웹 1.3.0 |
| --- | --- | --- |
| KuGou | 버림(“krc 복호화 불가”) | **KRC 음절별** — Worker가 검색→후보→다운로드→XOR+zlib 복호화 |
| NetEase | `songs[0]`의 LRC (다른 가수·일본어판이 먼저 오기도) | 제목·아티스트·길이 점수로 곡을 고르고 `yrc` 단어별, 없으면 LRC |
| Apple Music | 없음 | TTML(공개 캐시에 있는 곡만, 없으면 “키 필요”) |
| LRCLIB | 줄별 | 줄별(길이 35초 이상 어긋나면 타이밍만 버리고 가사 유지) |
| lyrics.ovh | 줄만 | 줄만 |
| 영문 원제/한글 제목 | 없음 | iTunes 미국 스토어에서 같은 녹음(±4초)의 다른 표기를 찾아 병렬 조회 |
| 크레딧 줄 | 그대로 노출 | `作词/作曲/编曲/Lyrics by…` 줄 제거 |

모든 제공처를 동시에 묻고 **첫 답을 바로 그리고**, 단어별 파일(KRC·yrc·TTML)이 오면
그 위에 갈아 끼웁니다. `가사 출처` 목록에 제공처별 `단어별/줄별/동기화되지 않음/가사 없음/키 필요`가
나오고, 하나를 골라 그 출처만 쓸 수 있습니다.

실측(라이브 Worker): `좋은 날/IU` → KuGou `krc`, 43줄·430단어 스팬. `Magnetic/ILLIT`
→ KuGou KRC 65줄(크레딧 3줄 제거 후 62줄·336단어). `Ditto/NewJeans` → KuGou 공식 KRC.

## 2. 가사 줄을 눌러 그 부분으로 이동

줄마다 `role=button`·`data-t`를 두고, 누르면 설정된 싱크 보정을 반영한 위치로
`Player.seek(t)` 후 멈춰 있으면 재생을 시작합니다. 줄 전체가 초당 진행에 맞춰 차오르고,
단어 타이밍이 있으면 단어별로 채워집니다.

## 3. 곡을 간헐적으로 못 찾던 문제

- Worker `/yt/search`: InnerTube 클라이언트 `ANDROID_VR → WEB → ANDROID`를 바꿔 가며
  재시도, 빈 답은 캐시하지 않음. `/yt/match`: 질의 4종 × 2패스(fresh), 실패는 10분만 기억.
- 브라우저: `/yt/match`를 두 번(fresh) 묻고, 그래도 없으면 `/yt/search` 결과를 직접 점수
  매겨 고름. `resolveAndPlay`도 420ms 뒤 한 번 더 시도한 다음에야 미리듣기로 내려감.
- iTunes 검색: `lang`을 뺀 같은 검색과 스토어 순회를 재시도하고 10분 캐시.

## 4. Velo Connect v1.8.0 규격

- 발행 행: `velomusic:now:web-<id>`, `v:2`, `queueList`는 **대기열 0번부터**(최대 60),
  `queue`=전체 길이, `queueIndex`=현재 인덱스 — 앱 `RemoteNow.toJson()`과 같은 모양.
- 곡 점프: 웹→폰 명령에 `index`와 `trackId`를 함께 씀(앱은 index를 읽고, 웹은 trackId를 우선).
  폰→웹은 index만 와도 `published[index]`→id→대기열에서 찾아 이동.
- 카드의 현재 곡 표시는 `queueIndex` 기준, 진행바는 마지막 발행 위치에 경과 시간을 더해
  1초마다 움직입니다. `play`는 곡이 없는 브라우저에서도 대기열의 현재 행을 시작합니다.

## 5. 첫 실행 광고 차단 안내

`localStorage.velomusic.adblockTip.v1` 플래그로 1회만. 닫기/확인 두 버튼, 배경 블러 모달.
설정 → 재생 → “광고 차단 안내 · 다시 보기”로 다시 열 수 있습니다.

## 6. 아티스트 페이지 공식 음원만

유튜브 쪽은 아티스트 본인/공식 선반(`- Topic`, VEVO, Official)만 받고, 커버 채널·일반
영상(MV·티저·직캠·챌린지·스피드업·라이브)은 제외합니다. 일반 유튜브 영상 섹션도 없앴습니다.

## 검증

- `test_v130.py` (Playwright, 모든 외부 서비스 모의): 첫 실행 모달 1회, KuGou 단어별
  22+ 스팬, 줄 탭 시크(8.0초)와 재생 시작, 제공처 목록 상태, LRCLIB 선택 전환, 카드
  `queueIndex` 강조, 웹→폰 jump(trackId), 웹 발행 행 스키마, 폰→웹 trackId 점프,
  아티스트 공식 필터, 매칭 재시도, 새로고침 후 모달 없음, **pageerror 0** — 전부 통과.
- 실네트워크 스모크(모바일 390×844, 태블릿 1024×1366): KuGou 단어별 336~430스팬,
  30.67초 줄 탭 → `seek 30.67`, pageerror 0.
- Worker `velomusic-proxy` v1.3.0 배포·라이브 확인: `/health`, `/lyrics/kugou`,
  `/lyrics/netease`, `/lyrics/apple`, `/yt/match`.

## 남은 제약

- Apple Music은 공개 캐시에 없는 곡이 `401 API key required` → “키 필요”로 표시만.
- 유튜브 IFrame 광고는 페이지가 없앨 수 없음(그래서 광고 차단 안내).
- 폰 앱 v1.7.5의 `jump`는 index만 읽음 — 웹이 index와 trackId를 함께 보내므로 호환.
