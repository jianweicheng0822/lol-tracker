import { act, fireEvent, render, screen } from "@testing-library/react";
import RoastShow from "./RoastShow";
import { makeMatchDetail } from "../test/fixtures";
import type { Roast, RoastPick } from "../utils/roast";

vi.mock("../api", () => ({ fetchRoast: vi.fn() }));
vi.mock("../utils/ddragon", () => ({
  useDdragonVersion: () => "15.1.1",
  ddragonBase: () => "https://dd/img",
  championIconUrl: (name: string) => `https://dd/${name}.png`,
}));
vi.mock("../utils/champion", () => ({
  useChampionNames: () => ({}),
  championDisplayName: (key: string) => key,
}));

import { fetchRoast } from "../api";

const pick = (champion: string, line: string, extra: Partial<RoastPick> = {}): RoastPick => ({
  champion, kills: 1, deaths: 9, assists: 2, killParticipation: 60, compare: null, deathLog: [], charge: null,
  line: { en: line, zh: `${line}（中文）` }, ...extra,
});

const ROAST: Roast = {
  matchId: "NA1_1", teamId: 100, win: true, source: "ai",
  worst: pick("Garen", "{Garen} spun in circles.", { charge: { en: "Lost to a minion", zh: "输给了小兵" }, compare: { stat: "damage", opponent: "Darius", mine: 9000, theirs: 20000 } }),
  feeder: pick("Jinx", "{Jinx} died a lot.", {
    deaths: 3,
    deathLog: [
      { second: 203, killer: "Darius", helpers: ["Lux"], x: 11970, y: 1861 },
      { second: 440, killer: null, helpers: [], x: 12209, y: 4623 },
      { second: 1505, killer: "Darius", helpers: [], x: 5104, y: 5103 },
    ],
  }),
  tried: pick("Thresh", "{Thresh} did everything."),
  outro: { en: "Ban {Garen}.", zh: "禁了{Garen}。" },
  evidence: { label: { en: "Towers", zh: "推塔比" }, value: "3:9" },
  steps: ["compare_lane:Garen", "get_deaths:Garen"],
};

/** Let the show run; without a voice (jsdom has none) each line stays up for its reading time. */
async function run(ms: number) {
  await act(() => vi.advanceTimersByTimeAsync(ms));
}
async function runUntil(text: string | RegExp) {
  for (let i = 0; i < 400 && !screen.queryByText(text); i++) await run(200);
  return screen.getByText(text);
}

describe("RoastShow", () => {
  const onClose = vi.fn();
  const show = (puuid = "p1") =>
    render(<RoastShow match={makeMatchDetail()} region="NA" puuid={puuid} onClose={onClose} />);

  beforeEach(() => {
    vi.useFakeTimers();
    vi.clearAllMocks();
    localStorage.clear();
    vi.mocked(fetchRoast).mockResolvedValue(ROAST);
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue({
      json: () => Promise.resolve({ data: { Ahri: { title: "阿狸" }, Garen: { title: "盖伦" } } }),
    }));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("plays every scene and ends with the whole team", async () => {
    show();
    await runUntil(/That includes you/);
    expect(screen.getByRole("heading", { name: /suspected passengers/ })).toBeInTheDocument();
    expect(screen.getByText("You")).toBeInTheDocument();
    await runUntil("Garen spun in circles.");
    expect(screen.getByText("Got carried")).toBeInTheDocument();
    expect(screen.getByText("20.0k")).toBeInTheDocument();
    await runUntil("Jinx died a lot.");
    expect(screen.getByText("Jinx deaths")).toBeInTheDocument();
    await runUntil("25:05");
    expect(screen.getAllByRole("listitem")).toHaveLength(3);
    expect(screen.getByText("Executed")).toBeInTheDocument();
    expect(screen.getAllByText("Solo kill")).toHaveLength(1); // not the tower, not the one with help
    await runUntil("Thresh did everything.");
    expect(screen.getByRole("img", { name: "60% kill participation" })).toBeInTheDocument();
    await runUntil("Ban Garen.");
    await run(20_000);
    expect(screen.getByText("Ban Garen.")).toBeInTheDocument(); // the last joke stays up
    expect(screen.getByRole("heading", { name: /Case report/ })).toBeInTheDocument();
    expect(screen.getAllByRole("listitem").map((li) => li.textContent)).toEqual([
      "GuiltyGarenLost to a minion", "AccompliceJinx1/3/2, in on 60% of the kills", "ReleasedThresh1/9/2, in on 60% of the kills",
    ]);
    expect(screen.getByText("3:9")).toBeInTheDocument();
    expect(screen.getByText("Closed")).toBeInTheDocument();
    expect(fetchRoast).toHaveBeenCalledExactlyOnceWith("NA1_1234567890", "NA", "p1");
  });

  it("has nobody marked as you when opened from a plain link", async () => {
    show("");
    await runUntil("Alright, the suspects are all here.");
    expect(screen.queryByText("You")).not.toBeInTheDocument();
  });

  it("tells you when it was you", async () => {
    show("p2"); // Garen
    await runUntil("It was you! Garen spun in circles.");
  });

  it("skips the feeder when nobody fed", async () => {
    vi.mocked(fetchRoast).mockResolvedValue({ ...ROAST, feeder: null, source: "rules", steps: [] });
    show();
    await runUntil("Thresh did everything.");
    await runUntil("Ban Garen.");
    expect(screen.queryByText("Accomplice")).not.toBeInTheDocument();
  });

  it("shows the kill score when an older verdict has no evidence", async () => {
    vi.mocked(fetchRoast).mockResolvedValue({ ...ROAST, evidence: null });
    show();
    await runUntil("Ban Garen.");
    expect(screen.queryByText("Closed")).not.toBeInTheDocument(); // stamped after the last joke
    await runUntil("Closed");
    expect(screen.getByText("Kills")).toBeInTheDocument();
  });

  it("keeps the drum roll going until the verdict is in", async () => {
    vi.mocked(fetchRoast).mockReturnValue(new Promise(() => {}));
    show();
    await runUntil("The AI is going through the evidence...");
    await run(20_000);
    expect(screen.getByText("The AI is going through the evidence...")).toBeInTheDocument();
  });

  it("offers another try after an error", async () => {
    vi.mocked(fetchRoast).mockRejectedValueOnce(new Error("503"));
    show();
    await runUntil(/out for lunch/);
    fireEvent.click(screen.getByRole("button", { name: "Play again" }));
    await runUntil("Garen spun in circles.");
    expect(fetchRoast).toHaveBeenCalledTimes(2);
  });

  it("switches to Chinese without asking for a new verdict", async () => {
    show();
    await runUntil(/That includes you/);
    fireEvent.click(screen.getByRole("button", { name: "中文" }));
    await runUntil(/你也在/);
    expect(screen.getByRole("heading", { name: /本局躺赢嫌疑人/ })).toBeInTheDocument();
    expect(screen.getByText("其他语言正在开发中")).toBeInTheDocument();
    await runUntil("盖伦 spun in circles.（中文）");
    expect(fetchRoast).toHaveBeenCalledTimes(1);
    expect(localStorage.getItem("lol_tracker_roast_lang")).toBe("zh");
  });

  it("mutes, and closes with the button or Escape", async () => {
    show();
    await run(100);
    fireEvent.click(screen.getByRole("button", { name: "Mute" }));
    expect(screen.getByRole("button", { name: "Unmute" })).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Close" }));
    fireEvent.keyDown(window, { key: "Escape" });
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it("stops when it's closed", async () => {
    const { unmount } = show();
    await run(100);
    unmount();
    await run(60_000);
    expect(vi.getTimerCount()).toBe(0);
  });
});
