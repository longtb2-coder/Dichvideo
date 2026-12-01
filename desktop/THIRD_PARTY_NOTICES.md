# Third-party notices

The Windows desktop app bundles the following OCR components:

- **Tesseract.js 7.0.0** — Apache-2.0. Copyright and license terms are included with the bundled package; source: <https://github.com/naptha/tesseract.js>.
- **chi_sim trained data 1.0.0** — MIT. Copyright (c) 2021 Balearica; source: <https://github.com/naptha/tessdata>. Permission is granted, free of charge, to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies, subject to inclusion of this copyright and permission notice. The software is provided “as is”, without warranty.
- **FFmpeg 6.1.1 (Essentials, Windows x64)** — GPL-3.0-or-later. Bundled by `ffmpeg-static` 5.3.0 as a separate executable and invoked as a subprocess. Its build configuration enables GPL components including libx264 and libass. The binary's `-L` output identifies GPL v3 or later. Full GPL text is in `licenses/GPL-3.0.txt`.
- **CTranslate2 4.9.1** — MIT. Used by the local translation worker; source and license: <https://github.com/OpenNMT/CTranslate2>.
- **SentencePiece 0.2.1** — Apache-2.0. Used to encode/decode the local translation model; source: <https://github.com/google/sentencepiece>.
- **Python 3.14 and PyInstaller 6.19.0** — the translation worker is built as a standalone executable. Python is licensed under the PSF License; PyInstaller is GPL-2.0-or-later with its bootloader exception. Sources and license texts: <https://www.python.org/downloads/release/python-3140/> and <https://pyinstaller.org/en/stable/license.html>.
- **OPUS-MT Chinese→Vietnamese translation model** — Apache-2.0. The model originates from [Helsinki-NLP/opus-mt-zh-vi](https://huggingface.co/Helsinki-NLP/opus-mt-zh-vi) and is distributed as an INT8 CTranslate2 conversion from [manancode/opus-mt-zh-vi-ctranslate2-android](https://huggingface.co/manancode/opus-mt-zh-vi-ctranslate2-android), pinned to revision `3b89c3c2531af56d2d82ed85e9eda58a55147cb1`. The model is downloaded on first use, verified against pinned SHA-256 hashes, then used offline. The upstream model card and license are available in the linked repositories.

Corresponding source and build references for FFmpeg: <https://ffmpeg.org/releases/ffmpeg-6.1.1.tar.xz>, <https://www.gyan.dev/ffmpeg/builds/>, <https://github.com/GyanD/codexffmpeg>, and <https://github.com/m-ab-s/media-autobuild_suite>. The binary was obtained through the pinned `ffmpeg-static` release <https://github.com/eugeneware/ffmpeg-static/releases/tag/b6.1.1>. Keep these source references and the license in any test or release distribution; the production release process still needs a verified corresponding-source archive for the exact Windows binary.

Electron and other packaged dependencies retain their respective license files in their installed packages. Review those notices before redistributing a production installer.
