# DICHVIDEO video conversion pipeline

This is the implementation contract for the app. A stage is not considered done until it runs on a real sample video and its output is inspected.

## Required order

1. **Import and validate**: select a video through Android's document picker, retain URI permission, read duration/resolution/audio track, check storage and supported formats.
2. **Scene/frame analysis**: sample frames at configurable intervals and detect Chinese text regions; retain bounding boxes and timestamps.
3. **Text removal and background restoration**: mask only detected/approved text pixels and use temporal neighboring frames plus inpainting/reconstruction. Do not blur the whole text rectangle or entire screen. Evaluate frame-to-frame flicker and leftover glyphs.
4. **Speech recognition**: extract speech/audio and obtain Chinese transcript with word/segment timestamps.
5. **Translation/adaptation**: translate dialogue into natural Vietnamese with consistent character names, relationship-based pronouns, context and timing. Keep original transcript internal for quality checks.
6. **Vietnamese voice**: generate speech from translated segments using an offline/free-first TTS backend where feasible; preserve source audio/music controls.
7. **Subtitle placement and synchronization**: subtitle segments follow speech timing and use the repaired text locations when appropriate; avoid full-width blocks, duplicated subtitles, and overlapping dialogue.
8. **Composition/export**: combine repaired video, Vietnamese voice, optional original audio/music, and subtitles; report progress and preserve intermediate files for recovery.
9. **Output validation**: verify MP4 readability, duration, audio/video streams, subtitle timing, and sample frames before marking success.

## Current implementation checkpoint (2026-11-28)\n\n- Android document picker and persisted read permission: implemented.\n- Chinese ML Kit OCR sampling with timestamped pixel boxes and normalized coordinates: implemented; scan samples up to 450 frames.\n- Temporal association: `TextRegionTracker` groups nearby detections using normalized bounding-box overlap/center distance and text similarity. Track samples preserve each observed box; the tracker does not collapse moving text into one static rectangle.\n- OCR report schema v2 contains `detections` and `tracks` arrays. A track stores `id`, representative original text, `firstSeenMs`, `lastSeenMs`, `observedFrameCount`, and per-sample timestamp/box/frame dimensions.\n- Unit tests cover repeated nearby text, spatially separate text, long-gap splitting, and resolution-normalized matching. CI now runs `testDebugUnitTest` before assembling the APK.\n- **Not yet implemented or verified:** frame-to-frame track quality on an actual drama sample, pixel-tight text masks, inpainting/background restoration, speech transcription, translation, TTS, subtitle rendering, mux/export. OCR boxes currently come from ML Kit text blocks and may include extra margins; they must not be treated as pixel masks without refinement.\n\n## Current implementation checkpoint (2026-11-28)

- Android document picker and persisted read permission: implemented.
- Chinese ML Kit OCR sampling with timestamped pixel boxes and normalized coordinates: implemented; scan samples up to 450 frames.
- Temporal association: `TextRegionTracker` groups nearby detections using normalized bounding-box overlap/center distance and text similarity. Track samples preserve each observed box; the tracker does not collapse moving text into one static rectangle.
- OCR report schema v2 contains `detections` and `tracks` arrays. A track stores `id`, representative original text, `firstSeenMs`, `lastSeenMs`, `observedFrameCount`, and per-sample timestamp/box/frame dimensions.
- Unit tests cover repeated nearby text, spatially separate text, long-gap splitting, and resolution-normalized matching. CI now runs `testDebugUnitTest` before assembling the APK.
- **Not yet implemented or verified:** frame-to-frame track quality on an actual drama sample, pixel-tight text masks, inpainting/background restoration, speech transcription, translation, TTS, subtitle rendering, mux/export. OCR boxes currently come from ML Kit text blocks and may include extra margins; they must not be treated as pixel masks without refinement.

## Quality gates

- A stage must not silently claim success if a dependency/model is unavailable.
- No whole-screen blur as the text-removal fallback.
- Processing must be resumable after interruption where possible.
- Keep original input untouched; output to a separate file.
- Show progress and actionable errors, not verbose internal logs.
- Each release must be regression-tested against at least one real Chinese drama sample and one short edge-case clip.

## Deployment constraints

- Android is the phone-first control and playback interface.
- Heavy OCR, inpainting and speech models may require a local/remote worker. Do not promise unlimited free GPU hosting; keep worker configuration separate from the Android app.
- Prefer open-source models and avoid paid API keys by default.
- Release updates are distributed through GitHub Releases and installed via Android's system package installer.


## Separate video utilities (2026-11-28)

The app navigation has three distinct functions: **Dịch video**, **Tách video**, and **Ghép video**. Splitting and merging are optional utilities and can support the long-video workflow (split → process each part → merge by original segment index). Detailed media requirements and validation gates are in `docs/VIDEO_SPLIT_MERGE_DESIGN.md`. These utilities are not implemented or verified yet; do not show a success state or claim a usable exported clip until the Android media implementation and sample playback tests are complete.

## Implementation update (2026-11-28)

- Added an on-device ML Kit Chinese-to-Vietnamese text translation stage for OCR results. It downloads the language model on demand and does not require an API key or per-request cloud service.
- Added a background action "Quét và dịch chữ Trung Quốc sang tiếng Việt". It scans the selected video, translates OCR detections and tracked text labels, and writes translatedText fields into the existing JSON report.
- This stage translates **visible text detected in frames only**. It does not transcribe dialogue/audio, remove original Chinese pixels, synthesize Vietnamese speech, render subtitles, or export a translated movie. Those remain separate stages and must not be represented as complete.
- Device verification is still required: first model download needs internet and storage; translation quality, runtime, battery use, and memory must be measured on representative Hongguo drama clips.
