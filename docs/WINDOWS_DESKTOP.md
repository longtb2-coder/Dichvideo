# DICHVIDEO desktop for Windows

## Current implementation

The Electron desktop shell targets Windows 10/11 and keeps all media local. The current desktop implementation provides a Vietnamese dark interface, native video-file selection, playback/seek/full-screen preview, a basic timeline view, and a visible task queue where unavailable processing tasks can be removed. It does not process or export video yet.

Processing adapters are defined in `desktop/src/adapters.js`. They receive an `AbortSignal` and a progress callback so a future Windows backend can provide real progress and cancellation. No Android implementation is silently treated as a Windows adapter.

## Port status

| Capability | Android source | Windows desktop |
|---|---|---|
| Import and preview | Android picker/Media3 | Implemented with native picker and Chromium video playback; not runtime-verified on Windows here |
| OCR and Chinese-to-Vietnamese text translation | ML Kit | Not ported |
| LaMa text removal | ONNX/Android pipeline | Not ported |
| Chinese speech recognition | SenseVoice/sherpa-onnx | Not ported |
| Vietnamese VieNeu TTS | Android JNI/native integration | Not ported |
| Subtitle generation, audio mix, MP4 export | Android Media3 pipeline | Not ported |
| Background queue/progress/cancellation | WorkManager | UI placeholder only; adapter API supports cancellation/progress but no Windows worker is connected |
| Android app | Existing `app/` source | Preserved unchanged; no APK release from desktop work |

## Build and installer

From a Windows 10/11 machine with Node.js 22:

```powershell
cd desktop
npm install
npm start
npm run dist:win
```

The `Windows Desktop Build` GitHub Actions workflow runs the NSIS packaging command on a Windows runner and stores the installer as a workflow artifact. This repository change has not run on a Windows runner yet, so neither the desktop runtime nor `.exe` installer is claimed as verified. A successful artifact build also would not validate the missing video-processing backends.
