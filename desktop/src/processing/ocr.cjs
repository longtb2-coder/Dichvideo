const path = require('node:path');
const { createWorker } = require('tesseract.js');
const chineseData = require('@tesseract.js-data/chi_sim');

function hasChinese(value) {
  return /[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]/u.test(value);
}

async function createChineseOcrWorker(cachePath) {
  return createWorker('chi_sim', 1, {
    langPath: chineseData.langPath,
    gzip: chineseData.gzip,
    cachePath: cachePath || path.join(process.cwd(), '.cache', 'tesseract'),
  });
}

function extractLines(blocks) {
  const lines = [];
  for (const block of blocks ?? []) {
    for (const paragraph of block.paragraphs ?? []) {
      for (const line of paragraph.lines ?? []) {
        const words = line.words ?? [];
        const text = words.length ? words.map(word => word.text).join('') : (line.text ?? '').replace(/\s+/gu, '');
        if (!hasChinese(text) || !line.bbox) continue;
        const left = Math.max(0, Math.round(line.bbox.x0));
        const top = Math.max(0, Math.round(line.bbox.y0));
        const right = Math.max(left + 1, Math.round(line.bbox.x1));
        const bottom = Math.max(top + 1, Math.round(line.bbox.y1));
        const confidence = words.length
          ? words.reduce((total, word) => total + (word.confidence ?? 0), 0) / words.length
          : (line.confidence ?? 0);
        lines.push({ text, confidence: Math.round(confidence), left, top, right, bottom });
      }
    }
  }
  return lines;
}

async function recognizeFrame(worker, imageDataUrl) {
  if (typeof imageDataUrl !== 'string' || !imageDataUrl.startsWith('data:image/png;base64,')) {
    throw new TypeError('Khung hình OCR không đúng định dạng ảnh PNG.');
  }
  const image = Buffer.from(imageDataUrl.slice('data:image/png;base64,'.length), 'base64');
  if (image.length === 0 || image.length > 12 * 1024 * 1024) throw new Error('Dữ liệu khung hình không hợp lệ.');
  const result = await worker.recognize(image, {}, { blocks: true });
  return extractLines(result.data.blocks);
}

function overlapRatio(a, b) {
  const left = Math.max(a.left, b.left);
  const top = Math.max(a.top, b.top);
  const right = Math.min(a.right, b.right);
  const bottom = Math.min(a.bottom, b.bottom);
  const intersection = Math.max(0, right - left) * Math.max(0, bottom - top);
  const areaA = Math.max(1, a.right - a.left) * Math.max(1, a.bottom - a.top);
  const areaB = Math.max(1, b.right - b.left) * Math.max(1, b.bottom - b.top);
  return intersection / Math.min(areaA, areaB);
}

function addTracks(tracks, detections, timeMs, stepMs) {
  for (const detection of detections) {
    const candidate = [...tracks].reverse().find(track =>
      track.text === detection.text &&
      timeMs - track.lastSeenMs <= stepMs * 1.6 &&
      overlapRatio(track, detection) >= 0.2
    );
    if (candidate) {
      candidate.lastSeenMs = timeMs;
      candidate.samples.push({ timeMs, ...detection });
      candidate.confidence = Math.round((candidate.confidence + detection.confidence) / 2);
    } else {
      tracks.push({
        id: `ocr-${tracks.length + 1}`,
        text: detection.text,
        translatedText: '',
        firstSeenMs: timeMs,
        lastSeenMs: timeMs,
        confidence: detection.confidence,
        left: detection.left,
        top: detection.top,
        right: detection.right,
        bottom: detection.bottom,
        samples: [{ timeMs, ...detection }],
      });
    }
  }
}

function createOcrReport({ durationMs, stepMs, sampledFrames, detections, tracks, videoName }) {
  return {
    schemaVersion: 1,
    engine: 'Tesseract.js chi_sim · xử lý cục bộ',
    ...(videoName ? { videoName } : {}),
    durationMs,
    sampledFrames,
    sampleIntervalMs: stepMs,
    detections,
    tracks: tracks.map(track => ({
      ...track,
      endMs: Math.min(durationMs, Math.max(track.firstSeenMs + stepMs, track.lastSeenMs + stepMs)),
    })),
  };
}

module.exports = { createChineseOcrWorker, recognizeFrame, extractLines, hasChinese, addTracks, createOcrReport };
