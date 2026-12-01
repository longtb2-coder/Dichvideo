const crypto = require('node:crypto');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const { Readable, Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');

const MODEL_REPOSITORY = 'AUXOUT-TEAM/agit-lama-inpainting';
const MODEL_REVISION = '5646fb0bbd8887fac005e0bd3be7047f2211f74b';
const MODEL_FILE = 'lama_fp16w.onnx';
const MODEL_BYTES = 102527873;
const MODEL_SHA256 = '3000bc2ada170e1a4dc5b1926c9a7cefc3bf66892069cbf7e2a2736cb3ccf84a';

async function sha256(filePath) {
  const digest = crypto.createHash('sha256');
  for await (const chunk of fs.createReadStream(filePath)) digest.update(chunk);
  return digest.digest('hex');
}

async function isTextRemovalModelReady(modelDir) {
  try {
    const filePath = path.join(modelDir, MODEL_FILE);
    const stat = await fsp.stat(filePath);
    return stat.size === MODEL_BYTES && (await sha256(filePath)) === MODEL_SHA256;
  } catch {
    return false;
  }
}

async function ensureTextRemovalModel(modelDir, task, onProgress = () => {}) {
  await fsp.mkdir(modelDir, { recursive: true });
  if (await isTextRemovalModelReady(modelDir)) {
    onProgress(24, 'Mô hình LaMa đã có và vượt kiểm tra SHA-256.');
    return modelDir;
  }
  const target = path.join(modelDir, MODEL_FILE);
  const part = `${target}.part`;
  await fsp.rm(target, { force: true });
  await fsp.rm(part, { force: true });
  const controller = new AbortController();
  task.downloadController = controller;
  const digest = crypto.createHash('sha256');
  let received = 0;
  let lastPercent = -1;
  try {
    const url = `https://huggingface.co/${MODEL_REPOSITORY}/resolve/${MODEL_REVISION}/${MODEL_FILE}`;
    const response = await fetch(url, { signal: controller.signal, redirect: 'follow' });
    if (!response.ok || !response.body) throw new Error(`Không tải được mô hình LaMa (HTTP ${response.status}).`);
    const meter = new Transform({
      transform(chunk, _encoding, callback) {
        received += chunk.length;
        digest.update(chunk);
        const percent = Math.floor(received / MODEL_BYTES * 100);
        if (percent !== lastPercent) {
          lastPercent = percent;
          onProgress(2 + Math.floor(percent * 0.2), `Đang tải mô hình LaMa ${percent}%…`);
        }
        callback(null, chunk);
      },
      flush(callback) {
        if (received !== MODEL_BYTES) return callback(new Error('Mô hình LaMa tải thiếu hoặc sai kích thước.'));
        if (digest.digest('hex') !== MODEL_SHA256) return callback(new Error('Mô hình LaMa không qua kiểm tra SHA-256.'));
        callback();
      },
    });
    await pipeline(Readable.fromWeb(response.body), meter, fs.createWriteStream(part), { signal: controller.signal });
    if (task.cancelled) throw new Error('TEXT_REMOVAL_CANCELLED');
    await fsp.rename(part, target);
    onProgress(24, 'Đã tải và xác minh mô hình LaMa.');
    return modelDir;
  } catch (error) {
    await fsp.rm(part, { force: true }).catch(() => {});
    if (task.cancelled || error.name === 'AbortError') throw new Error('TEXT_REMOVAL_CANCELLED');
    throw error;
  } finally {
    task.downloadController = null;
  }
}

module.exports = {
  ensureTextRemovalModel, isTextRemovalModelReady, MODEL_REPOSITORY, MODEL_REVISION,
  MODEL_FILE, MODEL_BYTES, MODEL_SHA256,
};
