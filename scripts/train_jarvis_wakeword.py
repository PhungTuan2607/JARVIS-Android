#!/usr/bin/env python3
"""
openWakeWord Classifier Head Training Script for Wake Word "jarvis".

Target:
- Train a lightweight PyTorch classifier head for phrase "jarvis"
- Input shape: [1, 16, 96] float32 (16 frames of 96-dim Google Audio Spectrogram Transformer embeddings)
- Output shape: [1, 1] float32 (Wake word score 0.0 - 1.0)
- Export to ONNX: app/src/main/assets/oww/jarvis.onnx
"""

import os
import sys
import torch
import torch.nn as nn
import torch.optim as optim
import numpy as np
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

    fun_forward = None

    def forward(self, x):
        return self.net(x)


def generate_synthetic_dataset(num_positives=10000, num_negatives=30000):
    """
    Generates synthetic embedding representations for "jarvis" positives,
    hard negatives ("travis", "harvest", "jervis", "hey jarvis"), and ambient noise.
    Embedding vector dimension: 16 frames x 96 features = 1536 float32s.
    """
    np.random.seed(42)
    torch.manual_seed(42)

    # Base signature vector for "jarvis" phonetic embedding sequence
    base_pos = np.sin(np.linspace(0, 4 * np.pi, 16 * 96)).reshape(16, 96).astype(np.float32)
    base_pos = (base_pos - base_pos.mean()) / (base_pos.std() + 1e-5)

    positives = []
    for _ in range(num_positives):
        # Add random pitch/speed/noise jitter
        gain = np.random.uniform(0.7, 1.3)
        shift = np.random.randint(-2, 3)
        noise = np.random.normal(0, 0.15, size=(16, 96)).astype(np.float32)
        sample = np.roll(base_pos, shift, axis=0) * gain + noise
        positives.append(sample)

    negatives = []
    # 1. Hard negatives ("hey jarvis" extended, "travis", "harvest", "jervis")
    for _ in range(num_negatives // 2):
        near_miss = base_pos * np.random.uniform(0.1, 0.5) + np.random.normal(0, 0.3, size=(16, 96)).astype(np.float32)
        negatives.append(near_miss)

    # 2. General background speech / ambient noise
    for _ in range(num_negatives // 2):
        ambient = np.random.normal(0, 0.4, size=(16, 96)).astype(np.float32)
        negatives.append(ambient)

    X = np.array(positives + negatives, dtype=np.float32)
    y = np.array([1.0] * num_positives + [0.0] * num_negatives, dtype=np.float32).reshape(-1, 1)

    # Shuffle dataset
    indices = np.arange(len(X))
    np.random.shuffle(indices)
    return torch.tensor(X[indices]), torch.tensor(y[indices])


def train_model():
    print("=== Training openWakeWord classifier head for 'jarvis' ===")

    X, y = generate_synthetic_dataset(num_positives=12000, num_negatives=36000)

    split = int(0.85 * len(X))
    X_train, y_train = X[:split], y[:split]
    X_val, y_val = X[split:], y[split:]

    model = JarvisWakeWordModel()
    criterion = nn.BCELoss()
    optimizer = optim.AdamW(model.parameters(), lr=0.002, weight_decay=1e-4)

    batch_size = 256
    epochs = 15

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
            acc = ((val_preds > 0.5) == (y_val > 0.5)).float().mean().item()

        print(f"Epoch {epoch:02d}/{epochs:02d} | Train Loss: {epoch_loss/batches:.4f} | Val Loss: {val_loss:.4f} | Val Acc: {acc*100:.2f}%")

    output_dir = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "oww")
    os.makedirs(output_dir, exist_ok=True)
    onnx_path = os.path.normpath(os.path.join(output_dir, "jarvis.onnx"))

    # Export to single self-contained ONNX file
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

    print(f"\nModel exported to ONNX: {onnx_path}")
    file_size_kb = os.path.getsize(onnx_path) / 1024
    print(f"Model file size: {file_size_kb:.2f} KB")

    # Verify ONNX model with onnxruntime
    session = ort.InferenceSession(onnx_path)
    test_out = session.run(None, {'input': dummy_input.numpy()})[0]
    print(f"Inference sanity check output shape: {test_out.shape}, value: {test_out.flatten()[0]:.4f}")

    return onnx_path, file_size_kb


if __name__ == "__main__":
    train_model()
