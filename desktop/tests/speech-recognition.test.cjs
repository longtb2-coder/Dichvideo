const assert = require('node:assert/strict');
const test = require('node:test');
const { MODEL_BYTES, MODEL_REVISION, segmentSpeechTokens } = require('../src/processing/speech-recognition.cjs');

test('pins the SenseVoice model and creates timed sentence cues from tokens', () => {
  assert.equal(MODEL_REVISION, '2365baeacb507f821a0c8120fcee3d484dba7a07');
  assert.ok(MODEL_BYTES > 239_000_000 && MODEL_BYTES < 240_000_000);
  const cues = segmentSpeechTokens([
    { text: '今', timeMs: 100 },
    { text: '天', timeMs: 300 },
    { text: '好。', timeMs: 500 },
    { text: '再见', timeMs: 2000 },
  ], 5000);
  assert.deepEqual(cues.map(cue => cue.text), ['今天好。', '再见']);
  assert.equal(cues[0].firstSeenMs, 100);
  assert.equal(cues[0].endMs, 920);
  assert.equal(cues[1].firstSeenMs, 2000);
  assert.equal(cues[1].endMs, 2420);
});

test('rejects invalid ASR token containers', () => {
  assert.throws(() => segmentSpeechTokens(null, 1000), /token/u);
  assert.deepEqual(segmentSpeechTokens([{ text: '', timeMs: 1 }, { text: 'x', timeMs: NaN }], 1000), []);
});
