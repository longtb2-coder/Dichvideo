# DICHVIDEO desktop for Windows

## Current implementation

The Electron desktop app targets Windows 10/11 and keeps media local. It provides a Vietnamese dark interface, native video-file selection, playback/seek/full-screen preview, a basic timeline, task progress/cancellation, local simplified-Chinese OCR on sampled video frames, Chinese speech recognition with timestamped sentence cues, a one-frame LaMa repair preview, local Chinese-to-Vietnamese translation, a review table for manual correction, UTF-8 SRT export, and MP4 export with translated subtitles burned into the picture while retaining source audio.

OCR uses the bundled Tesseract.js `chi_sim` model. OCR results are saved as JSON in the app's user-data folder. Speech recognition uses the SenseVoice Small INT8 model through sherpa-onnx on the CPU; the approximately 240 MB model downloads on first use with pinned SHA-256 checks. Audio is extracted to mono 16 kHz WAV, recognized locally, then grouped into editable/timed sentence cues. LaMa preview uses the same approximately 103 MB Apache-2.0 ONNX model as Android, downloaded on first use with a pinned SHA-256 check and run through ONNX Runtime CPU. The preview creates a conservative local-contrast mask in OCR regions and shows before/after for one frame. It does not yet create an edited video; mask quality must be reviewed on real footage because subtitle outlines, moving backgrounds and complex scenes can cause missed glyphs or extra pixels to be selected. Automatic translation uses an INT8 OPUS-MT zh→vi model on the CPU; its roughly 82 MB model files download on first use, are SHA-256 checked, and remain on the machine for offline translation afterward. Recognition and translation quality should be reviewed, especially for names, idioms, accents, music, and context-dependent dialogue.

## Port status

| Capability | Android source | Windows desktop |
|---|---|---|
| Import and preview | Android picker/Media3 | Implemented with native picker, byte-range local streaming, Chromium playback and seeking |
| OCR and Chinese-to-Vietnamese text translation | ML Kit | Simplified-Chinese OCR and local CPU OPUS-MT translation; edits are reviewable; first-use model download is required |
| LaMa text removal | ONNX/Android pipeline | One-frame local repair preview is implemented; full-video frame processing/export, manual mask editing, temporal restoration and real-footage quality acceptance are incomplete |
| Chinese speech recognition | SenseVoice/sherpa-onnx | Implemented locally with timestamped editable sentence cues; first-use model download required |
| Vietnamese VieNeu TTS | Android JNI/native integration | Not ported |
| Subtitle generation, audio mix, MP4 export | Android Media3 pipeline | OCR-track SRT and H.264/AAC MP4 subtitle burn-in are implemented; source audio is retained. Dialogue subtitle timing and voice audio mix are not ported |
| Background queue/progress/cancellation | WorkManager | OCR, speech recognition, translation and export run as async Electron tasks with progress/cancellation |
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

The `Windows Desktop Build` GitHub Actions workflow installs Python dependencies, runs the desktop tests, builds a self-contained worker, packages the NSIS installer on Windows, and runs the packaged app through OCR, translation, ASR, a LaMa frame preview, MP4 export and audio decode before saving the installer as a workflow artifact. The current ASR-inclusive installer was installed and smoke-tested on Windows 10. The worker is bundled in the installer; translation, speech and LaMa models download on first use. Full-video text removal, VieNeu TTS and voice mixing remain incomplete. The installer bundles FFmpeg's GPL-licensed binary; the notices and corresponding upstream source links are in `desktop/THIRD_PARTY_NOTICES.md`.
