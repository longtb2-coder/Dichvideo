# Hongguo episode workflow and integration boundary

## User workflow target

1. Paste a Hongguo share link or open the Hongguo app and share a drama/episode.
2. Resolve the share into a series title and ordered episode list (episode ID, title, source URL, access/permission state).
3. Let the user choose one episode, a range/multiple episodes, or the full series.
4. Download only through an authorized, stable source interface; show each episode's state and retry failures.
5. Keep a local series project manifest so downloaded, OCR-scanned, translated, and merged states survive app restarts.
6. Run OCR/translation/TTS per episode in sequence or a bounded queue; keep reports per episode.
7. Merge source or translated episodes in episode-number order, with an explicit reorder/skip option and output validation.

## Current implementation checkpoint

- The Android app can select multiple local video files with the system document picker.
- Batch OCR now scans selected files sequentially and saves a separate timestamped OCR JSON report for each. A failed episode is recorded and does not stop later episodes.
- The existing merge module accepts multiple local video files in the selection order, but currently requires compatible codecs/track layouts and has not been device-validated.
- This is not yet Hongguo link parsing/downloading, translation, text removal, TTS, or translated-video export.

## Hongguo source integration

Do not treat a Hongguo share link as a direct MP4 URL. A real adapter needs a documented/authorized endpoint or permission from the provider, plus a stable episode-list response and media delivery method. Do not reverse-engineer protected streams, bypass login/DRM/paid access, or scrape private app APIs. If an authorized source is not available, the supported path is to import videos that the user has legitimately downloaded or has permission to process.

A third-party online extractor is not a built-in free solution: service availability, fees, privacy, and authorization can change. Do not send a user's share link or account/session data to a third-party service without explicit consent.

## Acceptance tests for the complete feature

- One episode: selected item downloads/imports and can be processed.
- Multi-select: selected episode order is preserved and displayed before starting.
- Full series: every available episode is listed; missing/failed episodes are clearly shown; no silent skipping.
- Interrupted queue: completed episodes remain completed; retry resumes failed/pending items.
- Batch translation: each episode has OCR, dialogue translation, TTS/subtitle timing, and export status; errors are isolated.
- Merge: source or translated episodes merge in episode-number order; output is reopened and duration/track presence validated.
- Large series: bounded memory, no loading all video bytes into RAM, progress and cancel controls.
- Privacy: no upload to remote services unless user explicitly chooses and sees what is sent.


## Background execution

Long-running OCR batch, split, and merge requests are submitted to WorkManager as a sequential unique-work chain. The worker promotes itself to a foreground operation with a persistent Android progress notification, and writes progress to WorkManager's stored WorkInfo. Leaving the app/activity does not cancel the queued work; the Activity observes tagged work when reopened.

Important Android constraints:
- The user must not force-stop the app or explicitly cancel the work.
- OEM battery management may defer background execution; users may need to allow unrestricted battery use for reliable long jobs.
- Android may stop/retry work after process/device conditions. Current OCR job restarts the current batch if interrupted; per-episode report files remain, but automatic resume-from-last-episode is still a follow-up.
- Foreground data-sync jobs have Android version/runtime restrictions. Background completion must be tested on the user's Android device and target OS before claiming reliability.
- Downloading from Hongguo is not implemented yet. When added, it must use WorkManager/foreground execution and persist per-episode download state, rather than tying downloads to an Activity.
