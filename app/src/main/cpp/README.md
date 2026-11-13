# 명령 모델(Genie) JNI 연결

보드 NPU(QCS6490 HTP v68)에서 마음AI가 양자화한 명령 모델을 실행하는 JNI 코드입니다.

- `fivehome_genie.c`: 앱이 켜질 때 Genie 대화를 한 번 만들고, 명령마다 질의만 합니다. 명령마다 KV 캐시를 비워 문맥이 섞이지 않게 합니다. Genie/QNN 내부 로그는 logcat `FiveHomeGenie` 태그로 나갑니다.
- `genie_api.h`: 마음AI 묶음에 공식 헤더가 없어 `libGenie.so`(QAIRT 2.40)의 공개 함수만 직접 선언했습니다. 보드에서 `genie-t2t-run`과 같은 출력이 나오는 것을 확인했습니다.

Gradle은 이 폴더를 빌드하지 않습니다. 미리 빌드한 `app/src/main/jniLibs/arm64-v8a/libfivehome_genie.so`를 씁니다. 코드를 고쳤다면 NDK(r27c)로 다시 빌드해 덮어써 주세요.

```bash
$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang -O2 -shared -fPIC -I. \
  -o ../jniLibs/arm64-v8a/libfivehome_genie.so fivehome_genie.c -L../jniLibs/arm64-v8a -lGenie -llog
```

## 보드에 넣어야 하는 파일

모델 파일(약 1.5GB)은 APK에 넣지 않습니다. 앱 폴더 `/sdcard/Android/data/com.fivehome.app/files/llm/`에 아래 5개를 넣어 주세요(마음AI 묶음 `team2/`의 파일 그대로).

- `llama32_hf_v68.bin`
- `tokenizer.json`
- `genie_config_npu.json`
- `htp_backend_ext_config.json`
- `npu_manifest.json` (프롬프트를 여기서 읽습니다)

`adb push`로 넣은 파일은 셸 소유라서 앱이 못 읽을 수 있습니다. 그럴 땐 폴더와 파일 권한을 열어 주세요(`chmod 777` 폴더, `chmod 666` 파일). 앱을 삭제하면 이 폴더(STT·TTS 포함)도 지워지니, 설치는 덮어쓰기(`adb install -r`)로 해 주세요.

`AndroidManifest.xml`의 `<uses-native-library android:name="libcdsprpc.so">` 선언이 없으면 Android 12+ 에서 NPU 연결(`libcdsprpc.so`)을 열지 못해 모델 생성이 실패합니다.
