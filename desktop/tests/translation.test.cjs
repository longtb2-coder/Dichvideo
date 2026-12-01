const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const test = require('node:test');
const { isModelComplete, MODEL_BYTES, MODEL_REVISION } = require('../src/processing/translation.cjs');

test('pins a bounded model and rejects incomplete translation data', async () => {
  assert.equal(MODEL_REVISION, '3b89c3c2531af56d2d82ed85e9eda58a55147cb1');
  assert.ok(MODEL_BYTES > 80_000_000 && MODEL_BYTES < 85_000_000);
  const emptyDirectory = await fs.mkdtemp(path.join(os.tmpdir(), 'dichvideo-model-empty-'));
  try {
    assert.equal(await isModelComplete(emptyDirectory), false);
  } finally {
    await fs.rm(emptyDirectory, { recursive: true, force: true });
  }
});

test('validates all downloaded model files against pinned SHA-256 hashes', { skip: !process.env.DICHVIDEO_TEST_TRANSLATION_MODEL_DIR }, async () => {
  const source = process.env.DICHVIDEO_TEST_TRANSLATION_MODEL_DIR;
  const modelDirectory = await fs.mkdtemp(path.join(os.tmpdir(), 'dichvideo-model-check-'));
  const files = ['config.json', 'model.bin', 'shared_vocabulary.json', 'source.spm', 'target.spm'];
  try {
    for (const name of files) await fs.copyFile(path.join(source, name), path.join(modelDirectory, name));
    assert.equal(await isModelComplete(modelDirectory), true);
    await fs.appendFile(path.join(modelDirectory, 'source.spm'), 'tampered');
    assert.equal(await isModelComplete(modelDirectory), false);
  } finally {
    await fs.rm(modelDirectory, { recursive: true, force: true });
  }
});
