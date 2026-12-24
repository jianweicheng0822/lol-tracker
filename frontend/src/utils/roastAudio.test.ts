import { RoastAudio } from "./roastAudio";
import { splitPunchline } from "./roast";

describe("splitPunchline", () => {
  it("splits off the last sentence in both languages", () => {
    expect(splitPunchline("你在河道一死，双方谁人最齐？对面。")).toEqual(["你在河道一死，双方谁人最齐？", "对面。"]);
    expect(splitPunchline("Kills tied 34 to 34. Towers 3 to 7. Great.")).toEqual(["Kills tied 34 to 34. Towers 3 to 7.", "Great."]);
    expect(splitPunchline("那这局最坑的是谁呢？")).toEqual(["", "那这局最坑的是谁呢？"]);
    expect(splitPunchline("Ahri, 10.5k damage")).toEqual(["", "Ahri, 10.5k damage"]);
  });
});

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

  it("pauses before the joke", async () => {
    void new RoastAudio().speak("谁最齐？对面。", "zh");
    await vi.advanceTimersByTimeAsync(0);
    expect(said()).toEqual(["谁最齐？"]);
    spoken[0].onend?.();
    await vi.advanceTimersByTimeAsync(300);
    expect(said()).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(300);
    expect(said()).toEqual(["谁最齐？", "对面。"]);
  });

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

  it("doesn't tell the joke after being hushed", async () => {
    const audio = new RoastAudio();
    const done = audio.speak("谁最齐？对面。", "zh");
    await vi.advanceTimersByTimeAsync(0);
    audio.hush();
    await vi.advanceTimersByTimeAsync(2000);
    await done;
    expect(said()).toEqual(["谁最齐？"]);
  });
});
