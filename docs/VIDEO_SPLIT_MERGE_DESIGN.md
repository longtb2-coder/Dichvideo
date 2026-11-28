# Video splitting and merging modules

## Product navigation

DICHVIDEO AI exposes exactly three separate user-facing functions:

1. **Dịch video** — the existing translation workflow (OCR/text repair, speech, Vietnamese translation/voice/subtitles, export).
2. **Tách video** — split one source video into independent clips without modifying the source.
3. **Ghép video** — combine selected clips into one output in a user-controlled order.

These are separate entry points, not three names for the same workflow. The translation pipeline can optionally use split/merge as a long-video preparation and recovery workflow.

## Split module requirements

- Select a source with Android's document picker and retain read access.
- Show source duration and let the user set cut points (timecode or playback position); validate each point is inside the duration and points are strictly increasing.
- Provide a preview/list of resulting segments with start/end/duration and sequence number.
- Export each segment as a new file; never overwrite or delete the source.
- Preserve audio and video where supported. Prefer stream-copy for compatible keyframe-aligned cuts; when a precise cut needs re-encoding, use a supported Android media transformation path and disclose that processing is required.
- Show progress, cancellation, and an actionable error. Keep partial outputs clearly marked and clean them only after user confirmation or safe recovery.
- Store a small project manifest so interrupted work can be resumed.

## Merge module requirements

- Select two or more videos, display them in a reorderable sequence, and allow removing an item before export.
- Inspect each input's duration, video/audio tracks, codec, dimensions, frame rate, rotation and audio format.
- If streams are compatible, use a remux/stream-copy path. If not, normalize to a common supported output profile before concatenation; do not silently produce a corrupt or audio-drifted file.
- Preserve the order shown by the user, retain audio, and export a new MP4 without changing source files.
- Validate output existence, playability, duration against the sum of inputs (within transformation tolerance), and audio/video streams before reporting success.

## Long-video translation workflow

Import full drama → optionally split into numbered segments → translate/process each segment → record each result against its original segment index → merge completed outputs by original index → validate final video.

Segment metadata must include a stable project ID, source URI/display name, source duration, segment index, start/end time in milliseconds, output URI/path, processing state, and any error. Never infer order from filenames alone.

## Implementation and licensing guardrails

- Prefer Android-supported Media3 Transformer/Composition APIs or platform media APIs after verifying API compatibility with the app's minSdk and chosen dependency version.
- Do not add retired FFmpegKit binaries casually; review maintenance status, ABI coverage and LGPL/GPL obligations first.
- Keep media operations in a dedicated component, separate from OCR/translation UI and business logic.
- Unit-test cut-point validation, segment ordering and manifest round-trip.
- CI compilation/tests are not a substitute for real-device playback tests. Test short clips, clips with audio, portrait video, variable frame rate, non-keyframe cut points, mixed input resolutions, and cancellation.
- Do not mark splitting/merging as complete until an exported sample is inspected and played on Android.


## Implementation checkpoint (2026-11-28)

- Added VideoClipProcessor using Android MediaExtractor/MediaMuxer for direct split and compatible remux merge.
- The Split UI accepts start/end seconds and writes a new MP4; the source remains unchanged. Since this is stream-copy, the first frame may begin at the preceding sync/keyframe and cuts are not frame-accurate.
- The Merge UI selects multiple clips; their selected order is used. It rejects different track MIME/layout or incompatible audio parameters rather than attempting a potentially corrupt merge.
- Outputs are currently app-specific external Movies files (Android/data/<app>/files/Movies), not automatically added to the public Gallery.
- Not yet validated: Android CI build, real-device sample playback, variable-frame-rate behavior, timestamp continuity, output duration/audio sync, and public Gallery export. This is a first remux implementation for compatible media, not a universal transcoder.
