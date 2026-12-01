const assert = require('node:assert/strict');
const test = require('node:test');
const { formatSrt } = require('../src/processing/subtitles.cjs');

test('exports translated Vietnamese cues as UTF-8 SRT with millisecond timing', () => {
  const actual = formatSrt([
    { startMs: 350, endMs: 1250, text: 'Xin chào mọi người' },
    { startMs: 1250, endMs: 2400, text: 'Tạm biệt' },
  ]);
  assert.equal(actual, '\uFEFF1\n00:00:00,350 --> 00:00:01,250\nXin chào mọi người\n\n2\n00:00:01,250 --> 00:00:02,400\nTạm biệt\n');
});

test('ignores empty translated rows and rejects invalid cue intervals', () => {
  assert.match(formatSrt([{ startMs: 0, endMs: 1, text: '' }, { startMs: 1, endMs: 2, text: 'Có' }]).replace(/^\uFEFF/u, ''), /^1\n/u);
  assert.throws(() => formatSrt([{ startMs: 2, endMs: 1, text: 'Sai thời gian' }]), /không hợp lệ/u);
  assert.throws(() => formatSrt([]), /Chưa có nội dung/u);
});
