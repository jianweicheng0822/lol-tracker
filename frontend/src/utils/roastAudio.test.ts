import { readingTimeMs, RoastAudio } from "./roastAudio";

describe("RoastAudio.speak", () => {
  class Utterance {
    onend: (() => void) | null = null;
    onerror: (() => void) | null = null;
    text: string;
    constructor(text: string) { this.text = text; }
  }
  let spoken: Utterance[];
  let voices: { name: string; lang: string }[];
  let onVoices: (() => void) | undefined;

  beforeEach(() => {
    vi.useFakeTimers();
    spoken = [];
    voices = [{ name: "Google 普通话", lang: "zh-CN" }];
    vi.stubGlobal("SpeechSynthesisUtterance", Utterance);
    vi.stubGlobal("speechSynthesis", {
      getVoices: () => voices,
      speak: (u: Utterance) => spoken.push(u),
      cancel: () => {},
      addEventListener: (_: string, listener: () => void) => { onVoices = listener; },
      removeEventListener: () => {},
    });
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });
  const said = () => spoken.map((u) => u.text);

  it("waits for the voices, so the first line isn't silent", async () => {
    const loaded = voices;
    voices = [];
    void new RoastAudio().speak("来。", "zh");
    await vi.advanceTimersByTimeAsync(100);
    expect(said()).toEqual([]);
    voices = loaded;
    onVoices?.();
    await vi.advanceTimersByTimeAsync(0);
    expect(said()).toEqual(["来。"]);
  });

  it("reads the whole line in one go", async () => {
    void new RoastAudio().speak("谁最齐？对面。", "zh");
    await vi.advanceTimersByTimeAsync(0);
    expect(said()).toEqual(["谁最齐？对面。"]);
  });

  it("leaves the line up to be read when the browser refuses to speak", async () => {
    let finished = false;
    void new RoastAudio().speak("谁最齐？对面。", "zh").then(() => { finished = true; });
    await vi.advanceTimersByTimeAsync(0);
    spoken[0].onerror?.();
    await vi.advanceTimersByTimeAsync(readingTimeMs("谁最齐？对面。", "zh") - 50);
    expect(finished).toBe(false);
    await vi.advanceTimersByTimeAsync(100);
    expect(finished).toBe(true);
  });

  it("stops at once when hushed while speaking", async () => {
    const audio = new RoastAudio();
    let finished = false;
    void audio.speak("来。", "zh").then(() => { finished = true; });
    await vi.advanceTimersByTimeAsync(0);
    audio.hush();
    spoken[0].onerror?.(); // how Chrome reports a cancelled line
    await vi.advanceTimersByTimeAsync(0);
    expect(finished).toBe(true);
  });

  it("stays quiet when hushed before the voices are in", async () => {
    voices = [];
    const audio = new RoastAudio();
    const done = audio.speak("来。", "zh");
    audio.hush();
    await vi.advanceTimersByTimeAsync(1500);
    await done;
    expect(said()).toEqual([]);
  });
});
