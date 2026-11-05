# 모바일 · QCS 보드 · 백엔드 연결

폰의 `app`은 인식 문장과 실행 결과를 표시한다. 음성 인식과 명령 모델은 QCS 보드의 역할이다.
`qcsboard`는 보드에 설치하는 별도 Android 앱이며, 폰에 STT 모델을 넣을 필요가 없다.

## 이번 변경

- 기본 Gradle 구성에 `app`, `qcsboard`를 함께 포함했다. 보드 전용 작업은 기존처럼 `-PboardOnly=true`로 할 수 있다.
- 폰은 화면에서 서버 주소를 입력·저장한다. 기존 요청 구분, 중복 응답 차단, 시간 초과 처리를 유지한다.
- 보드는 `/board`로 연결하여 `command_request`를 보내고 `speak_result`를 표시한다.
- 고정 명령 연결 테스트는 STT·명령 모델 없이 네트워크 경로를 확인한다. 웹의 성공 응답 전에는 완료로 표시하지 않는다.
- STT의 화면 안내 문자열과 순수 인식 문장을 분리했다. 순수 문장은 보드 연동 화면에 자동 반영된다.
- 실제 명령 모델 호출과 TTS 합성은 이번 코드에 포함되지 않는다. 모델 DSL을 붙여넣어 전송하거나 아래 함수에 연결해야 한다.

## 1. 빌드와 설치

기존에 내려받은 실제 라이브러리 `qcsboard/libs/sherpa-onnx-2.0.1.aar`를 그대로 사용한다.
Android Studio에서 Gradle Sync 후, Terminal(PowerShell)에서:

```powershell
.\gradlew.bat :app:assembleDebug :qcsboard:assembleDebug
```

`app`은 기존 설정의 Android SDK 37을 사용하므로 없으면 SDK Manager에서 해당 SDK를 설치해야 한다.
`qcsboard`만 작업하려면 다음과 같이 실행한다.

```powershell
.\gradlew.bat -PboardOnly=true :qcsboard:assembleDebug
```

Android Studio 실행 대상 `app`을 선택하여 폰에 설치한다. `qcsboard`는 보드 담당자가 보드에 설치한다.
보드 APK는 `qcsboard/build/outputs/apk/debug/qcsboard-debug.apk`다.
보드의 기존 모델·WAV·루트 녹음 보조 프로그램 설정은 유지한다.

## 2. 모두 같은 백엔드에 연결

백엔드 담당자는 **five-home-backend** 저장소에서 `python -m app.main`을 실행한다.
이 저장소의 `test-server/server.py`는 이전 모바일 단독 시험용이며 이번 통합 시험 서버가 아니다.
백엔드 PC의 `ipconfig`에서 IPv4 주소를 확인한다. 예를 들어 `192.168.0.10`이면:

| 대상 | 주소 | 설정 위치 |
|---|---|---|
| 폰 `app` | `ws://192.168.0.10:8765/` | 앱의 백엔드 서버 주소 → 서버 연결 / 변경 |
| QCS `qcsboard` | `ws://192.168.0.10:8765/board` | 보드 앱 하단의 백엔드 연결 / 변경 |
| 웹 | `ws://192.168.0.10:8765/web` | 웹 시뮬레이터의 WebSocket 주소 |

모두 같은 네트워크에서 백엔드 PC에 접근할 수 있어야 한다. 폰이나 보드의 `localhost`는 백엔드 PC가 아니다.
백엔드 PC 방화벽에서 8765 포트 접근을 허용한다.
폰 브라우저에서 `http://192.168.0.10:8765/health`가 열리는지 확인하면 네트워크 진단에 도움이 된다.
개발용 `ws://` 접속은 Debug 빌드에서 허용한다. Release 배포는 별도로 `wss://` 서버를 준비한다.

## 3. 명령 모델 없이 전체 연결 확인

1. 백엔드 실행 → 웹 연결 → 폰 `app` 연결 → 보드 `qcsboard` 연결.
2. 폰에 보드와 웹이 각각 `연결됨`으로 표시되는지 확인한다.
3. 보드 앱 하단의 **연결 테스트: 에어컨 23도 (STT·모델 생략)**를 누른다.
4. 웹에서 에어컨 온도가 23도로 바뀌는지 확인한다.
5. 폰에 `[연결 테스트] 에어컨 23도로 해줘`와 완료 안내가 표시되는지 확인한다.
6. 보드에도 `speak_result`의 완료 안내가 표시되는지 확인한다.

이 테스트는 고정 DSL 전송이다. 실제 음성을 인식하거나 명령 모델을 실행한 결과가 아니다.
웹 없이 보내면 `실행 실패`, 웹 응답이 없으면 시간 초과가 정상이다.
연결이 끊겼거나 결과를 받지 못한 명령은 자동 재전송하지 않는다. 실제 적용 여부를 확인한 뒤 새 요청을 보낸다.

### 보드가 없는 동안 폰 표시만 확인

백엔드 담당자는 서버를 켜둔 채, 별도 터미널 두 개에서 다음을 실행할 수 있다.

```powershell
python tests/fake_clients.py web
```

```powershell
python tests/fake_clients.py board ac 23 --text "에어컨 23도로 해줘"
```

각 명령은 **백엔드 저장소**에서 실행한다. 이미 실제 웹이 연결돼 있으면 가짜 웹을 실행하지 않는다.
서버는 보드와 웹을 각각 한 연결만 유지하므로, 실제 보드와 가짜 보드도 동시에 연결하지 않는다.
이 방법은 폰 표시와 서버 연동을 검증하며, QCS 하드웨어나 실제 웹 동작을 검증하지 않는다.
폰의 기존 `테스트 명령 보내기`는 `demo_start` 화면 연출이며 실제 웹 제어 확인용이 아니다.

## 4. 실제 STT와 명령 모델 연결 (보드 담당자)

현재 저장소에는 SenseVoice/VAD 실행 코드가 있지만, 인식 문장을 명령 DSL로 바꾸는 모델 실행 코드가 없다.
모델 담당자가 다음 두 값을 연결해야 한다.

- `recognizedText`: SenseVoice가 인식한 순수 문장.
- `modelDsl`: 그 문장을 입력받은 명령 모델의 순수 DSL 출력. 설명이나 마크다운을 덧붙이지 않는다.

기존 STT 버튼 실행 후 인식 문장은 보드 연동 화면에 자동 반영된다.
명령 모델 출력을 DSL 입력칸에 붙여넣고 **인식 문장 + 모델 DSL 전송**으로 먼저 시험할 수 있다.
자동 연결 시에는 `MainActivity`에서 실제 모델의 추론 완료 지점에 다음과 같은 함수를 호출한다.

```kotlin
// 실제 명령 모델의 추론이 완료된 뒤 호출할 연결 지점.
private fun onCommandModelResult(recognizedText: String, modelDsl: String) {
    runOnUiThread {
        backendPanel.sendGeneratedCommand(recognizedText, modelDsl)
    }
}
```

이 예시는 모델 구현이 아니다. 모델 파일, 추론 런타임, 프롬프트·토큰 처리와 실제 호출 함수는 모델 담당자 코드가 필요하다.
STT 문장만으로 임의의 기기 명령을 만들지 않는다.
VAD 인식 결과는 여러 구간의 문장을 공백으로 합친 값이다. 한 요청에는 한 명령만 말해 시험한다.

서버에 보내는 형태:

```json
{
  "type": "command_request",
  "schema_version": "1.0",
  "request_id": "매번 새 UUID",
  "recognized_text": "에어컨 23도로 해줘",
  "dsl": "<five_1>(object=2, type=1, value=23)<five_end>"
}
```

서버는 `recognized_text`만으로 명령을 생성하지 않는다. `dsl` 또는 `command`가 반드시 필요하다.
보드 결과 수신 지점은 `BoardBackendClient`의 `onResult(requestId, success, message)` 콜백이다.
추후 TTS가 필요하면 이 `message`를 팀의 실제 TTS 엔진에 전달한다. 현재는 화면 표시까지만 구현했다.

## 범위와 검증

- 백엔드 `main` 소스 기준으로 전송 규격을 확인했고, 기존 통합 시험 12개가 로컬에서 통과했다.
- 이 변경 작성 환경에는 Android SDK가 없어 변경된 APK의 빌드·실기기 시험은 수행하지 못했다.
- 폰·보드·실제 웹의 통합 성공 여부는 위 순서로 별도 확인해야 한다.
- 보드의 일반 `5초 녹음 시작`은 기존에 44.1kHz/다른 저장 경로를 사용한다. STT 입력은 16/48kHz WAV다.
  기존 루트 보조 프로그램은 `stt/test48k.wav`로 48kHz 녹음한다. 이번 연결 작업에서는 해당 녹음 방식을 변경하지 않았다.
