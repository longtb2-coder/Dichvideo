# Hybrid Chinese text removal: implementation plan

Status: first implementation milestone / architecture and acceptance contract. The Android app currently detects and tracks OCR text only. This document does not claim that pixels are already removed.

## Product decision
- Mode: review. Automatic detection and proposed masks first; user approves or edits before repair.
- Quality: high. Prefer temporal reconstruction, then a licensed inpainting backend. Never use blur or a solid rectangle as the final repair.
- Runtime: hybrid. Android owns import, queue, review, preview, and approval. An explicitly configured private worker owns high-cost frame processing. No video is uploaded until the user explicitly chooses a configured worker and confirms the job.
- Free-first: open-source software and self-hosted worker. No paid inference API or API key is required by the default design.

## Milestone sequence

### M0 — preserve input and existing features
- Keep the multi-video import manifest and existing source URIs.
- Keep split/merge and OCR independent.
- Do not change package ID or signing configuration.
- Keep one video per review job; batch processing creates separate jobs with independent status.

### M1 — review package (Android)
- Run the existing FrameTextScanner and TextRegionTracker.
- Persist an immutable job manifest containing source URI, duration, frame size, OCR track IDs, all sampled boxes, confidence where available, and scene boundaries when detected.
- Display a review list grouped by track: recognized text, first/last timestamp, number of observations, and normalized box coordinates.
- Let the user accept, exclude, or adjust a track's time range and region. Keep an undo/reset action.
- Show a representative frame with overlay: original frame, OCR box, proposed glyph mask, and repaired preview as separate layers.
- Save approval state separately from raw OCR so that review edits never destroy the source detections.
- No export button is enabled until at least one track has an approved mask and a repair backend has returned a validated preview.

### M2 — mask generation (worker)
- Convert OCR boxes to normalized coordinates and crop with context padding.
- Build glyph-level masks using local contrast/color, connected components, morphology and stroke/halo estimation. A bounding rectangle is only a search region, never the default fill mask.
- Let the user expand/shrink the proposed mask in review. Bound expansion to avoid damaging faces, clothing, props or nearby scene text.
- Split tracks at scene cuts and long gaps. Never propagate masks across a cut.
- Store masks as compact per-frame RLE/PNG masks plus timestamp mapping.

### M3 — high-quality restoration
1. Temporal background exposure: find nearby frames where the same background pixels are uncovered; align with optical flow/feature matching; reject low-confidence alignment and scene cuts.
2. Spatial inpainting: use a replaceable, license-approved LaMa/ONNX-compatible image backend for small residual holes and stable backgrounds.
3. Temporal video inpainting: only add a model after testing motion consistency, model-weight license, commercial-use terms, memory and GPU requirements. Do not bundle ProPainter as the default: upstream NTU S-Lab license is non-commercial.
4. Blend only within the mask edge. Preserve pixels outside the mask in the decoded frame; final codec re-encoding is documented separately.
5. Do not fall back silently to blur, mosaic, black fill or a fake successful output. If no backend is available, report that restoration is unavailable.

### M4 — hybrid worker contract
- Android sends a job only to a worker URL explicitly configured by the user, after a confirmation showing destination, file size and privacy warning.
- Use HTTPS, a per-device pairing token, short-lived job IDs, and resumable upload. Do not embed a shared server secret in the APK.
- Suggested endpoints: POST /v1/jobs (create), PUT /v1/jobs/{id}/source (resumable upload), GET /v1/jobs/{id} (state/progress), GET /v1/jobs/{id}/preview (review artifact), POST /v1/jobs/{id}/approve (approved tracks/masks), GET /v1/jobs/{id}/result (final video), DELETE /v1/jobs/{id} (cancel/delete).
- Worker states: queued, extracting, detecting, awaiting_review, masking, restoring, validating, completed, failed, cancelled.
- Progress must be stage-based and report current video, stage, percent, elapsed time, and actionable error. WorkManager continues polling/upload/download in foreground with a notification.
- Local-only mode may run lightweight OCR and mask preview on Android; high-quality video restoration requires a compatible local GPU worker. The app must say so plainly rather than pretending phone CPU has completed it.

### M5 — output validation
- Check output file exists, nonzero size, readable container, video stream, duration within tolerance, audio stream retained, and frame rate/resolution not unintentionally changed.
- Compare OCR inside approved masks before/after; residual glyphs trigger review, not success.
- Compare pixels outside masks before/after on decoded frames; flag excessive changes.
- Measure temporal flicker across repaired regions and inspect scene cuts.
- Produce a short A/B preview (original, mask, repaired) before full-video approval.
- Preserve original video; write a new output file and never overwrite the imported source.

## Review UI
1. Video list with per-video progress and status.
2. Review screen with a scrubber, original frame, mask overlay, and repaired frame.
3. Track list with include/exclude toggles and time range.
4. Mask brush controls: add/remove, size, undo, reset.
5. Actions: "Duyệt vùng này", "Bỏ qua vùng này", "Thử phục hồi mẫu", "Duyệt toàn bộ".
6. The high-quality profile is the default; fast preview may use a lower-resolution proxy but final render must use source resolution.

## Acceptance tests before calling the feature complete
- Stationary subtitle over a stable background.
- Subtitle over a moving face/body.
- Camera pan/zoom while subtitle stays fixed.
- Text animation/fade and subtitle line changes.
- Scene cut while text is present.
- Multiple text regions and unrelated signs/logos in the scene.
- No Chinese glyph remnants in approved masks.
- No blur/ghosting/flicker in the repaired area.
- Pixels outside approved masks remain unchanged before encode.
- Source audio, duration, orientation, resolution and frame rate are preserved.
- Batch of several videos can pause/resume and reports each video's result separately.

## Current implementation boundary (updated 2026-11-28)
Implemented on Android:
- OCR track review with accept/exclude, time range and normalized box editing.
- Batch OCR now writes a per-video review manifest; the app opens a picker so each successfully scanned video can be reviewed against its own report and source URI.
- Manual brush authoring on the representative frame for each track: add mask, erase mask, undo the latest stroke, and clear the track mask.
- Brush strokes are saved in review JSON as normalized frame coordinates (maskSchema=normalized_frame_strokes_v1), with per-stroke erase flag and width. The review report distinguishes approved tracks from approved tracks that actually contain brush strokes.
- Save validation prevents leaving the review screen or switching tracks when the current time/box values are invalid.

Important limitations:
- The brush is currently drawn on one representative frame per track; it is not yet tracked or propagated to every frame/time sample. A user-authored mask is therefore a review artifact, not yet a safe video-wide mask.
- The red OCR box is still only a search region. The yellow brush overlay is the manually authored mask proposal.
- No actual pixel removal, inpainting, worker upload, repaired preview, or cleaned-video export is implemented yet. Do not advertise this milestone as completed Chinese-text removal.
- Android build and signed APK must pass GitHub Actions before distributing an update. A successful Gradle build alone is not acceptance evidence.


## Mốc tiếp theo: timeline vùng OCR đã duyệt (schema 3)

Màn hình review hiện lưu thêm `temporalBoxTrack` cho từng track. Timeline gồm các keyframe hộp OCR đã chuẩn hóa theo khung hình (0–1), sắp theo thời gian, có điểm đầu/cuối theo khoảng thời gian người dùng duyệt. Hộp OCR chỉ là **vùng tìm kiếm/đăng ký**, không phải mặt nạ nét chữ và tuyệt đối không được dùng để tô/xóa nguyên hình chữ nhật.

- Nét cọ thủ công hiện vẫn chỉ nằm trên khung đại diện của track; chưa được truyền theo chuyển động.
- Keyframe này chưa được nội suy thành mask video. Bộ xử lý sau này phải tạo mask nét chữ riêng cho từng frame, theo dõi chuyển động và dừng nội suy khi gặp scene cut hoặc khoảng trống quá dài.
- Track chỉ xuất keyframe thời gian; không có pixel video nào được sửa ở mốc này.
- Unit tests mới kiểm tra sắp xếp keyframe, chuẩn hóa tọa độ, bỏ box không hợp lệ và khoảng thời gian sai. Chưa có kết quả build/CI xác nhận trong môi trường này.
