const crypto = require('node:crypto');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const { Readable, Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');

const MODEL_REPOSITORY = 'csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17';
const MODEL_REVISION = '2365baeacb507f821a0c8120fcee3d484dba7a07';
const MODEL_FILES = Object.freeze({
  'model.int8.onnx': { size: 239233841, sha256: 'c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51' },
  'tokens.txt': { size: 315894, sha256: 'f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc' },
});
const MODEL_BYTES = Object.values(MODEL_FILES).reduce((sum, item) => sum + item.size, 0);

async function hashFile(filePath) {
  const hash = crypto.createHash('sha256');
  for await (const chunk of fs.createReadStream(filePath)) hash.update(chunk);
  return hash.digest('hex');
}

async function isSpeechModelReady(modelDir) {
  try {
    for (const [name, expected] of Object.entries(MODEL_FILES)) {
      const filePath = path.join(modelDir, name);
      const stat = await fsp.stat(filePath);
      if (stat.size !== expected.size || await hashFile(filePath) !== expected.sha256) return false;
    }
    return true;
  } catch {
    return false;
  }
}

async function ensureSpeechModel(modelDir, task, onProgress = () => {}) {
  await fsp.mkdir(modelDir, { recursive: true });
  if (await isSpeechModelReady(modelDir)) {
    onProgress(55, 'Mô hình nhận dạng lời thoại đã có trên máy.');
    return modelDir;
  }
  for (const name of Object.keys(MODEL_FILES)) await fsp.rm(path.join(modelDir, name), { force: true });
  let completedBytes = 0;
  for (const [name, expected] of Object.entries(MODEL_FILES)) {
    if (task.cancelled) throw new Error('SPEECH_RECOGNITION_CANCELLED');
    const controller = new AbortController();
    task.downloadController = controller;
    const partPath = path.join(modelDir, `${name}.part`);
    let received = 0;
    let lastPercent = -1;
    const hash = crypto.createHash('sha256');
    try {
      const url = `https://huggingface.co/${MODEL_REPOSITORY}/resolve/${MODEL_REVISION}/${name}`;
      const response = await fetch(url, { signal: controller.signal, redirect: 'follow' });
      if (!response.ok || !response.body) throw new Error(`Không tải được mô hình nhận dạng lời thoại (HTTP ${response.status}).`);
      const meter = new Transform({
        transform(chunk, _encoding, callback) {
          received += chunk.length;
          hash.update(chunk);
          const percent = Math.floor(((completedBytes + received) / MODEL_BYTES) * 100);
          if (percent !== lastPercent) {
            lastPercent = percent;
            onProgress(3 + Math.floor(percent * 0.5), `Đang tải mô hình nhận dạng lời thoại ${percent}%…`);
          }
          callback(null, chunk);
        },
        flush(callback) {
          if (received !== expected.size) return callback(new Error(`Tệp mô hình ${name} thiếu dữ liệu.`));
          if (hash.digest('hex') !== expected.sha256) return callback(new Error(`Tệp mô hình ${name} không qua kiểm tra SHA-256.`));
          callback();
        },
      });
      await pipeline(Readable.fromWeb(response.body), meter, fs.createWriteStream(partPath), { signal: controller.signal });
      if (task.cancelled) throw new Error('SPEECH_RECOGNITION_CANCELLED');
      await fsp.rename(partPath, path.join(modelDir, name));
      completedBytes += expected.size;
    } catch (error) {
      await fsp.rm(partPath, { force: true }).catch(() => {});
      if (task.cancelled || error.name === 'AbortError') throw new Error('SPEECH_RECOGNITION_CANCELLED');
      throw error;
    } finally {
      task.downloadController = null;
    }
  }
  onProgress(55, 'Đã tải và xác minh mô hình nhận dạng lời thoại.');
  return modelDir;
}

function segmentSpeechTokens(tokens, durationMs) {
  if (!Array.isArray(tokens)) throw new TypeError('Danh sách token nhận dạng không hợp lệ.');
  const result = [];
  const punctuation = /[。！？!?；;]/u;
  const maxChars = 60;
  const maxSilenceGapMs = 850;
  const tailMs = 420;
  let text = '';
  let startMs = -1;
  let lastTokenMs = -1;
  let lastEndMs = -1;

  const flush = () => {
    const cueText = text.trim();
    if (cueText && startMs >= 0) {
      const endMs = Math.min(durationMs, Math.max(startMs + 250, lastEndMs + tailMs));
      if (endMs > startMs) result.push({
        id: `speech-${result.length + 1}`,
        text: cueText,
        translatedText: '',
        firstSeenMs: startMs,
        lastSeenMs: lastEndMs,
        endMs,
        confidence: 100,
      });
    }
    text = '';
    startMs = -1;
    lastTokenMs = -1;
    lastEndMs = -1;
  };

  tokens.forEach((token, index) => {
    if (typeof token?.text !== 'string' || !token.text.trim() || !Number.isFinite(token.timeMs)) return;
    const timeMs = Math.max(0, token.timeMs);
    const nextTime = tokens[index + 1]?.timeMs;
    if (text && (timeMs - lastTokenMs > maxSilenceGapMs || text.length >= maxChars)) flush();
    if (startMs < 0) startMs = timeMs;
    text += token.text;
    lastTokenMs = timeMs;
    lastEndMs = Number.isFinite(nextTime) && nextTime > timeMs && nextTime - timeMs <= maxSilenceGapMs
      ? nextTime - 1
      : timeMs;
    if (punctuation.test(token.text)) flush();
  });
  flush();
  return result;
}

module.exports = { ensureSpeechModel, isSpeechModelReady, segmentSpeechTokens, MODEL_BYTES, MODEL_REPOSITORY, MODEL_REVISION };
