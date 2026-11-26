"""
下载 FunASR 一体化模型到 K1_FUNASR_DIR（默认 server/models/funasr）
============================================
用 ModelScope 国内源下载 4 个模型:
1. paraformer-large   - 中文语音识别 (ASR)
2. fsmn-vad           - 语音活动检测
3. ct-punc            - 标点恢复
4. cam++              - 说话人分离 (speaker embedding)
"""
import os
from pathlib import Path
from dotenv import load_dotenv
from modelscope import snapshot_download

load_dotenv(Path(__file__).resolve().parent / ".env")

CACHE_DIR = os.getenv("K1_FUNASR_DIR", str(Path(__file__).resolve().parent / "models" / "funasr"))

MODELS = {
    "paraformer": "iic/speech_paraformer-large_asr_nat-zh-cn-16k-common-vocab8404-pytorch",
    "vad": "iic/speech_fsmn_vad_zh-cn-16k-common-pytorch",
    "punc": "iic/punc_ct-transformer_cn-en-common-vocab471067-large",
    "spk": "iic/speech_campplus_sv_zh-cn_16k-common",
}

os.makedirs(CACHE_DIR, exist_ok=True)

for name, model_id in MODELS.items():
    print(f"===== 下载 {name}: {model_id} =====")
    try:
        path = snapshot_download(model_id, cache_dir=CACHE_DIR)
        print(f"完成: {path}")
    except Exception as e:
        print(f"失败: {e}")

print("全部下载完成")
