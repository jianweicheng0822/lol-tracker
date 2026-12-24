import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MatchList from "./MatchList";
import { makeMatchSummary } from "../test/fixtures";

const mockNavigate = vi.fn();
vi.mock("react-router-dom", () => ({
  useNavigate: () => mockNavigate,
}));

vi.mock("../api", () => ({
  fetchMatchDetail: vi.fn(() => Promise.resolve(null)),
}));

vi.mock("../utils/ddragon", () => ({
  useDdragonVersion: () => "15.1.1",
  ddragonBase: () => "https://ddragon.leagueoflegends.com/cdn/15.1.1/img",
  championIconUrl: (name: string) => `${name}.png`,
  championIconOnError: () => vi.fn(),
  itemIconUrl: (id: number) => `item_${id}.png`,
  spellIconUrl: (id: number) => `spell_${id}.png`,
  keystoneIconUrl: (id: number) => `keystone_${id}.png`,
  runeStyleIconUrl: (id: number) => `runestyle_${id}.png`,
  hideOnError: vi.fn(),
  formatDuration: (s: number) => `${Math.floor(s / 60)}m`,
  timeAgo: () => "5m ago",
  queueLabel: (id: number) => ({ 420: "Ranked Solo", 440: "Ranked Flex", 450: "ARAM", 1700: "Arena", 1750: "Arena" } as Record<number, string>)[id] ?? "Other",
  isArenaQueue: (id: number) => id === 1700 || id === 1750,
  useSummonerSpells: () => ({}),
  useKeystoneRunes: () => ({}),
}));

vi.mock("./ScoreboardTable", () => ({
  ScoreboardTeamTable: () => <div data-testid="team-table">TeamTable</div>,
  ArenaScoreboard: () => <div data-testid="arena-scoreboard">Arena</div>,
  ScoreboardSwipeHint: () => null,
}));

vi.mock("./AiChatModal", () => ({
  default: () => <div data-testid="ai-chat-modal">AiChat</div>,
}));

describe("MatchList", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    // Arena cards load augment icons from communitydragon; keep tests off the network
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve({ json: () => Promise.resolve([]) })));
  });
  afterEach(() => vi.unstubAllGlobals());

  it("returns null when matches is empty", () => {
    const { container } = render(<MatchList matches={[]} />);
    expect(container.innerHTML).toBe("");
  });

  it("renders match cards with KDA", () => {
    const match = makeMatchSummary({ kills: 10, deaths: 2, assists: 5 });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("10")).toBeInTheDocument();
    expect(screen.getByText("5")).toBeInTheDocument();
  });

  it("shows Victory for wins and Defeat for losses", () => {
    const matches = [
      makeMatchSummary({ matchId: "m1", win: true }),
      makeMatchSummary({ matchId: "m2", win: false }),
    ];
    render(<MatchList matches={matches} region="NA" puuid="test" />);
    expect(screen.getByText("Victory")).toBeInTheDocument();
    expect(screen.getByText("Defeat")).toBeInTheDocument();
  });

  it("shows queue name and game duration", () => {
    render(
      <MatchList matches={[makeMatchSummary({ queueId: 420, gameDurationSec: 1800 })]} region="NA" puuid="test" />,
    );
    expect(screen.getByText("Ranked Solo")).toBeInTheDocument();
    expect(screen.getByText("30m")).toBeInTheDocument();
  });

  it("shows performance tags for strong KDA", () => {
    const match = makeMatchSummary({
      kills: 15, deaths: 1, assists: 10, teamTotalKills: 30,
    });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("MVP")).toBeInTheDocument();
  });

  it("does not show scoreboard in collapsed card", () => {
    const match = makeMatchSummary();
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.queryByText("Loading scoreboard...")).not.toBeInTheDocument();
  });

  it("shows Load More button when hasMore is true", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        onLoadMore={vi.fn()}
        hasMore={true}
        isLoadingMore={false}
      />,
    );
    expect(screen.getByText("Load More")).toBeInTheDocument();
  });

  it("shows Loading... when isLoadingMore is true", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        onLoadMore={vi.fn()}
        hasMore={true}
        isLoadingMore={true}
      />,
    );
    expect(screen.getByText("Loading...")).toBeInTheDocument();
  });

  it("hides Load More button when hasMore is false", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        onLoadMore={vi.fn()}
        hasMore={false}
      />,
    );
    expect(screen.queryByText("Load More")).not.toBeInTheDocument();
  });

  it("calls onLoadMore when Load More is clicked", async () => {
    const user = userEvent.setup();
    const handler = vi.fn();
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        onLoadMore={handler}
        hasMore={true}
        isLoadingMore={false}
      />,
    );
    await user.click(screen.getByText("Load More"));
    expect(handler).toHaveBeenCalledOnce();
  });

  it("unlocks the AI button for those who may use it", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        region="NA"
        puuid="test"
        aiUnlocked
      />,
    );
    expect(screen.getByTitle("Analyze with AI")).toBeInTheDocument();
  });

  it("locks the AI button for everyone else", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        region="NA"
        puuid="test"
        aiUnlocked={false}
      />,
    );
    expect(screen.queryByTitle("Analyze with AI")).not.toBeInTheDocument();
  });

  it("shows no AI button at all when PRO is hidden", () => {
    render(
      <MatchList
        matches={[makeMatchSummary()]}
        region="NA"
        puuid="test"
        aiUnlocked={false}
        showPro={false}
      />,
    );
    expect(screen.queryByTitle("Analyze with AI")).not.toBeInTheDocument();
    expect(screen.queryByTitle(/PRO feature/)).not.toBeInTheDocument();
  });

  it("treats Arena placement 1-4 as win", () => {
    const match = makeMatchSummary({
      queueId: 1700,
      win: false,
      placement: 2,
      augments: [1, 2, 3, 4],
    });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("Victory")).toBeInTheDocument();
  });

  it("lets an expanded scoreboard scroll sideways inside its card", async () => {
    const user = userEvent.setup();
    render(<MatchList matches={[makeMatchSummary()]} region="NA" puuid="test" />);
    await user.click(screen.getByTitle("Expand scoreboard"));

    const expanded = await screen.findByTestId("expanded-scoreboard");
    // Without this the ~900px scoreboard pushes the whole page wider on smaller screens
    expect(expanded.style.overflowX).toBe("auto");
  });

  it("links an expanded match to its own page", async () => {
    const user = userEvent.setup();
    render(<MatchList matches={[makeMatchSummary({ matchId: "NA1_42" })]} region="NA" puuid="me" />);
    await user.click(screen.getByTitle("Expand scoreboard"));

    const link = await screen.findByRole("link", { name: /Open match page/ });
    expect(link).toHaveAttribute("href", "/match/NA/NA1_42?puuid=me");
    await user.click(link);
    expect(mockNavigate).toHaveBeenCalledWith("/match/NA/NA1_42?puuid=me");
  });

  it("copies a shareable match link", async () => {
    const user = userEvent.setup();
    const writeText = vi.spyOn(navigator.clipboard, "writeText").mockResolvedValue();
    render(<MatchList matches={[makeMatchSummary({ matchId: "NA1_42" })]} region="NA" puuid="me" />);
    await user.click(screen.getByTitle("Expand scoreboard"));

    await user.click(await screen.findByRole("button", { name: "Copy link" }));
    expect(writeText).toHaveBeenCalledWith(window.location.origin + "/match/NA/NA1_42?puuid=me");
    expect(await screen.findByRole("button", { name: "Link copied" })).toBeInTheDocument();
  });

  it("treats the current Arena queue (1750) as Arena", () => {
    const match = makeMatchSummary({
      queueId: 1750,
      win: false,
      placement: 1,
      augments: [1, 2, 3, 4],
    });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("Victory")).toBeInTheDocument();
    expect(screen.getByText("Arena")).toBeInTheDocument();
  });

  it("labels unknown queues as Other instead of Normal", () => {
    const match = makeMatchSummary({ queueId: 9999 });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("Other")).toBeInTheDocument();
    expect(screen.queryByText("Normal")).not.toBeInTheDocument();
  });

  it("treats Arena placement 5-8 as loss", () => {
    const match = makeMatchSummary({
      queueId: 1700,
      win: true,
      placement: 6,
      augments: [1, 2, 3, 4],
    });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("Defeat")).toBeInTheDocument();
  });

  it("shows Perfect KDA when deaths is 0", () => {
    const match = makeMatchSummary({ kills: 5, deaths: 0, assists: 3 });
    render(<MatchList matches={[match]} region="NA" puuid="test" />);
    expect(screen.getByText("Perfect KDA")).toBeInTheDocument();
  });

  it("lists both teams on the card, with the player first on their team", () => {
    render(<MatchList matches={[makeMatchSummary()]} region="NA" puuid="test" />);
    const mine = screen.getByRole("list", { name: "Your team" });
    const enemy = screen.getByRole("list", { name: "Enemy team" });
    const myRows = mine.querySelectorAll("li");
    expect(myRows).toHaveLength(5);
    expect(myRows[0]).toHaveTextContent("You");
    expect(myRows[0]).toHaveClass("is-me");
    expect(mine).toHaveTextContent("Ally4");
    expect(enemy.querySelectorAll("li")).toHaveLength(5);
    expect(enemy).toHaveTextContent("Enemy5");
  });

  it("skips the team lists for Arena games", () => {
    const arena = makeMatchSummary({ queueId: 1700, allies: [], enemies: [] });
    render(<MatchList matches={[arena]} region="NA" puuid="test" />);
    expect(screen.queryByRole("list", { name: "Your team" })).not.toBeInTheDocument();
  });
});
