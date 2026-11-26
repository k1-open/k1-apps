"""
流式识别测试：模拟 Android 每 2.5s 上传一个音频切片
====================================================
把两个说话人的示例音频拼接后切成 2.5s 块，
逐块 POST /stream，验证:
  1. 每块能返回文字
  2. 跨切片同一说话人编号保持一致（embedding 匹配）
"""
import io
import json
import time
import urllib.request

import numpy as np
import soundfile as sf

SERVER = "http://127.0.0.1:8000/stream"

SPK1 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker1_a_cn_16k.wav"
SPK2 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker2_a_cn_16k.wav"

CHUNK_SEC = 2.5


def to_wav(data):
    buf = io.BytesIO()
    sf.write(buf, data, 16000, format="WAV", subtype="PCM_16")
    return buf.getvalue()


def post_chunk(wav_bytes, session_id, is_final):
    boundary = "StreamBoundary456"
    body = b""
    body += ("--" + boundary + "\r\n").encode()
    body += b'Content-Disposition: form-data; name="file"; filename="chunk.wav"\r\n'
    body += b"Content-Type: audio/wav\r\n\r\n"
    body += wav_bytes
    body += ("\r\n--" + boundary + "--\r\n").encode()

    url = f"{SERVER}?session_id={session_id}&is_final={str(is_final).lower()}"
    req = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
    )
    with urllib.request.urlopen(req, timeout=180) as resp:
        return json.loads(resp.read().decode("utf-8"))


def main():
    # 拼接：说话人A 一整段 + 说话人B 一整段
    a = sf.read(SPK1, dtype="float32")[0]
    b = sf.read(SPK2, dtype="float32")[0]
    audio = np.concatenate([
        a, np.zeros(int(16000 * 0.8), dtype="float32"), b,
    ])
    print(f"总音频: {len(audio)/16000:.1f}s, 切成 {CHUNK_SEC}s 块")

    total = len(audio)
    offset = 0
    idx = 0
    while offset < total:
        chunk = audio[offset:offset + int(16000 * CHUNK_SEC)]
        is_final = offset + len(chunk) >= total
        t0 = time.time()
        try:
            result = post_chunk(to_wav(chunk), "test-session", is_final)
        except Exception as e:
            print(f"块 {idx} 请求失败: {e}")
            break
        elapsed = time.time() - t0
        print(f"\n--- 块 {idx} (偏移 {offset/16000:.1f}s, 处理 {elapsed:.1f}s, final={is_final}) ---")
        for seg in result.get("segments", []):
            spk = seg["speaker"].replace("SPEAKER_", "spk")
            print(f"  [{seg['start']:5.1f}s-{seg['end']:5.1f}s] {spk}：{seg['text']}")
        offset += len(chunk)
        idx += 1
        time.sleep(0.3)  # 模拟上传间隔


if __name__ == "__main__":
    main()
