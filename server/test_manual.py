"""
测试手动构建 SpeakerDiarization pipeline（带本地 PLDA）
"""
import os
os.environ.setdefault("HF_HOME", r"D:\models\pyannote\hf_cache")

import torch
from pathlib import Path

LOCAL_DIR = Path(r"D:\models\pyannote\local")
SEG_MODEL = LOCAL_DIR / "models" / "pyannote_model_segmentation-3.0.bin"
EMB_MODEL = LOCAL_DIR / "models" / "pyannote_model_wespeaker-voxceleb-resnet34-LM.bin"
PLDA_DIR = LOCAL_DIR / "plda"

print("加载 segmentation 模型...")
from pyannote.audio import Model
segmentation = Model.from_pretrained(str(SEG_MODEL))
print("segmentation 模型加载成功")

print("加载 embedding 模型...")
embedding = Model.from_pretrained(str(EMB_MODEL))
print("embedding 模型加载成功")

print("创建 SpeakerDiarization pipeline...")
from pyannote.audio.pipelines import SpeakerDiarization

# 传 plda 目录路径
pipeline = SpeakerDiarization(
    segmentation=segmentation,
    embedding=embedding,
    plda=str(PLDA_DIR),
)
print("pipeline 创建成功！")
