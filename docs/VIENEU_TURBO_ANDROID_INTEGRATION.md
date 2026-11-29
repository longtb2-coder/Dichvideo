# VieNeu-TTS v3 Turbo – Android integration assessment

Date: 2026-11-29
Decision: target VieNeu-TTS v3 Turbo, quality-first; do not substitute Nano or Android system TTS and label it Turbo.

## Confirmed upstream facts

- Official open-source release is VieNeu-TTS v3 Turbo under Apache-2.0. v4 is proprietary/API-only and is not the selected target.
- Turbo produces 48 kHz audio and has 25 preset voices.
- The official GGUF distribution offers BF16 (~292 MB) and Q8_0 (~188 MB) model files. BF16 is the quality-first candidate; Q8_0 is a fallback only if real-device speed/memory makes BF16 impractical.
- audio.cpp has a C++ GGUF runner for the model, but the current runner expects SEA-G2P phonemes, not raw Vietnamese text.
- The audio.cpp port does not yet include the SEA-G2P text frontend, CAM++ speaker encoder or full voice-reference preparation. Preset voice reference codes and speaker embeddings must also be supplied.

## Why it is not yet safe to ship in this Android app

The app is currently Kotlin/Android Gradle and has no native C++/CMake inference integration. Adding the GGUF model file alone cannot synthesize speech: the app also needs a Vietnamese text normalizer/SEA-G2P frontend, a native runtime compiled for Android arm64-v8a, voice assets, WAV output handling, cancellation/progress, and memory/runtime management.

The upstream desktop CPU benchmark is not proof of acceptable speed, memory use, or stability on this Android phone. No real Android build or device inference test has yet been performed. Do not claim Turbo is integrated until these gates pass.

## Implementation sequence

1. Pin a specific upstream audio.cpp release/commit and VieNeu GGUF model revision; verify Apache-2.0 and redistribution terms for every dependency and voice asset.
2. Build the smallest native Android arm64-v8a library/CLI wrapper around the VieNeu family. Avoid putting 292 MB of weights inside the APK; download the model and voice pack on first use with resumable download, checksum, storage estimate, and deletion/re-download controls.
3. Port or package the matching SEA-G2P Vietnamese frontend for Android. The UI must send ordinary Vietnamese text, not require phoneme strings from the user.
4. Add a dedicated VieNeuTurboEngine behind an engine interface; preserve Android TextToSpeech only as explicitly labelled fallback, never as the selected Turbo engine.
5. Add sentence-by-sentence batch generation, per-sentence WAV duration measurement, silence trimming, timing fit/rewrite decisions, and voice preset selection.
6. Integrate with dialogue timeline only after real ASR timestamps exist. Mix Vietnamese voice with source audio using the saved volume settings and export.
7. Test on the actual target phone: cold start, model download, 1 sentence, 20+ sentences, 10-minute dialogue, low storage, app backgrounding, cancellation, thermal/memory pressure, WAV decode, voice consistency and listening review.
8. Only then raise app version and publish an APK. CI success alone is not sufficient.

## Current app behavior

The current TTS sample calls Android TextToSpeech and creates a standalone WAV sample. It is not VieNeu Turbo and it is not yet used per dialogue segment. UI wording was clarified so users are not misled about this distinction.

## Upstream references

- Official VieNeu-TTS: https://github.com/pnnbao97/VieNeu-TTS
- Official v3 Turbo model: https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo
- Official GGUF model package: https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo-GGUF
- audio.cpp model integration and limitations: https://github.com/0xShug0/audio.cpp/blob/main/docs/models/vieneu_v3_turbo.md
