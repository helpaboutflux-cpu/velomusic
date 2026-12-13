# VeloMusic 2.14.6 — R8로 앱을 반으로 줄인 버전

2026-12-13. v2.14.5까지는 릴리스 빌드에서 R8을 꺼 두었습니다. 리플렉션 규칙 하나만 빠져도
앱이 켜지자마자 죽는데, 이 빌드 환경에서는 실기기로 확인할 수 없었기 때문입니다. 이번에는
그 위험을 **먼저 전수 조사해서 없앤 뒤** R8을 켰습니다. 화면·기능·블러·애니메이션은 그대로이고,
APK만 작아졌습니다.

## 1. 숫자

| | v2.14.5 | v2.14.6 | 변화 |
|---|---|---|---|
| APK | 14,632,576 B (14.0 MB) | **6,438,848 B (6.1 MB)** | **−56.0%** |
| `classes*.dex` (압축 전) | 36,182,708 B | **12,741,164 B** | **−64.8%** |
| dex 파일 수 | 5개 | **2개** | −3 |
| 리소스 이름 수 | 842 | 778 | −64 (전부 라이브러리 기본값) |
| `resources.arsc` (압축) | 845,736 B | 606,516 B | −28% |

`isMinifyEnabled = true`, `isShrinkResources = true`, `proguard-android.txt` +
`app/proguard-rules.pro`.

## 2. 무엇을 조사하고 무엇을 지켰나

R8에 맡기기 전에 앱과 라이브러리가 **이름으로 무엇을 찾는지** 전부 확인했습니다.

| 확인한 것 | 결과 | 그래서 한 일 |
|---|---|---|
| `Class.forName` / `java.lang.reflect` / `getDeclared*` | 앱 코드에 **0건** | 앱 코드는 이름으로 클래스를 찾지 않음 |
| `addJavascriptInterface` / `@JavascriptInterface` | **0건** (WebView 2개는 페이지 로드와 쿠키 읽기만) | JS 브리지 유지 규칙 불필요 |
| `getIdentifier()` (이름으로 리소스 찾기) | **0건** | 리소스 축소가 안전 |
| Gson / kotlinx.serialization | **없음** — JSON 631곳이 전부 `org.json` 수동 파싱 | 직렬화 keep 규칙 불필요 |
| **Rhino** (유튜브 서명 복호화용, NewPipeExtractor의 전이 의존성) | 옵티마이저가 **바이트코드를 직접 생성**하고 리플렉션으로 멤버를 찾음 | `org.mozilla.javascript.**`, `org.mozilla.classfile.**` **전부 유지** |
| **NewPipeExtractor** v0.27.1 | jar 안에 리플렉션·`ServiceLoader`·`Class.forName` **없음** (서비스 목록은 하드코딩) | 축소 허용, **이름만 유지** (재생 오류 메시지에 클래스 이름이 나옴) |
| **jump3r** (LAME MP3) | `Charset.forName` 뿐, 리플렉션 없음 · `lowlevel` 패키지는 데스크톱 사운드 출력 | 이름 유지 + `javax.sound.**` 무시 |
| **Enum 이름** | `TrackKind.valueOf()`(캐시 JSON·MediaSession extras), `ExportFormat.valueOf()`(인텐트), 설정 enum(SharedPreferences) | 앱의 모든 enum **멤버 이름 유지** — 상수 이름이 바뀌면 저장된 "MUSIC"을 못 찾음 |
| **WorkManager** | `UpdateWorker`는 이름으로 생성되고, **v2.14.5가 이미 DB에 등록해 둔 주기 작업**이 있음 (`KEEP` 정책) | 클래스 이름·생성자 유지 → 업데이트 후에도 15분 확인 작업이 같은 클래스로 이어짐 |
| **ViewModel** | `viewModel()`이 no-arg 생성자를 리플렉션으로 호출 | 생성자 유지 |
| **컴포넌트** | `VeloApp`, `MainActivity`, `PlaybackService`, `DownloadService`, `ExportService`, 위젯 5종 | 명시적으로 `-keep` |

`Missing class` 경고는 **전부 하나씩 근거를 확인한 뒤** 개별로 처리했습니다(전체 무시 없음).

- `jdk.dynalink.**` — Rhino 1.8의 invokedynamic 부트스트랩. NewPipeExtractor는 Rhino를
  **인터프리터 모드**로 씁니다(`JavaScript.class`가 `Context.setInterpretedMode` 호출, 바이트코드에서 확인).
  Codegen이 돌지 않으므로 이 경로는 실행되지 않습니다.
- `java.beans.**` — `Context.firePropertyChangeImpl`(리스너 등록 시에만)과
  `JavaToJSONConverters`(Java 객체를 `JSON.stringify`할 때만). 둘 다 이 앱이 들어가지 않는 경로입니다.
- `javax.script.**` · `org.mozilla.javascript.tools.**` — Rhino의 데스크톱 셸/디버거.
- `javax.sound.**` — jump3r의 데스크톱 출력. 앱은 `Mp3Encoder`로 인코딩만 합니다.
- OkHttp의 Conscrypt/BouncyCastle/OpenJSSE — 안드로이드에 없고, 실패하면 플랫폼 TLS로 떨어집니다.

## 3. 지켜 둔 것 — 이름이 그대로여야 하는 곳

- `-keepnames class com.velomusic.app.**` — 크래시 로그와 오류 문구가 클래스 이름을 보여 줍니다
  (`"...: ${error.javaClass.simpleName}"`). 본문은 그대로 축소됩니다.
- 리소스: 앱이 만든 리소스는 **하나도 사라지지 않았습니다.** 사라진 64개는 Material3 날짜/시간
  선택기 문자열, ExoPlayer 기본 컨트롤 스타일, `ic_call_*` 같은 라이브러리 기본값입니다.
  위젯 레이아웃·`xml/widget_*_info`·`file_paths`·테마는 리소스 ID까지 v2.14.5와 같습니다.

## 4. 이번에 하지 못한 한 가지 — 최적화 패스

빌드 머신이 **프로세스 하나에 CPU 300초**로 제한돼 있습니다. `proguard-android-optimize.txt`로
빌드하면 R8 옵티마이저가 그 한도를 넘겨 매번 300초에서 프로세스가 종료됐습니다(295초/300초 실측).
축소+난독화+리소스 축소는 266초에 끝나므로, 이번 릴리스는 **축소와 난독화까지** 적용했습니다.
일반 PC에서 빌드할 때 `app/build.gradle.kts`의 `proguard-android.txt` 한 줄을
`proguard-android-optimize.txt`로 바꾸면 최적화 패스까지 들어갑니다(다른 변경 불필요).

## 5. 확인한 것

- 단위 테스트 **713건 전부 통과** (`V2146Test` 8건 추가: R8 설정·keep 규칙·"이름으로 찾지 않음" 불변식).
- 서명 인증서가 v2.14.5와 동일(SHA-256 `d1aa01e6…`), `versionCode 51` → 덮어쓰기 설치됩니다.
- APK 안에 Rhino·NewPipeExtractor·media3·Coil·Haze·WorkManager·jump3r 클래스가 살아 있음(`apkanalyzer`로 확인).

## 6. S26에서 확인해 주세요

1. **앱 실행** — 첫 화면이 뜨는지(가장 중요: R8이 컴포넌트를 지웠다면 여기서 죽습니다).
2. **홈** — TOP 100·큐레이션·최근 재생이 그대로인지.
3. **검색** — `rebels`, `체포하겠어`, `하루하루` 재생.
4. **재생** — 유튜브 스트림 URL을 뽑는 경로가 Rhino를 지나갑니다. 재생이 되면 통과.
5. **가사** — 단어별 흐름·제공처 선택.
6. **MP3 저장** — jump3r 인코딩(`다운로드/VeloMusic`).
7. **설정·통계·Moment** — 저장된 설정값(enum)이 유지되는지.
8. **홈 위젯** — 5종이 갱신되는지.
9. **업데이트 알림** — 15분 작업이 그대로 도는지(설정 → 업데이트 확인에 "최신" 표시).
