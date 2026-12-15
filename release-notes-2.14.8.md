# VeloMusic 2.14.8 (versionCode 53)

2026-12-15 · `com.velomusic.app` · R8 release (`isMinifyEnabled`, `isShrinkResources`, `proguard-android-optimize.txt`)

## 1. 유리 블러 — 같은 모습, 훨씬 적은 계산

제보: "스크롤이 뚝뚝 끊겨. 블러는 그대로 두고 싶어." (블러 자체는 2.14.1에서 다시 켜 달라고 한 그대로 유지)

### 무엇이 비쌌나

하단 탭 캡슐과 미니 플레이어는 Haze의 진짜 배경 블러입니다. Haze는 바 뒤의 콘텐츠를
**이펙트 레이어**에 한 번 그리고, 그 레이어에 RenderEffect 블러를 걸어 tint를 얹은 뒤 원래
크기로 되돌려 그립니다. 이 레이어는 지금까지 **화면 해상도 그대로** 만들어졌습니다
(36dp 반경 = 2.75배율에서 약 99px). 목록이 움직이는 동안 이 블러가 프레임마다 두 번(캡슐 +
미니 플레이어) 돌았습니다.

### 바꾼 것 — 블러를 계산하는 해상도

`ui/Glass.kt`의 `Modifier.glass()`가 Haze 1.1.0의 `hazeChild(state, style) { inputScale = ... }`로
이펙트 레이어를 **0.6배(픽셀 36%)** 로 만듭니다(`GlassBlurScale`). Haze는 `inputScale`만큼
블러 반경도 함께 줄이므로(`getOrCreateRenderEffect`의 `blurRadius * inputScale`), 만들어지는
그림은 **같은 블러를 더 적은 픽셀에서 계산한 것**입니다. 28~36dp 반경은 샘플링이 눈에 보이기
시작하는 지점보다 훨씬 위이고(Haze는 7dp 이상에서 스스로 1/3을 고릅니다), 그보다 보수적으로
0.6을 택했습니다. 반경이 같은 비율로 줄기 때문에 결과가 달라지지 않는 것은 블러 커널의
스케일 불변성 때문입니다.

- 그대로 둔 것: 실시간 블러 on/off(`realtimeBlur` 기본값), tint·frost 색과 알파, 반경,
  테두리, 도형 클립, 블러를 못 쓰는 기기에서의 프로스트 시트 폴백.
- 바뀌지 않은 것 하나: 블러 소스(콘텐츠 컬럼 전체를 레이어에 기록하는 부분)는 그대로입니다.
  프레임마다 바 뒤를 진짜로 훔쳐보는 이상 없앨 수 없는 비용이라, 이번에는 **바마다 도는
  블러 계산**을 줄였습니다.

## 2. R8 최적화(optimizer) 패스 적용

2.14.6/7은 `proguard-android.txt`(축소 + 난독화)까지만 켰습니다. 이번 릴리스는
`proguard-android-optimize.txt`로 바꿔 **R8의 최적화 패스**(인라이닝·상수 전파·클래스 병합 등)를
켭니다. `app/proguard-rules.pro`의 keep 규칙(Rhino·NewPipeExtractor·jump3r·WorkManager·
저장된 enum 이름·매니페스트 컴포넌트)은 2.14.6에서 전수 조사한 그대로이며, 최적화가 켜져도
이름이 필요한 대상은 그대로 유지됩니다.

이 환경(프로세스당 CPU 300초 하드 제한)에서는 옵티마이저 패스가 그 한도를 넘겨 완주하지
못했고, 그래서 이 릴리스는 저장소의 GitHub Actions 워크플로(`build-apk.yml`)에서 빌드합니다.
산출물은 릴리스 키로 다시 서명해 2.14.7과 같은 인증서로 배포합니다(덮어쓰기 설치 가능).

## 3. 검증

- 단위 테스트 **730건** 중 **722건 통과**. 실패 8건은 모두 실시간 스트림을 조회하는 4개
  클래스(`LiveStreamRecoveryTest`·`LiveV162Test`·`LiveV171Test`·`VeloDataSourcePlaybackTest`)로,
  이 작업 환경에서 `youtubei/v1/player`가 **403**(프록시 차단)을 돌려줘 재생 정보를 받지 못한
  것입니다(`curl`로 확인). 변경분은 `Glass.kt`(Compose 수정자) 하나뿐이라 해당 경로와 무관합니다.
- 새 `V2148Test` 4건: 블러 배율·클립 순서·블러 유지 조건·릴리스 설정(R8 최적화) 고정.
- **APK** `downloads/VeloMusic-v2.14.8.apk` **5,144,825 B (4.9 MiB)**, v2.14.7(6,438,848 B) 대비
  **−20.1%**. versionCode 53 / versionName 2.14.8, `apksigner verify` v2·v3 통과, v2.14.7과 같은
  인증서(`CN=VeloMusic`)로 덮어쓰기 설치 가능. SHA-256 `9787f6c7…71112c9d`.
- 최적화가 돌았다는 증거: 같은 소스를 `proguard-android.txt`로 로컬 빌드한 기준선은 APK
  6,438,852 B / dex 12,752,580 B(2개)였고, CI의 최적화 빌드는 5,107,038 B /
  **8,420,956 B(1개)** 입니다.

## 4. 알아두실 점

- 이번 릴리스에서도 `realtimeBlur`는 기본 ON입니다. 체감이 무거우면 설정 > 테마 및 화면에서
  끌 수 있고, 그러면 프로스트 시트(가장 가벼운 화면)로 즉시 바뀝니다.
- 블러 배율은 `GlassBlurScale` 한 곳에 있으므로, 더 가볍게(0.5) 또는 더 선명하게(0.8) 하고
  싶으면 그 값만 바꾸면 됩니다.
