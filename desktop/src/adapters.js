// Windows processing adapters implement this contract as they are ported.
// A run receives an AbortSignal and reports real (backend supplied) progress.
export const pipelineStages = Object.freeze([
  'ocr', 'translation', 'textRemoval', 'speechRecognition', 'vietnameseTts', 'subtitles', 'audioMix', 'mp4Export'
]);

export class ProcessingAdapterRegistry {
  #adapters = new Map();

  register(stage, adapter) {
    if (!pipelineStages.includes(stage)) throw new Error(`Unknown pipeline stage: ${stage}`);
    if (typeof adapter?.run !== 'function') throw new TypeError('Adapter must implement run(input, { signal, onProgress }).');
    this.#adapters.set(stage, adapter);
  }

  has(stage) { return this.#adapters.has(stage); }

  async run(stage, input, { signal, onProgress = () => {} } = {}) {
    const adapter = this.#adapters.get(stage);
    if (!adapter) throw new Error(`Windows adapter is not implemented: ${stage}`);
    return adapter.run(input, { signal, onProgress });
  }
}
