function formatTimestamp(value) {
  if (!Number.isFinite(value) || value < 0) throw new TypeError('Mốc thời gian phụ đề không hợp lệ.');
  const ms = Math.floor(value);
  const hours = String(Math.floor(ms / 3600000)).padStart(2, '0');
  const minutes = String(Math.floor((ms % 3600000) / 60000)).padStart(2, '0');
  const seconds = String(Math.floor((ms % 60000) / 1000)).padStart(2, '0');
  const millis = String(ms % 1000).padStart(3, '0');
  return `${hours}:${minutes}:${seconds},${millis}`;
}

function formatSrt(cues) {
  if (!Array.isArray(cues)) throw new TypeError('Danh sách phụ đề không hợp lệ.');
  const valid = cues.filter(cue => typeof cue?.text === 'string' && cue.text.trim());
  if (valid.length === 0) throw new Error('Chưa có nội dung tiếng Việt để xuất phụ đề.');
  return `\uFEFF${valid.map((cue, index) => {
    if (!Number.isFinite(cue.startMs) || !Number.isFinite(cue.endMs) || cue.endMs <= cue.startMs) {
      throw new TypeError(`Khoảng thời gian phụ đề ${index + 1} không hợp lệ.`);
    }
    return `${index + 1}\n${formatTimestamp(cue.startMs)} --> ${formatTimestamp(cue.endMs)}\n${cue.text.trim()}`;
  }).join('\n\n')}\n`;
}

module.exports = { formatSrt, formatTimestamp };
