/**
 * @file roastAudio.ts
 * @description Voice and sound effects for the "Who threw?" show. The voice is the browser's own
 *   (Web Speech API): its flat delivery is part of the joke. The effects are synthesized. So there are no audio files and no cost.
 * @module frontend.utils
 */
import { speakable, splitPunchline, type RoastLang } from "./roast";

const wait = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/** How long a line stays up when nothing reads it aloud. */
export function readingTimeMs(text: string, lang: RoastLang): number {
  return 900 + text.length * (lang === "zh" ? 210 : 58);
}

function bestVoice(lang: RoastLang): SpeechSynthesisVoice | undefined {
  const score = (v: SpeechSynthesisVoice) =>
    (/natural|online/i.test(v.name) ? 4 : 0) + (/google/i.test(v.name) ? 3 : 0) + (/CN|US/.test(v.lang) ? 2 : 0);
  return speechSynthesis
    .getVoices()
    .filter((v) => v.lang.toLowerCase().startsWith(lang))
    .sort((a, b) => score(b) - score(a))[0];
}

/** The silence before the joke. */
const PUNCHLINE_PAUSE_MS = 550;

/** Chrome loads its voices after the page asks for them; without waiting, the first line would be silent. */
function voicesLoaded(): Promise<void> {
  if (speechSynthesis.getVoices().length > 0) return Promise.resolve();
  return new Promise((resolve) => {
    const done = () => {
      clearTimeout(timer);
      speechSynthesis.removeEventListener("voiceschanged", done);
      resolve();
    };
    const timer = setTimeout(done, 1000);
    speechSynthesis.addEventListener("voiceschanged", done);
  });
}

export class RoastAudio {
  muted = false;
  /** Goes up with every hush(), so a line that was cut off doesn't go on to its joke. */
  private turn = 0;
  private ctx: AudioContext | null = null;
  // Chrome drops the end event of an utterance nothing refers to anymore, so keep them here
  private readonly speaking = new Set<SpeechSynthesisUtterance>();

  /**
   * Read a line aloud, with a pause before its last sentence, and resolve when it's done; without
   * a voice, wait as long as it takes to read.
   */
  async speak(text: string, lang: RoastLang): Promise<void> {
    const turn = this.turn;
    const canSpeak = !this.muted && "speechSynthesis" in window;
    if (canSpeak) await voicesLoaded();
    if (turn !== this.turn) return;
    const voice = canSpeak ? bestVoice(lang) : undefined;
    if (!voice) return wait(readingTimeMs(text, lang));
    const [setup, punchline] = splitPunchline(text);
    if (setup) {
      await this.say(setup, lang, voice);
      if (turn === this.turn) await wait(PUNCHLINE_PAUSE_MS);
      if (turn !== this.turn) return;
    }
    await this.say(punchline, lang, voice);
  }

  private say(text: string, lang: RoastLang, voice: SpeechSynthesisVoice): Promise<void> {
    return new Promise((resolve) => {
      const utterance = new SpeechSynthesisUtterance(speakable(text, lang));
      this.speaking.add(utterance);
      utterance.voice = voice;
      utterance.lang = voice.lang;
      utterance.rate = lang === "zh" ? 1.12 : 1.05;
      // Some voices never report the end (e.g. an online voice without a connection)
      const giveUp = setTimeout(resolve, readingTimeMs(text, lang) * 2.5 + 3000);
      const done = () => {
        clearTimeout(giveUp);
        this.speaking.delete(utterance);
        resolve();
      };
      utterance.onend = done;
      utterance.onerror = done;
      speechSynthesis.speak(utterance);
    });
  }

  /** Stop talking; a pending speak() resolves. */
  hush() {
    this.turn++;
    if ("speechSynthesis" in window) speechSynthesis.cancel();
  }

  close() {
    this.hush();
    void this.ctx?.close();
    this.ctx = null;
  }

  tick() {
    this.noise(1500, 0.35, 0.07);
    this.thump(190, 0.3, 0.09);
  }

  slam() {
    this.thump(120, 1, 0.8);
    this.noise(3500, 0.6, 0.6);
  }

  /** One death; each sounds a little higher than the last. */
  pop(index: number) {
    this.thump(260 + index * 30, 0.45, 0.14);
  }

  chime() {
    const ctx = this.context();
    if (!ctx) return;
    [523, 659, 784, 1047].forEach((frequency, i) => {
      const at = ctx.currentTime + i * 0.11;
      const osc = ctx.createOscillator();
      osc.type = "triangle";
      osc.frequency.value = frequency;
      osc.connect(this.fade(ctx, at, 0.22, 0.7));
      osc.start(at);
      osc.stop(at + 0.7);
    });
  }

  private context(): AudioContext | null {
    if (this.muted || typeof AudioContext === "undefined") return null;
    this.ctx ??= new AudioContext();
    void this.ctx.resume();
    return this.ctx;
  }

  private fade(ctx: AudioContext, at: number, volume: number, seconds: number): GainNode {
    const gain = ctx.createGain();
    gain.gain.setValueAtTime(volume, at);
    gain.gain.exponentialRampToValueAtTime(0.001, at + seconds);
    gain.connect(ctx.destination);
    return gain;
  }

  private thump(frequency: number, volume: number, seconds: number) {
    const ctx = this.context();
    if (!ctx) return;
    const at = ctx.currentTime;
    const osc = ctx.createOscillator();
    osc.frequency.setValueAtTime(frequency, at);
    osc.frequency.exponentialRampToValueAtTime(45, at + seconds);
    osc.connect(this.fade(ctx, at, volume, seconds));
    osc.start(at);
    osc.stop(at + seconds);
  }

  private noise(frequency: number, volume: number, seconds: number) {
    const ctx = this.context();
    if (!ctx) return;
    const buffer = ctx.createBuffer(1, Math.ceil(ctx.sampleRate * seconds), ctx.sampleRate);
    const samples = buffer.getChannelData(0);
    for (let i = 0; i < samples.length; i++) samples[i] = Math.random() * 2 - 1;
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    const filter = ctx.createBiquadFilter();
    filter.type = "bandpass";
    filter.frequency.value = frequency;
    source.connect(filter).connect(this.fade(ctx, ctx.currentTime, volume, seconds));
    source.start();
  }
}
