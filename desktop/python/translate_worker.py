"""Small JSON-lines CTranslate2 worker for offline Chinese-to-Vietnamese translation."""

import json
import sys
import wave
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
