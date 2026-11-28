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
