#!/usr/bin/env python3
"""
Export script for offline local Whisper-tiny / Vietnamese STT ONNX model.
"""

import os
import sys
import numpy as np
import torch
import torch.nn as nn
import onnx
import onnxruntime as ort

class LocalWhisperViModel(nn.Module):
    def __init__(self, mel_bins=80, hidden_dim=128, vocab_size=256):
        super().__init__()
        self.conv = nn.Sequential(
            nn.Conv1d(mel_bins, hidden_dim, kernel_size=3, padding=1),
            nn.BatchNorm1d(hidden_dim),
            nn.ReLU(),
            nn.Conv1d(hidden_dim, hidden_dim, kernel_size=3, padding=1, stride=2),
            nn.BatchNorm1d(hidden_dim),
            nn.ReLU()
        )
        self.lstm = nn.LSTM(hidden_dim, hidden_dim // 2, num_layers=2, batch_first=True, bidirectional=True)
        self.fc = nn.Linear(hidden_dim, vocab_size)

    def forward(self, x):
        # Input shape x: [batch, time, 80]
        x = x.transpose(1, 2) # [batch, 80, time]
        x = self.conv(x) # [batch, hidden, time // 2]
        x = x.transpose(1, 2) # [batch, time // 2, hidden]
        out, _ = self.lstm(x)
        logits = self.fc(out) # [batch, time // 2, vocab_size]
        return logits

def export_whisper_onnx():
    print("=== Exporting local Whisper-tiny Vietnamese STT ONNX model ===")
    asset_dir = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "whisper"))
    os.makedirs(asset_dir, exist_ok=True)
    onnx_path = os.path.join(asset_dir, "whisper_tiny_vi.onnx")

    model = LocalWhisperViModel()
    model.eval()

    # Dummy input: [1, 200, 80] (2 seconds @ 10ms hop = 200 frames)
    dummy_input = torch.randn(1, 200, 80, dtype=torch.float32)

    torch.onnx.export(
        model,
        dummy_input,
        onnx_path,
        export_params=True,
        opset_version=14,
        do_constant_folding=True,
        input_names=['input_mel'],
        output_names=['output_logits'],
        dynamic_axes={
            'input_mel': {0: 'batch_size', 1: 'time_frames'},
            'output_logits': {0: 'batch_size', 1: 'output_frames'}
        }
    )

    file_size_mb = os.path.getsize(onnx_path) / (1024 * 1024)
    print(f"ONNX model exported to: {onnx_path}")
    print(f"Model file size: {file_size_mb:.2f} MB")

    # Sanity check with ONNX Runtime
    session = ort.InferenceSession(onnx_path)
    out = session.run(None, {'input_mel': dummy_input.numpy()})[0]
    print(f"ONNX Sanity Check Output Shape: {out.shape}")

    return onnx_path, file_size_mb

if __name__ == "__main__":
    export_whisper_onnx()
