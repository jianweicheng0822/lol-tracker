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
  compare: { stat: "damage" | "gold" | "deaths"; opponent: string; mine: number; theirs: number } | null;
  killer: string | null;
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

export const ROAST_TEXT = {
  en: {
    threw: "Threw the game", carried: "Got carried", fed: "Fed", tried: "Tried their best", deaths: "Deaths",
    yourGame: "Your game", close: "Close", again: "Play again", back: "Back to match", mute: "Mute", unmute: "Unmute",
    itsYou: "It was you! ", stat: { damage: "Damage", gold: "Gold", deaths: "Deaths" },
    loading: "The AI is going through the evidence...",
    byAi: (n: number) => `The AI looked up ${n} things before deciding. Just for fun.`,
    byRules: "Judged by the stats this time. Just for fun.",
    failed: "The judge is out for lunch. Please try again in a minute.",
  },
  zh: {
    threw: "最坑", carried: "躺赢", fed: "送人头", tried: "尽力了", deaths: "阵亡",
    yourGame: "你这局", close: "关闭", again: "再来一遍", back: "回到战绩", mute: "静音", unmute: "开声音",
    itsYou: "就是你！", stat: { damage: "伤害", gold: "经济", deaths: "死亡" },
    loading: "AI 正在翻这局的证据……",
    byAi: (n: number) => `AI 查了 ${n} 次资料才下的结论，仅供娱乐。`,
    byRules: "这次是按数据判的，仅供娱乐。",
    failed: "法官吃饭去了，过一分钟再试。",
  },
};

/** What the announcer says while the verdict is being made. */
export function introLines(lang: RoastLang, myChampion: string | null, minutes: number, win: boolean): [string, string] {
  if (lang === "zh") {
    return [
      `来，看看这一局。${myChampion ? `你玩的${myChampion}，` : ""}${minutes}分钟，${win ? "赢了" : "输了"}。`,
      win ? "那这局躺赢的是谁呢？" : "那这局最坑的是谁呢？",
    ];
  }
  return [
    `Alright, let's look at this one. ${myChampion ? `You played ${myChampion}. ` : ""}${minutes} minutes. ${win ? "A win." : "A loss."}`,
    win ? "So who got carried?" : "So who threw this game?",
  ];
}
