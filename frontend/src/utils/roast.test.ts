import { makeMatchDetail } from "../test/fixtures";
import { deathPauseMs, deathPins, fillChampions, introLines, isRoastable, lineupTitle, savedRoastLang, saveRoastLang, speakable } from "./roast";
import { readingTimeMs } from "./roastAudio";

describe("isRoastable", () => {
  it("allows normal and ranked games only, and no remakes", () => {
    expect(isRoastable(makeMatchDetail({ queueId: 420 }))).toBe(true);
    expect(isRoastable(makeMatchDetail({ queueId: 450 }))).toBe(false);
    expect(isRoastable(makeMatchDetail({ queueId: 1700 }))).toBe(false);
    expect(isRoastable(makeMatchDetail({ queueId: 420, gameDurationSec: 200 }))).toBe(false);
  });
});

describe("text", () => {
  it("puts champion names into a line", () => {
    const names: Record<string, string> = { MonkeyKing: "Wukong", Ahri: "Ahri" };
    expect(fillChampions("{MonkeyKing} fed {Ahri}.", (k) => names[k])).toBe("Wukong fed Ahri.");
  });

  it("rewrites scores and short numbers for the voice", () => {
    expect(speakable("1/9/2 with 10.5k damage", "en")).toBe("1, 9 and 2 with 10.5 thousand damage");
    expect(speakable("1/9/2，10.5k伤害", "zh")).toBe("1杀9死2助攻，10500伤害");
  });

  it("asks a different question after a win, and copes without a viewer", () => {
    expect(introLines("en", true, 26, false)).toEqual([
      "Alright, the suspects are all here. That includes you.", "26 minutes. A loss.", "Whoever threw this, step forward.",
    ]);
    expect(introLines("en", false, 26, true)[2]).toBe("Whoever got carried, step forward.");
    expect(introLines("zh", false, 26, false)).toEqual(["来，这局的嫌疑人都到齐了。", "26分钟，输了。", "谁干的，自己站出来。"]);
    expect(lineupTitle("zh", 26, true)[0]).toBe("本局躺赢嫌疑人");
    expect(lineupTitle("zh", 26, false)).toEqual(["本局嫌疑人", "案发时长 26 分钟，水晶已确认死亡"]);
  });

  it("gives longer lines more time", () => {
    expect(readingTimeMs("a".repeat(100), "en")).toBeGreaterThan(readingTimeMs("a", "en"));
  });
});

it("remembers the language and starts in English", () => {
  localStorage.clear();
  expect(savedRoastLang()).toBe("en");
  saveRoastLang("zh");
  expect(savedRoastLang()).toBe("zh");
});

describe("deaths", () => {
  const at = (x: number, y: number) => ({ second: 60, killer: null, helpers: [], x, y });

  it("puts deaths where they happened, with the blue base at the bottom left", () => {
    const [bot, top] = deathPins([at(12500, 1900), at(1900, 12500)]);
    expect(bot.left).toBeGreaterThan(80);
    expect(bot.top).toBeGreaterThan(80);
    expect(top.left).toBeLessThan(20);
    expect(top.top).toBeLessThan(20);
  });

  it("moves deaths in the same spot apart and keeps them on the map", () => {
    const pins = deathPins(Array.from({ length: 20 }, () => at(14500, 300)));
    pins.forEach((pin, i) => {
      expect(Math.max(pin.left, pin.top)).toBeLessThanOrEqual(96);
      pins.slice(0, i).forEach((other) =>
        expect(Math.hypot(pin.left - other.left, pin.top - other.top)).toBeGreaterThan(7.9));
    });
  });

  it("speeds up, but never gets too fast to follow", () => {
    expect(deathPauseMs(0)).toBeGreaterThan(deathPauseMs(5));
    expect(deathPauseMs(30)).toBe(280);
  });
});
