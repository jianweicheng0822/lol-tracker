import { RoastAudio } from "./roastAudio";

describe("RoastAudio.speak", () => {
  class Utterance {
    onend: (() => void) | null = null;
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
      cancel: () => spoken.at(-1)?.onend?.(),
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
