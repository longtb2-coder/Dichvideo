const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const test = require('node:test');
const { createChineseOcrWorker, recognizeFrame, addTracks, createOcrReport } = require('../src/processing/ocr.cjs');

test('OCR本地识别中文样例并生成可编辑时间轨道', { timeout: 120_000 }, async () => {
  const image = await fs.readFile(path.join(__dirname, 'fixtures', 'chinese-caption.png'));
  const worker = await createChineseOcrWorker(path.join(__dirname, '..', '.test-cache'));
  try {
    const lines = await recognizeFrame(worker, `data:image/png;base64,${image.toString('base64')}`);
    assert.ok(lines.some(line => line.text.replace(/\s/gu, '').includes('你好世界')), JSON.stringify(lines));
    assert.ok(lines[0].confidence > 50);
    assert.ok(lines[0].right > lines[0].left);
    const tracks = [];
    addTracks(tracks, lines, 500, 1000);
    const report = createOcrReport({ durationMs: 2000, stepMs: 1000, sampledFrames: 2, detections: lines, tracks, videoName: 'sample.mp4' });
    assert.equal(report.tracks[0].text.replace(/\s/gu, ''), '你好世界');
    assert.equal(report.tracks[0].endMs, 1500);
  } finally {
    await worker.terminate();
  }
});

test('rejects malformed frame image payload', async () => {
  await assert.rejects(recognizeFrame({}, 'file:///video.mp4'), /PNG/u);
});
