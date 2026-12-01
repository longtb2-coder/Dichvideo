const fs = require('node:fs/promises');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { randomUUID } = require('node:crypto');
const { formatSrt } = require('./subtitles.cjs');

function parseProgressTime(line) {
  const match = /^out_time_us=(\d+)$/u.exec(line.trim());
  return match ? Number(match[1]) / 1000 : null;
}

function buildSubtitleExportArgs(inputPath, outputPath, durationMs, style = {}) {
  const fontSize = Math.max(16, Math.min(64, Math.round(style.fontSize ?? 30)));
  const marginV = Math.max(8, Math.min(200, Math.round(style.marginV ?? 34)));
  const filter = `subtitles=filename=subtitle.srt:force_style='FontName=Arial,FontSize=${fontSize},Outline=2,Shadow=0,Alignment=2,MarginV=${marginV}'`;
  return [
    '-hide_banner', '-loglevel', 'error', '-y', '-i', inputPath,
    '-map', '0:v:0', '-map', '0:a?', '-vf', filter,
    '-c:v', 'libx264', '-preset', 'medium', '-crf', '20', '-pix_fmt', 'yuv420p',
    '-c:a', 'aac', '-b:a', '192k', '-movflags', '+faststart',
    '-progress', 'pipe:1', '-nostats', outputPath,
  ];
}

async function exportSubtitleBurnIn({ ffmpegPath, inputPath, outputPath, durationMs, cues, task, onProgress = () => {} }) {
  if (typeof ffmpegPath !== 'string' || !ffmpegPath) throw new TypeError('Không tìm thấy bộ xử lý FFmpeg.');
  if (!Number.isFinite(durationMs) || durationMs <= 0) throw new TypeError('Thời lượng video không hợp lệ.');
  const subtitleText = formatSrt(cues);
  const subtitleDirectory = await fs.mkdtemp(path.join(require('node:os').tmpdir(), 'dichvideo-subtitles-'));
  const partialOutput = path.join(path.dirname(outputPath), `.${path.basename(outputPath, '.mp4')}.${randomUUID()}.partial.mp4`);
  try {
    await fs.writeFile(path.join(subtitleDirectory, 'subtitle.srt'), subtitleText, 'utf8');
    if (task.cancelled) return { cancelled: true };
    const args = buildSubtitleExportArgs(inputPath, partialOutput, durationMs);
    const started = await new Promise((resolve, reject) => {
      const child = spawn(ffmpegPath, args, { cwd: subtitleDirectory, windowsHide: true });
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
          const timeMs = parseProgressTime(line);
          if (timeMs !== null) {
            const percent = Math.max(1, Math.min(99, Math.floor(timeMs / durationMs * 100)));
            onProgress(percent, `Đang xuất MP4 có phụ đề… ${percent}%`);
          }
        }
      });
      child.stderr.on('data', chunk => { stderr = (stderr + chunk.toString('utf8')).slice(-5000); });
      child.once('error', error => finish(error));
      child.once('close', code => {
        if (task.cancelled) return finish(null, { cancelled: true });
        if (code !== 0) return finish(new Error(stderr.trim() || `FFmpeg kết thúc với mã ${code}.`));
        finish(null, { cancelled: false });
      });
      if (task.cancelled) child.kill();
    });
    if (started.cancelled) return started;
    const stat = await fs.stat(partialOutput);
    if (!stat.isFile() || stat.size < 1024) throw new Error('Tệp MP4 đầu ra không hợp lệ hoặc quá nhỏ.');
    await fs.rm(outputPath, { force: true });
    await fs.rename(partialOutput, outputPath);
    onProgress(100, 'Đã xuất xong MP4 có phụ đề tiếng Việt.');
    return { cancelled: false, filePath: outputPath, bytes: stat.size };
  } catch (error) {
    if (task.cancelled) return { cancelled: true };
    throw error;
  } finally {
    task.child = null;
    await fs.rm(partialOutput, { force: true }).catch(() => {});
    await fs.rm(subtitleDirectory, { recursive: true, force: true }).catch(() => {});
  }
}

module.exports = { parseProgressTime, buildSubtitleExportArgs, exportSubtitleBurnIn };
