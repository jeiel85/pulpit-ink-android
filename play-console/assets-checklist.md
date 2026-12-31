# 그래픽 자산 체크리스트

Play Console 메인 스토어 등록정보에 업로드해야 할 이미지·동영상 자산 목록.

## 필수 자산

| 자산 | 규격 | 보유 여부 | 파일 |
|---|---|---|---|
| 앱 아이콘 | 512 × 512 PNG (32-bit, 알파 채널 허용) | ✅ 준비됨 | [assets/icon-512.png](assets/icon-512.png) |
| 그래픽 이미지 (Feature graphic) | 1024 × 500 JPG/PNG (24-bit) | ✅ 준비됨 | [assets/feature-graphic-1024x500.png](assets/feature-graphic-1024x500.png) |
| 스크린샷 (휴대전화) | 2~8개 | ✅ 6장 (1080×2160) | [assets/screenshots/phone/](assets/screenshots/phone/) |
| 스크린샷 (10인치 태블릿) | 2~8개 | ✅ 4장 (1600×2560) | [assets/screenshots/tablet-10/](assets/screenshots/tablet-10/) |

## 스크린샷 (2.0.0)

앱의 셰이더와 앱의 화면으로 만듭니다. 내용은 지어낸 설교이며 실제 사람의 녹음이 아닙니다.

```powershell
python tools/store/shots.py scenes
.\gradlew :app:testDebugUnitTest --tests '*StoreShotsTest*'
python tools/store/shots.py sheets
```

| 순서 | 파일 | 화면 |
|---|---|---|
| 1 | `1-recording.png` | 녹음 — 목소리가 잉크로 번지고 붓줄로 적힘 |
| 2 | `2-writing.png` | 글로 옮기는 중 — 받아 적은 문장이 떠오름 |
| 3 | `3-listening.png` | 들으며 읽기 — 지금 문장이 금빛 |
| 4 | `4-shelf.png` | 설교 서재 — 설교마다 붓줄 |
| 5 | `5-outline.png` | 요약과 개요 |
| 6 | `6-ready.png` | 녹음 시작 전 |

## 선택 자산

| 자산 | 규격 | 비고 |
|---|---|---|
| 7인치 태블릿 스크린샷 | 16:10 | 현재 10인치 자산이 7인치 자리에도 그대로 통과 가능. |
| 홍보 동영상 | YouTube URL | 30초~2분. 미보유. |

## 폴더 구조 (현재)

```
play-console/assets/
├─ icon-512.png                    ← Play Store 아이콘
├─ icon-1024.png                   ← 고해상도 마스터
├─ adaptive-foreground-1024.png    ← Android adaptive icon (참고용)
├─ adaptive-background-1024.png    ← 〃
├─ feature-graphic-1024x500.png    ← Play Store 그래픽 이미지
├─ landing-hero-1600x900.png       ← 넓은 대표 그림
└─ screenshots/
   ├─ phone/                       ← 6장
   └─ tablet-10/                   ← 4장
```

## 자산 재생성

- 아이콘: `python tools/ink/icon.py` — 앱의 잉크 셰이더로 방울 속 무늬를 그려 모든 크기를 만듭니다.
- 스크린샷·대표 그림·소개 페이지 그림: 위의 `tools/store/shots.py` 세 단계.

셰이더를 그리는 데 헤드리스 Chrome을, 화면을 얹는 데 Robolectric을 쓰므로 기기가 필요 없습니다.
