# DICHVIDEO desktop for Windows

## Current implementation

The Electron desktop app targets Windows 10/11 and keeps media local. It provides a Vietnamese dark interface, native video-file selection, playback/seek/full-screen preview, a basic timeline, task progress/cancellation, local simplified-Chinese OCR on sampled video frames, a review table for manual Vietnamese translation, UTF-8 SRT export, and MP4 export with translated subtitles burned into the picture while retaining source audio.

OCR uses the bundled Tesseract.js `chi_sim` model. OCR results are saved as JSON in the app's user-data folder. The review screen lets the user enter translations; no automatic translation provider is connected. No Android implementation is silently treated as a Windows adapter.

## Port status

| Capability | Android source | Windows desktop |
|---|---|---|
| Import and preview | Android picker/Media3 | Implemented with native picker, byte-range local streaming, Chromium playback and seeking |
| OCR and Chinese-to-Vietnamese text translation | ML Kit | Simplified-Chinese OCR ported with local Tesseract.js; manual translation review works; automatic translation not ported |
| LaMa text removal | ONNX/Android pipeline | Not ported |
| Chinese speech recognition | SenseVoice/sherpa-onnx | Not ported |
| Vietnamese VieNeu TTS | Android JNI/native integration | Not ported |
| Subtitle generation, audio mix, MP4 export | Android Media3 pipeline | OCR-track SRT and H.264/AAC MP4 subtitle burn-in are implemented; source audio is retained. Dialogue subtitle timing and voice audio mix are not ported |
| Background queue/progress/cancellation | WorkManager | OCR runs in an async Electron task with progress and cancellation; other stages are unavailable |
| Android app | Existing `app/` source | Preserved unchanged; no APK release from desktop work |

## Build and installer

From a Windows 10/11 machine with Node.js 24 and pnpm 11:

```powershell
cd desktop
pnpm install --frozen-lockfile
pnpm start
pnpm test
pnpm run dist:win
```

The `Windows Desktop Build` GitHub Actions workflow runs the NSIS packaging command on a Windows runner and stores the installer as a workflow artifact. A local Windows build and installer launch were verified on Windows 10. The automated suite runs the Electron app against a short H.264/AAC Chinese-caption video and verifies import, frame capture, OCR, subtitle burn-in, output playback, and audio-track retention, plus standalone OCR/SRT checks. LaMa restoration, ASR, automatic translation, VieNeu TTS and voice mixing remain incomplete. The installer bundles FFmpeg's GPL-licensed binary; the notices and corresponding upstream source links are in `desktop/THIRD_PARTY_NOTICES.md`.
