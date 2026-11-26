"""
本地测试脚本：用本地音频文件测试说话人分离
==========================================
用法:
    D:\conda\python.exe test_audio.py 测试音频.wav

或者直接把音频文件命名为 test.wav 放在 server 目录下，然后直接运行:
    D:\conda\python.exe test_audio.py
"""

import sys
import os
import requests
from pathlib import Path

# 服务地址
SERVER_URL = "http://localhost:8000/diarize"

def test_diarize(audio_path: str):
    audio_path = Path(audio_path)
    if not audio_path.exists():
        print(f"错误: 音频文件不存在: {audio_path}")
        print("请把一个 wav 音频文件放到这个目录下，然后重新运行")
        sys.exit(1)

    print(f"测试音频: {audio_path.name}")
    print(f"文件大小: {audio_path.stat().st_size / 1024:.1f} KB")
    print("-" * 50)
    print("正在上传并分析...")

    # 上传音频文件到服务
    with open(audio_path, "rb") as f:
        files = {"file": (audio_path.name, f, "audio/wav")}
        try:
            response = requests.post(SERVER_URL, files=files, timeout=120)
        except Exception as e:
            print(f"请求失败: {e}")
            print("请确认服务已经启动（run.bat 正在运行）")
            sys.exit(1)

    if response.status_code != 200:
        print(f"服务返回错误: {response.status_code}")
        print(response.text)
        sys.exit(1)

    result = response.json()

    if not result.get("success"):
        print(f"分析失败: {result.get('error')}")
        sys.exit(1)

    # 输出结果
    print("-" * 50)
    print(f"音频时长: {result['duration']:.1f} 秒")
    print(f"检测到说话人: {result['num_speakers']} 人")
    print("-" * 50)
    print("说话人分段:")

    for seg in result["segments"]:
        line = f"  [{seg['start']:6.2f}s -> {seg['end']:6.2f}s] {seg['speaker']}"
        print(line)

    print("-" * 50)
    print("测试完成！")

if __name__ == "__main__":
    if len(sys.argv) > 1:
        audio_file = sys.argv[1]
    else:
        # 默认用 test.wav
        audio_file = Path(__file__).parent / "test.wav"

    test_diarize(str(audio_file))
