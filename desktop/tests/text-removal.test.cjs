const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const test = require('node:test');
const {
  isTextRemovalModelReady, MODEL_BYTES, MODEL_REVISION, MODEL_SHA256,
} = require('../src/processing/text-removal.cjs');

test('pins the Apache-2.0 LaMa ONNX revision and expected artifact size', () => {
  assert.equal(MODEL_REVISION, '5646fb0bbd8887fac005e0bd3be7047f2211f74b');
  assert.equal(MODEL_SHA256, '3000bc2ada170e1a4dc5b1926c9a7cefc3bf66892069cbf7e2a2736cb3ccf84a');
  assert.ok(MODEL_BYTES > 100_000_000 && MODEL_BYTES < 105_000_000);
});

test('validates the downloaded LaMa model against the pinned SHA-256', {
  skip: !process.env.DICHVIDEO_TEST_LAMA_MODEL_DIR,
}, async () => {
  const modelDirectory = await fs.mkdtemp(path.join(os.tmpdir(), 'dichvideo-lama-model-'));
  try {
    await fs.copyFile(
      path.join(process.env.DICHVIDEO_TEST_LAMA_MODEL_DIR, 'lama_fp16w.onnx'),
      path.join(modelDirectory, 'lama_fp16w.onnx'),
    );
    assert.equal(await isTextRemovalModelReady(modelDirectory), true);
    await fs.appendFile(path.join(modelDirectory, 'lama_fp16w.onnx'), 'tampered');
    assert.equal(await isTextRemovalModelReady(modelDirectory), false);
  } finally {
    await fs.rm(modelDirectory, { recursive: true, force: true });
  }
});
