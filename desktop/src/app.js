const video = document.getElementById('video');
const emptyState = document.getElementById('emptyState');
const seek = document.getElementById('seek');
const jobs = [];
let activeUrl = null;
let toastTimer;

function toast(message) {
  const el = document.getElementById('toast'); el.textContent = message; el.classList.add('show');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => el.classList.remove('show'), 2600);
}
function formatTime(value) { if (!Number.isFinite(value)) return '00:00'; const mins = Math.floor(value / 60); return `${String(mins).padStart(2, '0')}:${String(Math.floor(value % 60)).padStart(2, '0')}`; }
async function openVideos() {
  const selected = await window.dichvideo.chooseVideos();
  if (!selected.length) return;
  const item = selected[0];
  if (activeUrl) URL.revokeObjectURL(activeUrl);
  activeUrl = `dichvideo://video/${item.token}`; video.src = activeUrl; video.hidden = false; emptyState.hidden = true;
  document.getElementById('videoTitle').textContent = item.name; document.getElementById('projectName').textContent = item.name;
  document.getElementById('settingsProject').textContent = item.name.replace(/\.[^.]+$/, '');
  document.getElementById('clipName').textContent = item.name; document.getElementById('timelineEmpty').hidden = true; document.getElementById('timelineTrack').hidden = false;
  seek.disabled = false; document.getElementById('playButton').disabled = false;
  document.getElementById('exportButton').disabled = true;
}
function addJob(name) {
  const job = { id: crypto.randomUUID(), name, status: 'blocked', progress: 0 }; jobs.push(job); renderJobs();
  toast(`${name}: backend Windows chưa được port.`);
}
function renderJobs() {
  const list = document.getElementById('jobList'); document.getElementById('queueCount').textContent = `${jobs.length} tác vụ`;
  if (!jobs.length) { list.innerHTML = '<div class="job-empty">Chưa có tác vụ nào được thêm.</div>'; return; }
  list.innerHTML = jobs.map(job => `<div class="job"><span>◈</span><span>${escapeHtml(job.name)}</span><span class="job-status">Backend chưa có · ${job.progress}%</span><button class="job-cancel" data-cancel="${job.id}" title="Hủy tác vụ">Hủy</button></div><div class="job-progress"><i style="width:${job.progress}%"></i></div>`).join('');
  list.querySelectorAll('[data-cancel]').forEach(button => button.addEventListener('click', () => { const index = jobs.findIndex(job => job.id === button.dataset.cancel); if (index >= 0) jobs.splice(index, 1); renderJobs(); }));
}
function escapeHtml(text) { const div = document.createElement('div'); div.textContent = text; return div.innerHTML; }
document.getElementById('openButton').addEventListener('click', openVideos);
document.getElementById('emptyOpenButton').addEventListener('click', openVideos);
document.getElementById('addTimelineVideo').addEventListener('click', openVideos);
document.getElementById('playButton').addEventListener('click', () => video.paused ? video.play() : video.pause());
video.addEventListener('play', () => { document.getElementById('playButton').textContent = 'Ⅱ'; });
video.addEventListener('pause', () => { document.getElementById('playButton').textContent = '▶'; });
video.addEventListener('timeupdate', () => { seek.value = video.duration ? String(video.currentTime / video.duration * 1000) : '0'; document.getElementById('timeLabel').innerHTML = `${formatTime(video.currentTime)} <em>/ ${formatTime(video.duration)}</em>`; });
seek.addEventListener('input', () => { if (video.duration) video.currentTime = Number(seek.value) / 1000 * video.duration; });
document.getElementById('fullscreenButton').addEventListener('click', () => video.requestFullscreen?.());
document.querySelectorAll('.tool.unavailable').forEach(button => button.addEventListener('click', () => addJob(button.querySelector('b').textContent)));
document.getElementById('detailsButton').addEventListener('click', () => toast('OCR, dịch, LaMa, VieNeu, phối âm và MP4 chưa được port sang Windows.'));
document.getElementById('exportButton').addEventListener('click', () => addJob('Xuất MP4'));
