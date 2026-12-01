const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const os = require('node:os');
const { spawn } = require('node:child_process');
const { randomUUID } = require('node:crypto');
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

test('Electron runtime imports a video, captures frames and completes OCR end to end', { timeout: 120_000 }, async () => {
  const electronPath = require('electron');
  const appDirectory = path.resolve(__dirname, '..');
  const fixture = path.join(__dirname, 'fixtures', 'chinese-caption.mp4');
  const resultFile = path.join(os.tmpdir(), `dichvideo-smoke-${randomUUID()}.json`);
  const userDataPath = `${resultFile}.data`;
  const exportedVideoPath = path.join(userDataPath, 'translated-output.mp4');
  const translationModelPath = process.env.DICHVIDEO_TEST_TRANSLATION_MODEL_DIR;
  let stdout = '';
  let stderr = '';
  const child = spawn(electronPath, [appDirectory, `--smoke-video=${fixture}`], {
    cwd: appDirectory,
    env: {
      ...process.env,
      DICHVIDEO_SMOKE_RESULT_FILE: resultFile,
      DICHVIDEO_SMOKE_USER_DATA: userDataPath,
      DICHVIDEO_SMOKE_EXPORT_FILE: exportedVideoPath,
      ...(translationModelPath ? {
        DICHVIDEO_SMOKE_TRANSLATION: '1',
        DICHVIDEO_SMOKE_TRANSLATION_MODEL_DIR: translationModelPath,
        DICHVIDEO_PYTHON: process.env.DICHVIDEO_PYTHON || 'python',
      } : {}),
    },
    windowsHide: true,
  });
  child.stdout.on('data', chunk => { stdout += chunk.toString(); });
  child.stderr.on('data', chunk => { stderr += chunk.toString(); });
  try {
    const exitCode = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => { child.kill(); reject(new Error('Electron smoke test quá thời gian.')); }, 110_000);
      child.once('error', error => { clearTimeout(timer); reject(error); });
      child.once('close', code => { clearTimeout(timer); resolve(code); });
    });
    const result = JSON.parse(await fs.readFile(resultFile, 'utf8'));
    assert.equal(exitCode, 0, `${JSON.stringify(result)}\n${stdout}\n${stderr}`);
    assert.equal(result.result, 'passed');
    assert.ok(result.recognizedTracks.some(text => text.replace(/\s/gu, '').includes('你好世界')));
    if (translationModelPath) {
      assert.ok(result.translatedTracks?.length === 1 && result.translatedTracks[0].length > 0, JSON.stringify(result));
      assert.doesNotMatch(result.translatedTracks[0], /[\u3400-\u9fff]/u);
    }
    assert.ok(result.exportedBytes >= 1024);
    assert.ok(Math.abs(result.exportedDurationMs - 2000) <= 50, `Thời lượng đầu ra lệch quá 50 ms: ${result.exportedDurationMs}`);
    assert.equal((await fs.stat(exportedVideoPath)).size, result.exportedBytes);
    const audioProbe = spawn(require('ffmpeg-static'), [
      '-hide_banner', '-loglevel', 'error', '-i', exportedVideoPath,
      '-map', '0:a:0', '-t', '0.1', '-f', 'null', '-',
    ], { windowsHide: true });
    const audioProbeCode = await new Promise((resolve, reject) => {
      audioProbe.once('error', reject);
      audioProbe.once('close', resolve);
    });
    assert.equal(audioProbeCode, 0, 'Nguồn âm thanh không được giữ trong MP4 đầu ra.');
  } finally {
    await fs.rm(resultFile, { force: true });
    await fs.rm(userDataPath, { recursive: true, force: true });
  }
});
