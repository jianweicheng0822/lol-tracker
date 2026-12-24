/**
 * @file MatchDetailPage.tsx
 * @description Standalone match detail page displaying full scoreboard for all participants.
 * @module frontend.pages
 *
 * Use ArenaScoreboard for Arena matches (placement-based grouping) and
 * ScoreboardTeamTable for standard 5v5 modes. Player names are clickable
 * to navigate to their match history.
 */
import { lazy, Suspense, useCallback, useEffect, useState } from "react";
import { useParams, useSearchParams, useNavigate, useLocation } from "react-router-dom";
import { fetchMatchDetail } from "../api";
import type { MatchDetail } from "../types";
import {
  useDdragonVersion,
  ddragonBase,
  queueLabel,
  isArenaQueue,
  formatDuration,
  timeAgo,
} from "../utils/ddragon";
import { ScoreboardTeamTable, ArenaScoreboard, ScoreboardSwipeHint } from "../components/ScoreboardTable";
import { COLORS } from "../utils/colors";
import { teamsWithPlayerFirst } from "../utils/scoreboard";
import { isRoastable } from "../utils/roast";
import AppHeader from "../components/AppHeader";
import AuthModal from "../components/AuthModal";
import { useAuth } from "../hooks/useAuth";
import { useDocumentTitle } from "../hooks/useDocumentTitle";

// Only loaded when someone presses the button
const RoastShow = lazy(() => import("../components/RoastShow"));

export default function MatchDetailPage() {
  const { region, matchId } = useParams<{ region: string; matchId: string }>();
  useDocumentTitle("Match details");
  const [searchParams] = useSearchParams();
  const puuid = searchParams.get("puuid") || "";
  const navigate = useNavigate();
  const location = useLocation();

  const [match, setMatch] = useState<MatchDetail | null>(null);
  const [status, setStatus] = useState<"loading" | "error" | "done">("loading");
  const [errorMsg, setErrorMsg] = useState("");
  const [showRoast, setShowRoast] = useState(false);
  const [showLogin, setShowLogin] = useState(false);
  const { isLoggedIn } = useAuth();

  const ddVersion = useDdragonVersion();
  const imgBase = ddragonBase(ddVersion);

  useEffect(() => {
    if (!region || !matchId) return;
    let cancelled = false;

    const load = async () => {
      setStatus("loading");
      try {
        const data = await fetchMatchDetail(matchId, region);
        if (cancelled) return;
        setMatch(data);
        setStatus("done");
      } catch (e: unknown) {
        if (cancelled) return;
        setErrorMsg(e instanceof Error ? e.message : "Failed to load match.");
        setStatus("error");
      }
    };

    load();
    return () => { cancelled = true; };
  }, [region, matchId]);

  const closeRoast = useCallback(() => setShowRoast(false), []);
  const myParticipant = match?.participants.find((p) => p.puuid === puuid);
  const myWin = myParticipant?.win;
  const queueName = match ? queueLabel(match.queueId) : "";

  return (
    <div style={styles.page}>
      <AppHeader />

      <div style={styles.content}>
        {/* Opened from a shared link there is no page to go back to, so go home instead */}
        <button onClick={() => (location.key === "default" ? navigate("/") : navigate(-1))} style={styles.backBtn}>&larr; Back</button>
        {status === "loading" && (
          <div style={styles.loadingBox}>Loading match details...</div>
        )}

        {status === "error" && (
          <div style={styles.errorBox}>
            <strong>Error:</strong> {errorMsg}
          </div>
        )}

        {status === "done" && match && (
          <>
            {/* Match header */}
            <div style={{ ...styles.header, borderLeftColor: myWin ? "#0AC8B9" : "#E84057" }}>
              <div>
                <h1 style={{ display: "inline", margin: 0, fontSize: 20, fontWeight: 700, fontFamily: "inherit", letterSpacing: "normal" }}>{queueName}</h1>
                <span style={{ fontSize: 14, color: COLORS.textTertiary, marginLeft: 12 }}>
                  {formatDuration(match.gameDurationSec)}
                </span>
                <span style={{ fontSize: 14, color: COLORS.textTertiary, marginLeft: 12 }}>
                  {timeAgo(match.gameEndTimestamp)}
                </span>
              </div>
              <div style={{ display: "flex", alignItems: "center", gap: 18 }}>
                {myParticipant && (
                  <span style={{ fontSize: 18, fontWeight: 700, color: myWin ? "#0AC8B9" : "#E84057" }}>
                    {myWin ? "Victory" : "Defeat"}
                  </span>
                )}
                {isRoastable(match) && (
                  <button onClick={() => (isLoggedIn ? setShowRoast(true) : setShowLogin(true))} style={styles.roastBtn}>
                    <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                      <path d="M3 9v6h4l5 5V4L7 9H3zm13.5 3a4.5 4.5 0 0 0-2.5-4v8a4.5 4.5 0 0 0 2.5-4zM14 3.2v2.1a7 7 0 0 1 0 13.4v2.1a9 9 0 0 0 0-17.6z" />
                    </svg>
                    {myWin ? "Who got carried?" : "Who threw?"}
                  </button>
                )}
              </div>
            </div>
            {/* The show is free but needs an account; it starts right after logging in */}
            {showLogin && <AuthModal onSuccess={() => setShowRoast(true)} onClose={() => setShowLogin(false)} />}
            {showRoast && (
              <Suspense fallback={null}>
                <RoastShow match={match} region={region!} puuid={myParticipant ? puuid : ""} onClose={closeRoast} />
              </Suspense>
            )}

            {/* Scoreboard: scrolls sideways on its own when wider than the page */}
            <div style={{ overflowX: "auto" }} data-testid="scoreboard-scroll" tabIndex={0} role="region" aria-label="Scoreboard">
              <ScoreboardSwipeHint />
              {isArenaQueue(match.queueId) ? (
                <ArenaScoreboard
                  participants={match.participants}
                  imgBase={imgBase}
                  highlightPuuid={puuid}
                  region={region}
                />
              ) : (
                // The player whose page this came from sees their own team first, as in the match list
                teamsWithPlayerFirst(match, puuid).map((team) => {
                  const teamPlayers = match.participants.filter((p) => p.teamId === team.teamId);
                  return (
                    <ScoreboardTeamTable
                      key={team.teamId}
                      team={team}
                      participants={teamPlayers}
                      imgBase={imgBase}
                      highlightPuuid={puuid}
                      queueId={match.queueId}
                      region={region}
                    />
                  );
                })
              )}
            </div>
          </>
        )}
      </div>
    </div>
  );
}

const styles: Record<string, React.CSSProperties> = {
  page: {
    minHeight: "100vh",
    background: "transparent",
    color: COLORS.textPrimary,
    fontFamily: "Inter, system-ui, -apple-system, Segoe UI, Roboto, Arial, sans-serif",
  },
  backBtn: {
    padding: "6px 14px",
    borderRadius: 3,
    background: "rgba(255,255,255,0.08)",
    border: "1px solid #1E2328",
    color: "#B8A88A",
    cursor: "pointer",
    fontSize: 13,
  },
  roastBtn: {
    display: "flex",
    alignItems: "center",
    gap: 9,
    padding: "10px 18px",
    borderRadius: 3,
    border: "none",
    background: "linear-gradient(180deg, #D8AE55, #A97F2B)",
    color: "#010A13",
    fontSize: 14,
    fontWeight: 700,
    whiteSpace: "nowrap",
    cursor: "pointer",
  },
  content: {
    maxWidth: 1100,
    margin: "0 auto",
    padding: "30px 20px",
  },
  header: {
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    flexWrap: "wrap",
    gap: 12,
    marginBottom: 24,
    padding: "16px 20px",
    background: "rgba(255,255,255,0.03)",
    borderRadius: 3,
    borderLeft: "4px solid #1E2328",
  },
  loadingBox: {
    textAlign: "center",
    padding: 40,
    opacity: 0.6,
    fontSize: 16,
  },
  errorBox: {
    background: "#2d1111",
    color: "#E88A8A",
    padding: 15,
    borderRadius: 3,
  },
};
