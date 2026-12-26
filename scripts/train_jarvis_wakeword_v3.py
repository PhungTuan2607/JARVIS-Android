#!/usr/bin/env python3
"""
openWakeWord Classifier Head Training Script v3 for "jarvis" (real neural TTS speech).

Upgrades over v2:
- Replaces synthetic sine-wave audio (24 clips) with real multi-speaker neural speech via edge_tts
  (English US/UK/AU male & female + Vietnamese male & female).
- Large diverse negative speech corpus: confusable English words ("travis", "harvest", "service",
  "javascript", ...), Vietnamese everyday sentences & phonetic lookalikes ("hãy cho biết",
  "gia vị nấu ăn", "giả vờ thôi", ...), English everyday sentences, wind/rumble/noise/clicks/silence.
- Exact end-aligned positive window labeling (never labels leading/trailing silence as positive).
- Acoustic augmentations: room reverb, noise (white/low-freq), distance volume scaling, speed jitter.
- Speaker-independent validation split (held-out voices) + FPR-aware threshold report.
"""

import asyncio
import hashlib
import os
import random
import sys
import time
import numpy as np
import scipy.signal
import miniaudio
import edge_tts
import torch
import torch.nn as nn
import torch.optim as optim
import onnxruntime as ort

SEED = 42
random.seed(SEED)
np.random.seed(SEED)
torch.manual_seed(SEED)

SR = 16000
CHUNK = 1280
MEL_CONTEXT = 480
MEL_BINS = 32
MEL_WINDOW = 76
EMB_DIM = 96
EMB_WINDOW = 16

# Train voices (diverse accents + genders + Vietnamese)
POS_VOICES_EN = [
    "en-US-GuyNeural",
    "en-US-AriaNeural",
    "en-GB-RyanNeural",
    "en-GB-SoniaNeural",
]
POS_VOICES_VI = [
    "vi-VN-NamMinhNeural",
    "vi-VN-HoaiMyNeural",
]
ALL_POS_VOICES = POS_VOICES_EN + POS_VOICES_VI

# Hold out 1 voice strictly for speaker-independent validation
VAL_VOICE_NAMES = {"en-GB-SoniaNeural"}

POS_PHRASES_EN = [
    "Jarvis",
    "Hey Jarvis",
    "Ok Jarvis",
]
POS_PHRASES_VI = [
    "Jarvis",
    "Jarvis ơi",
    "Này Jarvis",
]

HARD_NEG_WORDS_EN = [
    "travis", "harvest", "service", "surface", "nervous", "office", "artist",
    "alice", "paris", "charles", "java", "javascript", "davis",
    "martin", "marcus", "garlic", "target", "charlie", "harvey",
    "marvin", "garmin", "practice", "status", "canvas", "partner",
]

NEG_SENTENCES_EN = [
    "hello everyone how are you doing today",
    "what time is it right now",
    "good morning have a great day",
    "thank you very much for your help",
    "please open the door for me",
    "turn on the lights in the living room",
    "play some relaxing music on the speaker",
    "check my latest messages and emails",
    "let me know when you arrive home",
    "I am on my way right now",
]

NEG_SENTENCES_VI = [
    "xin chào bạn hôm nay thế nào rồi",
    "đi ăn cơm chưa bạn ơi",
    "mấy giờ rồi nhỉ",
    "trời hôm nay đẹp quá đi mất",
    "bật đèn phòng ngủ giúp mình nhé",
    "tắt quạt đi lạnh quá",
    "mở nhạc nghe chơi một chút",
    "điện thoại sắp hết pin rồi",
    "có tin nhắn mới từ bạn bè",
    "hãy cho biết thời tiết hôm nay",
    "cho biết thông tin mới nhất",
    "gia vị nấu ăn ở trong bếp",
    "giá vé máy bay hôm nay bao nhiêu",
    "giả vờ thôi đừng tin nhé",
    "dạ vâng ạ tôi hiểu rồi",
    "cảm ơn bạn rất nhiều nhé",
    "đợi một chút nhé tôi sắp xong rồi",
    "tôi đang bận làm việc chút",
    "bạn có nghe rõ tôi nói không",
    "chúc bạn ngủ ngon nhé",
    "sáng nay đi làm hơi muộn",
    "để tôi kiểm tra lại một lần nữa",
    "hay quá đi mất luôn",
    "bạn nói lại lần nữa đi",
    "đóng cửa lại cho đỡ ồn",
    "bật chế độ im lặng giúp tôi",
]

RATES = ["-10%", "+10%"]


CACHE_DIR = os.path.join(os.path.dirname(__file__), "tts_cache")


async def tts_to_pcm(text: str, voice: str, rate: str, sem: asyncio.Semaphore):
    os.makedirs(CACHE_DIR, exist_ok=True)
    key = hashlib.md5(f"{voice}|{rate}|{text}".encode("utf-8")).hexdigest()
    cache_path = os.path.join(CACHE_DIR, f"{key}.npy")
    if os.path.exists(cache_path):
        try:
            return np.load(cache_path)
        except Exception:
            pass
    async with sem:
        for attempt in range(3):
            try:
                async def _fetch():
                    comm = edge_tts.Communicate(text=text, voice=voice, rate=rate)
                    buf = bytearray()
                    async for chunk in comm.stream():
                        if chunk["type"] == "audio":
                            buf.extend(chunk["data"])
                    return bytes(buf)
                mp3_bytes = await asyncio.wait_for(_fetch(), timeout=15.0)
                if not mp3_bytes:
                    continue
                decoded = miniaudio.decode(
                    mp3_bytes,
                    output_format=miniaudio.SampleFormat.SIGNED16,
                    nchannels=1,
                    sample_rate=SR,
                )
                pcm = np.frombuffer(decoded.samples, dtype=np.int16).astype(np.float32)
                pcm = trim_silence(pcm)
                try:
                    np.save(cache_path, pcm)
                except Exception:
                    pass
                return pcm
            except Exception as e:
                if attempt == 2:
                    print(f"  [warn] TTS failed ({voice}, '{text}'): {e}", flush=True)
                    return None
                await asyncio.sleep(0.5 * (attempt + 1))
    return None


def trim_silence(pcm: np.ndarray, threshold_ratio: float = 0.04, pad_samples: int = 800) -> np.ndarray:
    if len(pcm) == 0:
        return pcm
    peak = np.max(np.abs(pcm))
    if peak < 10.0:
        return pcm
    mask = np.abs(pcm) > (peak * threshold_ratio)
    if not np.any(mask):
        return pcm
    first = max(0, int(np.argmax(mask)) - pad_samples)
    last = min(len(pcm), int(len(mask) - np.argmax(mask[::-1])) + pad_samples)
    return pcm[first:last]


def add_reverb(pcm: np.ndarray) -> np.ndarray:
    decay = np.random.uniform(0.04, 0.14)
    ir_len = int(SR * np.random.uniform(0.08, 0.25))
    t = np.arange(ir_len, dtype=np.float32) / SR
    ir = np.random.normal(0, 1, ir_len).astype(np.float32) * np.exp(-t / decay)
    ir[0] = 1.0
    ir /= (np.linalg.norm(ir) + 1e-6)
    wet = scipy.signal.fftconvolve(pcm, ir, mode="full")[:len(pcm)]
    mix = np.random.uniform(0.15, 0.45)
    return (1.0 - mix) * pcm + mix * wet


def augment_audio(pcm: np.ndarray, is_pos: bool) -> np.ndarray:
    x = pcm.copy()
    if len(x) < 1600:
        return x

    # Slight speed jitter (resample)
    if np.random.rand() < 0.7:
        factor = np.random.uniform(0.90, 1.12)
        new_len = max(1600, int(len(x) * factor))
        x = scipy.signal.resample(x, new_len).astype(np.float32)

    # Occasional room reverb (simulates 1-3 m distance)
    if np.random.rand() < 0.55:
        x = add_reverb(x)

    # Normalize & scale to realistic int16 range (near & far field)
    peak = np.max(np.abs(x))
    if peak > 1.0:
        target_peak = np.random.uniform(1800.0, 16000.0) if is_pos else np.random.uniform(1200.0, 16000.0)
        x = x / peak * target_peak

    # Add realistic background noise (white / low-freq hum)
    if np.random.rand() < 0.8:
        noise_std = np.random.uniform(20.0, 260.0)
        noise = np.random.normal(0, noise_std, len(x)).astype(np.float32)
        if np.random.rand() < 0.5:
            # Low-freq rumble/hum
            b, a = scipy.signal.butter(2, 300.0 / (SR / 2.0), btype="low")
            noise = scipy.signal.lfilter(b, a, noise).astype(np.float32) * 2.0
        x = x + noise

    return np.clip(x, -32768.0, 32767.0).astype(np.float32)


def make_non_speech_negatives(count: int = 36):
    clips = []
    for _ in range(count):
        kind = np.random.choice(["silence", "white", "wind", "click", "tone"])
        dur = int(SR * np.random.uniform(1.8, 3.0))
        if kind == "silence":
            c = np.random.normal(0, np.random.uniform(5.0, 40.0), dur)
        elif kind == "white":
            c = np.random.normal(0, np.random.uniform(50.0, 1500.0), dur)
        elif kind == "wind":
            n = np.random.normal(0, 1.0, dur)
            b, a = scipy.signal.butter(3, np.random.uniform(120, 450) / (SR / 2.0), btype="low")
            c = scipy.signal.lfilter(b, a, n) * np.random.uniform(600.0, 6000.0)
        elif kind == "click":
            c = np.random.normal(0, 30.0, dur)
            for _ in range(np.random.randint(1, 5)):
                pos = np.random.randint(200, dur - 200)
                c[pos:pos + 80] += np.random.normal(0, 8000.0, 80) * np.exp(-np.arange(80) / 15.0)
        else:
            t = np.arange(dur) / SR
            c = np.sin(2 * np.pi * np.random.uniform(100, 3000) * t) * np.random.uniform(500.0, 5000.0)
        clips.append(np.clip(c, -32768.0, 32767.0).astype(np.float32))
    return clips


class OwwFeatureExtractor:
    def __init__(self, mel_path: str, emb_path: str):
        self.mel_session = ort.InferenceSession(mel_path)
        self.emb_session = ort.InferenceSession(emb_path)

    def extract_windows(self, pcm: np.ndarray):
        if len(pcm) < CHUNK + MEL_CONTEXT:
            pcm = np.pad(pcm, (0, (CHUNK + MEL_CONTEXT) - len(pcm)))

        history = np.zeros(CHUNK + MEL_CONTEXT, dtype=np.float32)
        mel_frames = []
        embeddings = []
        windows = []

        for i in range(0, len(pcm) - CHUNK + 1, CHUNK):
            chunk = pcm[i:i + CHUNK].copy()
            history[:MEL_CONTEXT] = history[CHUNK:]
            history[MEL_CONTEXT:] = chunk

            mel_out = self.mel_session.run(None, {"input": history.reshape(1, -1)})[0].flatten()
            n_frames = len(mel_out) // MEL_BINS
            for f in range(n_frames):
                frame = mel_out[f * MEL_BINS:(f + 1) * MEL_BINS] / 10.0 + 2.0
                mel_frames.append(frame)
                if len(mel_frames) > MEL_WINDOW:
                    mel_frames.pop(0)
            # Match OpenWakeWordDetector.kt EXACTLY: compute ONE embedding per 80 ms chunk (1280 samples),
            # NOT once per 10 ms mel frame!
            if len(mel_frames) == MEL_WINDOW:
                mel_in = np.array(mel_frames, dtype=np.float32).reshape(1, MEL_WINDOW, MEL_BINS, 1)
                emb = self.emb_session.run(None, {"input_1": mel_in})[0].flatten()
                embeddings.append(emb[:EMB_DIM])
                if len(embeddings) > EMB_WINDOW:
                    embeddings.pop(0)
                if len(embeddings) == EMB_WINDOW:
                    windows.append(np.array(embeddings, dtype=np.float32))
        return windows


class JarvisHead(nn.Module):
    def __init__(self, emb_window=16, emb_dim=96, hidden_dim=96):
        super().__init__()
        self.net = nn.Sequential(
            nn.Flatten(),
            nn.Linear(emb_window * emb_dim, hidden_dim),
            nn.LayerNorm(hidden_dim),
            nn.ReLU(),
            nn.Dropout(0.35),
            nn.Linear(hidden_dim, 32),
            nn.LayerNorm(32),
            nn.ReLU(),
            nn.Dropout(0.25),
            nn.Linear(32, 1),
            nn.Sigmoid(),
        )

    def forward(self, x):
        return self.net(x)


async def generate_corpus():
    sem = asyncio.Semaphore(3)
    t0 = time.time()
    pos_tasks = []
    pos_meta = []

    print("Synthesizing positive speech clips via edge_tts...")
    for v in POS_VOICES_EN:
        for p in POS_PHRASES_EN:
            for r in RATES:
                pos_tasks.append(tts_to_pcm(p, v, r, sem))
                pos_meta.append((v, p, r))
    for v in POS_VOICES_VI:
        for p in POS_PHRASES_VI:
            for r in RATES:
                pos_tasks.append(tts_to_pcm(p, v, r, sem))
                pos_meta.append((v, p, r))

    neg_tasks = []
    neg_meta = []
    print("Synthesizing hard negative & everyday speech clips via edge_tts...")
    en_neg_voices = ["en-US-GuyNeural", "en-US-AriaNeural", "en-GB-RyanNeural"]
    for w in HARD_NEG_WORDS_EN:
        v = random.choice(en_neg_voices)
        neg_tasks.append(tts_to_pcm(w, v, "+0%", sem))
        neg_meta.append((v, w))

    for s in NEG_SENTENCES_EN:
        v = random.choice(en_neg_voices)
        neg_tasks.append(tts_to_pcm(s, v, random.choice(["-8%", "+0%", "+8%"]), sem))
        neg_meta.append((v, s))

    for s in NEG_SENTENCES_VI:
        v = random.choice(POS_VOICES_VI)
        neg_tasks.append(tts_to_pcm(s, v, random.choice(["-8%", "+0%", "+8%"]), sem))
        neg_meta.append((v, s))

    pos_pcms = await asyncio.gather(*pos_tasks)
    neg_pcms = await asyncio.gather(*neg_tasks)
    print(f"TTS generation completed in {time.time() - t0:.1f}s", flush=True)

    pos_train, pos_val = [], []
    for (v, p, r), pcm in zip(pos_meta, pos_pcms):
        if pcm is None or len(pcm) < 2400:
            continue
        if v in VAL_VOICE_NAMES:
            pos_val.append(pcm)
        else:
            pos_train.append(pcm)

    neg_train, neg_val = [], []
    for (v, text), pcm in zip(neg_meta, neg_pcms):
        if pcm is None or len(pcm) < 2400:
            continue
        if v in VAL_VOICE_NAMES or random.random() < 0.15:
            neg_val.append(pcm)
        else:
            neg_train.append(pcm)

    ns = make_non_speech_negatives(48)
    neg_train.extend(ns[:36])
    neg_val.extend(ns[36:])

    print(f"Raw clips: pos_train={len(pos_train)}, pos_val={len(pos_val)}, neg_train={len(neg_train)}, neg_val={len(neg_val)}")
    return pos_train, pos_val, neg_train, neg_val


def build_feature_set(extractor, pos_clips, neg_clips, pos_aug=4, neg_aug=2):
    X_pos, X_neg = [], []

    for pcm in pos_clips:
        for a in range(pos_aug):
            aug = augment_audio(pcm, is_pos=True) if a > 0 else pcm
            # Pad with realistic leading/trailing context so total length gives end-aligned windows
            lead = np.random.normal(0, 20.0, int(SR * np.random.uniform(1.2, 1.8))).astype(np.float32)
            trail = np.random.normal(0, 20.0, int(SR * np.random.uniform(0.24, 0.52))).astype(np.float32)
            full = np.concatenate([lead, aug, trail])
            wins = extractor.extract_windows(full)
            if not wins:
                continue
            # ONLY label the trailing 2-3 end-aligned windows as positive (when keyword finishes)!
            n_pos = min(3, len(wins))
            for w in wins[-n_pos:]:
                X_pos.append(w)
            # Earlier leading silence windows are valuable negatives
            if len(wins) > 6:
                for w in wins[:-6]:
                    X_neg.append(w)

    for pcm in neg_clips:
        for a in range(neg_aug):
            aug = augment_audio(pcm, is_pos=False) if a > 0 else pcm
            lead = np.random.normal(0, 20.0, int(SR * np.random.uniform(0.9, 1.5))).astype(np.float32)
            trail = np.random.normal(0, 20.0, int(SR * np.random.uniform(0.25, 0.55))).astype(np.float32)
            full = np.concatenate([lead, aug, trail])
            wins = extractor.extract_windows(full)
            for w in wins:
                X_neg.append(w)

    X_pos = np.array(X_pos, dtype=np.float32)
    X_neg = np.array(X_neg, dtype=np.float32)
    y_pos = np.ones((len(X_pos), 1), dtype=np.float32)
    y_neg = np.zeros((len(X_neg), 1), dtype=np.float32)

    X = np.concatenate([X_pos, X_neg], axis=0)
    y = np.concatenate([y_pos, y_neg], axis=0)
    print(f"  windows -> pos={len(X_pos)}, neg={len(X_neg)}, total={len(X)}")
    return torch.tensor(X), torch.tensor(y)


def main():
    print("=== Training openWakeWord classifier head for 'jarvis' (v3 - Real Speech) ===")
    asset_dir = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "oww"))
    mel_path = os.path.join(asset_dir, "melspectrogram.onnx")
    emb_path = os.path.join(asset_dir, "embedding_model.onnx")
    out_path = os.path.join(asset_dir, "jarvis.onnx")

    pos_train, pos_val, neg_train, neg_val = asyncio.run(generate_corpus())
    extractor = OwwFeatureExtractor(mel_path, emb_path)

    print("Extracting train features...", flush=True)
    X_train, y_train = build_feature_set(extractor, pos_train, neg_train, pos_aug=10, neg_aug=3)
    print("Extracting held-out validation features...", flush=True)
    X_val, y_val = build_feature_set(extractor, pos_val, neg_val, pos_aug=6, neg_aug=2)

    # Standard BCE with gentle positive weighting + explicit zeros negative anchor
    zeros_neg = torch.zeros(128, EMB_WINDOW, EMB_DIM, dtype=torch.float32)
    zeros_y = torch.zeros(128, 1, dtype=torch.float32)
    X_train_aug = torch.cat([X_train, zeros_neg], dim=0)
    y_train_aug = torch.cat([y_train, zeros_y], dim=0)

    model = JarvisHead()
    optimizer = optim.AdamW(model.parameters(), lr=2.0e-3, weight_decay=1e-2)
    scheduler = optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=35)

    # Balanced focal-like BCE: oversample positives cleanly in each epoch via weight
    n_pos = max(1.0, (y_train_aug == 1).sum().item())
    n_neg = max(1.0, (y_train_aug == 0).sum().item())
    pos_weight = min(max(n_neg / (n_pos * 4.0), 2.0), 12.0)
    print(f"Class loss weights: pos_weight={pos_weight:.2f}, neg_weight=1.00 (with zeros anchor)", flush=True)

    # Keep a small set of hard-negative weights boosted in pass 2
    sample_weights = torch.where(y_train_aug > 0.5, pos_weight, 1.0)

    batch_size = 256
    epochs = 35
    best_score = -10.0
    best_state = None
    best_epoch = 0

    for epoch in range(1, epochs + 1):
        model.train()
        perm = torch.randperm(X_train_aug.size(0))
        for i in range(0, X_train_aug.size(0), batch_size):
            idx = perm[i:i + batch_size]
            bx, by, bw = X_train_aug[idx], y_train_aug[idx], sample_weights[idx]
            optimizer.zero_grad()
            preds = model(bx).clamp(1e-6, 1.0 - 1e-6)
            loss = (-(by * torch.log(preds) + (1 - by) * torch.log(1 - preds)) * bw).mean()
            loss.backward()
            optimizer.step()
        scheduler.step()

        # Hard-negative mining at epoch 12: boost false positives from training set
        if epoch == 12:
            model.eval()
            with torch.no_grad():
                tp_all = model(X_train_aug).squeeze(1)
                is_neg = (y_train_aug.squeeze(1) < 0.5)
                hard_fp = is_neg & (tp_all >= 0.25)
                n_hard = int(hard_fp.sum().item())
                sample_weights[hard_fp] = 6.0
                print(f"  [HNM] Boosted {n_hard} hard-negative windows (score >= 0.25) x6.0", flush=True)

        model.eval()
        with torch.no_grad():
            vp = model(X_val).numpy().flatten()
            vy = y_val.numpy().flatten()
            tp = np.sum((vp >= 0.5) & (vy == 1))
            fp = np.sum((vp >= 0.5) & (vy == 0))
            fn = np.sum((vp < 0.5) & (vy == 1))
            tn = np.sum((vp < 0.5) & (vy == 0))
            recall = tp / max(1, tp + fn)
            fpr = fp / max(1, fp + tn)
            # Strongly favor low FPR after warmup epochs
            score = recall - 8.0 * fpr
            if epoch >= 15 and score >= best_score:
                best_score = score
                best_epoch = epoch
                best_state = {k: v.cpu().clone() for k, v in model.state_dict().items()}
            if epoch % 5 == 0 or epoch == 1 or epoch == 13:
                print(f"Epoch {epoch:2d} | recall={recall:.3f} fpr={fpr:.4f} (tp={tp}, fp={fp}, fn={fn}, tn={tn})", flush=True)

    print(f"Selected best checkpoint from epoch {best_epoch}", flush=True)
    model.load_state_dict(best_state)
    model.eval()

    print("\n=== Threshold Sweep on Held-Out Validation Set ===")
    with torch.no_grad():
        vp = model(X_val).numpy().flatten()
        vy = y_val.numpy().flatten()
        for thr in [0.35, 0.50, 0.60, 0.70, 0.80, 0.90]:
            tp = np.sum((vp >= thr) & (vy == 1))
            fp = np.sum((vp >= thr) & (vy == 0))
            fn = np.sum((vp < thr) & (vy == 1))
            tn = np.sum((vp < thr) & (vy == 0))
            rec = tp / max(1, tp + fn)
            fpr = fp / max(1, fp + tn)
            print(f"  thr={thr:.2f} -> recall={rec:.3f} | FPR={fpr:.4f} ({fp}/{fp+tn} false windows)")

    dummy = torch.randn(1, EMB_WINDOW, EMB_DIM)
    torch.onnx.export(
        model,
        dummy,
        out_path,
        input_names=["x.1"],
        output_names=["score"],
        opset_version=13,
        dynamo=False,
    )
    print(f"\nExported improved model to: {out_path} ({os.path.getsize(out_path)} bytes)")

    # Quick sanity check with onnxruntime
    sess = ort.InferenceSession(out_path)
    out = sess.run(None, {"x.1": np.zeros((1, EMB_WINDOW, EMB_DIM), dtype=np.float32)})[0]
    print(f"ONNX sanity check on zeros: {float(out.flatten()[0]):.6f}")


if __name__ == "__main__":
    main()
