# Text mask and background restoration design

Status: architecture specification; no inpainting engine is integrated yet.

## Goal

Erase only burned-in Chinese glyph pixels and reconstruct the scene underneath. A text region is not automatically a mask: OCR bounding boxes are coarse and may contain background or multiple lines. The implementation must never fill a large text block by blurring it.

## Proposed stages

1. **Track-level review data**
   - Input: OCR track samples (time, text, pixel box, frame size).
   - Convert boxes to normalized coordinates for resolution-independent processing.
   - Split tracks at scene cuts or long gaps. Never carry a mask across a cut.
2. **Text-pixel matte**
   - Crop each box with a small configurable context margin.
   - Estimate foreground text colors/brightness and stroke/shadow pixels within the crop.
   - Use local contrast, color, morphology and connected components to produce a glyph-level matte.
   - Dilate only by a measured edge/halo radius; keep a conservative cap.
   - Do not default to a solid filled rectangle.
3. **Temporal background exposure**
   - Search nearby frames for pixels that are not covered by text.
   - If the background is stable, align candidate frames using motion/optical-flow or feature matching.
   - Reject candidates across scene cuts or when alignment confidence is low.
   - Fill only masked pixels from reliable aligned background samples.
4. **Inpainting backend**
   - If temporal exposure is insufficient, call a replaceable local/worker backend (initial candidates: LaMa-compatible ONNX or a licensed video-inpainting model).
   - Process a padded crop around the mask, not the entire frame when unnecessary.
   - Blend the repaired crop back with a soft matte to avoid seams.
5. **Temporal consistency**
   - Use a short sliding window and consistent mask tracking.
   - Prevent repaired pixels from flickering between frames.
   - Preserve original pixels outside the mask exactly, except for explicitly documented codec recompression.
6. **Preview and acceptance**
   - Produce original/mask/repaired side-by-side preview for a short sample.
   - Check OCR residuals inside the mask, pixel changes outside the mask, scene-cut handling and temporal flicker.
   - Do not mark a removal stage successful if the output is unchanged, the mask is empty, the repair backend is missing, or visible glyphs remain.

## License and runtime decision

- The codebase `YaoFANGUK/video-subtitle-remover` is Apache-2.0 and is a strong architectural reference for OCR → mask → inpaint. Its external model code and weights must still be checked separately.
- Upstream `sczhou/ProPainter` is under NTU S-Lab License 1.0 and explicitly non-commercial. It is **not** a default bundled backend for DICHVIDEO AI unless the project later obtains suitable permission or the use is clearly within its terms.
- Prefer an Apache/MIT-compatible model/runtime for a free-first backend, and record the license for both source code and weights before adding them.
- Android-only execution of large video inpainting models may exceed phone memory/time. Keep a local-worker interface optional; never silently upload a user's video or depend on paid cloud GPU.

## Current boundary

The Android OCR tracker only supplies timestamped text boxes and tracks. It does not yet generate pixel masks, repair frames, or output a cleaned video. The next code stage is a short-clip mask-preview/export harness, followed by backend comparison on a real Chinese drama sample.
