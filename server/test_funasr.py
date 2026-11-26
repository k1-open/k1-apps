"""
FunASR 端到端测试：说话人分离 + 语音转文字
=============================================
用 cam++ 模型自带的两个说话人示例音频拼接成一段混合音频，
上传到本地 /diarize 服务，验证返回 spk1/spk2 + 文字内容。

用法:
    python test_funasr.py
"""
import io
import json
import urllib.request

import numpy as np
import soundfile as sf

SERVER = "http://127.0.0.1:8000/diarize"

# cam++ 模型自带的两个说话人示例（不同人声）
SPK1 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker1_a_cn_16k.wav"
SPK2 = r"D:\models\funasr\models\iic--speech_campplus_sv_zh-cn_16k-common\snapshots\master\examples\speaker2_a_cn_16k.wav"

def main():
    # 1. 拼接两个说话人的音频（各来 2 段，中间加 0.6s 静音，模拟对话）
    parts = []
    for _ in range(2):
        parts.append(sf.read(SPK1, dtype="float32")[0])
        parts.append(np.zeros(int(16000 * 0.6), dtype="float32"))
        parts.append(sf.read(SPK2, dtype="float32")[0])
        parts.append(np.zeros(int(16000 * 0.6), dtype="float32"))
    data = np.concatenate(parts)

    # 2. 写临时 wav 并上传
    wav_buf = io.BytesIO()
    sf.write(wav_buf, data, 16000, format="WAV", subtype="PCM_16")
    wav_bytes = wav_buf.getvalue()
    print(f"测试音频: {len(wav_bytes)} bytes, 时长 {len(data)/16000:.1f}s")

    boundary = "TestBoundary123"
    body = b""
    body += ("--" + boundary + "\r\n").encode()
    body += b'Content-Disposition: form-data; name="file"; filename="test.wav"\r\n'
    body += b"Content-Type: audio/wav\r\n\r\n"
    body += wav_bytes
    body += ("\r\n--" + boundary + "--\r\n").encode()

    req = urllib.request.Request(
        SERVER,
        data=body,
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
    )

    # 3. 请求并输出
    with urllib.request.urlopen(req, timeout=180) as resp:
        result = json.loads(resp.read().decode("utf-8"))

    print("\n===== 结果 =====")
    print(f"success: {result['success']}")
    print(f"duration: {result['duration']}s, num_speakers: {result['num_speakers']}")

    print("\n--- 说话人汇总（用户要求的格式）---")
    for st in result["speaker_texts"]:
        spk = st["speaker"].replace("SPEAKER_", "spk")
        print(f"{spk}：{st['text']}")

    print("\n--- 分段明细 ---")
    for seg in result["segments"]:
        spk = seg["speaker"].replace("SPEAKER_", "spk")
        print(f"[{seg['start']:6.2f}s - {seg['end']:6.2f}s] {spk}：{seg['text']}")


if __name__ == "__main__":
    main()
