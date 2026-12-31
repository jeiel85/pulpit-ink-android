<div align="center">

<img src="play-console/assets/feature-graphic-1024x500.png" alt="Pulpit Ink" width="900">

# Pulpit Ink

**Sermons, transcribed in ink.**
설교를 녹음하면 기기 안에서 글로, 성경 구절로, 아웃라인으로 옮겨 줍니다.

[![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)](https://www.android.com/)
[![Min SDK](https://img.shields.io/badge/minSdk-24-blue)](https://developer.android.com/about/versions/nougat)
[![Target SDK](https://img.shields.io/badge/targetSdk-36-blue)](https://developer.android.com/about/versions/16)
[![Kotlin](https://img.shields.io/badge/kotlin-jetpack--compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![License](https://img.shields.io/badge/license-Proprietary-lightgrey)](#license)

[**🌐 jeiel85.github.io/pulpit-ink-android**](https://jeiel85.github.io/pulpit-ink-android/) &nbsp;·&nbsp; [개인정보처리방침](https://jeiel85.github.io/pulpit-ink-android/privacy-policy.html) &nbsp;·&nbsp; [Play Console 자료](play-console/README.md)

</div>

---

## 무엇을 하는 앱인가

설교를 녹음하면 목소리가 물에 떨어진 잉크처럼 번지고, 한 줄의 붓글씨로 남습니다. 녹음이 끝나면 기기 안의 Whisper 모델이 그 목소리를 글로 옮깁니다.

<p align="center">
<img src="play-console/assets/screenshots/phone/1-recording.png" width="24%" alt="녹음 화면">
<img src="play-console/assets/screenshots/phone/2-writing.png" width="24%" alt="글로 옮기는 화면">
<img src="play-console/assets/screenshots/phone/3-listening.png" width="24%" alt="들으며 읽는 화면">
<img src="play-console/assets/screenshots/phone/4-shelf.png" width="24%" alt="설교 서재">
</p>

- **끝까지 남는 녹음** — 소리를 파일에 바로 이어 씁니다. 앱이나 휴대전화가 꺼져도 그때까지의 설교가 남고, 다음에 열 때 되살아납니다. 저장 공간이 모자라면 저장하고 마치며, 통화 등으로 소리가 들어오지 않으면 알려 줍니다.
- **말이 글이 되는 과정** — 받아 적은 문장이 나오는 대로 떠오릅니다. 다른 앱을 쓰는 동안에도 계속됩니다.
- **읽고 들으며 고치기** — 쉼을 기준으로 문단을 묶고, 들을 때는 지금 말하는 문장을 짚어 줍니다. 문장을 눌러 거기서부터 듣거나 고칩니다.
- **성경 구절·요약·개요** — 규칙으로 찾고 설교에 나온 문장을 뽑아 만듭니다. 외부 AI 서비스를 부르지 않습니다.
- **서재와 찾기** — 제목·성경 구절·본문에서 찾습니다. 가지고 있는 녹음 파일도 가져올 수 있습니다.
- 녹음과 글은 기기 안에만 저장합니다. 인터넷은 모델 파일(tiny 75MB / base 142MB / small 466MB)을 받을 때만 씁니다. 계정·광고·분석 SDK가 없습니다.

---

## 기술 스택

- **UI**: Jetpack Compose, Compose Navigation. 화면 틀은 `ui/look`에 직접 그립니다(Material 부품을 쓰지 않음)
- **잉크**: OpenGL ES 3.0 유체 셰이더(`app/src/main/assets/ink`). 화면보다 작게 그려 키우고, 화면마다 정한 빠르기를 넘기지 않으며, 기기가 느리거나 뜨거우면 스스로 줄입니다. 셰이더를 못 쓰는 기기에서는 멈춘 그림을 깝니다
- **녹음**: `AudioRecord` → AAC(ADTS) 이어 쓰기 → 마친 뒤 `.m4a`로 묶음
- **State**: ViewModel + StateFlow + Compose Lifecycle
- **DB**: Room (KSP)
- **STT**: [whisper.cpp](https://github.com/ggml-org/whisper.cpp) v1.7.6 (git 서브모듈) + JNI (`app/src/main/cpp`), ggml 모델은 앱에서 내려받음
- **텍스트 후처리**: 규칙 기반 (`OfflineTextProcessor`, `TranscriptCleaner`) — 외부 AI 서비스 호출 없음
- **Network**: OkHttp — Whisper 모델 파일 다운로드에만 사용
- **Async**: kotlinx.coroutines
- **Test**: JUnit, Robolectric, Roborazzi, Compose UI Test

---

## 디렉터리 구조

```
pulpit-ink-android/
├─ app/
│  ├─ src/main/
│  │  ├─ cpp/                  ← whisper.cpp 서브모듈 + JNI 브리지 (CMake)
│  │  ├─ java/io/pulpit/ink/
│  │  │  ├─ data/api/          ← Whisper JNI 바인딩, 모델 다운로드 관리
│  │  │  ├─ data/voice/        ← 목소리의 세기·높낮이(붓줄의 재료)
│  │  │  ├─ data/storage/      ← 녹음 파일 마무리와 되살리기
│  │  │  ├─ data/repository/   ← SermonRepository (Room + 전사 파이프라인)
│  │  │  ├─ data/text/         ← 전사문 교정·요약·개요 (규칙 기반)
│  │  │  ├─ ui/audio/          ← 녹음·모델 다운로드·전사 포그라운드 서비스
│  │  │  ├─ ink/               ← 물과 잉크(셰이더를 돌리는 GLSurfaceView)
│  │  │  ├─ ui/look/           ← 안료 색·글꼴·붓줄·단추 등 화면의 재료
│  │  │  ├─ ui/screens/        ← Shelf / Recording / Sermon / Settings
│  │  │  └─ ui/viewmodel/      ← SermonViewModel
│  │  └─ res/
│  │     ├─ values/            ← strings.xml (en)
│  │     └─ values-ko/         ← strings.xml (ko)
│  └─ build.gradle.kts
├─ docs/                       ← GitHub Pages 랜딩 + 개인정보처리방침
├─ play-console/               ← Play Store 등록 자료 일체
│  ├─ store-listing-ko.md      ← 한국어 스토어 등록정보
│  ├─ store-listing-en.md      ← 영어 스토어 등록정보
│  ├─ app-content.md           ← 정책/콘텐츠 양식 답변
│  ├─ data-safety.md           ← 데이터 보안 양식
│  ├─ content-rating.md        ← IARC 콘텐츠 등급
│  ├─ assets/                  ← 아이콘·그래픽 이미지·생성 스크립트
│  └─ release-notes/           ← 버전별 출시 노트
├─ tools/ink/                  ← 셰이더를 PC에서 그려 보는 도구
├─ tools/store/                ← 스토어 그림을 앱 화면으로 만드는 도구
└─ .keystore/                  ← (gitignored) 릴리즈 키스토어 + 비번 백업
```

---

## 빌드 & 실행

### 1. 사전 준비

- [Android Studio](https://developer.android.com/studio) 최신 안정 버전
- JDK 17 이상 (CI는 21을 사용, Android Studio 내장 JDK 사용 가능)
- Android NDK와 CMake 3.22.1 — SDK 라이선스에 동의해 두면 Gradle이 자동으로 내려받습니다

### 2. 저장소 클론

전사 엔진(whisper.cpp)은 git 서브모듈이므로 함께 받아야 빌드됩니다.

```powershell
git clone --recurse-submodules https://github.com/jeiel85/pulpit-ink-android.git
cd pulpit-ink-android

# 서브모듈 없이 이미 클론했다면
git submodule update --init --depth 1
```

디버그 빌드는 저장소 루트의 `debug.keystore`로 서명합니다(git 제외). 표준 Android 디버그 키를 base64로 넣어 둔 `debug.keystore.base64`에서 한 번 풀어 둡니다.

```powershell
[IO.File]::WriteAllBytes("$PWD\debug.keystore", [Convert]::FromBase64String((Get-Content debug.keystore.base64 -Raw)))
# POSIX: base64 -d debug.keystore.base64 > debug.keystore
```

API 키나 `.env` 파일은 필요하지 않습니다.

### 3. Android Studio에서 실행

1. Android Studio → **Open** → 이 디렉터리 선택
2. Gradle sync 완료 대기
3. 디바이스/에뮬레이터 선택 → ▶ Run

### 4. 명령줄 빌드

```powershell
# 디버그 APK
.\gradlew :app:assembleDebug

# 릴리즈 AAB (Play Store 업로드용, 자동 서명됨)
.\gradlew :app:bundleRelease

# 릴리즈 APK (GitHub 릴리스용, GitHub 전용 키로 서명됨)
.\gradlew :app:assembleRelease -Pchannel=github
```

결과물: `app/build/outputs/bundle/release/app-release.aab`, `app/build/outputs/apk/release/app-release.apk`

---

## 릴리즈 서명

릴리즈 키스토어와 비밀번호는 [`.keystore/`](.keystore/) 하위에 보관되며 git에서 무시됩니다.
루트의 `keystore.properties`(gitignored)가 다음 항목을 읽도록 [app/build.gradle.kts](app/build.gradle.kts)가 구성되어 있습니다.

```properties
storeFile=.keystore/pulpitink-release.jks
storePassword=...
keyAlias=pulpitink
keyPassword=...
```

GitHub 릴리스 APK는 Play 업로드 키와 다른 키를 씁니다. `-Pchannel=github`를 붙이면 `.keystore/github-release-signing.properties`를 읽으며, 항목은 위와 같습니다. 이 파일이 없으면 다른 키로 서명하지 않고 빌드를 멈춥니다.

| 채널 | 키 | 인증서 SHA-256 |
|---|---|---|
| Play 업로드 | `pulpitink-release.jks` | `6A:80:CF:67:F8:80:11:40:D6:18:C9:A8:2C:5F:F2:2A:B4:F9:01:91:5A:1E:51:FE:A4:97:C7:90:D0:63:B5:1C` |
| GitHub 릴리스(2.0.0부터) | `pulpitink-github-release.p12` | `13:BF:70:12:99:2A:25:55:3D:EB:81:AC:97:C0:1A:54:B7:86:64:CF:31:F0:E6:8E:1B:12:D6:ED:DB:17:C0:35` |

서명이 달라 Play에서 받은 앱과 GitHub에서 받은 앱은 서로 덮어 설치할 수 없습니다. 채널을 바꾸려면 앱을 지우고 다시 설치해야 하고, 이때 앱 안의 녹음과 글도 지워집니다. 1.8.3까지의 GitHub APK는 Play 업로드 키로 서명돼 있어 2.0.0 GitHub APK로 업데이트되지 않습니다.

키스토어 분실은 **앱 업데이트 불가**로 직결됩니다. 별도 안전 저장소(1Password, 외장 SSD 등)에도 사본을 두십시오.
자세한 내용은 `.keystore/KEYSTORE_BACKUP.md` 참고 (로컬 전용).

---

## Play Store 등록

최초 등록에 필요한 모든 메타데이터·답변·이미지가 [`play-console/`](play-console/) 폴더에 준비되어 있습니다.

| 자료 | 위치 |
|---|---|
| 한/영 스토어 등록정보 | [store-listing-ko.md](play-console/store-listing-ko.md) · [store-listing-en.md](play-console/store-listing-en.md) |
| 정책 양식 답변 | [app-content.md](play-console/app-content.md) |
| 데이터 보안 | [data-safety.md](play-console/data-safety.md) |
| 콘텐츠 등급 | [content-rating.md](play-console/content-rating.md) |
| 그래픽 자산 | [assets/](play-console/assets/) (512 아이콘, 1024×500 그래픽 이미지) |
| GitHub Pages 게시 절차 | [github-pages-setup.md](play-console/github-pages-setup.md) |
| 전체 흐름 | [play-console/README.md](play-console/README.md) |

---

## 개인정보 보호

- 사용자 음성·전사·아웃라인은 모두 **단말 안**(Room DB와 앱 전용 저장소)에만 저장
- 전사·요약·개요 작성은 모두 기기에서 처리하며, 음성이나 전사문을 외부로 보내지 않음
- 인터넷은 Whisper 모델 파일을 내려받을 때만 사용 (huggingface.co)
- 분석·광고·로그인 SDK 일체 없음
- 자세한 내용: [개인정보처리방침](https://jeiel85.github.io/pulpit-ink-android/privacy-policy.html)

---

## License

Proprietary — © 2026 AI Studio. All rights reserved.
별도 안내 없는 한 본 저장소의 코드·자산은 라이선스가 부여되지 않습니다. 협업 문의는 [pedaiah85@gmail.com](mailto:pedaiah85@gmail.com)으로 주세요.
