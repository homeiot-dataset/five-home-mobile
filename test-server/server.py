import asyncio
import json

from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed


async def send_update(ws, request_id, status, query, message):
    data = {
        "type": "command_update",
        "request_id": request_id,
        "status": status,
        "recognized_text": query,
        "message": message,
    }
    await ws.send(json.dumps(data, ensure_ascii=False))
    print(f"전송: {status} / {message}", flush=True)


async def handle_client(ws):
    print("앱 연결됨", ws.remote_address, flush=True)

    try:
        async for text in ws:
            try:
                data = json.loads(text)
            except json.JSONDecodeError:
                continue

            if not isinstance(data, dict):
                continue

            # 실제 보드 녹음 요청과 구분한 테스트 전용 명령
            if data.get("type") != "demo_start":
                continue

            request_id = data.get("request_id")
            if not isinstance(request_id, str) or not request_id:
                continue

            await send_update(
                ws, request_id, "listening",
                "", "[테스트] 음성을 기다리는 단계입니다."
            )
            await asyncio.sleep(1.5)

            await send_update(
                ws, request_id, "analyzing",
                "에어컨 23도로 해줘",
                "[테스트] 명령을 분석하고 있어요."
            )
            await asyncio.sleep(1.5)

            await send_update(
                ws, request_id, "applying",
                "에어컨 23도로 해줘",
                "[테스트] 에어컨 온도를 변경하는 단계입니다."
            )
            await asyncio.sleep(1.5)

            await send_update(
                ws, request_id, "completed",
                "에어컨 23도로 해줘",
                "[테스트] 에어컨을 23도로 설정했어요."
            )

    except ConnectionClosed:
        pass
    finally:
        print("앱 연결 종료", flush=True)


async def main():
    async with serve(handle_client, "0.0.0.0", 8765):
        print("FIVE HOME 테스트 서버 실행 중 / 포트 8765", flush=True)
        print("종료하려면 Ctrl+C", flush=True)
        await asyncio.Future()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print("서버 종료")