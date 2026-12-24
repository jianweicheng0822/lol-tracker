/**
 * @file MatchList.tsx
 * @description Render the match history list with expandable match cards showing champion,
 *   KDA, items, runes, team rosters, and inline scoreboards. Supports Arena mode with
 *   placement-based win/loss and "Load More" pagination via parent callback.
 * @module frontend.components
 */
import { useState, useEffect } from "react";
import { useNavigate } from "react-router-dom";
import type { MatchSummary, MatchDetail } from "../types";
import { fetchMatchDetail } from "../api";
import {
  useDdragonVersion,
  ddragonBase,
  championIconUrl,
  championIconOnError,
  itemIconUrl,
  spellIconUrl,
  keystoneIconUrl,
  runeStyleIconUrl,
  queueLabel,
  isArenaQueue,
  hideOnError,
  formatDuration,
  timeAgo,
  useSummonerSpells,
  useKeystoneRunes,
} from "../utils/ddragon";
import { ScoreboardTeamTable, ArenaScoreboard, ScoreboardSwipeHint } from "./ScoreboardTable";
import { kdaColor as getKdaColor, COLORS } from "../utils/colors";
import AiChatModal from "./AiChatModal";
import { teamsWithPlayerFirst } from "../utils/scoreboard";


type MatchListProps = {
  matches: MatchSummary[];
  region?: string;
  puuid?: string;
  onLoadMore?: () => void;
  isLoadingMore?: boolean;
  hasMore?: boolean;
  /** Whether the viewer may use the AI chat; otherwise its button is locked. */
  aiUnlocked?: boolean;
  /** Show the AI analysis button (while PRO is in testing, only admins and subscribers see it). */
  showPro?: boolean;
  onShowUpgrade?: () => void;
};

type AugmentEntry = { id: number; augmentSmallIconPath: string };
let augmentCache: Record<number, string> | null = null;
let augmentFetchPromise: Promise<Record<number, string>> | null = null;

function fetchAugmentIcons(): Promise<Record<number, string>> {
  if (augmentCache) return Promise.resolve(augmentCache);
  if (augmentFetchPromise) return augmentFetchPromise;

  augmentFetchPromise = fetch(
    "https://raw.communitydragon.org/latest/plugins/rcp-be-lol-game-data/global/default/v1/cherry-augments.json"
  )
    .then((r) => r.json())
    .then((data: AugmentEntry[]) => {
      const map: Record<number, string> = {};
      for (const entry of data) {
        if (entry.augmentSmallIconPath) {
          const cdnPath = entry.augmentSmallIconPath
            .toLowerCase()
            .replace("/lol-game-data/assets/", "");
          map[entry.id] =
            `https://raw.communitydragon.org/latest/plugins/rcp-be-lol-game-data/global/default/${cdnPath}`;
        }
      }
      augmentCache = map;
      return map;
    })
    .catch(() => {
      augmentFetchPromise = null;
      return {} as Record<number, string>;
    });

  return augmentFetchPromise;
}

function useAugmentIcons(needed: boolean) {
  const [icons, setIcons] = useState<Record<number, string>>(
    augmentCache ?? {}
  );
  useEffect(() => {
    if (!needed) return;
    let cancelled = false;
    fetchAugmentIcons().then((map) => {
      if (!cancelled) setIcons(map);
    });
    return () => { cancelled = true; };
  }, [needed]);
  return icons;
}

function getPerformanceTag(
  kills: number,
  deaths: number,
  assists: number,
  killParticipation: number,
  win: boolean,
): { label: string; color: string } | null {
  const kda = deaths === 0 ? kills + assists : (kills + assists) / deaths;

  if (kda >= 5 && killParticipation >= 60)
    return { label: "MVP", color: "#F5A623" };
  if (kda >= 3.5 || (kda >= 2.5 && killParticipation >= 55))
    return { label: "Strong", color: "#0AC8B9" };
  if (kda < 1 || (deaths >= 8 && kda < 1.5))
    return { label: "Struggled", color: COLORS.textDim };
  if (win && kda >= 1.5 && killParticipation >= 35)
    return { label: "Balanced", color: COLORS.textDim };

  return null;
}

function ItemIcon({ itemId, imgBase }: { itemId: number; imgBase: string }) {
  const [hovered, setHovered] = useState(false);
  return (
    <div
      style={{
        width: 24,
        height: 24,
        borderRadius: 3,
        overflow: "hidden",
        background: "rgba(0,0,0,0.25)",
        transition: "transform 0.15s, box-shadow 0.15s",
        transform: hovered && itemId > 0 ? "scale(1.15)" : undefined,
        boxShadow: hovered && itemId > 0 ? "0 2px 6px rgba(0,0,0,0.3)" : undefined,
      }}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
    >
      {itemId > 0 && (
        <img
          src={itemIconUrl(itemId, imgBase)}
          alt=""
          style={{ width: "100%", height: "100%", display: "block" }}
          onError={hideOnError}
        />
      )}
    </div>
  );
}

/**
 * Both teams' champions and names, op.gg style. Only for 5v5 games (Arena has no fixed teams),
 * and only shown once the card is wide enough (container query in index.css).
 * `allies` leaves out the player whose page this is, so their own champion leads the first team.
 */
function TeamRosters({ match, imgBase }: { match: MatchSummary; imgBase: string }) {
  if (match.allies.length !== 4 || match.enemies.length !== 5) return null;
  const teams = [
    [{ key: "me", championName: match.championName, name: "You", isMe: true },
      ...match.allies.map((p) => ({ key: p.puuid, championName: p.championName, name: p.summonerName, isMe: false }))],
    match.enemies.map((p) => ({ key: p.puuid, championName: p.championName, name: p.summonerName, isMe: false })),
  ];
  return (
    <div className="match-card__teams">
      {teams.map((team, i) => (
        <ul key={i} className="match-card__team" aria-label={i === 0 ? "Your team" : "Enemy team"}>
          {team.map((p) => (
            <li key={p.key} className={p.isMe ? "is-me" : undefined}>
              <img
                src={championIconUrl(p.championName, imgBase)}
                alt={p.championName}
                width={16}
                height={16}
                onError={championIconOnError(p.championName)}
              />
              <span title={p.name}>{p.name}</span>
            </li>
          ))}
        </ul>
      ))}
    </div>
  );
}

function MatchCard({
  children,
  winBg,
  winColor,
}: {
  children: React.ReactNode;
  winBg: string;
  winColor: string;
}) {
  const [hovered, setHovered] = useState(false);

  return (
    <div
      style={{
        display: "flex",
        alignItems: "center",
        borderRadius: 3,
        background: winBg,
        padding: "8px 12px",
        borderLeft: `4px solid ${winColor}`,
        transition: "box-shadow 0.2s, transform 0.2s, border-color 0.2s",
        boxShadow: hovered
          ? `0 6px 20px rgba(0,0,0,0.3)`
          : "0 1px 3px rgba(0,0,0,0.08)",
        transform: hovered ? "translateY(-1px)" : undefined,
      }}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
    >
      {children}
    </div>
  );
}

function AiButton({ onClick, locked }: { onClick: (e: React.MouseEvent) => void; locked?: boolean }) {
  const [hovered, setHovered] = useState(false);
  return (
    <button
      onClick={onClick}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      style={{
        background: hovered ? "rgba(200,155,60,0.2)" : "rgba(255,255,255,0.04)",
        border: `1px solid ${COLORS.cardBorder}`,
        borderRadius: 4,
        color: hovered ? "#C89B3C" : COLORS.textDim,
        cursor: "pointer",
        padding: "4px 8px",
        fontSize: 12,
        lineHeight: 1,
        transition: "all 0.15s",
        flexShrink: 0,
        marginLeft: 4,
        position: "relative",
      }}
      title={locked ? "PRO feature — click to upgrade" : "Analyze with AI"}
    >
      {"\u2726"}
      {locked && (
        <span style={{
          position: "absolute",
          top: -6,
          right: -6,
          background: "linear-gradient(135deg, #C89B3C, #F0E6D2)",
          color: "#1a1a1a",
          fontSize: 7,
          fontWeight: 800,
          padding: "1px 4px",
          borderRadius: 4,
          lineHeight: "10px",
          letterSpacing: 0.5,
        }}>
          PRO
        </span>
      )}
    </button>
  );
}

function ChevronButton({
  expanded,
  onClick,
}: {
  expanded: boolean;
  onClick: (e: React.MouseEvent) => void;
}) {
  const [hovered, setHovered] = useState(false);
  return (
    <button
      onClick={onClick}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      style={{
        background: hovered ? "rgba(255,255,255,0.1)" : "rgba(255,255,255,0.04)",
        border: `1px solid ${COLORS.cardBorder}`,
        borderRadius: 4,
        color: hovered ? COLORS.textSecondary : COLORS.textDim,
        cursor: "pointer",
        padding: "4px 8px",
        fontSize: 12,
        lineHeight: 1,
        transition: "all 0.15s",
        flexShrink: 0,
        marginLeft: 8,
      }}
      title={expanded ? "Collapse scoreboard" : "Expand scoreboard"}
    >
      {expanded ? "\u25B2" : "\u25BC"}
    </button>
  );
}

/** "Open match page" and "Copy link" for an expanded match, so a single match can be shared. */
function MatchLinks({ matchId, region, puuid }: { matchId: string; region: string; puuid?: string }) {
  const navigate = useNavigate();
  const [copyState, setCopyState] = useState<"idle" | "copied" | "failed">("idle");
  // puuid highlights the player whose history this came from on the match page
  const path = `/match/${region}/${encodeURIComponent(matchId)}${puuid ? `?puuid=${encodeURIComponent(puuid)}` : ""}`;

  useEffect(() => {
    if (copyState === "idle") return;
    const t = setTimeout(() => setCopyState("idle"), 2000);
    return () => clearTimeout(t);
  }, [copyState]);

  const copy = () => {
    navigator.clipboard
      .writeText(window.location.origin + path)
      .then(() => setCopyState("copied"), () => setCopyState("failed"));
  };

  const linkStyle: React.CSSProperties = {
    background: "none",
    border: "none",
    padding: 0,
    color: COLORS.textSecondary,
    fontSize: 12,
    cursor: "pointer",
    textDecoration: "none",
    fontFamily: "inherit",
  };

  return (
    <div style={{ display: "flex", justifyContent: "flex-end", gap: 16, padding: "4px 0 2px" }}>
      <a
        href={path}
        style={linkStyle}
        onClick={(e) => {
          // Let Ctrl/Cmd/middle-click open a new tab as usual
          if (e.ctrlKey || e.metaKey || e.shiftKey || e.button !== 0) return;
          e.preventDefault();
          navigate(path);
        }}
      >
        Open match page &rarr;
      </a>
      <button type="button" style={linkStyle} onClick={copy}>
        {copyState === "copied" ? "Link copied" : copyState === "failed" ? "Couldn't copy" : "Copy link"}
      </button>
    </div>
  );
}

function InlineScoreboard({
  matchId,
  region,
  puuid,
  imgBase,
}: {
  matchId: string;
  region: string;
  puuid?: string;
  imgBase: string;
}) {
  const [match, setMatch] = useState<MatchDetail | null>(null);
  const [status, setStatus] = useState<"loading" | "error" | "done">("loading");

  useEffect(() => {
    let cancelled = false;
    fetchMatchDetail(matchId, region)
      .then((data) => {
        if (!cancelled) {
          setMatch(data);
          setStatus("done");
        }
      })
      .catch(() => {
        if (!cancelled) setStatus("error");
      });
    return () => { cancelled = true; };
  }, [matchId, region]);

  if (status === "loading") {
    return (
      <div style={{ padding: "16px 12px", textAlign: "center", color: COLORS.textDim, fontSize: 13 }}>
        Loading scoreboard...
      </div>
    );
  }

  if (status === "error" || !match) {
    return (
      <div style={{ padding: "12px", color: "#ef4444", fontSize: 12 }}>
        Failed to load scoreboard.
      </div>
    );
  }

  const isArena = isArenaQueue(match.queueId);

  if (isArena) {
    return (
      <div style={{ padding: "12px 0 4px" }}>
        <ArenaScoreboard
          participants={match.participants}
          imgBase={imgBase}
          highlightPuuid={puuid}
          region={region}
        />
      </div>
    );
  }

  const sortedTeams = teamsWithPlayerFirst(match, puuid);

  return (
    <div style={{ padding: "12px 0 4px" }}>
      {sortedTeams.map((team) => {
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
      })}
    </div>
  );
}

export default function MatchList({ matches, region, puuid, onLoadMore, isLoadingMore, hasMore, aiUnlocked = false, showPro = true, onShowUpgrade }: MatchListProps) {
  const ddVersion = useDdragonVersion();
  const imgBase = ddragonBase(ddVersion);
  const hasArena = matches.some((m) => isArenaQueue(m.queueId));
  const augmentIcons = useAugmentIcons(hasArena);
  const spellMap = useSummonerSpells();
  const keystoneMap = useKeystoneRunes();
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [aiMatch, setAiMatch] = useState<MatchSummary | null>(null);

  if (!matches.length) return null;

  return (
    // match-list is a size container: the team rosters show up when the list itself is wide
    <div className="match-list">
      {/* h2 under the player-name h1, styled as before (body font, h3 size) */}
      <h2 style={{ marginBottom: 12, fontSize: "1.17em", fontFamily: "inherit", letterSpacing: "normal" }}>Recent Matches</h2>

      <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
        {matches.map((m) => {
          const kda =
            m.deaths === 0
              ? "Perfect"
              : ((m.kills + m.assists) / m.deaths).toFixed(2);

          const kdaNum = m.deaths === 0 ? m.kills + m.assists : (m.kills + m.assists) / m.deaths;

          const cs =
            m.totalMinionsKilled + m.neutralMinionsKilled;

          const killParticipation =
            m.teamTotalKills > 0
              ? Math.round(
                  ((m.kills + m.assists) /
                    m.teamTotalKills) *
                    100
                )
              : 0;

          const perfTag = getPerformanceTag(
            m.kills, m.deaths, m.assists, killParticipation, m.win,
          );

          const isArena = isArenaQueue(m.queueId);
          const isWin = isArena ? (m.placement >= 1 && m.placement <= 4) : m.win;

          // Hextech: teal for wins, red for losses (gold is reserved for "you" and highlights)
          const winColor = isWin ? COLORS.teal : COLORS.loss;
          const winTextColor = winColor;
          const winText = isWin ? "Victory" : "Defeat";
          const winBg = isWin
            ? "linear-gradient(135deg, rgba(10,200,185,0.10) 0%, rgba(10,200,185,0.03) 100%)"
            : "linear-gradient(135deg, rgba(232,64,87,0.12) 0%, rgba(232,64,87,0.04) 100%)";

          const queueName =
            queueLabel(m.queueId);

          const isExpanded = expandedId === m.matchId;

          return (
            <div key={m.matchId}>
              <MatchCard winBg={winBg} winColor={winColor}>
                {/* LEFT — champion + spells/runes */}
                <div
                  style={{
                    width: 128,
                    display: "flex",
                    gap: 8,
                    alignItems: "center",
                    flexShrink: 0,
                  }}
                >
                  <div style={{ position: "relative" }}>
                    <img
                      src={championIconUrl(m.championName, imgBase)}
                      alt={m.championName}
                      width={44}
                      height={44}
                      style={{ borderRadius: "50%", border: `2px solid ${winColor}55`, display: "block" }}
                      onError={championIconOnError(m.championName)}
                    />
                    <div
                      style={{
                        position: "absolute",
                        bottom: -2,
                        left: "50%",
                        transform: "translateX(-50%)",
                        background: COLORS.pageBg,
                        fontSize: 9,
                        padding: "0 4px",
                        borderRadius: 4,
                        fontWeight: 600,
                        color: COLORS.textDim,
                        lineHeight: "14px",
                      }}
                    >
                      {m.championLevel}
                    </div>
                  </div>

                  {isArenaQueue(m.queueId) ? (
                    <div style={{ display: "grid", gridTemplateColumns: "repeat(2, 22px)", gap: 2 }}>
                      {m.augments
                        .filter((a) => a > 0)
                        .map((augId, i) => (
                       <div
                         key={i}
                         style={{
                           width: 22,
                           height: 22,
                           borderRadius: 4,
                           overflow: "hidden",
                           background: "rgba(1,10,19,0.6)",
                           border: "1px solid rgba(255,255,255,0.15)",
                           boxShadow: "0 0 6px rgba(255,255,255,0.15)",
                         }}
                       >
                          <img
                            src={augmentIcons[augId] || ""}
                            alt=""
                            width={22}
                            height={22}
                            style={{ filter: "saturate(1.4)" }}
                            onError={hideOnError}
                          />
                        </div>
                        ))}
                    </div>
                  ) : (
                    <div style={{ display: "flex", gap: 2 }}>
                      <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
                        <img
                          src={spellIconUrl(m.summoner1Id, imgBase, spellMap)}
                          alt=""
                          width={20}
                          height={20}
                          style={{ borderRadius: 3, border: "1px solid rgba(255,255,255,0.1)", background: "rgba(0,0,0,0.3)" }}
                          onError={hideOnError}
                        />
                        <img
                          src={spellIconUrl(m.summoner2Id, imgBase, spellMap)}
                          alt=""
                          width={20}
                          height={20}
                          style={{ borderRadius: 3, border: "1px solid rgba(255,255,255,0.1)", background: "rgba(0,0,0,0.3)" }}
                          onError={hideOnError}
                        />
                      </div>
                      <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
                        {m.primaryRuneId > 0 && (
                          <img
                            src={keystoneIconUrl(m.primaryRuneId, keystoneMap)}
                            alt=""
                            width={20}
                            height={20}
                            style={{ borderRadius: 3, border: "1px solid rgba(255,255,255,0.1)", background: "rgba(0,0,0,0.3)" }}
                            onError={hideOnError}
                          />
                        )}
                        {m.secondaryRuneStyleId > 0 && (
                          <img
                            src={runeStyleIconUrl(m.secondaryRuneStyleId)}
                            alt=""
                            width={20}
                            height={20}
                            style={{ borderRadius: 3, border: "1px solid rgba(255,255,255,0.1)", background: "rgba(0,0,0,0.3)" }}
                            onError={hideOnError}
                          />
                        )}
                      </div>
                    </div>
                  )}
                </div>

                {/* CENTER — KDA (primary), meta (secondary), items */}
                <div
                  style={{
                    flex: 1,
                    display: "flex",
                    flexDirection: "column",
                    gap: 4,
                    minWidth: 0,
                  }}
                >
                  <div style={{ fontSize: 21, fontWeight: 800, letterSpacing: -0.5, lineHeight: 1 }}>
                    <span style={{ color: COLORS.textPrimary }}>{m.kills}</span>
                    <span style={{ color: COLORS.textDim, fontWeight: 400 }}> / </span>
                    <span style={{ color: "#E84057" }}>{m.deaths}</span>
                    <span style={{ color: COLORS.textDim, fontWeight: 400 }}> / </span>
                    <span style={{ color: COLORS.textPrimary }}>{m.assists}</span>
                  </div>

                  <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                    <span
                      style={{
                        fontSize: 13,
                        fontWeight: 700,
                        color: kda === "Perfect" ? "#F5A623" : getKdaColor(kdaNum),
                      }}
                    >
                      {kda} KDA
                    </span>
                    {perfTag && (
                      <span
                        style={{
                          fontSize: 8,
                          fontWeight: 500,
                          padding: "1px 5px",
                          borderRadius: 3,
                          background: perfTag.color + "0d",
                          color: perfTag.color,
                          letterSpacing: 0.3,
                          textTransform: "uppercase",
                          opacity: 0.65,
                        }}
                      >
                        {perfTag.label}
                      </span>
                    )}
                  </div>

                  <span
                    style={{
                      fontSize: 10,
                      fontWeight: 600,
                      color: winTextColor,
                      opacity: 0.75,
                      textTransform: "uppercase",
                      letterSpacing: 0.5,
                    }}
                  >
                    {winText}
                  </span>

                  <div
                    style={{
                      display: "flex",
                      flexWrap: "wrap",
                      gap: "2px 7px",
                      fontSize: 10,
                      color: COLORS.textDim,
                      alignItems: "center",
                      opacity: 0.85,
                    }}
                  >
                    <span style={{ fontWeight: 500, color: COLORS.textDim }}>{queueName}</span>
                    <span>&middot;</span>
                    <span>{formatDuration(m.gameDurationSec)}</span>
                    <span>&middot;</span>
                    <span>{timeAgo(m.gameEndTimestamp)}</span>
                    <span>&middot;</span>
                    <span>P/Kill {killParticipation}%</span>
                    <span>&middot;</span>
                    <span>CS {cs}</span>
                  </div>

                  <div style={{ display: "flex", gap: 2, marginTop: 1 }}>
                    {m.items.map((itemId, i) => (
                      <ItemIcon key={i} itemId={itemId} imgBase={imgBase} />
                    ))}
                  </div>
                </div>

                {/* MIDDLE (wide cards only) — both teams, so the space isn't empty */}
                <TeamRosters match={m} imgBase={imgBase} />

                {/* RIGHT — action buttons */}
                {region && puuid && (
                  <div
                    style={{
                      display: "flex",
                      alignItems: "center",
                      flexShrink: 0,
                    }}
                  >
                    {showPro && (
                      <AiButton
                        onClick={(e) => {
                          e.stopPropagation();
                          if (aiUnlocked) {
                            setAiMatch(m);
                          } else if (onShowUpgrade) {
                            onShowUpgrade();
                          }
                        }}
                        locked={!aiUnlocked}
                      />
                    )}
                    <ChevronButton
                      expanded={isExpanded}
                      onClick={(e) => {
                        e.stopPropagation();
                        setExpandedId(isExpanded ? null : m.matchId);
                      }}
                    />
                  </div>
                )}
              </MatchCard>

              {/* Expanded section: team rosters + inline scoreboard */}
              {isExpanded && region && (
                <div
                  style={{
                    background: "rgba(10,20,40,0.97)",
                    border: `1px solid ${COLORS.divider}`,
                    borderTop: "none",
                    borderRadius: "0 0 6px 6px",
                    padding: "8px 12px",
                    marginTop: -2,
                    // The scoreboard is wider than the card on narrower screens; scroll it here
                    overflowX: "auto",
                  }}
                  data-testid="expanded-scoreboard"
                >
                  <MatchLinks matchId={m.matchId} region={region} puuid={puuid} />
                  <ScoreboardSwipeHint />
                  <InlineScoreboard
                    matchId={m.matchId}
                    region={region}
                    puuid={puuid}
                    imgBase={imgBase}
                  />
                </div>
              )}
            </div>
          );
        })}
      </div>

      {/* Load More button */}
      {onLoadMore && hasMore && (
        <div style={{ textAlign: "center", marginTop: 16 }}>
          <button
            onClick={onLoadMore}
            disabled={isLoadingMore}
            style={{
              padding: "10px 32px",
              borderRadius: 3,
              background: isLoadingMore ? "rgba(255,255,255,0.04)" : "rgba(255,255,255,0.08)",
              border: `1px solid ${COLORS.cardBorder}`,
              color: isLoadingMore ? COLORS.textDim : COLORS.textSecondary,
              cursor: isLoadingMore ? "not-allowed" : "pointer",
              fontSize: 13,
              fontWeight: 600,
              transition: "background 0.15s",
            }}
          >
            {isLoadingMore ? "Loading..." : "Load More"}
          </button>
        </div>
      )}

      {aiMatch && (
        <AiChatModal match={aiMatch} onClose={() => setAiMatch(null)} />
      )}
    </div>
  );
}
