/**
 * @file PlayerPage.tsx
 * @description Tabbed player dashboard with ranked info, stats, match history, and trends.
 * @module frontend.pages
 *
 * Fetch account, matches, stats, ranked, and favorite status in parallel on mount.
 * Support tabbed navigation via URL search params (?tab=overview).
 */
import { useCallback, useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import AppHeader from "../components/AppHeader";
import AuthModal from "../components/AuthModal";
import Toast from "../components/Toast";
import ProfileHeader from "../components/ProfileHeader";
import TabBar from "../components/TabBar";
import OverviewTab from "../components/tabs/OverviewTab";
import ChampionsTab from "../components/tabs/ChampionsTab";
import { useTabNavigation } from "../hooks/useTabNavigation";
import { useAuth } from "../hooks/useAuth";
import { fetchAccount, fetchAccountByPuuid, fetchMatchSummaries, fetchStats, fetchRanked, checkIsFavorite, addFavorite, removeFavorite, fetchTier, fetchLiveGame, getAuthToken, setAuthToken, addSearchHistory, AuthRequiredError, PlayerNotFoundError } from "../api";
import { addLocalEntry } from "../utils/searchHistory";
import type { Region, Account, MatchSummary, PlayerStats, RankedEntry, LiveGame } from "../types";
import { REGIONS } from "../types";
import LiveGameCard from "../components/LiveGameCard";
import PlayerPageSkeleton from "../components/PlayerPageSkeleton";
import { computeStreak, computeClimbStatus } from "../utils/playerInsights";
import { COLORS } from "../utils/colors";
import { PAGE_MAX_WIDTH, PAGE_GUTTER } from "../utils/layout";
import { useDocumentTitle } from "../hooks/useDocumentTitle";

const MATCH_PAGE_SIZE = 20;

type PlayerData = {
  account: Account;
  tier: number;
  matches: MatchSummary[];
  stats: PlayerStats;
  ranked: RankedEntry[];
  isFav: boolean;
  liveGame: LiveGame | null;
};

/**
 * Fetches everything the player page shows, in parallel where possible. Touches no React state,
 * so the page applies the result in a .then() callback.
 *
 * @param recordSearch - Save the player to search history (not on a refresh, which already did).
 */
async function fetchPlayerData(
  region: string,
  player: { puuid: string } | { gameName: string; tag: string },
  recordSearch: boolean,
): Promise<PlayerData> {
  const [account, tierData] = await Promise.all([
    "puuid" in player
      ? fetchAccountByPuuid(player.puuid, region)
      : fetchAccount(player.gameName, player.tag, region),
    fetchTier().catch(() => ({ tier: 0 })),
  ]);

  // Save the canonical gameName/tagLine to search history
  if (recordSearch) {
    try {
      if (getAuthToken()) {
        addSearchHistory(account.gameName, account.tagLine, region).catch(() => {});
      } else {
        addLocalEntry({ region, gameName: account.gameName, tagLine: account.tagLine, searchedAt: Date.now() });
      }
    } catch {
      // ignore search history errors
    }
  }

  // Fetch matches first so their details populate the Redis cache,
  // then stats can reuse the cached match data instead of re-fetching.
  const [matchData, rankedData, isFav, liveGame] = await Promise.all([
    fetchMatchSummaries(account.puuid, region, MATCH_PAGE_SIZE),
    fetchRanked(account.puuid, region).catch((e) => { console.error("Ranked fetch failed:", e); return []; }),
    getAuthToken() ? checkIsFavorite(account.puuid) : Promise.resolve(false),
    fetchLiveGame(account.puuid, region, true).catch(() => null),
  ]);
  const stats = await fetchStats(account.puuid, region, MATCH_PAGE_SIZE);

  return {
    account,
    tier: tierData.tier,
    matches: Array.isArray(matchData) ? matchData : [],
    stats,
    ranked: Array.isArray(rankedData) ? rankedData : [],
    isFav,
    liveGame: liveGame || null,
  };
}

export default function PlayerPage() {
  // Extract player identifiers from the URL route params
  // Supports both /player/:region/:gameName/:tag and /player/puuid/:region/:puuid
  const { region, gameName, tag, puuid: puuidParam } = useParams<{ region: string; gameName: string; tag: string; puuid: string }>();
  // Tab state synced with URL search params (?tab=overview) for browser back/forward support
  const [activeTab, setTab] = useTabNavigation();

  const [account, setAccount] = useState<Account | null>(null);
  const [matches, setMatches] = useState<MatchSummary[]>([]);
  const [stats, setStats] = useState<PlayerStats | null>(null);
  const [ranked, setRanked] = useState<RankedEntry[]>([]);
  const [isFav, setIsFav] = useState(false);
  const [tier, setTier] = useState(0);
  const [liveGame, setLiveGame] = useState<LiveGame | null>(null);
  const [isLoadingMore, setIsLoadingMore] = useState(false);
  const [hasMore, setHasMore] = useState(true);

  const [isCheckingLive, setIsCheckingLive] = useState(false);
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [toastMsg, setToastMsg] = useState<string | null>(null);
  const favoriteAfterLogin = useRef(false);
  const favoriteBusy = useRef(false);

  const navigate = useNavigate();
  const [status, setStatus] = useState<"loading" | "error" | "done">("loading");
  const [errorMsg, setErrorMsg] = useState("");
  // The player doesn't exist in this region (vs. a network/server error)
  const [notFound, setNotFound] = useState(false);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [lastUpdated, setLastUpdated] = useState<number | null>(null);
  // Bumped on refresh so tabs with their own data (Champions) refetch while keeping their filters
  const [refreshToken, setRefreshToken] = useState(0);

  // Riot ID in the tab: from the loaded account, or from the URL while it loads.
  // Same wording as the server-side title (PageMeta.java), which search results show.
  const titleId = account ? `${account.gameName}#${account.tagLine}` : gameName && tag ? `${gameName}#${tag}` : null;
  useDocumentTitle(titleId && `${titleId}: LoL Stats & Match History`);

  /** Fetches this page's player, or null when the URL doesn't name one. */
  const fetchCurrent = useCallback((recordSearch: boolean) => {
    if (!region || (!puuidParam && (!gameName || !tag))) return null;
    return fetchPlayerData(region, puuidParam ? { puuid: puuidParam } : { gameName: gameName!, tag: tag! }, recordSearch);
  }, [region, gameName, tag, puuidParam]);

  const applyData = useCallback((d: PlayerData) => {
    setAccount(d.account);
    setTier(d.tier);
    setMatches(d.matches);
    setHasMore(d.matches.length >= MATCH_PAGE_SIZE);
    setStats(d.stats);
    setRanked(d.ranked);
    setIsFav(d.isFav);
    setLiveGame(d.liveGame);
    setStatus("done");
    setLastUpdated(Date.now());
  }, []);

  const applyError = useCallback((e: unknown) => {
    setStatus("error");
    setNotFound(e instanceof PlayerNotFoundError);
    setErrorMsg(e instanceof Error ? e.message : "Something went wrong.");
  }, []);

  // State is only set once the requests come back. Opening another player remounts the page
  // (see App.tsx), so each player starts from fresh state.
  useEffect(() => {
    let cancelled = false;
    fetchCurrent(true)?.then(
      (d) => { if (!cancelled) applyData(d); },
      (e) => { if (!cancelled) applyError(e); },
    );
    return () => { cancelled = true; };
  }, [fetchCurrent, applyData, applyError]);

  // Logging in or out (from the header, the favorite prompt, or another tab) changes what this
  // page may show: PRO features depend on the tier and the star on the favorite status.
  const { isLoggedIn } = useAuth();
  // Logged out, nothing is PRO or starred; derived here rather than reset in the effect below
  const shownTier = isLoggedIn ? tier : 0;
  const shownIsFav = isLoggedIn && isFav;
  const prevLoggedIn = useRef(isLoggedIn);
  useEffect(() => {
    if (prevLoggedIn.current === isLoggedIn) return;
    prevLoggedIn.current = isLoggedIn;
    if (!isLoggedIn) return;
    fetchTier().then((d) => setTier(d.tier)).catch(() => setTier(0));
    if (account) checkIsFavorite(account.puuid).then(setIsFav).catch(() => {});
  }, [isLoggedIn, account]);

  /** The same player's page in another region (used by "Try in: ..." when they weren't found). */
  const playerPathIn = (otherRegion: Region) =>
    puuidParam
      ? `/player/puuid/${otherRegion}/${encodeURIComponent(puuidParam)}`
      : `/player/${otherRegion}/${encodeURIComponent(gameName ?? "")}/${encodeURIComponent(tag ?? "")}`;

  /** Refreshes in place when the refresh button is clicked in ProfileHeader. */
  const handleRefresh = () => {
    const request = fetchCurrent(false);
    if (isRefreshing || !request) return;
    setIsRefreshing(true);
    setRefreshToken((t) => t + 1);
    request
      .then(applyData, () => setToastMsg("Couldn't refresh. Showing the previous data."))
      .finally(() => setIsRefreshing(false));
  };

  /** Starts over after a failed load, showing the loading state again. */
  const handleRetry = () => {
    setStatus("loading");
    setErrorMsg("");
    setNotFound(false);
    setAccount(null);
    setMatches([]);
    setStats(null);
    setRanked([]);
    setIsFav(false);
    setLiveGame(null);
    setHasMore(true);
    fetchCurrent(true)?.then(applyData, applyError);
  };

  /** Re-checks live game status when the user clicks "Check Again". */
  const handleCheckAgain = async () => {
    if (!account || !region || isCheckingLive) return;
    setIsCheckingLive(true);
    try {
      const data = await fetchLiveGame(account.puuid, region);
      setLiveGame(data || null);
    } catch {
      setLiveGame(null);
    } finally {
      setIsCheckingLive(false);
    }
  };

  /** Fetches the next 10 matches starting at the current offset and appends to the list. */
  const loadMore = async () => {
    if (!account || !region || isLoadingMore || !hasMore) return;
    setIsLoadingMore(true);
    try {
      const newMatches = await fetchMatchSummaries(account.puuid, region, 10, matches.length);
      const list = Array.isArray(newMatches) ? newMatches : [];
      setMatches((prev) => [...prev, ...list]);
      if (list.length < 10) setHasMore(false);
    } catch (e) {
      console.error("Failed to load more matches:", e);
    } finally {
      setIsLoadingMore(false);
    }
  };

  /** Opens the login modal and remembers to favorite this player once the user logs in. */
  const promptLoginToFavorite = () => {
    favoriteAfterLogin.current = true;
    setToastMsg("Log in to save favorites");
    setShowAuthModal(true);
  };

  /** Toggles the player's favorite status via the backend API. */
  const toggleFavorite = async () => {
    if (!account || !region) return;
    if (!getAuthToken()) {
      promptLoginToFavorite();
      return;
    }
    // Ignore clicks while a toggle is in flight: a second one would act on the stale state
    if (favoriteBusy.current) return;
    favoriteBusy.current = true;
    try {
      if (shownIsFav) {
        await removeFavorite(account.puuid);
        setIsFav(false);
        setToastMsg("Removed from favorites");
      } else {
        await addFavorite(account.puuid, account.gameName, account.tagLine, region);
        setIsFav(true);
        setToastMsg("Added to favorites");
      }
    } catch (e) {
      if (e instanceof AuthRequiredError) {
        // Token expired: clear it so the UI reflects the logged-out state
        setAuthToken(null);
        setTier(0);
        promptLoginToFavorite();
        return;
      }
      console.error("Failed to toggle favorite:", e);
      // A server message (e.g. the favorites limit) says what to do; a network failure doesn't
      const serverMsg = e instanceof Error && !(e instanceof TypeError) ? e.message : null;
      setToastMsg(serverMsg ?? (shownIsFav ? "Couldn't remove favorite. Please try again." : "Couldn't add favorite. Please try again."));
    } finally {
      favoriteBusy.current = false;
    }
  };

  /** Completes a favorite the user tried to add before logging in. */
  const completePendingFavorite = async () => {
    if (!account || !region) return;
    try {
      if (!(await checkIsFavorite(account.puuid))) {
        await addFavorite(account.puuid, account.gameName, account.tagLine, region);
      }
      setIsFav(true);
      setToastMsg("Added to favorites");
    } catch (e) {
      console.error("Failed to add favorite after login:", e);
      setToastMsg("Couldn't add favorite. Please try again.");
    }
  };

  return (
    <div style={styles.page}>
      {toastMsg && <Toast message={toastMsg} onDone={() => setToastMsg(null)} />}
      <AppHeader
        // Prefer the loaded account: /player/puuid/... URLs have no name or tag to show
        searchDefaults={{
          region: region as Region,
          gameName: account?.gameName ?? decodeURIComponent(gameName || ""),
          tag: account?.tagLine ?? decodeURIComponent(tag || ""),
        }}
      />

      {/* Opened by the Favorite button when logged out; logging in from the header goes through AppHeader */}
      {showAuthModal && (
        <AuthModal
          onSuccess={async () => {
            // Read the flag synchronously: AuthModal calls onClose right after onSuccess without awaiting
            const pendingFavorite = favoriteAfterLogin.current;
            favoriteAfterLogin.current = false;
            setToastMsg("Logged in successfully");
            if (pendingFavorite) await completePendingFavorite();
          }}
          onClose={() => {
            setShowAuthModal(false);
            favoriteAfterLogin.current = false;
          }}
        />
      )}

      {/* Content */}
      <div style={styles.content}>
        {status === "loading" && (
          <PlayerPageSkeleton />
        )}

        {status === "error" && notFound && (
          <div style={styles.notFoundBox} role="status">
            <h1 style={styles.notFoundTitle}>
              {puuidParam ? (
                <>This player wasn't found in {region}</>
              ) : (
                <>No player named <span style={{ color: COLORS.gold }}>{gameName}#{tag}</span> found in {region}</>
              )}
            </h1>
            <p style={styles.notFoundText}>
              Riot IDs belong to one server, so the region has to match. Also check the spelling; the tag
              is the part after # (e.g. NA1).
            </p>
            <div style={styles.regionRow}>
              <span style={styles.regionRowLabel}>Try in:</span>
              {REGIONS.filter((r) => r !== region).map((r) => (
                <button key={r} style={styles.regionBtn} onClick={() => navigate(playerPathIn(r))}>
                  {r}
                </button>
              ))}
            </div>
          </div>
        )}

        {status === "error" && !notFound && (
          <div style={styles.errorBox} role="alert">
            <div><strong>Couldn't load this player.</strong> {errorMsg}</div>
            <button style={styles.retryBtn} onClick={handleRetry}>Retry</button>
          </div>
        )}

        {status === "done" && account && (
          <>
            <ProfileHeader
              account={account}
              region={region!}
              isFav={shownIsFav}
              onToggleFavorite={toggleFavorite}
              onRefresh={handleRefresh}
              isRefreshing={isRefreshing}
              lastUpdated={lastUpdated}
              streak={computeStreak(matches)}
              climbStatus={computeClimbStatus(matches)}
            />

            <LiveGameCard
              game={liveGame}
              region={region!}
              gameName={account.gameName}
              tag={account.tagLine}
              onCheckAgain={handleCheckAgain}
              isChecking={isCheckingLive}
            />

            <TabBar activeTab={activeTab} onTabChange={setTab} />

            {/* Conditionally render the active tab's content */}
            {activeTab === "overview" && (
              <OverviewTab
                stats={stats}
                matches={matches}
                ranked={ranked}
                region={region!}
                puuid={account.puuid}
                onLoadMore={loadMore}
                isLoadingMore={isLoadingMore}
                hasMore={hasMore}
                tier={shownTier}
                onTabChange={setTab}
                onShowAuth={() => setShowAuthModal(true)}
                onTierChange={setTier}
              />
            )}
            {activeTab === "champions" && (
              <ChampionsTab puuid={account.puuid} refreshToken={refreshToken} />
            )}
          </>
        )}
      </div>
    </div>
  );
}

// --- Styles: black-gold theme ---
const styles: Record<string, React.CSSProperties> = {
  page: {
    minHeight: "100vh",
    background: "transparent",
    color: COLORS.textPrimary,
    fontFamily: "Inter, system-ui, -apple-system, Segoe UI, Roboto, Arial, sans-serif",
  },
  content: {
    maxWidth: PAGE_MAX_WIDTH,
    margin: "0 auto",
    padding: `30px ${PAGE_GUTTER}px`,
  },
  errorBox: {
    background: "#2d1111",
    color: "#E88A8A",
    padding: 15,
    borderRadius: 3,
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    gap: 12,
  },
  retryBtn: {
    background: "transparent",
    border: "1px solid rgba(232,138,138,0.4)",
    color: "#E88A8A",
    borderRadius: 3,
    padding: "6px 14px",
    fontSize: 13,
    fontWeight: 600,
    cursor: "pointer",
    flexShrink: 0,
  },
  notFoundBox: {
    background: COLORS.cardBg,
    border: `1px solid ${COLORS.cardBorder}`,
    borderRadius: 4,
    padding: "28px 24px",
    textAlign: "center",
    maxWidth: 640,
    margin: "40px auto",
  },
  notFoundTitle: {
    fontSize: 20,
    fontWeight: 700,
    margin: "0 0 10px",
    // Contains a Riot ID, so not the all-caps heading font
    fontFamily: "inherit",
    letterSpacing: "normal",
  },
  notFoundText: {
    fontSize: 14,
    color: COLORS.textSecondary,
    margin: "0 0 20px",
    lineHeight: 1.5,
  },
  regionRow: {
    display: "flex",
    flexWrap: "wrap",
    justifyContent: "center",
    alignItems: "center",
    gap: 8,
  },
  regionRowLabel: {
    fontSize: 13,
    color: COLORS.textTertiary,
  },
  regionBtn: {
    background: "rgba(200,155,60,0.1)",
    border: "1px solid rgba(200,155,60,0.3)",
    color: COLORS.gold,
    borderRadius: 3,
    padding: "6px 14px",
    fontSize: 13,
    fontWeight: 600,
    cursor: "pointer",
  },
};
