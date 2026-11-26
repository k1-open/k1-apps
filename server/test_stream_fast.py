"""
快速流式压测：模拟用户"每秒上传、去除 2 秒下限"的配置
======================================================
- 1 秒语音块 + 0.5 秒静音块混合上传（模拟说话间隙）
- 验证极短/静音切片不再导致 HTTP 500
"""
import io
import json
import time
import urllib.request
import urllib.error

import numpy as np
import soundfile as sf

SERVER = "http://127.0.0.1:8000/stream"
SPK1 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker1_a_cn_16k.wav"
SPK2 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker2_a_cn_16k.wav"


def to_wav(data):
    buf = io.BytesIO()
    sf.write(buf, data, 16000, format="WAV", subtype="PCM_16")
    return buf.getvalue()


def post_chunk(wav_bytes, session_id, is_final):
    boundary = "FastBoundary789"
    body = b""
    body += ("--" + boundary + "\r\n").encode()
    body += b'Content-Disposition: form-data; name="file"; filename="chunk.wav"\r\n'
    body += b"Content-Type: audio/wav\r\n\r\n"
    body += wav_bytes
    body += ("\r\n--" + boundary + "--\r\n").encode()
    url = f"{SERVER}?session_id={session_id}&is_final={str(is_final).lower()}"
    req = urllib.request.Request(
        url, data=body,
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
    )
    with urllib.request.urlopen(req, timeout=120) as resp:
        return resp.getcode(), json.loads(resp.read().decode("utf-8"))


def main():
    a = sf.read(SPK1, dtype="float32")[0]
    b = sf.read(SPK2, dtype="float32")[0]
    audio = np.concatenate([a, np.zeros(int(16000 * 0.8), dtype="float32"), b])

    # 切成 1s 块，每两个语音块之间插一个 0.5s 静音块（模拟说话间隙上传）
    silence = np.zeros(int(16000 * 0.5), dtype="float32")
    chunks = []
    offset = 0
    while offset < len(audio):
        chunk = audio[offset:offset + 16000]
        if len(chunk) > 0:
            chunks.append(chunk)
            if offset + 16000 < len(audio):
                chunks.append(silence)
        offset += 16000

    errors = 0
    for idx, chunk in enumerate(chunks):
        is_final = idx == len(chunks) - 1
        t0 = time.time()
        try:
            code, result = post_chunk(to_wav(chunk), "fast-test", is_final)
        except urllib.error.HTTPError as e:
            errors += 1
            print(f"块 {idx}: HTTP {e.code} (长度 {len(chunk)/16000:.2f}s)")
            continue
        elapsed = time.time() - t0
        segs = result.get("segments", [])
        desc = "; ".join(f"{s['speaker'][-2:]}:{s['text'][:14]}" for s in segs) or "(无文字)"
        print(f"块 {idx:2d} ({len(chunk)/16000:.2f}s, {elapsed:.1f}s): {desc}")

    print(f"\n完成: {len(chunks)} 块, 错误 {errors} 个")


if __name__ == "__main__":
    main()
