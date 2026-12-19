# VeloMusic 2.15.4 — 곡 매칭 수정 · 크롬캐스트 · Velo UI 키트

## 1. 곡 매칭 오류 수정
민중님 제보: "벨로 뮤직에서 릴타치의 눈을 틀면 다른 노래로 나오고 빌런의 앨범이라는 아티스트의 Home Sweet Home을 틀어도 다른 노래가 나와"

- **릴타치 — 눈**: iTunes 음원 행은 `눈 / 릴타치 & 호치키스`, YouTube Music 카탈로그는
  `눈 (Prod. by 기리보이) / 강현준(Lil tachi), 김호진(HOTCHKISS)`로 아티스트 표기가 다릅니다.
  - 아티스트 크레딧을 개별 이름으로 나눠 소리 나는 대로 비교(`OfficialAudio.creditParts`,
    `soundsAlike`, `sameArtistCredit`): 릴타치 ~ Lil tachi, 호치키스 ~ HOTCHKISS는 한 팀으로 인정.
  - YouTube Music 카탈로그 행(업로더 없음, `sourceChannel == null`)의 아티스트 표기를 업로더
    채널로 오인해 공식 게이트에서 탈락시키던 문제 수정(`ITunes.uploaderOf`).
  - 제목 비교를 단어 경계 기준으로 수정(`OfficialAudio.titleRelation`): `눈`이 `첫눈이 와 First
    Snow (SMTOWN)`의 `nun` 안에 들어 있다는 이유로 매칭되던 오탐 제거, `눈 2` 같은 속편은 다른
    곡으로 처리.
  - 결과: `눈 / 릴타치 & 호치키스` → `-ZZ90fD86ok` (눈 (Prod. by 기리보이)).
- **빌런의 앨범 — Home Sweet Home**: 대소문자·제목이 똑같고 조회수 2.2억인 G-DRAGON의
  `HOME SWEET HOME` 등 다른 아티스트의 동명곡을 배제.
  - 다른 문자(한글↔라틴)라도 이름이 소리 나는 대로 비슷하지 않으면 다른 아티스트로 판정
    (`OfficialAudio.contradicts`): `빌런의 앨범` vs `G-DRAGON`/`카더가든`은 모순으로 걸러지고,
    `아야츠노 유니` ~ `Ayatsuno Yuni`, `릴타치` ~ `Lil tachi`는 종전대로 같은 아티스트.
  - 결과: `Home Sweet Home / 빌런의 앨범` → `QOyq8u5FxH0`.

## 2. 크롬캐스트 (Chromecast)
- 기존 앱에는 **Google Cast SDK가 아예 없었습니다**(시스템이 이미 고른 라우트만 표시). 그래서
  캐스트 기기가 목록에 나타나지도, 세션이 열리지도 않았습니다.
- `play-services-cast-framework 21.5.0` 추가, `CastOptionsProvider`(Default Media Receiver
  `CC1AD845`)와 매니페스트 `OPTIONS_PROVIDER_CLASS_NAME` 메타데이터, R8 keep 규칙 추가,
  `ACCESS_WIFI_STATE`·`CHANGE_WIFI_MULTICAST_STATE`·`NEARBY_WIFI_DEVICES` 권한 선언.
- 오디오 기기 시트(`CastSheet`)에 **크롬캐스트** 섹션: 같은 Wi-Fi의 기기를 찾아 목록으로 보여 주고,
  탭하면 세션 연결(연결 해제 포함), 연결되면 지금 재생 중인 곡을 전송합니다.
- 스트림은 휴대폰의 googlevideo URL(IP·UA 결합 → 캐스트 기기에서 403) 대신 VeloMusic 릴레이
  Worker(`/yt/audio?id=<video>&itag=140`, Range 지원·CORS 허용)를 통해 보냅니다(`CastSupport.relayUrl`).
  - 참고: 이 환경에서 Worker의 `/yt/audio`는 YouTube `LOGIN_REQUIRED`로 막혀 있어(데이터센터 IP)
    실제 캐스트 재생은 실기기에서 Worker가 열려 있어야 확인됩니다.

## 3. Velo UI 키트 (Compose 경량 구현)
- **글꼴**: Pretendard 400·500·600·700 4단계를 번들(KS X 1001 한글+라틴 서브셋, 약 0.5MB×4)하고
  `VeloFont`로 테마 전체에 적용, 본문 500·카드/탭/버튼 600 이상 위계.
- **애니메이션 아이콘**: 검색(렌즈 팝+손잡이 28°), 하트(탄성+채움), 재생/일시정지 모프, 다운로드
  화살표 드롭, 체크 드로우, 알림 종 흔들림, 설정 기어 360°, 새로고침 한 바퀴, 공유/복사 등.
  `Animatable`을 **탭할 때만** 1회 재생(유휴 루프 없음), 값은 draw 레이어에서만 읽어 리컴포지션 없음.
  적용: 하단 탭·레일, 상단 검색/설정/새로고침 등 `IconAction`/`HeaderCircleButton`/`RoundGlassButton`,
  플레이어 재생/일시정지·좋아요.
- **모핑 검색**: 탐색 검색바 포커스 시 부드러운 확장·보라(`#7C3AED`) 포커스 보더·검색 렌즈 탭 모션.
- **모션 버튼**: `VeloFlowButton`(주 버튼 1개만 `#7C3AED` 단색, 누름 스케일·스윕·화살표 슬라이드)을
  앨범 `전체 재생`과 캐스트 '보내기'에 적용.
- **스위치**: `VeloSwitch`(52×30 트랙, 24 노브 22dp 슬라이드, 보라 트랙 전환)로 설정 스위치 교체.
- **Water Flow 확장**: 탐색 카테고리·Moment 전환을 슬라이딩 탭(`VeloSlidingTabs`, 320ms)으로 교체.
  모든 모션은 애니메이션 속도 설정(0.50x~2.00x, `LocalFlowSpeed`)을 따릅니다.

## 버전
- `versionCode 59`, `versionName 2.15.4`
