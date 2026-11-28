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
