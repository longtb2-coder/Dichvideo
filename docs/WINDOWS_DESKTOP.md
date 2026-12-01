# DICHVIDEO desktop for Windows

## Current implementation

The Electron desktop app targets Windows 10/11 and keeps media local. It provides a Vietnamese dark interface, native video-file selection, playback/seek/full-screen preview, a basic timeline, task progress/cancellation, local simplified-Chinese OCR on sampled video frames, local Chinese-to-Vietnamese translation, a review table for manual correction, UTF-8 SRT export, and MP4 export with translated subtitles burned into the picture while retaining source audio.

OCR uses the bundled Tesseract.js `chi_sim` model. OCR results are saved as JSON in the app's user-data folder. Automatic translation uses an INT8 OPUS-MT zh→vi model on the CPU. Its roughly 82 MB model files download on first use, are SHA-256 checked, and remain on the machine for offline translation afterward. The user can edit every result. Translation quality should be reviewed, especially for names, idioms, and context-dependent dialogue. No Android implementation is silently treated as a Windows adapter.

## Port status

| Capability | Android source | Windows desktop |
|---|---|---|
| Import and preview | Android picker/Media3 | Implemented with native picker, byte-range local streaming, Chromium playback and seeking |
| OCR and Chinese-to-Vietnamese text translation | ML Kit | Simplified-Chinese OCR and local CPU OPUS-MT translation; edits are reviewable; first-use model download is required |
| LaMa text removal | ONNX/Android pipeline | Not ported |
| Chinese speech recognition | SenseVoice/sherpa-onnx | Not ported |
| Vietnamese VieNeu TTS | Android JNI/native integration | Not ported |
| Subtitle generation, audio mix, MP4 export | Android Media3 pipeline | OCR-track SRT and H.264/AAC MP4 subtitle burn-in are implemented; source audio is retained. Dialogue subtitle timing and voice audio mix are not ported |
| Background queue/progress/cancellation | WorkManager | OCR runs in an async Electron task with progress and cancellation; other stages are unavailable |
| Android app | Existing `app/` source | Preserved unchanged; no APK release from desktop work |

## Build and installer

From a Windows 10/11 machine with Node.js 24, pnpm 11, and Python 3.14:

```powershell
cd desktop
pnpm install --frozen-lockfile
python -m pip install -r python/requirements.txt
pnpm start
pnpm test
pnpm run dist:win
```

The `Windows Desktop Build` GitHub Actions workflow installs Python dependencies, runs the desktop tests, builds a self-contained translation worker, packages the NSIS installer on Windows, and runs the packaged app through OCR, first-use model download, translation, MP4 export, and audio decode before saving the installer as a workflow artifact. A local installer was installed and smoke-tested on Windows 10. The translation worker itself is bundled in the installer; the model is downloaded at first use. LaMa restoration, ASR, VieNeu TTS and voice mixing remain incomplete. The installer bundles FFmpeg's GPL-licensed binary; the notices and corresponding upstream source links are in `desktop/THIRD_PARTY_NOTICES.md`.
