# VeloMusic 웹 — 2026-12-06 업데이트 (v1.1.4)

## 이번에 바뀐 것
- **한국 차트**: Cloudflare Worker `velomusic-proxy`의 `/chart/kr`가 멜론 실시간 차트를 긁어 100곡을 돌려줍니다(지니 → Apple 한국 차트 폴백). 브라우저의 iTunes 한국 RSS가 비어 있어 일본 차트로 떨어지던 문제가 사라졌고, 라벨은 실제 출처(`멜론 실시간 차트`)를 씁니다.
- **검색·매칭**: 유튜브 검색과 곡→영상 매칭을 워커(InnerTube, ANDROID_VR)가 합니다. 한 번의 `/yt/match`로 끝나고 아트트랙·공식 음원에 가점을 줍니다.
- **가사**: NetEase 가사를 워커 중계로 받습니다(공용 CORS 프록시 제거).
- **재생**: 유튜브 IFrame에 `allow="autoplay; encrypted-media"`를 붙여 모바일에서 바깥 버튼으로도 소리가 나게 했고, 광고 재생 중에 '응답 없음'으로 오판해 미리듣기로 떨어지던 로직을 없앴습니다. 진행바 위치·길이가 갱신되지 않던 `safe(pl.getCurrentTime)` this 바인딩 버그도 고쳤습니다. 차트 곡은 재생 시 iTunes에서 30초 미리듣기를 확보해 폴백이 비지 않습니다.
- **직접 스트림**: `/yt/audio`(Range 지원 전체 음원 중계)는 완성했지만 유튜브가 Cloudflare IP의 player 요청을 `LOGIN_REQUIRED`로 막아 지금은 동작하지 않습니다. `설정 → 직접 스트림(실험)`(기본 꺼짐) 뒤에 두었습니다.

## 남은 제약
- 유튜브 전체 재생은 IFrame 경로만 가능하고, 수익화된 영상은 광고가 나옵니다. 워커에서 전체 음원을 받아 오는 길은 유튜브의 데이터센터 차단이 풀려야 열립니다.
- 상세 근거와 엔드포인트는 `proxy/README.md`.

---

# VeloMusic 웹 — 완료 보고 (v1.0.13)

## 결과
- **라이브**: https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/
- **소스**: `work/velomusic-web` (정적 HTML/CSS/JS, 빌드 없음). 같은 소스를 `helpaboutflux-cpu/velomusic` 저장소 `web` 브랜치에도 올려 두었습니다.
- **스크린샷**: `work/velomusic-web/screenshots/`
  - 데스크톱: `desktop-home.png`, `desktop-home-1280.png`, `desktop-home-top100.png`, `desktop-library.png`, `desktop-playlist.png`, `desktop-player.png`, `desktop-lyrics.png`, `desktop-youtube.png`, `desktop-shorts.png`, `desktop-search.png`, `desktop-me.png`
  - 모바일(390): `mobile-home.png`, `mobile-library.png`, `mobile-playlist.png`, `mobile-player.png`, `mobile-lyrics.png`

## 구현한 것
- **홈**: 오늘의 나만의 믹스 히어로(생성한 흑백 이미지 + 사운드 웨이브), 자주 듣는 아티스트(원형·흑백), 최근 재생, TOP 100(2줄), 좋아하는 곡과 비슷한 추천.
- **검색**: 음악(iTunes) · 유튜브(Piped) · 아티스트 · 가사(LRCLIB) 4탭, 실시간 결과, 앨범/아티스트 카드.
- **보관함**: `전체·음악·유튜브` → **내 플레이리스트 → 좋아요(최대 5) → 최근 기록(최대 5)**, 모두 보기. 재생목록 4분할 커버 + 상세 페이지 멀티컬러 블러(리스트 뒤까지 페이드), 트랙 표(#/제목/앨범/시간), 끌어서 순서 변경, 이름 변경·삭제·담기.
- **유튜브**: 홈(트렌딩 KR·K-POP 뮤직비디오·라이브·쇼츠), 구독(채널 검색 후 선택해 추가, 채널 페이지 30개 영상, 새 영상 피드), 쇼츠(검색 후 세로 피드 + iframe), 영상 화면(oEmbed 메타 + iframe).
- **나**: LK 계정 카드(비밀번호·6자리 메일 코드·Google 리다이렉트), 동기화 상태, 이번 달 기록, 통계(아티스트/곡/장르/유입 경로), Recap, Moment, 설정(테마/자동재생/미리듣기 폴백/가사 번역/단어별 가사/싱크 초기화/데이터 초기화).
- **플레이어**: 데스크톱 2단(왼쪽 커버·컨트롤·볼륨·가사 출처, 오른쪽 가사), 모바일 세로 1단. 풀블러 배경, 하트/더보기 시트, 진행바 시크, 셔플·반복, 대기열 드래그, Media Session.
- **가사**: LRCLIB 싱크 → lyrics.ovh → NetEase(릴레이) 순, 단어별 채움(싱크 없으면 줄 안에서 보간), 자동 스크롤, 한국어 번역 79줄까지 확인, 제공처 선택, 곡별 ±0.2/0.5초 보정.
- **재생 3단**: Piped 오디오 스트림 → `<audio>` 직접 재생, 실패 시 유튜브 IFrame API, 유튜브가 막으면 iTunes 30초 미리듣기.

## 디자인 반영
- 확정된 3개 시안을 그대로 따랐습니다: 사이드바 풀 하이트 + `V. VeloMusic` 로고 + 블랙 필 활성 항목 + `내 플레이리스트`(좋아요/오늘의 믹스/사용자 목록) + 하단 풀위드 프로스트 글래스 미니 플레이어.
- 홈 히어로는 시안과 같은 구도의 흑백 사진을 생성해 넣었고, 모노톤(픽셀 포인트 제거)·무그림자·헤어라인 보더 원칙을 지켰습니다.
- 보관함/플레이리스트는 4분할 커버 + 멀티컬러 블러가 표 뒤로 자연스럽게 사라지도록 페이지 레벨 워시로 구현했습니다.

## LK 동기화 (안드로이드와 호환)
- 같은 `soft-hub` Supabase(`dgqagaiaykmrmmyxqtol`)의 `user_sync_data` / key `velomusic:v1` / `SyncMerge` 규칙을 그대로 옮겼습니다.
- payload 키 검증: `v, savedAt, device, favorites, hiddenLikes, followedArtists, likedTimes, playlists, events, taste` — 안드로이드 `SyncMerge.toPayload`와 동일. 트랙 `id/title/artist/album/thumbnail/duration/kind/explicit/match`, 재생기록 `thumb/at/ms/dur/src/done/skip`, 취향 `hours/weekdays/sources`까지 일치.
- 곡 id를 안드로이드와 같은 `itunes:<trackId>`로 맞춰, 같은 곡의 좋아요가 기기 간에 하나로 합쳐집니다.
- 병합 테스트: 양쪽 좋아요·재생목록·재생기록·팔로우가 합집합으로 유지되는 것 확인.
- **미검증**: 실제 계정 비밀번호로 로그인→폰 데이터 왕복. 로그인 API 경로는 틀린 비밀번호에 Supabase가 “이메일 또는 비밀번호가 맞지 않습니다”를 돌려주는 것까지 확인했습니다.

## 검증 결과 (라이브, 헤드리스 크롬)
- 콘솔 pageerror 0 (유튜브 임베드의 compute-pressure 경고 1건만, 우리 코드 아님).
- 데스크톱 1280·1440, 모바일 390: 가로 오버플로 0(390=390), 탭바·미니 플레이어 정상.
- 검색 “아이유” 20행 → 클릭 → `#/player` → Blueming 매칭 → 실제 재생(샌드박스 IP에서는 유튜브 auth로 미리듣기 폴백, `mode:"direct"`, 재생 위치 증가), 가사 44줄·번역 79줄.
- TOP 100: 멜론 차트 100행, 라벨 “멜론 실시간 차트”.
- 기능: 좋아요, 플레이리스트 생성(이름 입력→상세 이동), 좋아요/최근 5개 제한, 유튜브 검색 28개, 가사 검색 20개, 아티스트 카드, 대기열 추가, 다크 테마 전환, 로그인 오류 메시지 정상.
- 쇼츠 검색 8개·iframe, 채널 추가(8개 후보→선택)→구독 피드 3개·채널 페이지 30개 영상.

## 제약·남은 것
- **유튜브 전체 재생**은 데이터센터 IP에서 `auth` 오류로 막혀 미리듣기로 폴백됩니다. 가정용 네트워크에서는 IFrame 전체 재생이 되고, Piped가 오디오 스트림을 주면 직접 스트림으로 재생됩니다. 실기기에서 확인이 필요합니다.
- **KuGou 가사**는 krc 복호화가 필요해 넣지 않았습니다(제공처 목록에도 없음). NetEase는 공개 릴레이가 막히면 자동으로 건너뜁니다.
- **유튜브 계정 로그인**(구독·좋아요 동기화)은 웹에서 지원하지 않습니다. 구독은 앱에 직접 더한 채널입니다.
- **쇼츠 피드**는 유튜브가 웹에 목록 API를 주지 않아 검색 기반 세로 피드로 대체했습니다.
- **별도 저장소** `helpaboutflux-cpu/velomusic-web` 생성은 GitHub 연동 권한(`createRepository`)이 없어 실패했습니다. 그래서 Soft Hub Pages(`cream-ai-hub-android/velomusic-web/`)에 배포했고, 소스는 `velomusic` 저장소 `web` 브랜치에 있습니다. 전용 저장소·Pages를 원하시면 저장소를 만들어 주시면 바로 옮길 수 있습니다.
- Google OAuth 로그인은 Supabase 허용 리다이렉트 목록에 이 주소가 등록되어야 동작합니다.

## 배포 방법
`cream-ai-hub-android`의 `gh-pages` 브랜치 `velomusic-web/` 폴더에 정적 파일을 복사해 푸시합니다. `index.html`의 `?v=`와 `sw.js`의 `CACHE`를 함께 올려 캐시를 갱신합니다. 현재 v1.0.13.
