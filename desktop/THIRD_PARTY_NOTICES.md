# Third-party notices

The Windows desktop app bundles the following OCR components:

- **Tesseract.js 7.0.0** — Apache-2.0. Copyright and license terms are included with the bundled package; source: <https://github.com/naptha/tesseract.js>.
- **chi_sim trained data 1.0.0** — MIT. Copyright (c) 2021 Balearica; source: <https://github.com/naptha/tessdata>. Permission is granted, free of charge, to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies, subject to inclusion of this copyright and permission notice. The software is provided “as is”, without warranty.
- **FFmpeg 6.1.1 (Essentials, Windows x64)** — GPL-3.0-or-later. Bundled by `ffmpeg-static` 5.3.0 as a separate executable and invoked as a subprocess. Its build configuration enables GPL components including libx264 and libass. The binary's `-L` output identifies GPL v3 or later. Full GPL text is in `licenses/GPL-3.0.txt`.

Corresponding source and build references for FFmpeg: <https://ffmpeg.org/releases/ffmpeg-6.1.1.tar.xz>, <https://www.gyan.dev/ffmpeg/builds/>, <https://github.com/GyanD/codexffmpeg>, and <https://github.com/m-ab-s/media-autobuild_suite>. The binary was obtained through the pinned `ffmpeg-static` release <https://github.com/eugeneware/ffmpeg-static/releases/tag/b6.1.1>. Keep these source references and the license in any test or release distribution; the production release process still needs a verified corresponding-source archive for the exact Windows binary.

Electron and other packaged dependencies retain their respective license files in their installed packages. Review those notices before redistributing a production installer.
