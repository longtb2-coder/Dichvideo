const video = document.getElementById('video');
const emptyState = document.getElementById('emptyState');
const seek = document.getElementById('seek');
const jobs = [];
let activeVideo = null;
let report = null;
let toastTimer;

function toast(message) {
  const el = document.getElementById('toast');
  el.textContent = message;
  el.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove('show'), 3000);
}

function formatTime(value) {
  if (!Number.isFinite(value)) return '00:00';
  const mins = Math.floor(value / 60);
  return `${String(mins).padStart(2, '0')}:${String(Math.floor(value % 60)).padStart(2, '0')}`;
}

function formatTimestamp(ms) {
  return `${formatTime(ms / 1000)}.${String(Math.floor(ms % 1000)).padStart(3, '0')}`;
}

async function openVideos() {
  const selected = await window.dichvideo.chooseVideos();
  if (!selected.length) return;
  const item = selected[0];
  activeVideo = item;
  video.crossOrigin = 'anonymous';
  video.src = `dichvideo://video/${item.token}`;
  video.hidden = false;
  emptyState.hidden = true;
  document.getElementById('videoTitle').textContent = item.name;
  document.getElementById('projectName').textContent = item.name;
  document.getElementById('settingsProject').textContent = item.name.replace(/\.[^.]+$/, '');
  document.getElementById('clipName').textContent = item.name;
  document.getElementById('timelineEmpty').hidden = true;
  document.getElementById('timelineTrack').hidden = false;
  seek.disabled = false;
  document.getElementById('playButton').disabled = false;
  report = null;
  document.getElementById('exportButton').disabled = true;
}

function statusLabel(job) {
  if (job.status === 'running') return `${job.message || 'Đang xử lý'} · ${job.progress}%`;
  if (job.status === 'blocked') return 'Backend chưa được port';
  if (job.status === 'completed') return 'Hoàn tất';
  if (job.status === 'cancelled') return 'Đã hủy';
  if (job.status === 'cancelling') return 'Đang hủy…';
  return job.message || 'Lỗi';
}

function renderJobs() {
  const list = document.getElementById('jobList');
  document.getElementById('queueCount').textContent = `${jobs.length} tác vụ`;
  if (!jobs.length) {
    list.innerHTML = '<div class="job-empty">Chưa có tác vụ nào được thêm.</div>';
    return;
  }
  list.innerHTML = jobs.map(job => {
    const action = job.status === 'running' || job.status === 'cancelling' ? 'Hủy' : '×';
    return `<div class="job"><span>◈</span><span>${escapeHtml(job.name)}</span><span class="job-status">${escapeHtml(statusLabel(job))}</span><button class="job-cancel" data-cancel="${job.id}" title="${job.status === 'running' ? 'Hủy tác vụ' : 'Xóa tác vụ'}">${action}</button></div><div class="job-progress"><i style="width:${job.progress}%"></i></div>`;
  }).join('');
  list.querySelectorAll('[data-cancel]').forEach(button => button.addEventListener('click', async () => {
    const job = jobs.find(item => item.id === button.dataset.cancel);
    if (!job) return;
    if (job.status === 'running') {
      job.status = 'cancelling';
      renderJobs();
      await window.dichvideo.cancelTask(job.id);
      return;
    }
    const index = jobs.indexOf(job);
    if (index >= 0) jobs.splice(index, 1);
    renderJobs();
  }));
}

async function addOcrJob() {
  if (!activeVideo) {
    toast('Hãy nhập video trước khi quét OCR.');
    return;
  }
  if (!Number.isFinite(video.duration) || video.duration <= 0) {
    toast('Chưa đọc được thời lượng video. Hãy chờ video tải xong rồi thử lại.');
    return;
  }
  const job = { id: crypto.randomUUID(), name: 'Quét OCR chữ Trung', status: 'running', progress: 0, message: 'Đang xếp tác vụ' };
  jobs.push(job);
  renderJobs();
  try {
    const result = await window.dichvideo.runTask({
      id: job.id,
      stage: 'ocr',
      token: activeVideo.token,
      durationMs: Math.round(video.duration * 1000),
    });
    if (result.cancelled) {
      job.status = 'cancelled';
      job.message = 'Đã hủy';
    } else {
      job.status = 'completed';
      job.progress = 100;
      job.message = 'Đã quét xong';
      report = result.report;
      showReport(report);
      toast(`Đã nhận diện ${report.tracks.length} dòng chữ Trung.`);
    }
  } catch (error) {
    job.status = 'failed';
    job.message = error?.message || 'Tác vụ gặp lỗi';
    toast(job.message);
  }
  renderJobs();
}

function showReport(value) {
  const rows = document.getElementById('reportRows');
  const tracks = value.tracks || [];
  document.getElementById('reportTitle').textContent = value.videoName || 'Chữ nhận diện';
  document.getElementById('reportSummary').textContent = value.stage === 'speechRecognition'
    ? `${tracks.length} câu lời thoại · ${value.language || 'ngôn ngữ tự nhận dạng'} · ${value.engine}`
    : `${value.sampledFrames} khung mẫu · ${tracks.length} dòng chữ · ${value.engine}`;
  document.getElementById('reportEmpty').hidden = tracks.length > 0;
  document.getElementById('reportEmpty').textContent = value.stage === 'speechRecognition'
    ? 'Không nhận dạng được câu lời thoại rõ trong âm thanh video.'
    : 'Không tìm thấy dòng chữ Trung trong các khung hình đã quét.';
  rows.innerHTML = tracks.map((track, index) => `<tr><td>${formatTimestamp(track.firstSeenMs)}–${formatTimestamp(track.endMs)}</td><td class="source-text">${escapeHtml(track.text)}</td><td><input class="translation-input" data-translation="${index}" value="${escapeAttribute(track.translatedText || '')}" placeholder="Nhập bản dịch tiếng Việt"></td><td>${track.confidence}%</td></tr>`).join('');
  document.getElementById('saveSrt').disabled = tracks.length === 0;
  document.getElementById('translateAll').disabled = tracks.length === 0;
  document.getElementById('exportButton').disabled = tracks.length === 0;
  document.getElementById('reportDialog').showModal();
}

async function addSpeechRecognitionJob() {
  if (!activeVideo) {
    toast('Hãy nhập video trước khi nhận dạng lời thoại.');
    return;
  }
  if (!Number.isFinite(video.duration) || video.duration <= 0) {
    toast('Chưa đọc được thời lượng video. Hãy chờ video tải xong rồi thử lại.');
    return;
  }
  const job = { id: crypto.randomUUID(), name: 'Nhận dạng lời thoại SenseVoice', status: 'running', progress: 0, message: 'Đang chuẩn bị mô hình' };
  jobs.push(job);
  renderJobs();
  try {
    const result = await window.dichvideo.runTask({
      id: job.id,
      stage: 'speechRecognition',
      token: activeVideo.token,
      durationMs: Math.round(video.duration * 1000),
    });
    if (result.cancelled) {
      job.status = 'cancelled';
      job.message = 'Đã hủy';
    } else {
      job.status = 'completed';
      job.progress = 100;
      job.message = 'Đã nhận dạng xong';
      report = result.report;
      showReport(report);
      toast(`Đã tách ${report.tracks.length} câu lời thoại theo mốc thời gian.`);
    }
  } catch (error) {
    job.status = 'failed';
    job.message = error?.message || 'Nhận dạng lời thoại gặp lỗi';
    toast(job.message);
  }
  renderJobs();
}

async function addTextRemovalPreviewJob() {
  if (!activeVideo || !report?.detections?.length) {
    toast('Hãy nhập video và quét OCR trước khi thử phục hồi chữ.');
    return;
  }
  const currentTimeMs = Math.round(video.currentTime * 1000);
  const nearest = report.detections.reduce((best, item) =>
    Math.abs(item.timeMs - currentTimeMs) < Math.abs(best.timeMs - currentTimeMs) ? item : best
  );
  const sampleDetections = report.detections.filter(item => item.timeMs === nearest.timeMs);
  const boxes = sampleDetections.map(({ left, top, right, bottom }) => ({ left, top, right, bottom }));
  const job = { id: crypto.randomUUID(), name: 'Xem trước phục hồi LaMa', status: 'running', progress: 0, message: 'Đang chuẩn bị khung hình' };
  jobs.push(job);
  renderJobs();
  const playbackState = await window.__dichvideoBeginScan();
  try {
    const imageDataUrl = await window.__dichvideoCaptureFrame(nearest.timeMs);
    const result = await window.dichvideo.runTask({
      id: job.id,
      stage: 'textRemovalPreview',
      imageDataUrl,
      boxes,
    });
    if (result.cancelled) {
      job.status = 'cancelled';
      job.message = 'Đã hủy';
    } else {
      job.status = 'completed';
      job.progress = 100;
      job.message = 'Đã phục hồi thử khung hình';
      document.getElementById('removalOriginal').src = imageDataUrl;
      document.getElementById('removalRepaired').src = `data:image/png;base64,${result.previewPngBase64}`;
      document.getElementById('removalMetrics').textContent = `${result.width}×${result.height} · mặt nạ ${((result.maskCoverage || 0) * 100).toFixed(2)}% · ${result.changedPixels.toLocaleString('vi-VN')} pixel được phục hồi`;
      document.getElementById('removalPreviewDialog').showModal();
      toast('Đã tạo xem trước LaMa cho một khung hình.');
    }
  } catch (error) {
    job.status = 'failed';
    job.message = error?.message || 'Phục hồi thử gặp lỗi';
    toast(job.message);
  } finally {
    await window.__dichvideoEndScan(playbackState).catch(() => {});
    renderJobs();
  }
}

async function addTranslationJob() {
  if (!report?.tracks?.length) return;
  const inputs = [...document.querySelectorAll('[data-translation]')];
  const pending = report.tracks.map((track, index) => ({ track, index }))
    .filter(({ index }) => !inputs[index]?.value.trim());
  if (!pending.length) {
    toast('Các dòng chữ đã có bản dịch. Bạn có thể sửa trực tiếp nếu cần.');
    return;
  }
  const button = document.getElementById('translateAll');
  button.disabled = true;
  const job = { id: crypto.randomUUID(), name: 'Dịch Trung → Việt cục bộ', status: 'running', progress: 0, message: 'Đang chuẩn bị mô hình' };
  jobs.push(job);
  renderJobs();
  try {
    const result = await window.dichvideo.runTask({ id: job.id, stage: 'translation', texts: pending.map(({ track }) => track.text) });
    if (result.cancelled) {
      job.status = 'cancelled';
      job.message = 'Đã hủy';
    } else {
      result.translations.forEach((translatedText, position) => {
        const { track, index } = pending[position];
        track.translatedText = translatedText;
        if (inputs[index]) inputs[index].value = translatedText;
      });
      job.status = 'completed';
      job.progress = 100;
      job.message = 'Đã dịch xong';
      toast(`Đã dịch ${result.translations.length} dòng chữ sang tiếng Việt.`);
    }
  } catch (error) {
    job.status = 'failed';
    job.message = error?.message || 'Dịch tự động gặp lỗi';
    toast(job.message);
  } finally {
    button.disabled = false;
    renderJobs();
  }
}

function collectTranslatedCues() {
  return (report?.tracks || []).map((track, index) => ({
    startMs: track.firstSeenMs,
    endMs: track.endMs,
    text: document.querySelector(`[data-translation="${index}"]`)?.value || '',
  }));
}

async function addMp4ExportJob() {
  if (!activeVideo || !report?.tracks?.length) {
    toast('Hãy quét OCR và nhập bản dịch trước khi xuất video.');
    return;
  }
  const cues = collectTranslatedCues();
  if (cues.every(cue => !cue.text.trim())) {
    toast('Hãy nhập ít nhất một câu dịch tiếng Việt trước khi xuất video.');
    document.getElementById('reportDialog').showModal();
    return;
  }
  const job = { id: crypto.randomUUID(), name: 'Xuất MP4 phụ đề Việt', status: 'running', progress: 0, message: 'Đang chuẩn bị' };
  jobs.push(job);
  renderJobs();
  try {
    const result = await window.dichvideo.runTask({
      id: job.id,
      stage: 'mp4Export',
      token: activeVideo.token,
      durationMs: Math.round(video.duration * 1000),
      cues,
    });
    if (result.cancelled) {
      job.status = 'cancelled';
      job.message = 'Đã hủy';
    } else {
      job.status = 'completed';
      job.progress = 100;
      job.message = 'Đã xuất MP4';
      toast(`Đã lưu video phụ đề: ${result.filePath}`);
    }
  } catch (error) {
    job.status = 'failed';
    job.message = error?.message || 'Xuất video gặp lỗi';
    toast(job.message);
  }
  renderJobs();
}

function escapeHtml(value) {
  const div = document.createElement('div');
  div.textContent = String(value);
  return div.innerHTML;
}

function escapeAttribute(value) {
  return escapeHtml(value).replace(/"/gu, '&quot;');
}

document.getElementById('openButton').addEventListener('click', openVideos);
document.getElementById('emptyOpenButton').addEventListener('click', openVideos);
document.getElementById('addTimelineVideo').addEventListener('click', openVideos);
document.getElementById('playButton').addEventListener('click', () => video.paused ? video.play() : video.pause());
video.addEventListener('play', () => { document.getElementById('playButton').textContent = 'Ⅱ'; });
video.addEventListener('pause', () => { document.getElementById('playButton').textContent = '▶'; });
video.addEventListener('loadedmetadata', () => {
  document.getElementById('timeLabel').innerHTML = `00:00 <em>/ ${formatTime(video.duration)}</em>`;
});
video.addEventListener('timeupdate', () => {
  seek.value = video.duration ? String(video.currentTime / video.duration * 1000) : '0';
  document.getElementById('timeLabel').innerHTML = `${formatTime(video.currentTime)} <em>/ ${formatTime(video.duration)}</em>`;
});
video.addEventListener('error', () => toast('Không phát được video này. Thử MP4 H.264 hoặc WebM có codec Chromium hỗ trợ.'));
seek.addEventListener('input', () => { if (video.duration) video.currentTime = Number(seek.value) / 1000 * video.duration; });
document.getElementById('fullscreenButton').addEventListener('click', () => video.requestFullscreen?.());
document.querySelector('[data-tool="ocr"]').addEventListener('click', addOcrJob);
document.querySelectorAll('.tool.unavailable').forEach(button => button.addEventListener('click', () => {
  const name = button.querySelector('b').textContent;
  const job = { id: crypto.randomUUID(), name, status: 'blocked', progress: 0 };
  jobs.push(job);
  renderJobs();
  toast(`${name}: backend Windows chưa được port.`);
}));
document.getElementById('detailsButton').addEventListener('click', () => toast('Đã có OCR, nhận dạng lời thoại, dịch Trung→Việt, xem trước LaMa và xuất SRT/MP4 phụ đề. Xóa chữ toàn video, VieNeu TTS và phối giọng chưa có.'));
document.getElementById('exportButton').addEventListener('click', addMp4ExportJob);
document.getElementById('translateAll').addEventListener('click', addTranslationJob);
document.querySelector('[data-tool="voice"]').addEventListener('click', addSpeechRecognitionJob);
document.querySelector('[data-tool="remove"]').addEventListener('click', addTextRemovalPreviewJob);
document.getElementById('closeReport').addEventListener('click', () => document.getElementById('reportDialog').close());
document.getElementById('closeRemovalPreview').addEventListener('click', () => document.getElementById('removalPreviewDialog').close());
document.getElementById('saveSrt').addEventListener('click', async () => {
  if (!report) return;
  const cues = collectTranslatedCues();
  if (cues.every(cue => !cue.text.trim())) {
    toast('Hãy nhập ít nhất một câu dịch tiếng Việt trước khi xuất SRT.');
    return;
  }
  try {
    const result = await window.dichvideo.saveSubtitles({ cues, suggestedName: `${(report.videoName || 'DICHVIDEO').replace(/\.[^.]+$/, '')}.srt` });
    if (!result.canceled) toast(`Đã lưu phụ đề: ${result.filePath}`);
  } catch (error) { toast(error?.message || 'Không lưu được tệp SRT.'); }
});
window.dichvideo.onTaskProgress(({ id, percent, message }) => {
  const job = jobs.find(item => item.id === id);
  if (!job) return;
  job.progress = Math.max(0, Math.min(100, percent));
  job.message = message;
  renderJobs();
});

window.__dichvideoBeginScan = () => {
  const state = { time: video.currentTime, wasPlaying: !video.paused };
  video.pause();
  return state;
};

window.__dichvideoCaptureFrame = async timeMs => {
  const target = Math.max(0, Math.min(video.duration - 0.001, timeMs / 1000));
  if (Math.abs(video.currentTime - target) > 0.002) {
    await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => { cleanup(); reject(new Error('Video seek quá thời gian.')); }, 10000);
      const cleanup = () => { clearTimeout(timeout); video.removeEventListener('seeked', onSeeked); video.removeEventListener('error', onError); };
      const onSeeked = () => { cleanup(); resolve(); };
      const onError = () => { cleanup(); reject(new Error('Không đọc được khung hình video.')); };
      video.addEventListener('seeked', onSeeked, { once: true });
      video.addEventListener('error', onError, { once: true });
      video.currentTime = target;
    });
  }
  if (video.readyState < HTMLMediaElement.HAVE_CURRENT_DATA) {
    await new Promise((resolve, reject) => {
      video.addEventListener('loadeddata', resolve, { once: true });
      video.addEventListener('error', () => reject(new Error('Không giải mã được video.')), { once: true });
    });
  }
  const canvas = document.createElement('canvas');
  canvas.width = video.videoWidth;
  canvas.height = video.videoHeight;
  if (!canvas.width || !canvas.height) throw new Error('Video chưa có kích thước khung hình.');
  canvas.getContext('2d', { alpha: false }).drawImage(video, 0, 0, canvas.width, canvas.height);
  return canvas.toDataURL('image/png');
};

window.__dichvideoEndScan = async state => {
  if (!state || !Number.isFinite(state.time)) return;
  if (Math.abs(video.currentTime - state.time) > 0.02) {
    await new Promise(resolve => {
      const timeout = setTimeout(resolve, 5000);
      video.addEventListener('seeked', () => { clearTimeout(timeout); resolve(); }, { once: true });
      video.currentTime = state.time;
    });
  }
  if (state.wasPlaying) await video.play().catch(() => {});
};
