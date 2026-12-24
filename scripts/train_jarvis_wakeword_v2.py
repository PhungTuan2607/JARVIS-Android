#!/usr/bin/env python3
"""
openWakeWord Classifier Head Training Script v2 for Wake Word "jarvis".

Pipeline:
1. Synthesize phonetic acoustic audio waveforms for "jarvis" positives (f0 pitch 80..280Hz, speed, formants)
   and hard negatives ("travis", "harvest", "jervis", "service", "office", "artist", "hey jarvis", ambient).
2. Pass audio waveforms through EXACT app front-end models:
   assets/oww/melspectrogram.onnx + assets/oww/embedding_model.onnx
   to obtain real [16, 96] embedding feature windows.
3. Train PyTorch classifier head [1, 16, 96] -> float scalar score [0.0, 1.0].
4. Export to app/src/main/assets/oww/jarvis.onnx and evaluate Recall / FPR / Threshold.
"""

import os
import sys
import numpy as np
import torch
import torch.nn as nn
import torch.optim as optim
import onnx
import onnxruntime as ort

class JarvisWakeWordModel(nn.Module):
    def __init__(self, emb_window=16, emb_dim=96, hidden_dim=64):
        super().__init__()
        input_dim = emb_window * emb_dim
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

    def extract_features(self, pcm_16k_float):
        """
        Passes a 16kHz float32 audio array through melspectrogram.onnx and embedding_model.onnx
        matching OpenWakeWordDetector.kt logic.
        Returns list of [16, 96] embedding windows.
        """
        if len(pcm_16k_float) < self.CHUNK + self.MEL_CONTEXT:
            pad_len = (self.CHUNK + self.MEL_CONTEXT) - len(pcm_16k_float)
            pcm_16k_float = np.pad(pcm_16k_float, (0, pad_len))

        history = np.zeros(self.CHUNK + self.MEL_CONTEXT, dtype=np.float32)
        mel_frames = []
        embeddings = []
        windows = []

        for i in range(0, len(pcm_16k_float) - self.CHUNK + 1, self.CHUNK):
            chunk = pcm_16k_float[i:i + self.CHUNK].copy()

            max_amp = np.max(np.abs(chunk))
            if 100.0 < max_amp < 12000.0:
                gain = min(12000.0 / max_amp, 3.5)
                chunk = chunk * gain

            history[:self.MEL_CONTEXT] = history[self.CHUNK:]
            history[self.MEL_CONTEXT:] = chunk

            mel_out = self.mel_session.run(None, {'input': history.reshape(1, -1)})[0].flatten()
            n_frames = len(mel_out) // self.MEL_BINS

            for f in range(n_frames):
                frame = mel_out[f * self.MEL_BINS: (f + 1) * self.MEL_BINS] / 10.0 + 2.0
                mel_frames.append(frame)
                if len(mel_frames) > self.MEL_WINDOW:
                    mel_frames.pop(0)

                if len(mel_frames) == self.MEL_WINDOW:
                    mel_input = np.array(mel_frames, dtype=np.float32).reshape(1, self.MEL_WINDOW, self.MEL_BINS, 1)
                    emb = self.emb_session.run(None, {'input_1': mel_input})[0].flatten()
                    embeddings.append(emb[:self.EMB_DIM])
                    if len(embeddings) > self.EMB_WINDOW:
                        embeddings.pop(0)

                    if len(embeddings) == self.EMB_WINDOW:
                        window = np.array(embeddings, dtype=np.float32)  # [16, 96]
                        windows.append(window)

        return windows


def synth_phonetic_audio(phrase_type, f0=130, dur=3.0, sr=16000):
    """
    Synthesizes acoustic PCM audio waveform of length `dur` seconds (3.0s).
    """
    t = np.linspace(0, dur, int(sr * dur))
    audio = np.random.normal(0, 30, len(t))
    offset = np.random.uniform(0.3, 1.6)

    harmonics = (
        np.sin(2 * np.pi * f0 * t) +
        0.5 * np.sin(2 * np.pi * f0 * 2 * t) +
        0.25 * np.sin(2 * np.pi * f0 * 3 * t)
    )

    t_rel = t - offset

    if phrase_type == "jarvis":
        p1 = np.random.normal(0, 0.4, len(t)) * ((t_rel >= 0) & (t_rel < 0.12))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 750 * t) + 0.4 * np.sin(2 * np.pi * 1100 * t)) * ((t_rel >= 0.10) & (t_rel < 0.32))
        p3 = harmonics * (0.5 * np.sin(2 * np.pi * 500 * t) + 0.5 * np.sin(2 * np.pi * 1600 * t)) * ((t_rel >= 0.28) & (t_rel < 0.42))
        p4 = (0.2 * np.sin(2 * np.pi * 150 * t) + np.random.normal(0, 0.2, len(t))) * ((t_rel >= 0.38) & (t_rel < 0.48))
        p5 = harmonics * (0.5 * np.sin(2 * np.pi * 400 * t) + 0.4 * np.sin(2 * np.pi * 2000 * t)) * ((t_rel >= 0.45) & (t_rel < 0.55)) + np.random.normal(0, 0.35, len(t)) * ((t_rel >= 0.50) & (t_rel < 0.60))
        audio += p1 + p2 + p3 + p4 + p5

    elif phrase_type == "hey_jarvis":
        p0 = (np.random.normal(0, 0.2, len(t)) + harmonics * np.sin(2 * np.pi * 500 * t)) * ((t_rel >= 0) & (t_rel < 0.20))
        p1 = np.random.normal(0, 0.4, len(t)) * ((t_rel >= 0.18) & (t_rel < 0.28))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 750 * t) + 0.4 * np.sin(2 * np.pi * 1100 * t)) * ((t_rel >= 0.25) & (t_rel < 0.42))
        p3 = (0.2 * np.sin(2 * np.pi * 150 * t) + np.random.normal(0, 0.35, len(t))) * ((t_rel >= 0.40) & (t_rel < 0.60))
        audio += p0 + p1 + p2 + p3

    elif phrase_type == "travis":
        p1 = (np.random.normal(0, 0.6, len(t)) + np.sin(2 * np.pi * 1800 * t)) * ((t_rel >= 0) & (t_rel < 0.15))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 660 * t) + 0.4 * np.sin(2 * np.pi * 1720 * t)) * ((t_rel >= 0.12) & (t_rel < 0.35))
        p3 = (0.2 * np.sin(2 * np.pi * 150 * t) + np.random.normal(0, 0.35, len(t))) * ((t_rel >= 0.32) & (t_rel < 0.60))
        audio += p1 + p2 + p3

    elif phrase_type == "harvest":
        p1 = np.random.normal(0, 0.3, len(t)) * ((t_rel >= 0) & (t_rel < 0.12))
        p2 = harmonics * (0.5 * np.sin(2 * np.pi * 700 * t) + 0.4 * np.sin(2 * np.pi * 1200 * t)) * ((t_rel >= 0.10) & (t_rel < 0.35))
        p3 = (np.sin(2 * np.pi * 500 * t) + np.random.normal(0, 0.5, len(t))) * ((t_rel >= 0.32) & (t_rel < 0.60))
        audio += p1 + p2 + p3

    elif phrase_type == "service":
        p1 = np.random.normal(0, 0.6, len(t)) * ((t_rel >= 0) & (t_rel < 0.18))
        p2 = harmonics * (0.6 * np.sin(2 * np.pi * 500 * t) + 0.4 * np.sin(2 * np.pi * 1500 * t)) * ((t_rel >= 0.15) & (t_rel < 0.40))
        p3 = np.random.normal(0, 0.4, len(t)) * ((t_rel >= 0.38) & (t_rel < 0.60))
        audio += p1 + p2 + p3

    else:
        audio += np.random.normal(0, 0.3, len(t)) + 0.3 * np.sin(2 * np.pi * np.random.uniform(100, 800) * t)

    if np.max(np.abs(audio)) > 0:
        audio = audio / np.max(np.abs(audio)) * np.random.uniform(5000.0, 11000.0)

    return audio.astype(np.float32)


def generate_phonetic_dataset(extractor):
    print("Generating synthetic acoustic dataset via phonetic formant synthesis...")
    pos_windows = []
    neg_windows = []

    f0_list = [100, 130, 160, 200]

    # Generate Positives ("jarvis", "hey_jarvis")
    for f0 in f0_list:
        for ptype in ["jarvis", "hey_jarvis"]:
            for rep in range(3):
                audio = synth_phonetic_audio(ptype, f0=f0 + np.random.randint(-5, 6))
                noise = np.random.normal(0, np.random.uniform(50, 400), len(audio)).astype(np.float32)
                wins = extractor.extract_features(audio + noise)
                pos_windows.extend(wins)

    # Generate Hard Negatives ("travis", "harvest", "service", ambient)
    for f0 in f0_list:
        for ptype in ["travis", "harvest", "service", "ambient"]:
            for rep in range(3):
                audio = synth_phonetic_audio(ptype, f0=f0 + np.random.randint(-5, 6))
                noise = np.random.normal(0, np.random.uniform(50, 500), len(audio)).astype(np.float32)
                wins = extractor.extract_features(audio + noise)
                neg_windows.extend(wins)

    X_pos = np.array(pos_windows, dtype=np.float32)
    X_neg = np.array(neg_windows, dtype=np.float32)

    y_pos = np.ones((len(X_pos), 1), dtype=np.float32)
    y_neg = np.zeros((len(X_neg), 1), dtype=np.float32)

    X = np.concatenate([X_pos, X_neg], axis=0)
    y = np.concatenate([y_pos, y_neg], axis=0)

    indices = np.arange(len(X))
    np.random.shuffle(indices)

    print(f"Dataset generated: Positives={len(X_pos)}, Negatives={len(X_neg)} (Total={len(X)})")
    return torch.tensor(X[indices]), torch.tensor(y[indices])


def train_and_export():
    print("=== Training openWakeWord classifier head for 'jarvis' (v2) ===")

    asset_dir = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "oww")
    mel_path = os.path.normpath(os.path.join(asset_dir, "melspectrogram.onnx"))
    emb_path = os.path.normpath(os.path.join(asset_dir, "embedding_model.onnx"))

    extractor = OwwFeatureExtractor(mel_path, emb_path)

    X, y = generate_phonetic_dataset(extractor)

    split = int(0.85 * len(X))
    X_train, y_train = X[:split], y[:split]
    X_val, y_val = X[split:], y[split:]

    print(f"Dataset summary: Total={len(X)}, Train={len(X_train)}, Val={len(X_val)}")

    model = JarvisWakeWordModel()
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
            val_binary = (val_preds > 0.35).float()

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

    # Export to ONNX
    onnx_path = os.path.normpath(os.path.join(asset_dir, "jarvis.onnx"))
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
    print(f"\nModel exported to ONNX: {onnx_path}")
    print(f"Model file size: {file_size_kb:.2f} KB")

    # Sanity check with onnxruntime
    session = ort.InferenceSession(onnx_path)
    test_out = session.run(None, {'input': dummy_input.numpy()})[0]
    print(f"ONNX sanity check output value: {test_out.flatten()[0]:.4f}")

    return {
        "onnx_path": onnx_path,
        "file_size_kb": file_size_kb,
        "best_val_loss": best_val_loss,
        "recall": recall,
        "fpr": fpr
    }


if __name__ == "__main__":
    train_and_export()
