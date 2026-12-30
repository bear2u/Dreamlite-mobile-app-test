# DreamLite 스튜디오

ByteDance **DreamLite2-mobile**을 안드로이드 폰 안에서 직접 돌려 이미지를 만들고 고치는 네이티브 앱입니다.
모델을 한 번 받아 두면 인터넷 없이 동작합니다. 시험용으로 만든 앱입니다.

- 📱 **앱 받기:** [GitHub Releases](https://github.com/bear2u/Dreamlite-mobile-app-test/releases/latest)
- 🤗 **모델(허깅페이스):** [Tommyksjw82/DreamLite2-mobile-android-onnx](https://huggingface.co/Tommyksjw82/DreamLite2-mobile-android-onnx)
- 원본 모델: [ByteDance/DreamLite2](https://huggingface.co/ByteDance/DreamLite2)

| 만들기 | 그려서 고치기 | 한국어 입력 |
|---|---|---|
| ![만들기](docs/make.jpg) | ![편집](docs/edit.jpg) | ![한국어](docs/korean.jpg) |

## 기능

- **만들기**: 글로 이미지 생성. 비율 5가지(1:1, 3:4, 4:3, 9:16, 16:9), 크기 512·768·1024
- **편집**: 글로 고치기, 사진 위에 그린 선을 실물로 바꾸기, 사진 최대 3장 합치기
- **한국어 입력**: 모델이 영어만 알아들어 ML Kit이 폰 안에서 번역합니다. 번역문은 화면에서 고칠 수 있습니다.
- **보관함**: 저장, 공유, 삭제. 시드 고정과 도중에 멈추기도 됩니다.

## 필요한 것

- 안드로이드 10(API 29) 이상, arm64 폰. 메모리 8GB 이상 권장
- 빌드: JDK 17 이상, Android SDK 37 (macOS·Linux. `gradlew.bat`은 없습니다)
- 모델 묶음(약 1.4GB)은 앱이 첫 실행 때 허깅페이스에서 받습니다.

## 빌드

`local.properties`를 만듭니다. git에는 올라가지 않습니다.

```properties
sdk.dir=/path/to/Android/sdk
# 선택: 모델을 다른 곳에서 받을 때만
model.server=http://192.168.0.10:8000
```

```bash
./gradlew testDebugUnitTest assembleRelease
# app/build/outputs/apk/release/app-release.apk
```

서명 키가 없으면 디버그 키로 서명합니다. 자기 키로 서명하려면 루트에 `release.jks`(키 별칭 `app`)와
`password=...` 한 줄이 든 `keystore.properties`를 둡니다. 두 파일은 `.gitignore`에 있으니 커밋하지 마세요.

## 모델 묶음

앱은 첫 실행 때 허깅페이스 [Tommyksjw82/DreamLite2-mobile-android-onnx](https://huggingface.co/Tommyksjw82/DreamLite2-mobile-android-onnx)에서 `DreamLite2-android-model-v1.bin`을 받습니다.
앱 첫 화면에서 주소를 바꿀 수 있습니다. `.bin`으로 끝나는 링크는 그대로 받고, 서버 주소만 적으면 `<주소>/download/DreamLite2-android-model-v1.bin`을 받습니다.
모델 변환 스크립트는 이 저장소에 없습니다.

묶음은 `"DLPK"` 4바이트, 머리말 길이(리틀 엔디언 uint32), JSON 머리말, 파일 내용을 차례로 이은 형식입니다.

```json
{"version": 1, "files": [{"name": "...", "size": 0, "sha256": "..."}]}
```

안에는 8비트로 줄인 ONNX 모델(문장 인코더, 셋으로 나눈 DiT, 넷으로 나눈 오토인코더)과 어휘·임베딩 파일이 들어갑니다.
앱이 읽는 이름과 입출력은 `Engine.kt`에 있습니다.

## 시험 결과

Mac Studio(M5 Ultra)의 **안드로이드 가상 폰**(메모리 8GB)에서 잰 값입니다. 실제 폰에서는 재지 않았고 더 느릴 것입니다.

| 작업 | 시간 | 앱 최대 메모리 |
|---|---|---|
| 512×512 생성 | 약 4초 | 재지 않음 |
| 768×1376 생성 | 12.6초 | 재지 않음 |
| 1024×1024 그림 편집 | 22.2초 | 1.45GB |
| 사진 3장 합성 768×1376 | 39.8초 | 1.7GB |

알려진 한계: 번역에서 낱말이 빠질 때가 있고, 여러 사람을 합치면 옷 색이 섞이기도 합니다.

## 소스 구조

`app/src/main/java/dev/dreamlite/studio/`

| 파일 | 하는 일 |
|---|---|
| `Engine.kt` | ONNX Runtime(CPU)으로 문장 → 그리기 4단계 → 이미지 변환. 큰 이미지는 조각으로 나눠 처리 |
| `Sampling.kt`, `Tokenizer.kt` | 노이즈 단계·크기 계산, 글자를 토큰으로 바꾸기 |
| `Models.kt` | 모델 묶음 받기, SHA-256 검사, 끝난 파일 건너뛰기 |
| `Translate.kt` | 한국어 → 영어 |
| `Gallery.kt`, `StudioModel.kt` | 보관함, 화면 상태 |
| `Ui.kt`, `MainActivity.kt` | Jetpack Compose 화면 |

## 라이선스

DreamLite2 가중치는 ByteDance의 **CC BY-NC 4.0(비상업용)** 입니다. 이 앱으로 만든 결과를 쓸 때도 원본 모델의 조건을 확인하세요.
앱 소스의 라이선스는 아직 정하지 않았습니다.
