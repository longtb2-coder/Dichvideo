const crypto = require('node:crypto');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const { Readable, Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');

const MODEL_REVISION = '3b89c3c2531af56d2d82ed85e9eda58a55147cb1';
const MODEL_REPOSITORY = 'manancode/opus-mt-zh-vi-ctranslate2-android';
const FILES = Object.freeze({
  'config.json': { size: 223, sha256: '8f6496adfc930cbfecbe8281112197705c488fab47d34b4829b06d7f478909af' },
  'model.bin': { size: 79567635, sha256: '488da6baa02675083a7f3e01e788e58e18b77e94b4cf9d2bfb4bcd4406204542' },
  'shared_vocabulary.json': { size: 1195902, sha256: 'acd383a08ad1f6e9f21cb8d3e860f52de1df4ef882be1b043814d7b3c3457592' },
  'source.spm': { size: 750285, sha256: 'd617117f90da08f471ef72c649401748a26e9ffb22289986379a9b44f7d8810e' },
  'target.spm': { size: 766197, sha256: 'eb082ee05298800b89d0cfa7101ef9e468b2554459a8e7635cb56cc17d0f3f02' },
});
const MODEL_BYTES = Object.values(FILES).reduce((total, file) => total + file.size, 0);

async function hashFile(filePath) {
  const hash = crypto.createHash('sha256');
  for await (const chunk of fs.createReadStream(filePath)) hash.update(chunk);
  return hash.digest('hex');
}

async function isModelComplete(modelDir) {
  try {
    for (const [name, expected] of Object.entries(FILES)) {
      const filePath = path.join(modelDir, name);
      const stat = await fsp.stat(filePath);
      if (stat.size !== expected.size || await hashFile(filePath) !== expected.sha256) return false;
    }
    return true;
  } catch {
    return false;
  }
}

async function downloadFile(name, expected, modelDir, task, onProgress, completedBytes) {
  const url = `https://huggingface.co/${MODEL_REPOSITORY}/resolve/${MODEL_REVISION}/${name}`;
  const partPath = path.join(modelDir, `${name}.part`);
  const controller = new AbortController();
  task.downloadController = controller;
  let received = 0;
  let lastReportedPercent = -1;
  const hash = crypto.createHash('sha256');
  try {
    const response = await fetch(url, { signal: controller.signal, redirect: 'follow' });
    if (!response.ok || !response.body) throw new Error(`Không tải được mô hình dịch (${response.status}).`);
    const meter = new Transform({
      transform(chunk, _encoding, callback) {
        received += chunk.length;
        hash.update(chunk);
        const filePercent = Math.floor(((completedBytes + received) / MODEL_BYTES) * 100);
        if (filePercent !== lastReportedPercent) {
          lastReportedPercent = filePercent;
          onProgress(15 + Math.floor((filePercent / 100) * 48), `Đang tải mô hình dịch ${filePercent}%…`);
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
    if (task.cancelled) throw new Error('TRANSLATION_CANCELLED');
    await fsp.rename(partPath, path.join(modelDir, name));
  } catch (error) {
    await fsp.rm(partPath, { force: true }).catch(() => {});
    if (task.cancelled || error.name === 'AbortError') throw new Error('TRANSLATION_CANCELLED');
    throw error;
  } finally {
    task.downloadController = null;
  }
}

async function ensureTranslationModel(modelDir, task, onProgress) {
  await fsp.mkdir(modelDir, { recursive: true });
  if (await isModelComplete(modelDir)) {
    onProgress(65, 'Mô hình dịch đã sẵn sàng trên máy.');
    return modelDir;
  }
  for (const name of Object.keys(FILES)) await fsp.rm(path.join(modelDir, name), { force: true });
  let completedBytes = 0;
  for (const [name, expected] of Object.entries(FILES)) {
    if (task.cancelled) throw new Error('TRANSLATION_CANCELLED');
    await downloadFile(name, expected, modelDir, task, onProgress, completedBytes);
    completedBytes += expected.size;
  }
  onProgress(65, 'Đã tải và xác minh mô hình dịch.');
  return modelDir;
}

module.exports = { ensureTranslationModel, isModelComplete, MODEL_BYTES, MODEL_REVISION, MODEL_REPOSITORY };
