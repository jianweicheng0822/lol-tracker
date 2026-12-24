/**
 * @file roast.ts
 * @description Text helpers for the "Who threw?" show: champion names, intro lines, speakable text.
 * @module frontend.utils
 */
import type { MatchDetail } from "../types";

export type RoastLang = "en" | "zh";

type Line = { en: string; zh: string };

export type RoastPick = {
  champion: string;
  kills: number;
  deaths: number;
  assists: number;
  killParticipation: number;
  line: Line;
  /** What the case report says about them; null when nobody wrote one. */
  charge: Line | null;
  compare: { stat: "damage" | "gold" | "deaths"; opponent: string; mine: number; theirs: number } | null;
  /** Every death in order; only filled for the feeder, and empty when Riot had no timeline. */
  deathLog: RoastDeath[];
};

export type RoastDeath = {
  second: number;
  /** Null when a tower, minions or monsters did it. */
  killer: string | null;
  /** Enemies who assisted; empty means a solo kill. */
  helpers: string[];
  /** Riot's map units: (0, 0) is the blue base corner. */
  x: number;
  y: number;
};

/** The verdict on one team, returned by POST /api/roast. Lines name champions as "{MonkeyKing}". */
export type Roast = {
  matchId: string;
  teamId: number;
  win: boolean;
  source: "ai" | "rules";
  worst: RoastPick;
  feeder: RoastPick | null;
  tried: RoastPick;
  outro: Line;
  /** The number the outro is about; null in older verdicts. */
  evidence: { label: Line; value: string } | null;
  /** What the AI looked up, e.g. "compare_lane:Ahri". */
  steps: string[];
};

// Same limits as MatchFacts.unsupportedReason in the backend
const ROASTABLE_QUEUES = new Set([400, 420, 430, 440, 480, 490, 700]);
const MIN_DURATION_SEC = 600;

/** Whether the match can be judged: a normal or ranked 5v5 on Summoner's Rift that wasn't a remake. */
export function isRoastable(match: MatchDetail): boolean {
  return ROASTABLE_QUEUES.has(match.queueId) && match.gameDurationSec >= MIN_DURATION_SEC;
}

const LANG_KEY = "lol_tracker_roast_lang";

export function savedRoastLang(): RoastLang {
  return localStorage.getItem(LANG_KEY) === "zh" ? "zh" : "en";
}

export function saveRoastLang(lang: RoastLang) {
  localStorage.setItem(LANG_KEY, lang);
}

/** Replace "{MonkeyKing}" with the champion's name in the viewer's language. */
export function fillChampions(text: string, nameOf: (key: string) => string): string {
  return text.replace(/\{([^{}]+)\}/g, (_, key: string) => nameOf(key));
}

/** Rewrite what a voice would stumble over: "1/9/2" and "10.5k". */
export function speakable(text: string, lang: RoastLang): string {
  return text
    .replace(/(\d+)\/(\d+)\/(\d+)/g, lang === "zh" ? "$1杀$2死$3助攻" : "$1, $2 and $3")
    .replace(/(\d+(?:\.\d+)?)k\b/gi, (_, n: string) => (lang === "zh" ? String(Math.round(Number(n) * 1000)) : `${n} thousand`));
}

/** Pause after death number `index`: the first ones land slowly, then they come faster. */
export function deathPauseMs(index: number): number {
  return index < 2 ? 620 : Math.max(280, 520 - index * 30);
}

/** Pins closer than this, in percent of the map, would hide each other's numbers. */
const PIN_GAP = 8;

/** Where to pin each death, in percent from the map's top left. Deaths in one spot are moved apart. */
export function deathPins(deaths: RoastDeath[]): { left: number; top: number }[] {
  const pins: { left: number; top: number }[] = [];
  const inside = (percent: number) => Math.min(96, Math.max(4, percent));
  for (const { x, y } of deaths) {
    // Summoner's Rift spans about -120..14870 by -120..14980, with y pointing up
    const left = inside((x + 120) / 149.9);
    const top = inside(100 - (y + 120) / 151);
    let spot = { left, top };
    const free = () => pins.every((pin) => Math.hypot(pin.left - spot.left, pin.top - spot.top) >= PIN_GAP - 0.01);
    for (let step = 0; !free() && step < 120; step++) {
      const radius = PIN_GAP * (1 + Math.floor(step / 12) * 0.75);
      const angle = (step % 12) * (Math.PI / 6);
      spot = { left: inside(left + radius * Math.cos(angle)), top: inside(top + radius * Math.sin(angle)) };
    }
    pins.push(spot);
  }
  return pins;
}

export const ROAST_TEXT = {
  en: {
    threw: "Threw the game", carried: "Got carried", tried: "Tried their best", deaths: "deaths", solo: "Solo kill", executed: "Executed",
    you: "You", moreLanguages: "More languages in development", close: "Close", again: "Play again", back: "Back to match", mute: "Mute", unmute: "Unmute",
    itsYou: "It was you! ", stat: { damage: "Damage", gold: "Gold", deaths: "Deaths" },
    record: (kda: string, percent: number) => `${kda}, in on ${percent}% of the kills`,
    report: "Case report", evidence: "Key evidence", kills: "Kills", closed: "Closed", guilty: "Guilty", accomplice: "Accomplice", released: "Released",
    loading: "The AI is going through the evidence...",
    failed: "The judge is out for lunch. Please try again in a minute.",
  },
  zh: {
    threw: "最坑", carried: "躺赢", tried: "尽力了", deaths: "阵亡", solo: "单杀", executed: "被处决",
    you: "你", moreLanguages: "其他语言正在开发中", close: "关闭", again: "再来一遍", back: "回到战绩", mute: "静音", unmute: "开声音",
    itsYou: "就是你！", stat: { damage: "伤害", gold: "经济", deaths: "死亡" },
    record: (kda: string, percent: number) => `${kda}，${percent}%的人头有份`,
    report: "破案报告", evidence: "关键证据", kills: "人头比", closed: "结案", guilty: "主犯", accomplice: "从犯", released: "无罪释放",
    loading: "AI 正在翻这局的证据……",
    failed: "法官吃饭去了，过一分钟再试。",
  },
};

/** What the announcer says while the team lines up and the verdict is being made. */
export function introLines(lang: RoastLang, viewerPlayed: boolean, minutes: number, win: boolean): string[] {
  if (lang === "zh") {
    return [
      `来，这局的嫌疑人都到齐了${viewerPlayed ? "，你也在" : ""}。`,
      `${minutes}分钟，${win ? "赢了" : "输了"}。`,
      win ? "谁躺赢的，自己站出来。" : "谁干的，自己站出来。",
    ];
  }
  return [
    `Alright, the suspects are all here.${viewerPlayed ? " That includes you." : ""}`,
    `${minutes} minutes. ${win ? "A win." : "A loss."}`,
    win ? "Whoever got carried, step forward." : "Whoever threw this, step forward.",
  ];
}

/** What the closing report calls this game. */
export function caseName(lang: RoastLang, minutes: number, win: boolean): string {
  if (lang === "zh") return `${minutes} 分钟 · ${win ? "集体躺赢案" : "水晶死亡案"}`;
  return `${minutes} minutes · ${win ? "The free ride" : "Death of a Nexus"}`;
}

/** The heading above the lineup. */
export function lineupTitle(lang: RoastLang, minutes: number, win: boolean): [title: string, note: string] {
  if (lang === "zh") {
    return win ? ["本局躺赢嫌疑人", `${minutes} 分钟，赢了，但有人是躺着来的`]
      : ["本局嫌疑人", `案发时长 ${minutes} 分钟，水晶已确认死亡`];
  }
  return win ? ["The suspected passengers", `${minutes} minutes. Somebody got carried the whole way.`]
    : ["The suspects", `${minutes} minutes. One dead Nexus.`];
}
