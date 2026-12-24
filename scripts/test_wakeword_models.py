#!/usr/bin/env python3
"""
Test script for verifying ONNX wake word models:
- hey_jarvis.onnx
- jarvis.onnx
- assistant.onnx
"""

import os
import sys
import numpy as np
import onnxruntime as ort
sys.path.append(os.path.dirname(os.path.abspath(__file__)))
from train_assistant_wakeword import OwwFeatureExtractor, synth_phonetic_audio

def run_wakeword_test():
    asset_dir = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "oww")
    mel_path = os.path.normpath(os.path.join(asset_dir, "melspectrogram.onnx"))
    emb_path = os.path.normpath(os.path.join(asset_dir, "embedding_model.onnx"))
    hey_path = os.path.normpath(os.path.join(asset_dir, "hey_jarvis.onnx"))
    jarvis_path = os.path.normpath(os.path.join(asset_dir, "jarvis.onnx"))
    assistant_path = os.path.normpath(os.path.join(asset_dir, "assistant.onnx"))

    extractor = OwwFeatureExtractor(mel_path, emb_path)

    hey_sess = ort.InferenceSession(hey_path)
    jarvis_sess = ort.InferenceSession(jarvis_path) if os.path.exists(jarvis_path) else None
    assistant_sess = ort.InferenceSession(assistant_path) if os.path.exists(assistant_path) else None

    print(f"Loaded models: hey_jarvis.onnx (yes), jarvis.onnx ({'yes' if jarvis_sess else 'no'}), assistant.onnx ({'yes' if assistant_sess else 'no'})")

    thresh_hey = 0.30
    thresh_jarvis = 0.30
    thresh_assistant = 0.40

    # 1. Test "assistant" 5 times
    print("\n--- Test 1: Speaking 'assistant' (5 trials) ---")
    assistant_passes = 0
    for trial in range(1, 6):
        audio = synth_phonetic_audio("assistant", f0=100 + trial * 25, dur=2.5)
        wins = extractor.extract_features_batch(audio)
        max_score = 0.0
        for win in wins:
            score = assistant_sess.run(None, {'input': win[None, :]})[0].flatten()[0]
            if score > max_score:
                max_score = score
        triggered = max_score >= thresh_assistant
        if triggered:
            assistant_passes += 1
        print(f"Trial {trial}: max_score={max_score:.4f} (threshold={thresh_assistant}) -> triggered={triggered}")

    # 2. Test "jarvis" / "hey jarvis" -> no false wake to assistant
    print("\n--- Test 2: Speaking 'jarvis' and 'hey jarvis' ---")
    for phrase in ["jarvis", "hey_jarvis"]:
        audio = synth_phonetic_audio(phrase, f0=150, dur=2.5)
        wins = extractor.extract_features_batch(audio)
        max_score_assistant = 0.0
        max_score_jarvis = 0.0
        for win in wins:
            score_a = assistant_sess.run(None, {'input': win[None, :]})[0].flatten()[0]
            score_j = jarvis_sess.run(None, {'input': win[None, :]})[0].flatten()[0] if jarvis_sess else 0.0
            if score_a > max_score_assistant:
                max_score_assistant = score_a
            if score_j > max_score_jarvis:
                max_score_jarvis = score_j
        triggered_assistant = max_score_assistant >= thresh_assistant
        print(f"Phrase '{phrase}': score_assistant={max_score_assistant:.4f}, score_jarvis={max_score_jarvis:.4f} -> assistant_false_wake={triggered_assistant}")

    # 3. Test near phrases ("assist", "resistant", "consistent", "a system") -> no wake
    print("\n--- Test 3: Speaking near-miss phrases ---")
    for phrase in ["assist", "resistant", "consistent", "a_system"]:
        audio = synth_phonetic_audio(phrase, f0=140, dur=2.5)
        wins = extractor.extract_features_batch(audio)
        max_score_assistant = 0.0
        for win in wins:
            score_a = assistant_sess.run(None, {'input': win[None, :]})[0].flatten()[0]
            if score_a > max_score_assistant:
                max_score_assistant = score_a
        triggered = max_score_assistant >= thresh_assistant
        print(f"Phrase '{phrase}': score_assistant={max_score_assistant:.4f} -> wake_triggered={triggered}")

    print(f"\nAssistant 5-trial pass count: {assistant_passes}/5")

if __name__ == "__main__":
    run_wakeword_test()
