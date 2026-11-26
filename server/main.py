"""
FunASR 一体化服务：语音转文字 + 说话人分离
=============================================
给 Android 转录模块提供说话人分离 + 语音转文字 API。

模型（由 K1_FUNASR_DIR 指定，默认位于 server/models/funasr）:
    paraformer-large   - 中文语音识别 (ASR)
    fsmn-vad           - 语音活动检测
    ct-punc            - 标点恢复
    cam++              - 说话人分离

启动:
    pip install funasr modelscope fastapi uvicorn python-multipart soundfile
    python main.py

接口:
    POST /diarize    上传音频，返回 说话人分段+文字
    GET  /health     健康检查
"""

import os
import io
import time
import glob
import uvicorn
import numpy as np
import torch
from pathlib import Path
from typing import Optional
from dotenv import load_dotenv
from fastapi import FastAPI, UploadFile, File, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

# ============ 配置 ============
load_dotenv(Path(__file__).resolve().parent / ".env")
# 关闭联网更新（纯本地模式）
FUNASR_DIR = Path(os.getenv("K1_FUNASR_DIR", str(Path(__file__).resolve().parent / "models" / "funasr")))
os.environ.setdefault("MODELSCOPE_CACHE", str(FUNASR_DIR))

HOST = os.getenv("K1_SERVER_HOST", "0.0.0.0")
PORT = int(os.getenv("K1_SERVER_PORT", "8000"))
MAX_AUDIO_BYTES = int(os.getenv("K1_MAX_AUDIO_MB", "25")) * 1024 * 1024

# ============ 初始化模型（启动时加载一次，纯本地模式）============
print("正在加载 FunASR 一体化模型（纯本地模式）...")
t0 = time.time()

model = None
device = "cpu"


def find_model_dir(keyword: str) -> str:
    """在 FUNASR_DIR 下按关键字找到模型目录（含 config.yaml 的目录）"""
    for root, dirs, files in os.walk(FUNASR_DIR):
        if "config.yaml" in files:
            if keyword in root.lower():
                return root
    # 找不到就直接用关键字搜索目录
    matches = [p for p in glob.glob(str(FUNASR_DIR / "**" / keyword), recursive=True)]
    if matches:
        return matches[0]
    return str(FUNASR_DIR / keyword)


try:
    from funasr import AutoModel

    paraformer_dir = find_model_dir("paraformer")
    vad_dir = find_model_dir("fsmn_vad")
    punc_dir = find_model_dir("punc")
    spk_dir = find_model_dir("campplus")

    print(f"  paraformer: {paraformer_dir}")
    print(f"  vad: {vad_dir}")
    print(f"  punc: {punc_dir}")
    print(f"  spk(cam++): {spk_dir}")

    model = AutoModel(
        model=paraformer_dir,
        vad_model=vad_dir,
        punc_model=punc_dir,
        spk_model=spk_dir,
        device=device,
        disable_update=True,
    )
    print(f"模型加载完成，耗时 {time.time()-t0:.1f}s，设备: {device}")
except Exception as e:
    print(f"模型加载失败: {e}")
    import traceback
    traceback.print_exc()
    model = None

# ============ FastAPI 应用 ============
app = FastAPI(title="FunASR Diarization Service", version="2.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=[x.strip() for x in os.getenv("K1_CORS_ORIGINS", "*").split(",") if x.strip()],
    allow_credentials=os.getenv("K1_CORS_ALLOW_CREDENTIALS", "false").lower() == "true",
    allow_methods=["*"],
    allow_headers=["*"],
)


class DiarizeResult(BaseModel):
    """语音转文字 + 说话人分离结果"""
    success: bool
    duration: float = 0.0
    num_speakers: int = 0
    segments: list = []      # [{"start":0.5,"end":3.2,"speaker":"SPEAKER_00","text":"你好"}]
    speaker_texts: list = []  # [{"speaker":"SPEAKER_00","text":"你好世界"}]
    error: Optional[str] = None


@app.get("/health")
def health():
    return {
        "status": "ok" if model is not None else "model_not_loaded",
        "device": device,
        "model": "funasr-paraformer-large + cam++",
    }


@app.post("/diarize", response_model=DiarizeResult)
async def diarize(
    file: UploadFile = File(...),
    num_speakers: Optional[int] = None,
):
    """
    上传音频文件，返回 语音转文字 + 说话人分离 结果。

    参数:
        file: 音频文件（wav/mp3/flac 等）
        num_speakers: 预期说话人数（可选，不填自动检测）
    """
    if model is None:
        raise HTTPException(status_code=503, detail="模型未加载，请检查服务日志")

    audio_bytes = await file.read()
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="音频文件超过大小限制")
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="音频文件为空")

    print(f"收到音频: {file.filename}, {len(audio_bytes)} bytes, num_speakers={num_speakers}")

    # 用 soundfile 解码成 numpy（16kHz 单声道），避免 torchaudio/torchcodec 问题
    try:
        import soundfile as sf

        buffer = io.BytesIO(audio_bytes)
        data, sample_rate = sf.read(buffer, dtype="float32")
        if data.ndim > 1:
            data = data.mean(axis=1)  # 转单声道

        # 重采样到 16kHz
        if sample_rate != 16000:
            # 简单线性插值重采样
            target = int(data.shape[0] * 16000 / sample_rate)
            x_old = np.linspace(0, 1, len(data))
            x_new = np.linspace(0, 1, target)
            data = np.interp(x_new, x_old, data).astype(np.float32)

        duration = len(data) / 16000
        if duration < 0.5:
            raise HTTPException(status_code=400, detail="音频太短，至少 0.5 秒")

    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"音频解码失败: {e}")

    # 执行 FunASR 一体化识别（ASR + 标点 + 说话人分离）
    t0 = time.time()
    try:
        spk_kwargs = {}
        if num_speakers:
            spk_kwargs["num_speakers"] = num_speakers

        res = model.generate(
            input=data,
            batch_size_s=300,
            spk_model_kwargs=spk_kwargs,
        )
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"识别失败: {e}")

    elapsed = time.time() - t0
    print(f"识别完成，耗时 {elapsed:.2f}s, 时长 {duration:.1f}s")

    # 整理结果
    # FunASR sentence_info 的 start/end 单位是毫秒，需 /1000 转秒；
    # 说话人按首次出现顺序重排为 1 开始的连续编号（spk1/spk2/...）
    raw_items = []
    if res and isinstance(res[0], dict):
        for item in res[0].get("sentence_info", []):
            spk = item.get("spk")
            if spk is None:
                continue
            raw_items.append(item)

    # 按时间顺序排序（毫秒）
    raw_items.sort(key=lambda x: float(x.get("start", 0)))

    # 初步分段（先用原始簇编号）
    segments = []
    for item in raw_items:
        segments.append({
            "start": round(float(item.get("start", 0)) / 1000.0, 2),
            "end": round(float(item.get("end", 0)) / 1000.0, 2),
            "speaker": f"RAW_SPK_{int(item['spk'])}",
            "text": item.get("text", "").strip(),
        })

    # 后处理：合并总时长过短的说话人簇（"嗯""哦"等应和声被聚类误分）
    # 阈值 1.5 秒；只在该簇总时长不足 1.5s 时并入时间上最近的说话人
    spk_duration = {}
    for seg in segments:
        spk_duration[seg["speaker"]] = spk_duration.get(seg["speaker"], 0.0) + (seg["end"] - seg["start"])

    short_spks = {s for s, d in spk_duration.items() if d < 1.5}
    if short_spks and len(spk_duration) > 1:
        merged_segments = []
        for i, seg in enumerate(segments):
            if seg["speaker"] in short_spks:
                best = None
                best_gap = float("inf")
                for j, other in enumerate(segments):
                    if j == i or other["speaker"] in short_spks:
                        continue
                    gap = other["end"] - seg["start"] if other["end"] <= seg["start"] else seg["end"] - other["start"]
                    if gap < best_gap:
                        best_gap = gap
                        best = other["speaker"]
                if best is not None:
                    seg["speaker"] = best
            merged_segments.append(seg)
        segments = merged_segments

    # 重新编号：按首次出现顺序 -> SPEAKER_01 / SPEAKER_02 ...
    speaker_order = {}
    speakers = set()
    for seg in segments:
        if seg["speaker"] not in speaker_order:
            speaker_order[seg["speaker"]] = len(speaker_order) + 1
        seg["speaker"] = f"SPEAKER_{speaker_order[seg['speaker']]:02d}"
        speakers.add(seg["speaker"])

    # 按说话人汇总文字（用户要的格式: spk1: 内容）
    speaker_texts = []
    for spk in sorted(speakers):
        texts = [s["text"] for s in segments if s["speaker"] == spk and s["text"]]
        speaker_texts.append({
            "speaker": spk,
            "text": "".join(texts),
        })

    return DiarizeResult(
        success=True,
        duration=round(duration, 2),
        num_speakers=len(speakers),
        segments=segments,
        speaker_texts=speaker_texts,
    )


# ============ 流式识别（/stream）============
# 思路: Android 录音时每 ~2.5s 上传一个音频切片，服务端逐块识别，
#       并用 cam++ 的说话人 embedding 做跨切片匹配，保证同一说话人编号稳定。
# 注意: 句段 <1s 时声纹质量差（诊断: 0.5s 同人相似度仅 ~0.35），不参与匹配，
#       直接归属上一个说话人；>=1s 时相似度同人 ~0.8 / 异人 ~0.1，阈值取 0.5。
STREAM_SPK_THRESHOLD = 0.5   # 说话人 embedding 余弦相似度阈值


class StreamSession:
    def __init__(self):
        self.profiles = []       # [{"id": 1, "embedding": ndarray(192,)}]
        self.last_ts = time.time()


stream_sessions = {}


def _cleanup_stream_sessions(max_idle=1800):
    """清理超过 max_idle 秒未更新的会话，防止长录音后泄漏"""
    now = time.time()
    stale = [sid for sid, s in stream_sessions.items() if now - s.last_ts > max_idle]
    for sid in stale:
        stream_sessions.pop(sid, None)


def _cosine(a, b):
    a = a.flatten()
    b = b.flatten()
    denom = float(np.linalg.norm(a) * np.linalg.norm(b)) + 1e-8
    return float(np.dot(a, b) / denom)


def _decode_audio(audio_bytes):
    """解码任意音频字节 -> (np.float32 16k mono)"""
    import soundfile as sf

    buffer = io.BytesIO(audio_bytes)
    data, sample_rate = sf.read(buffer, dtype="float32")
    if data.ndim > 1:
        data = data.mean(axis=1)
    if sample_rate != 16000:
        target = int(data.shape[0] * 16000 / sample_rate)
        data = np.interp(
            np.linspace(0, 1, target),
            np.linspace(0, 1, len(data)),
            data,
        ).astype(np.float32)
    return data


def _match_speaker(sess, seg_wave, spk_id_fallback):
    """
    提取句段声纹并匹配/注册说话人。
    返回 (spk_id, 是否新建)。
    """
    dur = len(seg_wave) / 16000.0
    if dur < 1.0:
        # 短句段不做声纹判断，归属上一个说话人
        return spk_id_fallback, False
    try:
        spk_res = model.inference(
            [seg_wave], model=model.spk_model, kwargs=model.spk_kwargs, fs=16000
        )
        emb_np = np.asarray(spk_res[0]["spk_embedding"]).flatten()
    except Exception as e:
        print(f"  [stream] embedding 提取失败: {e}")
        return spk_id_fallback, False

    best_id, best_sim = None, -1.0
    for prof in sess.profiles:
        sim = _cosine(emb_np, prof["embedding"])
        if sim > best_sim:
            best_sim, best_id = sim, prof["id"]

    if best_id is not None and best_sim >= STREAM_SPK_THRESHOLD:
        # 匹配到已有说话人，EMA 平滑更新其参考声纹
        for prof in sess.profiles:
            if prof["id"] == best_id:
                prof["embedding"] = 0.5 * prof["embedding"] + 0.5 * emb_np
                break
        return best_id, False

    new_id = len(sess.profiles) + 1
    sess.profiles.append({"id": new_id, "embedding": emb_np})
    return new_id, True


@app.post("/stream")
async def stream_diarize(
    file: UploadFile = File(...),
    session_id: str = "default",
    is_final: bool = False,
):
    """
    流式增量识别: 每块上传新录制的音频切片，返回该切片内的
    说话人分段（speaker/text）。同一 session_id 下说话人编号保持一致。

    参数:
        file: 本切片音频（wav/mp3 等）
        session_id: 会话标识（同一录音期间保持一致）
        is_final: 是否最后一块（true 后清除会话状态）
    """
    if model is None:
        raise HTTPException(status_code=503, detail="模型未加载，请检查服务日志")

    audio_bytes = await file.read()
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="音频文件超过大小限制")
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="音频为空")

    # 1. 解码本切片
    try:
        chunk = _decode_audio(audio_bytes)
    except Exception as e:
        raise HTTPException(status_code=400, detail=f"音频解码失败: {e}")

    sess = stream_sessions.setdefault(session_id, StreamSession())
    sess.last_ts = time.time()
    _cleanup_stream_sessions()

    # 2. 对本切片做一体化识别（ASR + 标点 + 说话人）
    #    容错: 推理失败返回空结果并记录日志，不让单个坏块打断录音流程
    try:
        res = model.generate(input=chunk, batch_size_s=300)
    except Exception as e:
        print(f"  [stream] ASR 推理失败: {e}")
        if is_final:
            stream_sessions.pop(session_id, None)
        return {
            "success": True,
            "is_final": is_final,
            "segments": [],
        }

    new_segments = []
    if res and isinstance(res[0], dict):
        for item in res[0].get("sentence_info", []):
            # text 字段可能是 str 也可能是 list（空语音等边界情况），统一转成 str
            raw_text = item.get("text", "")
            if isinstance(raw_text, list):
                raw_text = "".join(str(t) for t in raw_text)
            text = raw_text.strip()
            if not text:
                continue
            try:
                start_ms = float(item.get("start", 0))
                end_ms = float(item.get("end", 0))
            except (TypeError, ValueError):
                start_ms, end_ms = 0.0, 0.0

            # 3. 说话人归属：>=1s 句段做声纹匹配，短句段归属上一个
            #    注意 start 可能为负（VAD 边界），需钳制到 [0, len(chunk)]
            last_spk = sess.profiles[-1]["id"] if sess.profiles else 1
            s = max(0, min(len(chunk) - 1, int(start_ms / 1000.0 * 16000)))
            e = max(s + 1, min(len(chunk), int(end_ms / 1000.0 * 16000)))
            seg_wave = chunk[s:e]
            spk_id, _ = _match_speaker(sess, seg_wave, last_spk)

            new_segments.append({
                "speaker": f"SPEAKER_{spk_id:02d}",
                "text": text,
                "start": round(start_ms / 1000.0, 2),
                "end": round(end_ms / 1000.0, 2),
            })

    if is_final:
        stream_sessions.pop(session_id, None)

    return {
        "success": True,
        "is_final": is_final,
        "segments": new_segments,
    }


if __name__ == "__main__":
    print(f"\n服务启动: http://{HOST}:{PORT}")
    print(f"健康检查: http://{HOST}:{PORT}/health")
    print(f"API 文档: http://{HOST}:{PORT}/docs\n")
    uvicorn.run(app, host=HOST, port=PORT)
