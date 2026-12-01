const assert = require('node:assert/strict');
const test = require('node:test');
const { buildSubtitleExportArgs, parseProgressTime } = require('../src/processing/video-export.cjs');

test('creates an MP4 export command with a burn-in subtitle filter and preserved source audio', () => {
  const args = buildSubtitleExportArgs('source.mp4', 'target.mp4', 5000);
  assert.ok(args.includes('-vf'));
  assert.match(args[args.indexOf('-vf') + 1], /subtitles=filename=subtitle\.srt/u);
  assert.deepEqual(args.slice(args.indexOf('-map'), args.indexOf('-vf')), ['-map', '0:v:0', '-map', '0:a?']);
  assert.ok(args.includes('libx264'));
  assert.ok(args.includes('aac'));
  assert.equal(parseProgressTime('out_time_us=1250000'), 1250);
  assert.equal(parseProgressTime('progress=continue'), null);
});
