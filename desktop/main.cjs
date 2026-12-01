const { app, BrowserWindow, dialog, ipcMain, protocol } = require('electron');
const { spawn } = require('node:child_process');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const readline = require('node:readline');
const { Readable } = require('node:stream');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const ffmpegPath = app.isPackaged
  ? path.join(process.resourcesPath, 'app.asar.unpacked', 'node_modules', 'ffmpeg-static', 'ffmpeg.exe')
  : require('ffmpeg-static');
const { createChineseOcrWorker, recognizeFrame, addTracks, createOcrReport } = require('./src/processing/ocr.cjs');
const { formatSrt } = require('./src/processing/subtitles.cjs');
const { exportSubtitleBurnIn } = require('./src/processing/video-export.cjs');
const { ensureTranslationModel } = require('./src/processing/translation.cjs');
const { ensureSpeechModel, segmentSpeechTokens } = require('./src/processing/speech-recognition.cjs');
const { ensureTextRemovalModel } = require('./src/processing/text-removal.cjs');
const selectedVideos = new Map();
const activeTasks = new Map();
const smokeVideoPath = process.argv.find(argument => argument.startsWith('--smoke-video='))?.slice('--smoke-video='.length);
const smokeUserDataPath = process.env.DICHVIDEO_SMOKE_USER_DATA;

if (smokeUserDataPath) {
  fs.mkdirSync(smokeUserDataPath, { recursive: true });
  app.setPath('userData', path.resolve(smokeUserDataPath));
  app.commandLine.appendSwitch('disable-gpu');
}

protocol.registerSchemesAsPrivileged([{ scheme: 'dichvideo', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, corsEnabled: true } }]);

function createWindow() {
  const win = new BrowserWindow({
    width: 1480, height: 920, minWidth: 1120, minHeight: 720,
    backgroundColor: '#0b0d12', title: 'DICHVIDEO',
    show: !smokeVideoPath,
    webPreferences: { preload: path.join(__dirname, 'preload.cjs'), contextIsolation: true, nodeIntegration: false, sandbox: true }
  });
  win.on('closed', () => {
    for (const task of activeTasks.values()) {
      if (task.webContents !== win.webContents) continue;
      task.cancelled = true;
      if (task.downloadController) task.downloadController.abort();
      if (task.worker) task.worker.terminate().catch(() => {});
      if (task.child && !task.child.killed) task.child.kill();
    }
  });
  win.loadFile(path.join(__dirname, 'src', 'index.html'));
  return win;
}

ipcMain.handle('video:open', async () => {
  const result = await dialog.showOpenDialog({ properties: ['openFile'], filters: [{ name: 'Video', extensions: ['mp4', 'mkv', 'mov', 'webm', 'avi', 'm4v'] }] });
  if (result.canceled) return [];
  return result.filePaths.map(filePath => { const token = randomUUID(); selectedVideos.set(token, filePath); return { token, name: path.basename(filePath) }; });
});
ipcMain.handle('task:run', async (event, { id, stage, token, durationMs, cues, texts, imageDataUrl, boxes }) => {
  if (stage === 'translation') return runTranslationTask(event, { id, texts });
  if (stage === 'speechRecognition') return runSpeechRecognitionTask(event, { id, token, durationMs });
  if (stage === 'textRemovalPreview') return runTextRemovalPreviewTask(event, { id, imageDataUrl, boxes });
  const videoPath = selectedVideos.get(token);
  if (!videoPath) throw new Error('Video đã chọn không còn hợp lệ. Hãy nhập lại video.');
  if (!Number.isFinite(durationMs) || durationMs <= 0) throw new Error('Không đọc được thời lượng video.');
  if (stage === 'mp4Export') {
    const smokeOutput = process.env.DICHVIDEO_SMOKE_EXPORT_FILE;
    const destination = smokeOutput
      ? { canceled: false, filePath: path.resolve(smokeOutput) }
      : await dialog.showSaveDialog({
        defaultPath: `${path.basename(videoPath, path.extname(videoPath))}_vi.mp4`,
        filters: [{ name: 'Video MP4', extensions: ['mp4'] }],
      });
    if (destination.canceled || !destination.filePath) return { cancelled: true };
    const task = { cancelled: false, child: null, webContents: event.sender };
    activeTasks.set(id, task);
    const progress = (percent, message) => {
      if (!event.sender.isDestroyed()) event.sender.send('task:progress', { id, percent, message });
    };
    try {
      progress(1, 'Đang chuẩn bị video và phụ đề…');
      return await exportSubtitleBurnIn({
        ffmpegPath, inputPath: videoPath, outputPath: destination.filePath, durationMs,
        cues: cues ?? [], task, onProgress: progress,
      });
    } finally {
      activeTasks.delete(id);
    }
  }
  if (stage !== 'ocr') throw new Error('Backend Windows chưa được port cho tác vụ này.');
  const task = { cancelled: false, worker: null, webContents: event.sender };
  activeTasks.set(id, task);
  const progress = (percent, message) => {
    if (!event.sender.isDestroyed()) event.sender.send('task:progress', { id, percent, message });
  };
  let worker;
  let playbackState;
  try {
    const stepMs = Math.max(300, Math.floor(durationMs / 450));
    const frameCount = Math.ceil(durationMs / stepMs);
    progress(3, 'Đang nạp mô hình OCR tiếng Trung…');
    worker = await createChineseOcrWorker(path.join(app.getPath('userData'), 'models', 'tesseract'));
    task.worker = worker;
    playbackState = await event.sender.executeJavaScript('window.__dichvideoBeginScan()');
    const detections = [];
    const tracks = [];
    for (let index = 0; index < frameCount; index++) {
      if (task.cancelled) return { cancelled: true };
      const timeMs = Math.min(durationMs - 1, index * stepMs);
      const image = await event.sender.executeJavaScript(`window.__dichvideoCaptureFrame(${timeMs})`);
      const lines = await recognizeFrame(worker, image);
      for (const line of lines) detections.push({ timeMs, ...line });
      addTracks(tracks, lines, timeMs, stepMs);
      progress(8 + Math.floor(((index + 1) / frameCount) * 87), `Đang nhận diện chữ Trung ${index + 1}/${frameCount}…`);
    }
    const report = createOcrReport({
      durationMs, stepMs, sampledFrames: frameCount, detections, tracks, videoName: path.basename(videoPath),
    });
    const reportDirectory = path.join(app.getPath('userData'), 'reports');
    await fsp.mkdir(reportDirectory, { recursive: true });
    const reportPath = path.join(reportDirectory, `ocr_${Date.now()}.json`);
    await fsp.writeFile(reportPath, JSON.stringify(report, null, 2), 'utf8');
    progress(100, 'Đã quét xong chữ Trung trên video.');
    return { report, reportPath };
  } catch (error) {
    if (task.cancelled) return { cancelled: true };
    throw error;
  } finally {
    if (playbackState && !event.sender.isDestroyed()) {
      await event.sender.executeJavaScript(`window.__dichvideoEndScan(${JSON.stringify(playbackState)})`).catch(() => {});
    }
    task.worker = null;
    if (worker) await worker.terminate().catch(() => {});
    activeTasks.delete(id);
  }
});

async function runSpeechRecognitionTask(event, { id, token, durationMs }) {
  const videoPath = selectedVideos.get(token);
  if (!videoPath) throw new Error('Video đã chọn không còn hợp lệ. Hãy nhập lại video.');
  if (!Number.isFinite(durationMs) || durationMs <= 0) throw new Error('Không đọc được thời lượng video.');
  const task = { cancelled: false, child: null, downloadController: null, webContents: event.sender };
  activeTasks.set(id, task);
  const progress = (percent, message) => {
    if (!event.sender.isDestroyed()) event.sender.send('task:progress', { id, percent, message });
  };
  let audioDirectory;
  try {
    progress(2, 'Đang kiểm tra mô hình SenseVoice…');
    const modelDir = path.join(app.getPath('userData'), 'models', 'sensevoice');
    await ensureSpeechModel(modelDir, task, progress);
    if (task.cancelled) return { cancelled: true };

    audioDirectory = await fsp.mkdtemp(path.join(app.getPath('userData'), 'audio-work-'));
    const audioPath = path.join(audioDirectory, 'speech-16khz-mono.wav');
    progress(56, 'Đang trích xuất âm thanh lời thoại…');
    const extraction = await extractSpeechAudio({ videoPath, audioPath, durationMs, task, onProgress: progress });
    if (extraction.cancelled || task.cancelled) return { cancelled: true };

    const bundledWorker = app.isPackaged
      ? path.join(process.resourcesPath, 'translator', 'dichvideo-translate-worker.exe')
      : path.join(__dirname, 'worker-dist', 'dichvideo-translate-worker.exe');
    const python = process.env.DICHVIDEO_PYTHON || 'python';
    const workerScript = path.join(__dirname, 'python', 'translate_worker.py');
    const useBundledWorker = fs.existsSync(bundledWorker);
    const child = spawn(useBundledWorker ? bundledWorker : python,
      useBundledWorker ? [] : [workerScript],
      { windowsHide: true, env: { ...process.env, PYTHONUTF8: '1', PYTHONIOENCODING: 'utf-8' }, stdio: ['pipe', 'pipe', 'pipe'] });
    task.child = child;
    progress(66, 'Đang nhận dạng lời thoại bằng SenseVoice…');
    child.stdin.end(JSON.stringify({ stage: 'speechRecognition', modelDir, audioPath }) + '\n');
    let stderr = '';
    child.stderr.setEncoding('utf8').on('data', chunk => { stderr = `${stderr}${chunk}`.slice(-8000); });
    let finalResult;
    let workerError;
    const lines = readline.createInterface({ input: child.stdout });
    lines.on('line', line => {
      try {
        const message = JSON.parse(line);
        if (message.type === 'progress') {
          const percent = 66 + Math.floor((message.completed / Math.max(1, message.total)) * 32);
          progress(percent, `Đang nhận dạng âm thanh ${Math.min(100, Math.floor(message.completed / Math.max(1, message.total) * 100))}%…`);
        } else if (message.type === 'result') finalResult = message;
        else if (message.type === 'error') workerError = new Error(message.message);
      } catch {
        workerError = new Error('Bộ nhận dạng lời thoại trả dữ liệu không hợp lệ.');
      }
    });
    const exitCode = await new Promise((resolve, reject) => {
      child.once('error', reject);
      child.once('close', resolve);
    });
    task.child = null;
    if (task.cancelled) return { cancelled: true };
    if (exitCode !== 0 || workerError) throw workerError || new Error(`Không chạy được bộ nhận dạng lời thoại. ${stderr.trim()}`);
    const tracks = segmentSpeechTokens(finalResult?.tokens, durationMs);
    const report = {
      schemaVersion: 1,
      stage: 'speechRecognition',
      engine: 'SenseVoice · xử lý lời thoại cục bộ',
      videoName: path.basename(videoPath),
      durationMs,
      sampledFrames: 0,
      detections: [],
      language: finalResult.language || 'auto',
      emotion: finalResult.emotion || '',
      event: finalResult.event || '',
      tracks,
    };
    const reportDirectory = path.join(app.getPath('userData'), 'reports');
    await fsp.mkdir(reportDirectory, { recursive: true });
    const reportPath = path.join(reportDirectory, `speech_${Date.now()}.json`);
    await fsp.writeFile(reportPath, JSON.stringify(report, null, 2), 'utf8');
    progress(100, tracks.length ? `Đã nhận dạng ${tracks.length} câu lời thoại.` : 'Không tìm thấy lời thoại rõ trong video.');
    return { report, reportPath };
  } catch (error) {
    if (task.cancelled || error.message === 'SPEECH_RECOGNITION_CANCELLED') return { cancelled: true };
    throw error;
  } finally {
    task.child = null;
    activeTasks.delete(id);
    if (audioDirectory) await fsp.rm(audioDirectory, { recursive: true, force: true }).catch(() => {});
  }
}

async function runTextRemovalPreviewTask(event, { id, imageDataUrl, boxes }) {
  if (typeof imageDataUrl !== 'string' || !imageDataUrl.startsWith('data:image/png;base64,') || imageDataUrl.length > 16 * 1024 * 1024) {
    throw new TypeError('Khung hình xem trước không hợp lệ hoặc quá lớn.');
  }
  if (!Array.isArray(boxes) || boxes.length === 0 || boxes.length > 100 || boxes.some(box =>
    !box || !['left', 'top', 'right', 'bottom'].every(key => Number.isFinite(box[key])))) {
    throw new TypeError('Vùng OCR cần phục hồi không hợp lệ.');
  }
  const task = { cancelled: false, child: null, downloadController: null, webContents: event.sender };
  activeTasks.set(id, task);
  const progress = (percent, message) => {
    if (!event.sender.isDestroyed()) event.sender.send('task:progress', { id, percent, message });
  };
  try {
    progress(1, 'Đang kiểm tra mô hình LaMa…');
    const modelDir = path.join(app.getPath('userData'), 'models', 'lama');
    await ensureTextRemovalModel(modelDir, task, progress);
    if (task.cancelled) return { cancelled: true };
    const packagedWorker = path.join(process.resourcesPath, 'translator', 'dichvideo-translate-worker.exe');
    const developerWorker = path.join(__dirname, 'worker-dist', 'dichvideo-translate-worker.exe');
    const bundledWorker = app.isPackaged ? packagedWorker : (fs.existsSync(developerWorker) ? developerWorker : null);
    const python = process.env.DICHVIDEO_PYTHON || 'python';
    const workerScript = path.join(__dirname, 'python', 'translate_worker.py');
    const child = spawn(bundledWorker || python, bundledWorker ? [] : [workerScript], {
      windowsHide: true,
      env: { ...process.env, PYTHONUTF8: '1', PYTHONIOENCODING: 'utf-8' },
      stdio: ['pipe', 'pipe', 'pipe'],
    });
    task.child = child;
    progress(30, 'Đang tạo mặt nạ nét chữ và phục hồi khung hình…');
    child.stdin.on('error', () => {});
    child.stdin.end(JSON.stringify({ stage: 'textRemovalPreview', modelDir, imageDataUrl, boxes }) + '\n');
    let stderr = '';
    child.stderr.setEncoding('utf8').on('data', chunk => { stderr = `${stderr}${chunk}`.slice(-8000); });
    let finalResult;
    let workerError;
    const lines = readline.createInterface({ input: child.stdout });
    lines.on('line', line => {
      try {
        const message = JSON.parse(line);
        if (message.type === 'progress') progress(30 + Math.floor(message.percent * 0.65), message.message || 'Đang phục hồi khung hình…');
        else if (message.type === 'result') finalResult = message;
        else if (message.type === 'error') workerError = new Error(message.message);
      } catch {
        workerError = new Error('Bộ phục hồi LaMa trả dữ liệu không hợp lệ.');
      }
    });
    const exitCode = await new Promise((resolve, reject) => {
      child.once('error', reject);
      child.once('close', resolve);
    });
    task.child = null;
    if (task.cancelled) return { cancelled: true };
    if (exitCode !== 0 || workerError) throw workerError || new Error(`Không chạy được bộ phục hồi LaMa. ${stderr.trim()}`);
    if (typeof finalResult?.previewPngBase64 !== 'string' || finalResult.changedPixels < 1 || finalResult.maskedPixels < 1) {
      throw new Error('LaMa không trả về ảnh xem trước đã phục hồi hợp lệ.');
    }
    progress(100, 'Đã phục hồi thử khung hình; chỉ các nét trong mặt nạ được thay đổi.');
    return finalResult;
  } catch (error) {
    if (task.cancelled || error.message === 'TEXT_REMOVAL_CANCELLED') return { cancelled: true };
    throw error;
  } finally {
    task.child = null;
    activeTasks.delete(id);
  }
}

async function extractSpeechAudio({ videoPath, audioPath, durationMs, task, onProgress }) {
  return new Promise((resolve, reject) => {
    const child = spawn(ffmpegPath, [
      '-hide_banner', '-loglevel', 'error', '-y', '-i', videoPath,
      '-map', '0:a:0', '-vn', '-ac', '1', '-ar', '16000', '-c:a', 'pcm_s16le',
      '-progress', 'pipe:1', '-nostats', audioPath,
    ], { windowsHide: true });
    task.child = child;
    let stdout = '';
    let stderr = '';
    let settled = false;
    const finish = (error, value) => {
      if (settled) return;
      settled = true;
      task.child = null;
      if (error) reject(error); else resolve(value);
    };
    child.stdout.on('data', chunk => {
      stdout += chunk.toString('utf8');
      let boundary;
      while ((boundary = stdout.indexOf('\n')) >= 0) {
        const line = stdout.slice(0, boundary).replace(/\r$/u, '');
        stdout = stdout.slice(boundary + 1);
        const match = /^out_time_us=(\d+)$/u.exec(line.trim());
        if (match) {
          const percent = Math.max(56, Math.min(65, 56 + Math.floor(Number(match[1]) / 1000 / durationMs * 9)));
          onProgress(percent, `Đang trích xuất âm thanh ${percent - 56 > 0 ? `${Math.floor((percent - 56) / 9 * 100)}%` : ''}…`);
        }
      }
    });
    child.stderr.setEncoding('utf8').on('data', chunk => { stderr = `${stderr}${chunk}`.slice(-5000); });
    child.once('error', error => finish(error));
    child.once('close', async code => {
      if (task.cancelled) return finish(null, { cancelled: true });
      if (code !== 0) return finish(new Error(stderr.trim() || `Không đọc được âm thanh video (FFmpeg ${code}).`));
      try {
        const stat = await fsp.stat(audioPath);
        if (stat.size < 48) return finish(new Error('Video không có âm thanh lời thoại để nhận dạng.'));
        onProgress(65, 'Đã tách âm thanh về mono 16 kHz.');
        finish(null, { cancelled: false });
      } catch (error) {
        finish(new Error('Không tạo được dữ liệu âm thanh để nhận dạng.'));
      }
    });
    if (task.cancelled) child.kill();
  });
}

async function runTranslationTask(event, { id, texts }) {
  if (!Array.isArray(texts) || texts.length === 0 || texts.length > 1000 || texts.some(text => typeof text !== 'string' || text.length > 4096)) {
    throw new TypeError('Danh sách câu dịch không hợp lệ.');
  }
  const task = { cancelled: false, child: null, downloadController: null, webContents: event.sender };
  activeTasks.set(id, task);
  const progress = (percent, message) => {
    if (!event.sender.isDestroyed()) event.sender.send('task:progress', { id, percent, message });
  };
  try {
    progress(3, 'Đang kiểm tra mô hình dịch cục bộ…');
    const modelDir = path.join(app.getPath('userData'), 'models', 'opus-mt-zh-vi');
    await ensureTranslationModel(modelDir, task, progress);
    if (task.cancelled) return { cancelled: true };

    const packagedWorker = path.join(process.resourcesPath, 'translator', 'dichvideo-translate-worker.exe');
    const developerWorker = path.join(__dirname, 'worker-dist', 'dichvideo-translate-worker.exe');
    const bundledWorker = app.isPackaged ? packagedWorker : (fs.existsSync(developerWorker) ? developerWorker : null);
    const python = process.env.DICHVIDEO_PYTHON || 'python';
    const workerScript = path.join(__dirname, 'python', 'translate_worker.py');
    const child = spawn(bundledWorker || python, bundledWorker ? [] : [workerScript], {
      windowsHide: true,
      env: { ...process.env, PYTHONUTF8: '1', PYTHONIOENCODING: 'utf-8' },
      stdio: ['pipe', 'pipe', 'pipe'],
    });
    task.child = child;
    progress(67, 'Đang dịch cục bộ trên máy…');
    child.stdin.end(JSON.stringify({ modelDir, texts }) + '\n');
    let stderr = '';
    child.stderr.setEncoding('utf8').on('data', chunk => { stderr = `${stderr}${chunk}`.slice(-8000); });
    let finalResult;
    let workerError;
    const lines = readline.createInterface({ input: child.stdout });
    lines.on('line', line => {
      try {
        const message = JSON.parse(line);
        if (message.type === 'progress') {
          const percent = 67 + Math.floor((message.completed / Math.max(1, message.total)) * 32);
          progress(percent, `Đang dịch câu ${message.completed}/${message.total}…`);
        } else if (message.type === 'result') finalResult = message;
        else if (message.type === 'error') workerError = new Error(message.message);
      } catch {
        workerError = new Error('Bộ dịch trả dữ liệu không hợp lệ.');
      }
    });
    const exitCode = await new Promise((resolve, reject) => {
      child.once('error', reject);
      child.once('close', resolve);
    });
    task.child = null;
    if (task.cancelled) return { cancelled: true };
    if (exitCode !== 0 || workerError) throw workerError || new Error(`Không chạy được bộ dịch cục bộ. ${stderr.trim()}`);
    if (!Array.isArray(finalResult?.translations) || finalResult.translations.length !== texts.length) {
      throw new Error('Bộ dịch không trả đủ kết quả.');
    }
    progress(100, 'Đã dịch xong các dòng chữ Trung.');
    return { translations: finalResult.translations };
  } catch (error) {
    if (task.cancelled || error.message === 'TRANSLATION_CANCELLED') return { cancelled: true };
    throw error;
  } finally {
    activeTasks.delete(id);
  }
}
ipcMain.handle('task:cancel', async (_event, id) => {
  const task = activeTasks.get(id);
  if (!task) return false;
  task.cancelled = true;
  if (task.downloadController) task.downloadController.abort();
  if (task.worker) await task.worker.terminate().catch(() => {});
  if (task.child && !task.child.killed) task.child.kill();
  return true;
});
ipcMain.handle('subtitle:save', async (_event, { cues, suggestedName }) => {
  const output = formatSrt(cues);
  const result = await dialog.showSaveDialog({
    defaultPath: suggestedName || 'DICHVIDEO.srt',
    filters: [{ name: 'SubRip Subtitle', extensions: ['srt'] }],
  });
  if (result.canceled || !result.filePath) return { canceled: true };
  await fs.writeFile(result.filePath, output, 'utf8');
  return { filePath: result.filePath };
});
app.whenReady().then(() => {
  protocol.handle('dichvideo', async request => {
    const token = new URL(request.url).pathname.slice(1);
    const filePath = selectedVideos.get(token);
    if (!filePath || request.method !== 'GET') return new Response('Not found', { status: 404 });
    const stat = await fsp.stat(filePath);
    const range = request.headers.get('range');
    let status = 200;
    let start = 0;
    let end = stat.size - 1;
    if (range) {
      const match = /^bytes=(\d*)-(\d*)$/u.exec(range);
      if (!match) return new Response(null, { status: 416, headers: { 'Content-Range': `bytes */${stat.size}` } });
      if (match[1]) start = Number(match[1]);
      if (match[2]) end = Math.min(end, Number(match[2]));
      if (!match[1] && match[2]) start = Math.max(0, stat.size - Number(match[2]));
      if (start >= stat.size || end < start) return new Response(null, { status: 416, headers: { 'Content-Range': `bytes */${stat.size}` } });
      status = 206;
    }
    const mime = ({ '.mp4': 'video/mp4', '.m4v': 'video/mp4', '.mov': 'video/quicktime', '.webm': 'video/webm', '.mkv': 'video/x-matroska', '.avi': 'video/x-msvideo' })[path.extname(filePath).toLowerCase()] || 'application/octet-stream';
    const headers = new Headers({
      'Accept-Ranges': 'bytes',
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Expose-Headers': 'Accept-Ranges, Content-Range, Content-Length',
      'Content-Length': String(end - start + 1),
      'Content-Type': mime,
      'Cross-Origin-Resource-Policy': 'cross-origin',
    });
    if (status === 206) headers.set('Content-Range', `bytes ${start}-${end}/${stat.size}`);
    const stream = fs.createReadStream(filePath, { start, end });
    return new Response(Readable.toWeb(stream), { status, headers });
  });
  const win = createWindow();
  if (smokeVideoPath) {
    win.webContents.once('did-finish-load', () => runPackagedSmokeTest(win, smokeVideoPath));
  }
  app.on('activate', () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
});
app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });

async function runPackagedSmokeTest(win, filePath) {
  const resultFile = process.env.DICHVIDEO_SMOKE_RESULT_FILE || path.join(app.getPath('userData'), 'smoke-test-result.json');
  try {
    const resolvedPath = path.resolve(filePath);
    await fsp.access(resolvedPath, fs.constants.R_OK);
    const token = randomUUID();
    selectedVideos.set(token, resolvedPath);
    const video = await win.webContents.executeJavaScript(`(() => {
      const element = document.getElementById('video');
      element.crossOrigin = 'anonymous';
      element.src = 'dichvideo://video/${token}';
      return new Promise((resolve, reject) => {
        element.addEventListener('loadedmetadata', () => resolve({ durationMs: Math.round(element.duration * 1000) }), { once: true });
        element.addEventListener('error', () => reject(new Error('Video fixture không giải mã được.')), { once: true });
      });
    })()`);
    const scan = await win.webContents.executeJavaScript(`window.dichvideo.runTask(${JSON.stringify({ id: 'packaged-smoke-ocr', stage: 'ocr', token, durationMs: video.durationMs })})`);
    if (scan.cancelled || !scan.report?.tracks?.length) throw new Error('OCR không trả về track nào từ video fixture.');
    let smokeTranslation;
    if (process.env.DICHVIDEO_SMOKE_TRANSLATION === '1') {
      const sourceModel = process.env.DICHVIDEO_SMOKE_TRANSLATION_MODEL_DIR;
      if (sourceModel) {
        const targetModel = path.join(app.getPath('userData'), 'models', 'opus-mt-zh-vi');
        await fsp.mkdir(targetModel, { recursive: true });
        for (const name of ['config.json', 'model.bin', 'shared_vocabulary.json', 'source.spm', 'target.spm']) {
          await fsp.copyFile(path.join(sourceModel, name), path.join(targetModel, name));
        }
      }
      smokeTranslation = await win.webContents.executeJavaScript(`window.dichvideo.runTask(${JSON.stringify({
        id: 'packaged-smoke-translation', stage: 'translation', texts: [scan.report.tracks[0].text],
      })})`);
      if (smokeTranslation.cancelled || !smokeTranslation.translations?.[0]) throw new Error('Dịch tự động không trả kết quả.');
      scan.report.tracks[0].translatedText = smokeTranslation.translations[0];
    } else {
      scan.report.tracks[0].translatedText = 'Xin chào thế giới';
    }
    let smokeSpeech;
    const speechFixture = process.env.DICHVIDEO_SMOKE_ASR_WAV;
    if (speechFixture) {
      const speechPath = path.resolve(speechFixture);
      const speechToken = randomUUID();
      selectedVideos.set(speechToken, speechPath);
      const speechDurationMs = Number(process.env.DICHVIDEO_SMOKE_ASR_DURATION_MS || 5592);
      smokeSpeech = await win.webContents.executeJavaScript(`window.dichvideo.runTask(${JSON.stringify({
        id: 'packaged-smoke-speech', stage: 'speechRecognition', token: speechToken, durationMs: speechDurationMs,
      })})`);
      if (smokeSpeech.cancelled || !smokeSpeech.report?.tracks?.length) throw new Error('ASR không trả về câu thoại nào từ audio fixture.');
    }
    let smokeTextRemoval;
    if (process.env.DICHVIDEO_SMOKE_LAMA === '1') {
      const firstDetection = scan.report.detections[0];
      if (!firstDetection) throw new Error('OCR không có vùng chữ cho kiểm thử LaMa.');
      const sampleBoxes = scan.report.detections.filter(item => item.timeMs === firstDetection.timeMs)
        .map(({ left, top, right, bottom }) => ({ left, top, right, bottom }));
      const playbackState = await win.webContents.executeJavaScript('window.__dichvideoBeginScan()');
      try {
        const imageDataUrl = await win.webContents.executeJavaScript(`window.__dichvideoCaptureFrame(${firstDetection.timeMs})`);
        smokeTextRemoval = await win.webContents.executeJavaScript(`window.dichvideo.runTask(${JSON.stringify({
          id: 'packaged-smoke-lama', stage: 'textRemovalPreview', imageDataUrl, boxes: sampleBoxes,
        })})`);
      } finally {
        await win.webContents.executeJavaScript(`window.__dichvideoEndScan(${JSON.stringify(playbackState)})`).catch(() => {});
      }
      if (smokeTextRemoval.cancelled || smokeTextRemoval.changedPixels < 1) throw new Error('LaMa không phục hồi được vùng chữ trong fixture.');
    }
    const exportResult = await win.webContents.executeJavaScript(`window.dichvideo.runTask(${JSON.stringify({
      id: 'packaged-smoke-export', stage: 'mp4Export', token, durationMs: video.durationMs,
      cues: [{ startMs: scan.report.tracks[0].firstSeenMs, endMs: scan.report.tracks[0].endMs, text: scan.report.tracks[0].translatedText }],
    })})`);
    if (exportResult.cancelled || !exportResult.filePath || exportResult.bytes < 1024) throw new Error('Xuất MP4 kiểm thử không hoàn tất.');
    const exportToken = randomUUID();
    selectedVideos.set(exportToken, exportResult.filePath);
    const exportedVideo = await win.webContents.executeJavaScript(`(() => {
      const element = document.getElementById('video');
      element.crossOrigin = 'anonymous';
      element.src = 'dichvideo://video/${exportToken}';
      return new Promise((resolve, reject) => {
        element.addEventListener('loadedmetadata', () => resolve({ durationMs: Math.round(element.duration * 1000) }), { once: true });
        element.addEventListener('error', () => reject(new Error('MP4 đầu ra không đọc được.')), { once: true });
      });
    })()`);
    if (exportedVideo.durationMs <= 0) throw new Error('MP4 đầu ra có thời lượng không hợp lệ.');
    const report = {
      result: 'passed',
      appVersion: app.getVersion(),
      videoName: path.basename(resolvedPath),
      durationMs: video.durationMs,
      recognizedTracks: scan.report.tracks.map(track => track.text),
      ...(smokeSpeech ? { recognizedSpeechTracks: smokeSpeech.report.tracks.map(track => track.text) } : {}),
      ...(smokeTextRemoval ? { textRemovalPreview: {
        width: smokeTextRemoval.width, height: smokeTextRemoval.height,
        maskedPixels: smokeTextRemoval.maskedPixels, changedPixels: smokeTextRemoval.changedPixels,
        maskCoverage: smokeTextRemoval.maskCoverage,
      } } : {}),
      ...(smokeTranslation ? { translatedTracks: smokeTranslation.translations } : {}),
      exportedVideo: path.basename(exportResult.filePath),
      exportedBytes: exportResult.bytes,
      exportedDurationMs: exportedVideo.durationMs,
    };
    await fsp.writeFile(resultFile, JSON.stringify(report, null, 2), 'utf8');
    app.exit(0);
  } catch (error) {
    await fsp.writeFile(resultFile, JSON.stringify({ result: 'failed', error: error.stack || error.message }, null, 2), 'utf8').catch(() => {});
    console.error('DICHVIDEO_SMOKE_FAILED', error);
    app.exit(1);
  }
}
