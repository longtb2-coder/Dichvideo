"""Small JSON-lines CTranslate2 worker for offline Chinese-to-Vietnamese translation."""

import json
import sys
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


def main() -> int:
    for stream in (sys.stdin, sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    try:
        request = json.loads(sys.stdin.readline())
        model_dir = Path(request["modelDir"])
        texts = request["texts"]
        if not isinstance(texts, list) or not all(isinstance(text, str) for text in texts):
            raise ValueError("Danh sách câu cần dịch không hợp lệ.")
        translations = translate(model_dir, texts)
        print(json.dumps({"type": "result", "translations": translations}, ensure_ascii=False), flush=True)
        return 0
    except Exception as error:
        print(json.dumps({"type": "error", "message": str(error)}, ensure_ascii=False), flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
