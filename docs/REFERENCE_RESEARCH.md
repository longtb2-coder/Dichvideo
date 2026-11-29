# Research notes: video translation tools to inform DICHVIDEO AI

Research date: 2026-11-28

This document records product patterns and open-source candidates to evaluate for DICHVIDEO AI. It is not a claim that these systems or their models have already been integrated. Before copying or bundling any code, model, weights, or assets, check the exact version, license, attribution, redistribution terms, commercial-use limits, Android compatibility, and model size.

## Product patterns worth adopting

### Subtitle Edit
Reference: https://github.com/SubtitleEdit/subtitleedit

Useful patterns:
- Keep subtitle cues as editable records with start/end times and text.
- Provide video preview, waveform-based timing, split/merge, and visual synchronization.
- Support OCR of hardcoded subtitle text and review of recognized lines.
- Keep subtitle styling and placement separate from transcription and translation.

DICHVIDEO adaptation: a compact phone-first segment list and preview, not a desktop-style full editor. Every subtitle cue should retain timestamps, speaker ID, translation, and optional original on-screen text region.

### Rask AI
References:
- https://www.rask.ai/
- https://help.rask.ai/hc/what-you-can-create-with-rask

Useful patterns:
- Translate with whole-script context rather than isolated sentence translation.
- Keep speaker identity and voice consistent.
- Use a glossary for names, titles, relationships, and recurring terms.
- Allow correction and re-generation of an individual segment.
- Treat on-screen text localization as a separate visual-text track from spoken dialogue.

DICHVIDEO adaptation: build a persistent drama glossary and context window; keep Chinese transcript hidden from the final viewing UI but available for correction and quality checks.

### CapCut and Vrew
References:
- https://www.capcut.com/help/bilingual-subtitles
- https://vrew.ai/en/feature/ai-subtitle-translation/

Useful patterns:
- Few-step mobile workflow.
- Auto-captioning followed by language selection.
- Preview translated captions before final export.
- Clearly separate speech captions from other text that is embedded in the picture.

DICHVIDEO adaptation: one main action per stage, a visible progress state, and a small preview/correction step before export. Avoid a complicated desktop-like toolbar.

### EraseDub (open-source reference)
Repository: https://github.com/sting11k/erasedub

The project describes a modular workflow combining hard-subtitle removal, OCR, Whisper-based speech recognition, subtitle translation, TTS, and subtitle rendering. Its repository metadata declares Apache-2.0; that does **not** automatically grant the same license to every external model or weight it can call.

Useful patterns:
- Make each pipeline stage replaceable by a provider/backend.
- Keep OCR, ASR, inpainting, translation, TTS, and subtitle rendering independently testable.
- Support local/free-first providers and make remote GPU processing an explicit opt-in.
- Do not assume every backend runs on Android or is free at scale.

Important caution: the EraseDub documentation identifies different inpainting options and notes GPU/dependency constraints; some model options (including ProPainter) have separate non-commercial or other restrictions. We must verify each model's license and runtime before selecting it. No model is approved for bundling solely because a wrapper repository is open source.

## DICHVIDEO implementation decisions

1. **Text detection:** detect Chinese text regions with OCR and retain region coordinates, timestamps, confidence, and track identity. Merge repeated detections across adjacent frames to avoid flickering boxes.
2. **Text removal:** create a precise text-pixel mask, expand it only enough to cover antialiasing/shadow, and use temporal information from neighboring frames plus inpainting. Never use whole-screen blur or blur the entire detected rectangle as the quality solution.
3. **Separate tracks:** spoken dialogue, on-screen Chinese text, translated Vietnamese subtitles, and original/background audio are separate data tracks. Do not treat all visible text as speech.
4. **Contextual translation:** translate dialogue in scene/script context, use a character glossary and relationship-based Vietnamese pronouns, and allow segment-level correction.
5. **Subtitle timing and placement:** preserve ASR segment/word timestamps; place Vietnamese captions near the relevant repaired subtitle region when suitable, but use safe fallback placement when that region is blocked or overlaps another caption.
6. **Audio:** generate Vietnamese speech per segment, align it to the segment duration, and retain independent source speech/music volume controls. Speech separation is optional and must not destroy music when it fails.
7. **Export:** preview a short sample first; then render the full MP4 with progress, resumable stage outputs, and final validation of video/audio streams and subtitle timing.

## Candidate evaluation order

- First: stable Android video import, metadata, frame extraction, and preview.
- Second: OCR region tracking and a mask preview showing exactly which pixels will be removed.
- Third: compare temporal inpainting candidates on the same short sample, measuring residual Chinese glyphs, background damage, and frame-to-frame flicker. Do not select a method based only on a single still image.
- Fourth: ASR transcript with timestamps, then contextual Chinese-to-Vietnamese translation and glossary.
- Fifth: Vietnamese TTS, subtitle layout, audio mix, and export validation.

## Sources reviewed

- Subtitle Edit overview and video OCR documentation:
  - https://github.com/SubtitleEdit/subtitleedit/blob/main/docs/overview.md
  - https://github.com/SubtitleEdit/subtitleedit/blob/main/docs/features/video-ocr.md
- Rask product and workflow descriptions:
  - https://help.rask.ai/hc/what-you-can-create-with-rask
  - https://www.rask.ai/llm-info
- CapCut bilingual captions:
  - https://www.capcut.com/help/bilingual-subtitles
- Vrew subtitle translation:
  - https://vrew.ai/en/feature/ai-subtitle-translation/
- EraseDub repository and provider notes:
  - https://github.com/sting11k/erasedub


## Additional hard-subtitle removal research (2026-11-28)

### YaoFANGUK/video-subtitle-remover (VSR)
Repository: https://github.com/YaoFANGUK/video-subtitle-remover

The upstream repository describes local hard-subtitle removal using OCR/detection, mask processing, and selectable inpainting paths (STTN, LaMa, ProPainter and an OpenCV option). The repository's source license is Apache-2.0. This is a useful **pipeline and mask-processing reference**, not a ready-made Android library: it is Python-based and its GPU builds/models have substantial runtime requirements.

Key patterns to adapt:
- Keep OCR/detection, mask creation, and inpainting as separate modules.
- Offer different backend profiles rather than one hardcoded blur method.
- Use a short preview and inspect the result before full-length processing.
- Preserve source resolution and original audio when muxing output.
- Keep explicit processing region and mask controls; automatic full-frame text removal can harm unrelated scene text.

Official references:
- https://github.com/YaoFANGUK/video-subtitle-remover
- https://github.com/YaoFANGUK/video-subtitle-remover/blob/main/LICENSE

### ProPainter license decision
Official repository: https://github.com/sczhou/ProPainter

The official README and LICENSE state that the code and model are available strictly for non-commercial use under NTU S-Lab License 1.0. Therefore, DICHVIDEO AI will **not** bundle upstream ProPainter code or weights as its default backend. Any use would require a clear non-commercial basis or written permission. A project wrapper's permissive license does not override the upstream model license.

### Restoration strategy selected for DICHVIDEO AI
1. First attempt temporal background exposure from neighboring frames when the scene and motion alignment are reliable.
2. Build a glyph-level mask inside each OCR text box; do not treat the whole OCR rectangle as a removal mask.
3. Use a replaceable inpainting backend only where temporal evidence is insufficient.
4. Evaluate compatible LaMa/ONNX or alternative video-inpainting candidates after checking exact weight licenses, Android support, RAM, and inference speed.
5. Keep the repair preview, residual OCR check, and outside-mask pixel preservation as release gates.

Sources:
- VSR project and Apache-2.0 license: https://github.com/YaoFANGUK/video-subtitle-remover
- ProPainter official license: https://github.com/sczhou/ProPainter/blob/main/LICENSE

## ASR candidate evaluation (2026-11-29)

### sherpa-onnx + SenseVoice Small INT8

Candidate selected for a technical proof-of-concept, not yet integrated into the Android app.

Reasons:
- The upstream sherpa-onnx project documents Android support and Java/Kotlin APIs, including offline and streaming ASR.
- The documented SenseVoice multilingual INT8 model recognizes Mandarin Chinese (and also English, Japanese, Korean and Cantonese).
- Its offline decoding output includes text plus character-level timestamps. This provides a usable basis for building sentence/phrase segments, but the app must still group characters into readable subtitle phrases and validate timestamp quality.
- It can run locally without a paid inference API or API key, matching the project's free-first/offline requirement.
- The official documentation provides Android example APKs and model download instructions.

Integration gates before adding a dependency or shipping:
1. Verify the exact sherpa-onnx Android artifact/API version and native ABI support for the target phones.
2. Record the exact model archive size, extracted size, license and redistribution terms. Do not bundle large model weights blindly inside the APK; use an explicit first-use download with storage/progress/error handling if redistribution is allowed.
3. Run the same short Chinese drama audio sample through the upstream Android demo and compare transcript/timestamps with a reference transcript.
4. Measure real-time factor, peak RAM, CPU use, battery and thermal behavior on a mid-range Android phone.
5. Convert the recognized character timestamps into sentence-level segments and test punctuation, silence boundaries, music/noise, overlapping voices and scene changes.
6. Only after these checks, integrate a WorkManager ASR action and persist the transcript/timeline as a separate dialogue track. Never mix ASR transcript with OCR text-on-screen.

Limitations:
- ASR accuracy depends on source audio, music, accents, compression and overlapping speakers; it must expose editable transcript segments rather than claim perfect transcription.
- SenseVoice's character timestamps are not automatically polished sentence-level subtitle timings. Segment grouping and timing review are required.
- This candidate does not solve Vietnamese translation, TTS generation, audio mixing or Chinese text removal.

Official sources:
- sherpa-onnx SenseVoice pretrained models and documented Chinese output with timestamps: https://k2-fsa.github.io/sherpa/onnx/sense-voice/pretrained.html
- sherpa-onnx Android and Kotlin/Java platform support: https://github.com/k2-fsa/sherpa-onnx

### Android API feasibility check

A source-level check of the upstream Kotlin API confirms that OfflineRecognizerResult exposes text, tokens, and timestamps as FloatArray; the SenseVoice model configuration accepts model path and token path. The upstream Android sample currently maps the SenseVoice INT8 model package sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09 to its sample model selector. This makes a native Kotlin integration technically plausible without writing a JNI wrapper ourselves.

Important implementation detail: timestamps are token/character timing values, not ready-made Vietnamese subtitle cues. The app must retain the original token sequence, map each timestamp to a stable segment range, and only then group characters into phrase-level dialogue cues. We must pin a released sherpa-onnx version and verify that its Kotlin API matches before adding the dependency; do not code against an unpinned moving master branch.

Upstream implementation references:
- Kotlin offline recognizer result/configuration: https://github.com/k2-fsa/sherpa-onnx/blob/master/sherpa-onnx/kotlin-api/OfflineRecognizer.kt
- Android SenseVoice model selection example: https://github.com/k2-fsa/sherpa-onnx/blob/master/android/SherpaOnnxSimulateStreamingAsr/app/src/main/java/com/k2fsa/sherpa/onnx/simulate/streaming/asr/screens/Home.kt
- Gradle dependency approaches and platform packaging notes: https://github.com/k2-fsa/sherpa-onnx/tree/master/java-api-examples/gradle-examples
