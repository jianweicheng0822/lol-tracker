import { makeMatchDetail } from "../test/fixtures";
import { fillChampions, introLines, isRoastable, savedRoastLang, saveRoastLang, speakable } from "./roast";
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
    expect(introLines("en", "Ahri", 26, false)).toEqual([
      "Alright, let's look at this one. You played Ahri. 26 minutes. A loss.", "So who threw this game?",
    ]);
    expect(introLines("en", null, 26, true)[1]).toBe("So who got carried?");
    expect(introLines("zh", null, 26, false)[0]).toBe("来，看看这一局。26分钟，输了。");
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
