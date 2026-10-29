// The page's side of the web recognizer (rust/sdr-godot/src/web.rs):
// vosk-browser, behind a few calls the game makes through
// JavaScriptBridge.eval().  Results wait in a queue until the game polls.
"use strict";
window.sdrVosk = (() => {
  let modelUrl = null;
  let model = null; // a Promise of a vosk-browser Model
  let rec = null;
  let generation = 0;
  let events = [];
  const push = (kind, text) => events.push([kind, String(text)]);

  async function start(url, grammar) {
    const mine = ++generation;
    if (rec) {
      rec.remove();
      rec = null;
    }
    if (url !== modelUrl) {
      if (model) model.then((m) => m.terminate(), () => {});
      modelUrl = url;
      push("status", "loading " + url);
      const t = performance.now();
      model = Vosk.createModel(url);
      model.then(
        () => push("status", `loaded ${url} in ${((performance.now() - t) / 1000).toFixed(1)} s`),
        (e) => push("error", e),
      );
    }
    let m;
    try {
      m = await model;
    } catch (e) {
      return;
    }
    if (mine !== generation) return;
    rec = grammar ? new m.KaldiRecognizer(16000, grammar) : new m.KaldiRecognizer(16000);
    // Each word's timing and confidence, as the native build has them.
    rec.setWords(true);
    rec.on("result", (msg) => push("result", JSON.stringify(msg.result)));
    rec.on("partialresult", (msg) => push("partial", msg.result.partial));
    rec.on("error", (msg) => push("error", msg.error));
    push("status", "ready" + (grammar ? ` (${JSON.parse(grammar).length} phrases)` : ""));
  }

  // Base64 16-bit little-endian PCM at 16 kHz; dropped until ready.
  function feed(b64) {
    if (!rec) return;
    const bytes = Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
    const pcm = new Int16Array(bytes.buffer);
    const f = new Float32Array(pcm.length);
    // -1..1, as WebAudio's are: vosk.js scales them to the 16-bit range
    // that Kaldi wants.
    for (let i = 0; i < pcm.length; i++) f[i] = pcm[i] / 32768;
    rec.acceptWaveformFloat(f, 16000);
  }

  function finish() {
    if (rec) rec.retrieveFinalResult();
  }

  function poll() {
    const e = JSON.stringify(events);
    events = [];
    return e;
  }

  return { start, feed, finish, poll };
})();
