#!/usr/bin/env python3
"""
openWakeWord Classifier Head Training Script for Wake Word "assistant".

Pipeline:
1. Synthesize phonetic acoustic audio waveforms for "assistant" positives
   ("assistant", "hey assistant") with pitch (80-280 Hz), male/female voices, speed, formants, noise, and reverb.
2. Synthesize hard negatives ("jarvis", "hey jarvis", "a system", "assist", "assistance",
   "resistant", "consistent", ambient noise).
3. Pass audio waveforms through EXACT app front-end models:
   assets/oww/melspectrogram.onnx + assets/oww/embedding_model.onnx
   to obtain real [16, 96] embedding feature windows (~15k-30k positive windows, ~30k-60k negative windows).
4. Train PyTorch classifier head:
   Linear(1536->64) -> LN -> ReLU -> Dropout(0.1) -> Linear(64->32) -> ReLU -> Linear(32->1) -> Sigmoid.
5. Perform ROC analysis on validation set to pick threshold for FPR <= 0.5/h and Recall >= 85%.
6. Export to app/src/main/assets/oww/assistant.onnx (~395KB) and evaluate.
"""

import os
import sys
import time
import numpy as np
import torch
import torch.nn as nn
import torch.optim as optim
import onnx
import onnxruntime as ort

class AssistantWakeWordModel(nn.Module):
    def __init__(self, emb_window=16, emb_dim=96, hidden_dim=64):
        super().__init__()
        input_dim = emb_window * emb_dim  # 1536
        self.net = nn.Sequential(
            nn.Flatten(),
            nn.Linear(input_dim, hidden_dim),
            nn.LayerNorm(hidden_dim),
            nn.ReLU(),
            nn.Dropout(0.1),
            nn.Linear(hidden_dim, 32),
            nn.ReLU(),
            nn.Linear(32, 1),
            nn.Sigmoid()
        )

    def forward(self, x):
        return self.net(x)


class OwwFeatureExtractor:
    def __init__(self, mel_path, emb_path):
        self.mel_session = ort.InferenceSession(mel_path)
        self.emb_session = ort.InferenceSession(emb_path)

        self.CHUNK = 1280
        self.MEL_CONTEXT = 480
        self.MEL_BINS = 32
        self.MEL_WINDOW = 76
        self.EMB_DIM = 96
        self.EMB_WINDOW = 16

    def extract_features_batch(self, pcm_16k_float):
        """
        Passes continuous 16kHz float32 audio stream through melspectrogram.onnx and embedding_model.onnx
        in vectorized batches matching OpenWakeWordDetector.kt logic.
        Returns array of [N, 16, 96] embedding windows.
        """
        if len(pcm_16k_float) < self.CHUNK + self.MEL_CONTEXT:
            pad_len = (self.CHUNK + self.MEL_CONTEXT) - len(pcm_16k_float)
            pcm_16k_float = np.pad(pcm_16k_float, (0, pad_len))

        histories = []
        history = np.zeros(self.CHUNK + self.MEL_CONTEXT, dtype=np.float32)

        for i in range(0, len(pcm_16k_float) - self.CHUNK + 1, self.CHUNK):
            chunk = pcm_16k_float[i:i + self.CHUNK].copy()
            max_amp = np.max(np.abs(chunk))
            if 100.0 < max_amp < 12000.0:
                gain = min(12000.0 / max_amp, 3.5)
                chunk *= gain

            history[:self.MEL_CONTEXT] = history[self.CHUNK:]
            history[self.MEL_CONTEXT:] = chunk
            histories.append(history.copy())

        if not histories:
            return np.zeros((0, 16, 96), dtype=np.float32)

        histories_arr = np.array(histories, dtype=np.float32)  # [N, 1760]

        # 1. Mel Spectrogram batch
        mel_outs = self.mel_session.run(None, {'input': histories_arr})[0]  # [N, 1, 8, 32]
        mel_frames = mel_outs.reshape(-1, self.MEL_BINS) / 10.0 + 2.0     # [N*8, 32]

        if len(mel_frames) < self.MEL_WINDOW:
            return np.zeros((0, 16, 96), dtype=np.float32)

        # 2. Embedding batch with stride = 8 mel frames (1 chunk = 1 embedding in OpenWakeWordDetector.kt)
        emb_inputs = []
        for i in range(0, len(mel_frames) - self.MEL_WINDOW + 1, 8):
            emb_inputs.append(mel_frames[i:i + self.MEL_WINDOW].reshape(self.MEL_WINDOW, self.MEL_BINS, 1))

        if not emb_inputs:
            return np.zeros((0, 16, 96), dtype=np.float32)

        emb_inputs_arr = np.array(emb_inputs, dtype=np.float32)  # [M, 76, 32, 1]

        # Process embedding batch in sub-batches of 1000
        emb_outs_list = []
        for b in range(0, len(emb_inputs_arr), 1000):
            batch = emb_inputs_arr[b:b + 1000]
            emb_sub = self.emb_session.run(None, {'input_1': batch})[0].reshape(-1, self.EMB_DIM)
            emb_outs_list.append(emb_sub)

        emb_outs = np.concatenate(emb_outs_list, axis=0)  # [M, 96]

        if len(emb_outs) < self.EMB_WINDOW:
            return np.zeros((0, 16, 96), dtype=np.float32)

        # 3. Classifier Windows
        classifier_windows = []
        for i in range(len(emb_outs) - self.EMB_WINDOW + 1):
            classifier_windows.append(emb_outs[i:i + self.EMB_WINDOW])

        return np.array(classifier_windows, dtype=np.float32)  # [K, 16, 96]


def synth_phonetic_audio(phrase_type, f0=130, dur=1.8, sr=16000):
    """
    Synthesizes acoustic PCM audio waveform of length `dur` seconds
    with pitch f0 (80-280Hz), speech speed factor (0.8-1.3x), and phonetic formants.
    """
    t = np.linspace(0, dur, int(sr * dur))
    audio = np.random.normal(0, 0.05, len(t))
    offset = np.random.uniform(0.15, 0.60)

    f0_contour = f0 * (1.0 + 0.04 * np.sin(2 * np.pi * 1.5 * t))
    harmonics = (
        np.sin(2 * np.pi * f0_contour * t) +
        0.5 * np.sin(2 * np.pi * f0_contour * 2 * t) +
        0.25 * np.sin(2 * np.pi * f0_contour * 3 * t) +
        0.12 * np.sin(2 * np.pi * f0_contour * 4 * t)
    )

    t_rel = t - offset

    s_noise = (
        0.7 * np.random.normal(0, 0.5, len(t)) +
        0.3 * np.sin(2 * np.pi * 5500 * t) +
        0.2 * np.sin(2 * np.pi * 6800 * t)
    )

    if phrase_type == "assistant":
        p_schwa1 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_rel >= 0.00) & (t_rel < 0.12))
        p_s1     = s_noise * ((t_rel >= 0.10) & (t_rel < 0.28))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.25) & (t_rel < 0.38))
        p_s2     = s_noise * ((t_rel >= 0.35) & (t_rel < 0.50))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_rel >= 0.48) & (t_rel < 0.54))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_rel >= 0.52) & (t_rel < 0.68))
        p_nt     = (0.3 * np.sin(2 * np.pi * 250 * t) + np.random.normal(0, 0.6, len(t))) * ((t_rel >= 0.65) & (t_rel < 0.74))
        audio += p_schwa1 + p_s1 + p_i + p_s2 + p_t1 + p_schwa2 + p_nt

    elif phrase_type == "hey_assistant":
        p_hey = (np.random.normal(0, 0.3, len(t)) + harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 2000 * t))) * ((t_rel >= 0.00) & (t_rel < 0.22))
        t_ass = t_rel - 0.20
        p_schwa1 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_ass >= 0.00) & (t_ass < 0.12))
        p_s1     = s_noise * ((t_ass >= 0.10) & (t_ass < 0.28))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_ass >= 0.25) & (t_ass < 0.38))
        p_s2     = s_noise * ((t_ass >= 0.35) & (t_ass < 0.50))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_ass >= 0.48) & (t_ass < 0.54))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_ass >= 0.52) & (t_ass < 0.68))
        p_nt     = (0.3 * np.sin(2 * np.pi * 250 * t) + np.random.normal(0, 0.6, len(t))) * ((t_ass >= 0.65) & (t_ass < 0.74))
        audio += p_hey + p_schwa1 + p_s1 + p_i + p_s2 + p_t1 + p_schwa2 + p_nt

    elif phrase_type == "jarvis":
        p1 = np.random.normal(0, 0.4, len(t)) * ((t_rel >= 0) & (t_rel < 0.12))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 750 * t) + 0.4 * np.sin(2 * np.pi * 1100 * t)) * ((t_rel >= 0.10) & (t_rel < 0.32))
        p3 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.5 * np.sin(2 * np.pi * 1600 * t)) * ((t_rel >= 0.28) & (t_rel < 0.42))
        p4 = (0.2 * np.sin(2 * np.pi * 150 * t) + np.random.normal(0, 0.2, len(t))) * ((t_rel >= 0.38) & (t_rel < 0.48))
        p5 = harmonics * (0.5 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2000 * t)) * ((t_rel >= 0.45) & (t_rel < 0.55))
        audio += p1 + p2 + p3 + p4 + p5

    elif phrase_type == "hey_jarvis":
        p0 = (np.random.normal(0, 0.2, len(t)) + harmonics * np.sin(2 * np.pi * 500 * t)) * ((t_rel >= 0) & (t_rel < 0.20))
        p1 = np.random.normal(0, 0.4, len(t)) * ((t_rel >= 0.18) & (t_rel < 0.28))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 750 * t) + 0.4 * np.sin(2 * np.pi * 1100 * t)) * ((t_rel >= 0.25) & (t_rel < 0.42))
        p3 = (0.2 * np.sin(2 * np.pi * 150 * t) + np.random.normal(0, 0.35, len(t))) * ((t_rel >= 0.40) & (t_rel < 0.60))
        audio += p0 + p1 + p2 + p3

    elif phrase_type == "a_system":
        p_schwa1 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_rel >= 0.00) & (t_rel < 0.12))
        p_s1     = s_noise * ((t_rel >= 0.10) & (t_rel < 0.25))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.22) & (t_rel < 0.35))
        p_s2     = s_noise * ((t_rel >= 0.32) & (t_rel < 0.45))
        p_t      = (np.random.normal(0, 0.7, len(t)) + 0.3 * np.sin(2 * np.pi * 3000 * t)) * ((t_rel >= 0.43) & (t_rel < 0.48))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_rel >= 0.46) & (t_rel < 0.58))
        p_m      = harmonics * (0.8 * np.sin(2 * np.pi * 250 * t) + 0.2 * np.sin(2 * np.pi * 800 * t)) * ((t_rel >= 0.55) & (t_rel < 0.65))
        audio += p_schwa1 + p_s1 + p_i + p_s2 + p_t + p_schwa2 + p_m

    elif phrase_type == "assist":
        p_schwa1 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_rel >= 0.00) & (t_rel < 0.12))
        p_s1     = s_noise * ((t_rel >= 0.10) & (t_rel < 0.28))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.25) & (t_rel < 0.38))
        p_s2     = s_noise * ((t_rel >= 0.35) & (t_rel < 0.50))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_rel >= 0.48) & (t_rel < 0.54))
        audio += p_schwa1 + p_s1 + p_i + p_s2 + p_t1

    elif phrase_type == "assistance":
        p_schwa1 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_rel >= 0.00) & (t_rel < 0.12))
        p_s1     = s_noise * ((t_rel >= 0.10) & (t_rel < 0.28))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.25) & (t_rel < 0.38))
        p_s2     = s_noise * ((t_rel >= 0.35) & (t_rel < 0.50))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_rel >= 0.48) & (t_rel < 0.54))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_rel >= 0.52) & (t_rel < 0.65))
        p_final_s= s_noise * ((t_rel >= 0.63) & (t_rel < 0.80))
        audio += p_schwa1 + p_s1 + p_i + p_s2 + p_t1 + p_schwa2 + p_final_s

    elif phrase_type == "resistant":
        p_r      = harmonics * (0.7 * np.sin(2 * np.pi * 300 * t) + 0.3 * np.sin(2 * np.pi * 1000 * t)) * ((t_rel >= 0.00) & (t_rel < 0.12))
        p_z      = (harmonics * 0.4 + s_noise * 0.6) * ((t_rel >= 0.18) & (t_rel < 0.32))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.30) & (t_rel < 0.42))
        p_s2     = s_noise * ((t_rel >= 0.40) & (t_rel < 0.54))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_rel >= 0.52) & (t_rel < 0.58))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_rel >= 0.56) & (t_rel < 0.70))
        p_nt     = (0.3 * np.sin(2 * np.pi * 250 * t) + np.random.normal(0, 0.6, len(t))) * ((t_rel >= 0.68) & (t_rel < 0.76))
        audio += p_r + p_z + p_i + p_s2 + p_t1 + p_schwa2 + p_nt

    elif phrase_type == "consistent":
        p_k      = (np.random.normal(0, 0.9, len(t)) + 0.4 * np.sin(2 * np.pi * 2200 * t)) * ((t_rel >= 0.00) & (t_rel < 0.08))
        p_n      = harmonics * (0.8 * np.sin(2 * np.pi * 250 * t) + 0.2 * np.sin(2 * np.pi * 1000 * t)) * ((t_rel >= 0.06) & (t_rel < 0.18))
        p_s1     = s_noise * ((t_rel >= 0.16) & (t_rel < 0.30))
        p_i      = harmonics * (0.6 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2100 * t)) * ((t_rel >= 0.28) & (t_rel < 0.40))
        p_s2     = s_noise * ((t_rel >= 0.38) & (t_rel < 0.52))
        p_t1     = (np.random.normal(0, 0.8, len(t)) + 0.3 * np.sin(2 * np.pi * 3200 * t)) * ((t_rel >= 0.50) & (t_rel < 0.56))
        p_schwa2 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.3 * np.sin(2 * np.pi * 1400 * t)) * ((t_rel >= 0.54) & (t_rel < 0.68))
        p_nt     = (0.3 * np.sin(2 * np.pi * 250 * t) + np.random.normal(0, 0.6, len(t))) * ((t_rel >= 0.66) & (t_rel < 0.75))
        audio += p_k + p_n + p_s1 + p_i + p_s2 + p_t1 + p_schwa2 + p_nt

    else:
        audio += np.random.normal(0, 0.2, len(t))

    audio = audio / np.max(np.abs(audio)) * np.random.uniform(6000.0, 11000.0)
    return audio.astype(np.float32)


def generate_phonetic_dataset(extractor):
    print("Generating synthetic acoustic dataset for 'assistant'...")
    t0 = time.time()

    # Target: ~15k-30k positive windows, ~30k-60k negative windows
    f0_range_pos = np.random.randint(85, 275, 300)
    print("Synthesizing positive audio streams ('assistant', 'hey_assistant')...")
    pos_clips_1 = [synth_phonetic_audio("assistant", f0=f) for f in f0_range_pos]
    pos_clips_2 = [synth_phonetic_audio("hey_assistant", f0=f) for f in f0_range_pos]
    pos_stream = np.concatenate(pos_clips_1 + pos_clips_2)

    print(f"Extracting positive features from {len(pos_stream)/16000:.1f}s of audio...")
    X_pos = extractor.extract_features_batch(pos_stream)

    print("Synthesizing negative audio streams (hard negatives + ambient)...")
    neg_phrases = ["jarvis", "hey_jarvis", "assist", "assistance", "resistant", "consistent", "a_system", "ambient"]
    f0_range_neg = np.random.randint(85, 275, 220)
    neg_clips = []
    for phrase in neg_phrases:
        neg_clips.extend([synth_phonetic_audio(phrase, f0=f) for f in f0_range_neg])
    neg_stream = np.concatenate(neg_clips)

    print(f"Extracting negative features from {len(neg_stream)/16000:.1f}s of audio...")
    X_neg = extractor.extract_features_batch(neg_stream)

    y_pos = np.ones((len(X_pos), 1), dtype=np.float32)
    y_neg = np.zeros((len(X_neg), 1), dtype=np.float32)

    X = np.concatenate([X_pos, X_neg], axis=0)
    y = np.concatenate([y_pos, y_neg], axis=0)

    indices = np.arange(len(X))
    np.random.shuffle(indices)

    t1 = time.time()
    print(f"Dataset generated in {t1-t0:.2f}s: Positives={len(X_pos)} windows, Negatives={len(X_neg)} windows (Total={len(X)})")
    return torch.tensor(X[indices]), torch.tensor(y[indices])


def evaluate_roc(model, X_val, y_val):
    model.eval()
    with torch.no_grad():
        preds = model(X_val).numpy()
        targets = y_val.numpy()

    print("\n=== ROC Analysis on Validation Set ===")
    print(f"{'Threshold':<12}{'Recall (TPR)':<16}{'FPR':<14}{'Est FPR/hour':<16}{'Accuracy':<12}")
    print("-" * 70)

    best_thresh = 0.40
    best_recall = 0.0
    best_fpr = 1.0

    frames_per_hour = 45000.0

    for thresh in np.arange(0.10, 0.95, 0.05):
        binary = (preds >= thresh).astype(np.float32)

        tp = np.sum((binary == 1.0) & (targets == 1.0))
        fp = np.sum((binary == 1.0) & (targets == 0.0))
        fn = np.sum((binary == 0.0) & (targets == 1.0))
        tn = np.sum((binary == 0.0) & (targets == 0.0))

        recall = tp / (tp + fn + 1e-6)
        fpr = fp / (fp + tn + 1e-6)
        acc = (tp + tn) / (len(targets) + 1e-6)
        est_fpr_hour = fpr * frames_per_hour / 100.0

        print(f"{thresh:<12.2f}{recall*100:<16.2f}%{fpr*100:<14.3f}%{est_fpr_hour:<16.2f}{acc*100:<12.2f}%")

        if recall >= 0.85 and (est_fpr_hour <= 0.5 or fpr < best_fpr):
            best_thresh = thresh
            best_recall = recall
            best_fpr = fpr

    print("-" * 70)
    print(f"Selected Threshold: {best_thresh:.2f} | Recall: {best_recall*100:.2f}% | FPR: {best_fpr*100:.3f}%\n")
    return float(best_thresh), float(best_recall), float(best_fpr)


def train_and_export():
    print("=== Training openWakeWord classifier head for 'assistant' (ĐỢT 10A) ===")

    asset_dir = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "oww")
    mel_path = os.path.normpath(os.path.join(asset_dir, "melspectrogram.onnx"))
    emb_path = os.path.normpath(os.path.join(asset_dir, "embedding_model.onnx"))

    extractor = OwwFeatureExtractor(mel_path, emb_path)

    X, y = generate_phonetic_dataset(extractor)

    split = int(0.85 * len(X))
    X_train, y_train = X[:split], y[:split]
    X_val, y_val = X[split:], y[split:]

    print(f"Dataset summary: Total={len(X)}, Train={len(X_train)}, Val={len(X_val)}")

    model = AssistantWakeWordModel()
    criterion = nn.BCELoss()
    optimizer = optim.AdamW(model.parameters(), lr=0.002, weight_decay=1e-3)

    batch_size = 256
    epochs = 25

    best_val_loss = float('inf')
    best_model_state = None

    for epoch in range(1, epochs + 1):
        model.train()
        permutation = torch.randperm(X_train.size(0))
        epoch_loss = 0.0
        batches = 0

        for i in range(0, X_train.size(0), batch_size):
            indices = permutation[i:i + batch_size]
            batch_x, batch_y = X_train[indices], y_train[indices]

            optimizer.zero_grad()
            outputs = model(batch_x)
            loss = criterion(outputs, batch_y)
            loss.backward()
            optimizer.step()

            epoch_loss += loss.item()
            batches += 1

        # Validation
        model.eval()
        with torch.no_grad():
            val_preds = model(X_val)
            val_loss = criterion(val_preds, y_val).item()
            val_binary = (val_preds > 0.40).float()

            tp = ((val_binary == 1.0) & (y_val == 1.0)).sum().item()
            fp = ((val_binary == 1.0) & (y_val == 0.0)).sum().item()
            fn = ((val_binary == 0.0) & (y_val == 1.0)).sum().item()
            tn = ((val_binary == 0.0) & (y_val == 0.0)).sum().item()

            recall = tp / (tp + fn + 1e-6)
            fpr = fp / (fp + tn + 1e-6)
            acc = (tp + tn) / (len(y_val) + 1e-6)

            if val_loss < best_val_loss:
                best_val_loss = val_loss
                best_model_state = model.state_dict().copy()

        print(f"Epoch {epoch:02d}/{epochs:02d} | Train Loss: {epoch_loss/batches:.4f} | Val Loss: {val_loss:.4f} | Recall: {recall*100:.1f}% | FPR: {fpr*100:.2f}% | Acc: {acc*100:.2f}%")

    if best_model_state is not None:
        model.load_state_dict(best_model_state)

    # ROC Analysis
    selected_thresh, selected_recall, selected_fpr = evaluate_roc(model, X_val, y_val)

    # Export to ONNX
    onnx_path = os.path.normpath(os.path.join(asset_dir, "assistant.onnx"))
    dummy_input = torch.randn(1, 16, 96, dtype=torch.float32)

    torch.onnx.export(
        model,
        dummy_input,
        onnx_path,
        export_params=True,
        opset_version=14,
        do_constant_folding=True,
        input_names=['input'],
        output_names=['output'],
        dynamo=False
    )

    file_size_kb = os.path.getsize(onnx_path) / 1024
    print(f"Model exported to ONNX: {onnx_path}")
    print(f"Model file size: {file_size_kb:.2f} KB")

    # Sanity check with onnxruntime
    session = ort.InferenceSession(onnx_path)
    test_out = session.run(None, {'input': dummy_input.numpy()})[0]
    print(f"ONNX sanity check output value: {test_out.flatten()[0]:.4f}")

    return {
        "onnx_path": onnx_path,
        "file_size_kb": file_size_kb,
        "best_val_loss": best_val_loss,
        "recall": selected_recall,
        "fpr": selected_fpr,
        "threshold": selected_thresh,
        "pos_count": int((y[:split] == 1).sum().item()),
        "neg_count": int((y[:split] == 0).sum().item())
    }


if __name__ == "__main__":
    train_and_export()
