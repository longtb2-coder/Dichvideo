"""Small JSON-lines CTranslate2 worker for offline Chinese-to-Vietnamese translation."""

import json
import sys
import wave
import base64
import io
from pathlib import Path


def translate(model_dir: Path, texts: list[str]) -> list[str]:
    import ctranslate2
    import sentencepiece as spm

    source = spm.SentencePieceProcessor(model_file=str(model_dir / "source.spm"))
    target = spm.SentencePieceProcessor(model_file=str(model_dir / "target.spm"))
    translator = ctranslate2.Translator(str(model_dir), device="cpu", compute_type="int8")
    output: list[str] = []
    batch_size = 8
    for start in range(0, len(texts), batch_size):
        batch = texts[start : start + batch_size]
        tokens = [source.encode(text, out_type=str) + ["</s>"] for text in batch]
        results = translator.translate_batch(tokens, beam_size=4, max_decoding_length=128)
        output.extend(target.decode(result.hypotheses[0]) for result in results)
        print(json.dumps({"type": "progress", "completed": len(output), "total": len(texts)}), flush=True)
    return output


def recognize_speech(model_dir: Path, audio_path: Path) -> dict:
    import numpy as np
    import sherpa_onnx

    model = model_dir / "model.int8.onnx"
    tokens_file = model_dir / "tokens.txt"
    recognizer = sherpa_onnx.OfflineRecognizer.from_sense_voice(
        model=str(model), tokens=str(tokens_file), use_itn=True, num_threads=2, debug=False
    )
    recognized_tokens: list[dict] = []
    language = "auto"
    emotion = ""
    event = ""
    with wave.open(str(audio_path), "rb") as source:
        if source.getframerate() != 16_000 or source.getnchannels() != 1 or source.getsampwidth() != 2:
            raise ValueError("Âm thanh ASR phải là WAV mono 16 kHz PCM16.")
        total_frames = source.getnframes()
        chunk_frames = 30 * 16_000
        offset_ms = 0
        while True:
            pcm = source.readframes(chunk_frames)
            if not pcm:
                break
            samples = np.frombuffer(pcm, dtype="<i2").astype(np.float32) / 32768.0
            stream = recognizer.create_stream()
            stream.accept_waveform(16_000, samples)
            recognizer.decode_stream(stream)
            result = stream.result
            language = getattr(result, "lang", language)
            emotion = getattr(result, "emotion", emotion)
            event = getattr(result, "event", event)
            for index, text in enumerate(result.tokens):
                times = result.timestamps
                if index >= len(times) or not text.strip() or times[index] < 0:
                    continue
                recognized_tokens.append({"text": text, "timeMs": offset_ms + round(times[index] * 1000)})
            offset_ms += round(len(samples) * 1000 / 16_000)
            completed = min(total_frames, offset_ms * 16)
            print(json.dumps({"type": "progress", "completed": completed, "total": total_frames}), flush=True)
    return {"tokens": recognized_tokens, "language": language, "emotion": emotion, "event": event}


def build_glyph_mask(rgb, boxes: list[dict]):
    """Conservative local-contrast matte; OCR boxes are search windows, never solid masks."""
    import numpy as np

    height, width, _ = rgb.shape
    mask = np.zeros((height, width), dtype=bool)
    valid = 0
    for box in boxes:
        try:
            left = max(0, min(width, int(box["left"])))
            top = max(0, min(height, int(box["top"])))
            right = max(left, min(width, int(box["right"])))
            bottom = max(top, min(height, int(box["bottom"])))
        except (KeyError, TypeError, ValueError):
            continue
        if right <= left or bottom <= top:
            continue
        valid += 1
        ring_left, ring_top = max(0, left - 4), max(0, top - 4)
        ring_right, ring_bottom = min(width, right + 4), min(height, bottom + 4)
        ring_mask = np.ones((ring_bottom - ring_top, ring_right - ring_left), dtype=bool)
        ring_mask[top - ring_top:bottom - ring_top, left - ring_left:right - ring_left] = False
        ring = rgb[ring_top:ring_bottom, ring_left:ring_right][ring_mask]
        if not len(ring):
            continue
        background = np.median(ring.astype(np.int16), axis=0).astype(np.int16)
        search_left, search_top = max(0, left - 1), max(0, top - 1)
        search_right, search_bottom = min(width, right + 1), min(height, bottom + 1)
        region = rgb[search_top:search_bottom, search_left:search_right].astype(np.int16)
        color_distance = np.abs(region - background).sum(axis=2)
        luma = (region[..., 0] * 299 + region[..., 1] * 587 + region[..., 2] * 114) // 1000
        bg_luma = int((background[0] * 299 + background[1] * 587 + background[2] * 114) // 1000)
        selected = (color_distance >= 68) | (np.abs(luma - bg_luma) >= 34)
        mask[search_top:search_bottom, search_left:search_right] |= selected
    if valid == 0:
        raise ValueError("OCR không cung cấp được khung chữ hợp lệ.")
    if not mask.any():
        raise ValueError("Không tách được nét chữ khỏi nền; không chạy phục hồi.")
    expanded = mask.copy()
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            if dx == 0 and dy == 0:
                continue
            source_y = slice(max(0, -dy), min(height, height - dy))
            source_x = slice(max(0, -dx), min(width, width - dx))
            target_y = slice(max(0, dy), min(height, height + dy))
            target_x = slice(max(0, dx), min(width, width + dx))
            expanded[target_y, target_x] |= mask[source_y, source_x]
    coverage = float(expanded.mean())
    if coverage > 0.25:
        raise ValueError("Mặt nạ chiếm quá nhiều khung hình; cần kiểm tra OCR trước khi phục hồi.")
    return expanded, coverage


def remove_text_preview(model_dir: Path, image_data_url: str, boxes: list[dict]) -> dict:
    import numpy as np
    import onnxruntime as ort
    from PIL import Image

    prefix = "data:image/png;base64,"
    if not isinstance(image_data_url, str) or not image_data_url.startswith(prefix):
        raise ValueError("Khung hình LaMa phải là PNG.")
    image_bytes = base64.b64decode(image_data_url[len(prefix):], validate=True)
    if not image_bytes or len(image_bytes) > 12 * 1024 * 1024:
        raise ValueError("Dữ liệu khung hình LaMa không hợp lệ.")
    with Image.open(io.BytesIO(image_bytes)) as source:
        rgb = np.asarray(source.convert("RGB")).copy()
    height, width, _ = rgb.shape
    if width * height > 16_000_000:
        raise ValueError("Khung hình quá lớn cho bản xem trước LaMa.")
    mask, coverage = build_glyph_mask(rgb, boxes)
    print(json.dumps({"type": "progress", "percent": 12, "message": "Đã tạo mặt nạ nét chữ; đang chạy LaMa CPU…"}), flush=True)
    ys, xs = np.nonzero(mask)
    margin = max(32, min(128, min(int(xs.max() - xs.min() + 1), int(ys.max() - ys.min() + 1)) * 2))
    left, top = max(0, int(xs.min()) - margin), max(0, int(ys.min()) - margin)
    right, bottom = min(width, int(xs.max()) + margin + 1), min(height, int(ys.max()) + margin + 1)
    crop = rgb[top:bottom, left:right]
    crop_mask = mask[top:bottom, left:right]
    crop_h, crop_w = crop.shape[:2]
    padded_h, padded_w = (crop_h + 7) // 8 * 8, (crop_w + 7) // 8 * 8
    if padded_h > 4096 or padded_w > 4096 or padded_h * padded_w > 1_500_000:
        raise ValueError("Vùng chữ quá lớn để xử lý an toàn trong một lượt LaMa.")
    padded_image = np.pad(crop, ((0, padded_h - crop_h), (0, padded_w - crop_w), (0, 0)), mode="edge")
    padded_mask = np.zeros((padded_h, padded_w), dtype=np.float32)
    padded_mask[:crop_h, :crop_w] = crop_mask.astype(np.float32)
    image_tensor = np.transpose(padded_image.astype(np.float32) / 255.0, (2, 0, 1))[None]
    mask_tensor = padded_mask[None, None]
    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    model_file = model_dir / "lama_fp16w.onnx"
    session = ort.InferenceSession(str(model_file), sess_options=options, providers=["CPUExecutionProvider"])
    input_names = {item.name for item in session.get_inputs()}
    output_names = {item.name for item in session.get_outputs()}
    if not {"image", "mask"}.issubset(input_names) or "output" not in output_names:
        raise ValueError("Mô hình LaMa không có đúng đầu vào image/mask và đầu ra output.")
    prediction = session.run(["output"], {"image": image_tensor, "mask": mask_tensor})[0][0]
    print(json.dumps({"type": "progress", "percent": 88, "message": "Đang ghép kết quả phục hồi vào vùng mặt nạ…"}), flush=True)
    if prediction.shape != (3, padded_h, padded_w):
        raise ValueError("Kích thước ảnh LaMa trả về không hợp lệ.")
    prediction_rgb = np.clip(np.rint(np.transpose(prediction[:, :crop_h, :crop_w], (1, 2, 0))), 0, 255).astype(np.uint8)
    result = rgb.copy()
    output_crop = result[top:bottom, left:right]
    output_crop[crop_mask] = prediction_rgb[crop_mask]
    changed_pixels = int(np.any(output_crop != crop, axis=2)[crop_mask].sum())
    if changed_pixels == 0:
        raise ValueError("LaMa không tạo thay đổi ở vùng mặt nạ; không chấp nhận kết quả giả.")
    buffer = io.BytesIO()
    Image.fromarray(result).save(buffer, format="PNG")
    return {
        "previewPngBase64": base64.b64encode(buffer.getvalue()).decode("ascii"),
        "width": width, "height": height,
        "maskedPixels": int(mask.sum()), "changedPixels": changed_pixels,
        "maskCoverage": round(coverage, 6),
    }


def main() -> int:
    for stream in (sys.stdin, sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    try:
        request = json.loads(sys.stdin.readline())
        model_dir = Path(request["modelDir"])
        if request.get("stage") == "speechRecognition":
            result = recognize_speech(model_dir, Path(request["audioPath"]))
            # PyInstaller's Windows console streams may use the active code page.
            # ASCII-escaped JSON keeps Chinese output intact across the pipe.
            print(json.dumps({"type": "result", **result}, ensure_ascii=True), flush=True)
        elif request.get("stage") == "textRemovalPreview":
            result = remove_text_preview(model_dir, request.get("imageDataUrl"), request.get("boxes", []))
            print(json.dumps({"type": "result", **result}, ensure_ascii=True), flush=True)
        else:
            texts = request["texts"]
            if not isinstance(texts, list) or not all(isinstance(text, str) for text in texts):
                raise ValueError("Danh sách câu cần dịch không hợp lệ.")
            translations = translate(model_dir, texts)
            print(json.dumps({"type": "result", "translations": translations}, ensure_ascii=True), flush=True)
        return 0
    except Exception as error:
        print(json.dumps({"type": "error", "message": str(error)}, ensure_ascii=True), flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
