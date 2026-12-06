# VeloMusic proxy Worker

VeloMusic 웹(`https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/`)이
브라우저에서 직접 부를 수 없는 것들을 대신 불러 주는 Cloudflare Workers 서비스입니다.
무료 플랜(하루 10만 요청)에서 돌고, 주소는 `https://velomusic-proxy.helpaboutflux.workers.dev` 입니다.

| 경로 | 하는 일 |
| --- | --- |
| `GET /health` | 살아 있는지 확인 |
| `GET /chart/kr?limit=100` | 한국 차트. 멜론 실시간 차트 → 지니 → Apple Music 한국 차트 순으로 시도하고, 실제로 읽은 출처를 `source`/`label`로 같이 돌려줍니다 |
| `GET /yt/search?q=&limit=` | 유튜브 검색(InnerTube) → 재생 가능한 영상 목록 |
| `GET /yt/match?title=&artist=&duration=` | 곡 하나에 가장 맞는 유튜브 영상을 서버에서 골라 줍니다(아트트랙·공식 음원 가점) |
| `GET /yt/related?...` | 비슷한 영상 |
| `GET /yt/stream?id=` | 오디오 스트림 정보(진단용). `ok`가 true일 때만 직접 재생이 가능합니다 |
| `GET /yt/audio?id=&itag=140` | 전체 음원 중계. `Range`를 그대로 넘겨 받아 206으로 돌려줍니다 |
| `GET /lyrics/lrclib/search|get` | LRCLIB 가사 |
| `GET /lyrics/netease?title=&artist=&duration=` | NetEase — 검색 결과에서 곡(제목·아티스트·길이)을 골라 `lrc` + `yrc`(단어별) + `tlyric` |
| `GET /lyrics/kugou?title=&artist=&duration=` | KuGou — KRC(음절별)를 받아 XOR+zlib 복호화해 텍스트로, 없으면 LRC |
| `GET /lyrics/apple?s=&a=` | Apple Music TTML(공개 캐시에 있는 곡만, 없으면 `needsKey`) |
| `GET /lyrics/ovh?title=&artist=` | lyrics.ovh 가사 |
| `GET /proxy?url=` | 허용 목록에 있는 호스트만 중계 |

## 유튜브 전체 음원에 대해 (2026-12-06 확인)

`/yt/audio`는 구현되어 있지만 지금은 유튜브가 Cloudflare(데이터센터) IP에서 오는
player 요청을 `LOGIN_REQUIRED — 로그인하여 봇이 아님을 확인하세요`로 거절합니다.
ANDROID_VR·IOS·ANDROID·TV·WEB·MWEB·WEB_REMIX, `youtubei.googleapis.com`, watch/embed 페이지,
`get_video_info`까지 모두 같은 응답이었고, Piped·Invidious 공개 인스턴스도 살아 있는 곳이 없었습니다.
그래서 웹은 유튜브 IFrame 재생을 기본으로 쓰고, 워커 중계는 유튜브가 다시 허용할 때를 위해
`설정 → 직접 스트림(실험)` 뒤에 남겨 두었습니다.

## KuGou KRC (2026-12-06)

브라우저는 `krcs.kugou.com`·`lyrics.kugou.com`의 CORS 헤더가 `acsing.kugou.com`만
가리켜 가사 파일을 읽을 수 없습니다. 그래서 Worker가 검색 → 후보 → 다운로드까지 하고,
`krc1` 헤더 뒤의 zlib 스트림을 고정 16바이트 키로 XOR 해제한 뒤
`DecompressionStream('deflate')`로 풀어 텍스트로 돌려줍니다. 이 파일이 음절별
타임스탬프를 갖고 있어 웹에서도 앱과 같은 단어별 가사가 나옵니다. NetEase 검색은
같은 이름의 다른 가수·리믹스가 먼저 오므로 제목·아티스트·길이를 점수로 골라냅니다.

## 배포

```bash
CF_API_TOKEN=... python3 deploy.py
```

`deploy.py`가 `worker.js`를 `PUT /accounts/<id>/workers/scripts/velomusic-proxy`로 올리고
`workers.dev` 서브도메인을 켭니다. 계정 ID는 스크립트 안에 있습니다.
