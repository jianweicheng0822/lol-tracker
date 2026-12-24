/**
 * @file RoastShow.tsx
 * @description Full-screen "Who threw?" show for one match: an announcer reads the AI's verdict
 *   while the worst player, the feeder and the one who tried get their scenes.
 * @module frontend.components
 */
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { fetchRoast } from "../api";
import type { MatchDetail } from "../types";
import { championIconUrl, ddragonBase, useDdragonVersion } from "../utils/ddragon";
import { championDisplayName, useChampionNames } from "../utils/champion";
import {
  caseName, deathPauseMs, deathPins, fillChampions, introLines, lineupTitle, ROAST_TEXT, savedRoastLang, saveRoastLang,
  type Roast, type RoastDeath, type RoastLang, type RoastPick,
} from "../utils/roast";
import { ZH_NICKNAMES } from "../utils/championNicknames";
import { RoastAudio } from "../utils/roastAudio";
import { useBodyScrollLock } from "../hooks/useBodyScrollLock";
import "./RoastShow.css";

type Props = {
  match: MatchDetail;
  region: string;
  /** The player whose page this came from; empty when opened from a plain link. */
  puuid: string;
  onClose: () => void;
};

type Scene =
  /** The team lined up as suspects; `lit` is who the light is on, or -1 while they walk in. */
  | { kind: "lineup"; lit: number }
  | { kind: "worst" | "tried"; roast: Roast }
  /** The case report; `closed` once it has been stamped. */
  | { kind: "finale"; roast: Roast; closed: boolean }
  /** `shown` counts the deaths revealed so far. */
  | { kind: "feeder"; pick: RoastPick; shown: number }
  | { kind: "error" };

const wait = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));
const art = (kind: "splash" | "loading", champion: string) =>
  `url(https://ddragon.leagueoflegends.com/cdn/img/champion/${kind}/${champion}_0.jpg)`;

const mapUrl = (version: string) => `${ddragonBase(version)}/map/map11.png`;

/** DDragon key → Chinese name (阿狸). DDragon's zh_CN puts it in `title`; `name` is the epithet. Nicknames win. */
async function loadChineseNames(version: string): Promise<Record<string, string>> {
  try {
    const res = await fetch(`https://ddragon.leagueoflegends.com/cdn/${version}/data/zh_CN/champion.json`);
    const { data } = (await res.json()) as { data: Record<string, { title: string }> };
    return { ...Object.fromEntries(Object.entries(data).map(([key, champion]) => [key, champion.title])), ...ZH_NICKNAMES };
  } catch {
    return ZH_NICKNAMES; // English names are fine for the rest
  }
}

export default function RoastShow({ match, region, puuid, onClose }: Props) {
  useBodyScrollLock();
  const version = useDdragonVersion();
  const englishNames = useChampionNames();
  const [chineseNames, setChineseNames] = useState<Record<string, string>>({});
  const [lang, setLang] = useState<RoastLang>(savedRoastLang);
  const [muted, setMuted] = useState(false);
  const [scene, setScene] = useState<Scene>({ kind: "lineup", lit: -1 });
  const [caption, setCaption] = useState("");
  const [audio] = useState(() => new RoastAudio());
  const closeRef = useRef<HTMLButtonElement>(null);
  /** Goes up whenever the show restarts or closes; an older run sees that and stops. */
  const run = useRef(0);
  const verdict = useRef<Promise<Roast> | null>(null);

  const me = match.participants.find((p) => p.puuid === puuid);
  const team = useMemo(() => {
    const teamId = me?.teamId ?? match.teams.find((t) => !t.win)?.teamId ?? 100;
    return match.participants.filter((p) => p.teamId === teamId);
  }, [match, me]);
  const win = team[0]?.win ?? false;
  const teamKills = (ours: boolean) => match.participants
    .filter((p) => (p.teamId === team[0]?.teamId) === ours).reduce((sum, p) => sum + p.kills, 0);
  const killScore = `${teamKills(true)}:${teamKills(false)}`;
  const minutes = Math.floor(match.gameDurationSec / 60);
  const text = ROAST_TEXT[lang];
  const [title, note] = lineupTitle(lang, minutes, win);

  // The show runs for a minute; names that load meanwhile should be used without restarting it
  const nameOf = useCallback(
    (key: string) => (lang === "zh" && chineseNames[key]) || championDisplayName(key, englishNames),
    [lang, chineseNames, englishNames],
  );
  const latestNameOf = useRef(nameOf);
  useEffect(() => { latestNameOf.current = nameOf; }, [nameOf]);

  const play = useCallback(async () => {
    const mine = ++run.current;
    const stopped = () => mine !== run.current;
    const t = ROAST_TEXT[lang];
    audio.hush();
    verdict.current ??= fetchRoast(match.matchId, region, puuid);
    const loading = verdict.current;
    let roast: Roast | null = null;
    let failed = false;
    loading.then((r) => { roast = r; }, () => { failed = true; });

    // Read directly: state set during this run may not have rendered yet
    let zhNames: Record<string, string> = {};
    const name = (key: string) => zhNames[key] ?? latestNameOf.current(key);
    const say = async (line: string) => {
      setCaption(line);
      await audio.speak(line, lang);
    };
    const reveal = async (kind: "worst" | "tried", r: Roast, pick: RoastPick) => {
      setScene({ kind, roast: r });
      const isMe = me?.championName === pick.champion;
      await say((kind === "worst" && isMe ? t.itsYou : "") + fillChampions(pick.line[lang], name));
    };

    setScene({ kind: "lineup", lit: -1 });
    setCaption("");
    // Let the Chinese names arrive first; they're cached after the first time
    if (lang === "zh") {
      const loaded = loadChineseNames(version).then((names) => {
        zhNames = names;
        if (!stopped()) setChineseNames(names);
      });
      await Promise.race([loaded, wait(1200)]);
    }
    if (stopped()) return;
    for (const line of introLines(lang, !!me, minutes, win)) {
      if (stopped()) return;
      await say(line);
    }

    // Drum roll until the verdict is in
    let lit = 0;
    for (; !roast && !failed; lit++) {
      if (stopped()) return;
      setCaption(t.loading);
      setScene({ kind: "lineup", lit: lit % 5 });
      audio.tick();
      await wait(190);
    }
    if (stopped()) return;
    if (!roast) {
      verdict.current = null; // so trying again asks again
      setCaption(t.failed);
      setScene({ kind: "error" });
      return;
    }
    const r: Roast = roast;
    if (r.feeder?.deathLog.length) new Image().src = mapUrl(version); // ready before its scene
    setCaption("");
    // Slow down and land on the culprit
    const target = team.findIndex((p) => p.championName === r.worst.champion);
    const total = 20 + ((((target - lit - 20) % 5) + 5) % 5);
    for (let i = 0; i <= total; i++) {
      if (stopped()) return;
      setScene({ kind: "lineup", lit: (lit + i) % 5 });
      audio.tick();
      await wait(55 + (i / total) ** 3 * 330);
    }
    if (stopped()) return;

    audio.slam();
    await reveal("worst", r, r.worst);
    if (stopped()) return;
    if (r.feeder) {
      const pick = r.feeder;
      const total = pick.deathLog.length || pick.deaths;
      setScene({ kind: "feeder", pick, shown: 0 });
      const spoken = say(fillChampions(pick.line[lang], name));
      await wait(500);
      for (let i = 0; i < total; i++) {
        if (stopped()) return;
        setScene({ kind: "feeder", pick, shown: i + 1 });
        audio.pop(i);
        await wait(deathPauseMs(i));
      }
      await Promise.all([spoken, wait(900)]);
      if (stopped()) return;
    }
    audio.chime();
    await reveal("tried", r, r.tried);
    if (stopped()) return;
    setScene({ kind: "finale", roast: r, closed: false });
    await say(fillChampions(r.outro[lang], name));
    if (stopped()) return;
    audio.slam();
    setScene({ kind: "finale", roast: r, closed: true });
  }, [audio, lang, match, me, minutes, puuid, region, team, version, win]);

  const stop = useCallback(() => {
    run.current++;
    audio.hush();
  }, [audio]);

  useEffect(() => {
    const timer = setTimeout(() => void play(), 0);
    return () => {
      clearTimeout(timer);
      stop();
    };
  }, [play, stop]);

  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null;
    closeRef.current?.focus();
    return () => {
      audio.close();
      opener?.focus();
    };
  }, [audio]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const toggleMute = () => {
    audio.muted = !muted;
    if (!muted) audio.hush();
    setMuted(!muted);
  };
  const switchLang = () => {
    const next = lang === "en" ? "zh" : "en";
    saveRoastLang(next);
    setLang(next); // restarts the show, with the same verdict
  };

  const icon = (champion: string) => championIconUrl(champion, ddragonBase(version));
  const finished = scene.kind === "error" || (scene.kind === "finale" && scene.closed);

  return (
    <div className={`roast roast--${lang}`} role="dialog" aria-modal="true" aria-label={win ? "Who got carried?" : "Who threw?"}>
      <div className={`roast__stage${scene.kind === "worst" ? " roast__stage--shake" : ""}`} key={scene.kind}>
        {scene.kind === "lineup" && (
          <>
            <div className="roast__wall" />
            <h2 className="roast__title">{title}<small>{note}</small></h2>
            <div className={`roast__lineup${scene.lit >= 0 ? " is-searching" : ""}`}>
              {team.map((p, i) => (
                <div
                  key={p.puuid || p.championName}
                  className={`roast__suspect${scene.lit === i ? " is-on" : ""}`}
                  style={{ animationDelay: `${0.7 + i * 0.28}s` }}
                >
                  <div style={{ backgroundImage: art("loading", p.championName) }} />
                  <p>{nameOf(p.championName)}<small>{p === me ? text.you : `#${i + 1}`}</small></p>
                </div>
              ))}
            </div>
            <div className="roast__flash" />
          </>
        )}

        {scene.kind === "finale" && (
          <CaseReport roast={scene.roast} closed={scene.closed} killScore={killScore} viewer={me?.championName} lang={lang}
            title={caseName(lang, minutes, win)} nameOf={nameOf} />
        )}

        {scene.kind === "worst" && (
          <>
            <div className="roast__bg roast__bg--slam" style={{ backgroundImage: art("splash", scene.roast.worst.champion) }} />
            <div className="roast__shade roast__shade--red" />
            <div className="roast__stamp">{scene.roast.win ? text.carried : text.threw}</div>
            {scene.roast.worst.compare && <Bars pick={scene.roast.worst} icon={icon} label={text.stat[scene.roast.worst.compare.stat]} />}
          </>
        )}

        {scene.kind === "feeder" && (
          <Feeder pick={scene.pick} shown={scene.shown} icon={icon} nameOf={nameOf} text={text} mapUrl={mapUrl(version)} />
        )}

        {scene.kind === "tried" && (
          <>
            <div className="roast__bg" style={{ backgroundImage: art("splash", scene.roast.tried.champion) }} />
            <div className="roast__shade roast__shade--gold" />
            <Ring percent={scene.roast.tried.killParticipation} />
            <div className="roast__stamp roast__stamp--gold">{text.tried}</div>
          </>
        )}
      </div>

      <p className={`roast__caption${finished || scene.kind === "finale" ? " roast__caption--raised" : ""}`} aria-live="polite">{caption}</p>

      {finished && (
        <div className="roast__end">
          <button className="roast__primary" onClick={() => void play()}>{text.again}</button>
          <button onClick={onClose}>{text.back}</button>
        </div>
      )}
      <div className="roast__controls">
        <button onClick={switchLang} lang={lang === "en" ? "zh" : "en"}>{lang === "en" ? "中文" : "English"}</button>
        <button onClick={toggleMute}>{muted ? text.unmute : text.mute}</button>
        <button ref={closeRef} onClick={onClose}>{text.close}</button>
        {(scene.kind === "lineup" || finished) && <p>{text.moreLanguages}</p>}
      </div>
    </div>
  );
}

/** The last scene: who did it, who helped, who walks free, and the number that proves it. */
function CaseReport({ roast, closed, killScore, viewer, lang, title, nameOf }: {
  roast: Roast;
  closed: boolean;
  /** For verdicts without evidence, e.g. "38:29". */
  killScore: string;
  /** The viewer's champion, if they played in this match. */
  viewer: string | undefined;
  lang: RoastLang;
  title: string;
  nameOf: (champion: string) => string;
}) {
  const text = ROAST_TEXT[lang];
  const evidence = roast.evidence ?? { label: { en: ROAST_TEXT.en.kills, zh: ROAST_TEXT.zh.kills }, value: killScore };
  const rows = [
    { pick: roast.worst, role: text.guilty },
    { pick: roast.feeder, role: text.accomplice },
    { pick: roast.tried, role: text.released },
  ];
  return (
    <>
      <div className="roast__desk" />
      <div className="roast__report">
        <h2>{text.report}<small>{title}</small></h2>
        <ul>
          {rows.map(({ pick, role }, i) => pick && (
            <li key={role} className={i === 0 ? "is-guilty" : undefined} style={{ animationDelay: `${0.6 + i * 0.4}s` }}>
              <div style={{ backgroundImage: art("loading", pick.champion) }} />
              <em>{role}</em>
              <p>
                <strong>{nameOf(pick.champion)}{pick.champion === viewer && ` (${text.you})`}</strong>
                {pick.charge ? fillChampions(pick.charge[lang], nameOf)
                  : text.record(`${pick.kills}/${pick.deaths}/${pick.assists}`, pick.killParticipation)}
              </p>
            </li>
          ))}
        </ul>
        <div className="roast__evidence">
          <span>{text.evidence}<small>{evidence.label[lang]}</small></span>
          <b>{evidence.value}</b>
        </div>
        {closed && <div className="roast__closed">{text.closed}</div>}
      </div>
    </>
  );
}

/** The worst player's worst stat next to their lane opponent's. */
function Bars({ pick, icon, label }: { pick: RoastPick; icon: (champion: string) => string; label: string }) {
  const { opponent, mine, theirs } = pick.compare!;
  const max = Math.max(mine, theirs, 1);
  const rows = [{ champion: pick.champion, value: mine }, { champion: opponent, value: theirs }];
  return (
    <div className="roast__bars">
      <p>{label}</p>
      {rows.map(({ champion, value }, i) => (
        <div key={i}>
          <img src={icon(champion)} alt="" />
          <i style={{ width: `${(value / max) * 72}%` }} />
          {value >= 1000 ? `${(value / 1000).toFixed(1)}k` : value}
        </div>
      ))}
    </div>
  );
}

/** Every death lands on the map where it happened, while the kill feed next to it says who did it. */
function Feeder({ pick, shown, icon, nameOf, text, mapUrl }: {
  pick: RoastPick;
  shown: number;
  icon: (champion: string) => string;
  nameOf: (champion: string) => string;
  text: (typeof ROAST_TEXT)[RoastLang];
  mapUrl: string;
}) {
  const pins = useMemo(() => deathPins(pick.deathLog), [pick]);
  const total = pick.deathLog.length || pick.deaths;
  const deaths = pick.deathLog.slice(0, shown);
  const isSolo = (death: RoastDeath) => death.killer !== null && death.helpers.length === 0;
  const portrait = icon(pick.champion);
  return (
    <>
      <div className="roast__bg roast__bg--dark" style={{ backgroundImage: art("splash", pick.champion) }} />
      <div className="roast__shade roast__shade--red" />
      <div className="roast__fed">
        {pick.deathLog.length > 0 && (
          <div className="roast__map" style={{ backgroundImage: `url(${mapUrl})` }} aria-hidden="true">
            <svg viewBox="0 0 100 100">
              <polyline points={pins.slice(0, shown).map((pin) => `${pin.left},${pin.top}`).join(" ")} />
            </svg>
            {deaths.map((death, i) => (
              <div
                key={i}
                className={`roast__pin${i === shown - 1 || shown === total ? " is-lit" : ""}${isSolo(death) ? " is-solo" : ""}`}
                style={{ left: `${pins[i].left}%`, top: `${pins[i].top}%` }}
              >
                <img src={portrait} alt="" />
                <b>{i + 1}</b>
              </div>
            ))}
          </div>
        )}
        <div className="roast__panel">
          <div className="roast__toll">
            <img src={portrait} alt="" style={{ filter: `grayscale(${shown / Math.max(1, total)})` }} />
            <p>{nameOf(pick.champion)} {text.deaths}</p>
            <strong key={shown}>{shown}</strong>
          </div>
          <ol className="roast__feed">
            {deaths.map((death, i) => (
              <li key={i} className={isSolo(death) ? "is-solo" : undefined}>
                <i>{i + 1}</i>
                <time>{Math.floor(death.second / 60)}:{String(death.second % 60).padStart(2, "0")}</time>
                {death.killer && <img src={icon(death.killer)} alt="" />}
                <span>{death.killer ? nameOf(death.killer) : text.executed}</span>
                {isSolo(death) && <em>{text.solo}</em>}
                {death.helpers.map((helper) => <img key={helper} className="roast__helper" src={icon(helper)} alt="" />)}
                <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 4l13 13M20 4L7 17M4 15l5 5M20 15l-5 5" /></svg>
                <img src={portrait} alt="" />
              </li>
            ))}
          </ol>
        </div>
      </div>
    </>
  );
}

/** Kill participation as a ring that fills up. */
function Ring({ percent }: { percent: number }) {
  const length = 2 * Math.PI * 45;
  return (
    <svg className="roast__ring" viewBox="0 0 100 100" role="img" aria-label={`${percent}% kill participation`}>
      <circle cx="50" cy="50" r="45" stroke="rgba(255,255,255,0.15)" />
      <circle className="roast__ring-fill" cx="50" cy="50" r="45" transform="rotate(-90 50 50)"
        strokeDasharray={`${(length * percent) / 100} ${length}`} />
      <text x="50" y="58">{percent}%</text>
    </svg>
  );
}
