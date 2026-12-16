export interface TaxCalculation {
  baseAmount: number;
  taxRate: number;
  taxAmount: number;
  totalWithTax: number;
  taxFreeEligible: boolean;
}

export function calculateJapanTax(
  amount: number,
  rate: 0.08 | 0.1 = 0.1,
  isTaxIncluded = false,
): TaxCalculation {
  const safe = Number.isFinite(amount) && amount > 0 ? amount : 0;
  if (isTaxIncluded) {
    const baseAmount = Math.round(safe / (1 + rate));
    const taxAmount = Math.round(safe - baseAmount);
    return {
      baseAmount,
      taxRate: rate,
      taxAmount,
      totalWithTax: Math.round(safe),
      taxFreeEligible: baseAmount >= 5000,
    };
  }
  const taxAmount = Math.round(safe * rate);
  return {
    baseAmount: Math.round(safe),
    taxRate: rate,
    taxAmount,
    totalWithTax: Math.round(safe + taxAmount),
    taxFreeEligible: safe >= 5000,
  };
}

export interface EraConversion {
  gregorianYear: number;
  eraName: "令和" | "平成" | "昭和" | "大正" | "明治";
  eraCode: "R" | "H" | "S" | "T" | "M";
  eraYear: number;
  displayJa: string;
}

const ERAS: Array<{
  name: EraConversion["eraName"];
  code: EraConversion["eraCode"];
  startYear: number;
}> = [
  { name: "令和", code: "R", startYear: 2019 },
  { name: "平成", code: "H", startYear: 1989 },
  { name: "昭和", code: "S", startYear: 1926 },
  { name: "大正", code: "T", startYear: 1912 },
  { name: "明治", code: "M", startYear: 1868 },
];

export function gregorianToJapaneseEra(year: number): EraConversion | null {
  for (const era of ERAS) {
    if (year >= era.startYear) {
      const eraYear = year - era.startYear + 1;
      return {
        gregorianYear: year,
        eraName: era.name,
        eraCode: era.code,
        eraYear,
        displayJa: `${era.name}${eraYear === 1 ? "元" : eraYear}年`,
      };
    }
  }
  return null;
}

export function japaneseEraToGregorian(
  eraName: EraConversion["eraName"],
  eraYear: number,
): number | null {
  const era = ERAS.find((e) => e.name === eraName);
  if (!era || eraYear < 1) return null;
  return era.startYear + eraYear - 1;
}

export interface AreaConversion {
  sqm: number;
  tsubo: number;
  tatamiEdo: number;
}

export function convertAreaFromSqm(sqm: number): AreaConversion {
  const safe = Number.isFinite(sqm) && sqm >= 0 ? sqm : 0;
  return {
    sqm: Number(safe.toFixed(2)),
    tsubo: Number((safe / 3.305785).toFixed(2)),
    tatamiEdo: Number((safe / 1.548).toFixed(2)),
  };
}

export function convertAreaFromTatami(tatami: number): AreaConversion {
  return convertAreaFromSqm(tatami * 1.548);
}

export interface KanaEntry {
  hiragana: string;
  katakana: string;
  romaji: string;
  row: string;
}

export const KANA_TABLE: KanaEntry[] = [
  { hiragana: "あ", katakana: "ア", romaji: "a", row: "あ" },
  { hiragana: "い", katakana: "イ", romaji: "i", row: "あ" },
  { hiragana: "う", katakana: "ウ", romaji: "u", row: "あ" },
  { hiragana: "え", katakana: "エ", romaji: "e", row: "あ" },
  { hiragana: "お", katakana: "オ", romaji: "o", row: "あ" },
  { hiragana: "か", katakana: "カ", romaji: "ka", row: "か" },
  { hiragana: "き", katakana: "キ", romaji: "ki", row: "か" },
  { hiragana: "く", katakana: "ク", romaji: "ku", row: "か" },
  { hiragana: "け", katakana: "ケ", romaji: "ke", row: "か" },
  { hiragana: "こ", katakana: "コ", romaji: "ko", row: "か" },
  { hiragana: "さ", katakana: "サ", romaji: "sa", row: "さ" },
  { hiragana: "し", katakana: "シ", romaji: "shi", row: "さ" },
  { hiragana: "す", katakana: "ス", romaji: "su", row: "さ" },
  { hiragana: "せ", katakana: "セ", romaji: "se", row: "さ" },
  { hiragana: "そ", katakana: "ソ", romaji: "so", row: "さ" },
  { hiragana: "た", katakana: "タ", romaji: "ta", row: "た" },
  { hiragana: "ち", katakana: "チ", romaji: "chi", row: "た" },
  { hiragana: "つ", katakana: "ツ", romaji: "tsu", row: "た" },
  { hiragana: "て", katakana: "テ", romaji: "te", row: "た" },
  { hiragana: "と", katakana: "ト", romaji: "to", row: "た" },
  { hiragana: "な", katakana: "ナ", romaji: "na", row: "な" },
  { hiragana: "に", katakana: "ニ", romaji: "ni", row: "な" },
  { hiragana: "ぬ", katakana: "ヌ", romaji: "nu", row: "な" },
  { hiragana: "ね", katakana: "ネ", romaji: "ne", row: "な" },
  { hiragana: "の", katakana: "ノ", romaji: "no", row: "な" },
  { hiragana: "は", katakana: "ハ", romaji: "ha", row: "は" },
  { hiragana: "ひ", katakana: "ヒ", romaji: "hi", row: "は" },
  { hiragana: "ふ", katakana: "フ", romaji: "fu", row: "は" },
  { hiragana: "へ", katakana: "ヘ", romaji: "he", row: "は" },
  { hiragana: "ほ", katakana: "ホ", romaji: "ho", row: "は" },
  { hiragana: "ま", katakana: "マ", romaji: "ma", row: "ま" },
  { hiragana: "み", katakana: "ミ", romaji: "mi", row: "ま" },
  { hiragana: "む", katakana: "ム", romaji: "mu", row: "ま" },
  { hiragana: "め", katakana: "メ", romaji: "me", row: "ま" },
  { hiragana: "も", katakana: "モ", romaji: "mo", row: "ま" },
  { hiragana: "や", katakana: "ヤ", romaji: "ya", row: "や" },
  { hiragana: "ゆ", katakana: "ユ", romaji: "yu", row: "や" },
  { hiragana: "よ", katakana: "ヨ", romaji: "yo", row: "や" },
  { hiragana: "ら", katakana: "ラ", romaji: "ra", row: "ら" },
  { hiragana: "り", katakana: "リ", romaji: "ri", row: "ら" },
  { hiragana: "る", katakana: "ル", romaji: "ru", row: "ら" },
  { hiragana: "れ", katakana: "レ", romaji: "re", row: "ら" },
  { hiragana: "ろ", katakana: "ロ", romaji: "ro", row: "ら" },
  { hiragana: "わ", katakana: "ワ", romaji: "wa", row: "わ" },
  { hiragana: "を", katakana: "ヲ", romaji: "wo", row: "わ" },
  { hiragana: "ん", katakana: "ン", romaji: "n", row: "わ" },
];

export interface CommunicationCard {
  id: string;
  category: "dietary" | "konbini" | "daily" | "medical";
  titleZh: string;
  japaneseText: string;
  furiganaHint: string;
}

export const DEFAULT_COMMUNICATION_CARDS: CommunicationCard[] = [
  {
    id: "card-no-raw",
    category: "dietary",
    titleZh: "不吃生食 / 请做熟",
    japaneseText: "生ものは食べられません。よく火を通してください。",
    furiganaHint: "なまものは たべられません。よく ひを とおして ください。",
  },
  {
    id: "card-konbini-bag",
    category: "konbini",
    titleZh: "需要购物袋并加热",
    japaneseText: "袋を一枚ください。あと、お弁当を温めてください。",
    furiganaHint: "ふくろを いちまい ください。あと、おべんとうを あたためて ください。",
  },
  {
    id: "card-tax-free",
    category: "daily",
    titleZh: "请问可以免税吗？",
    japaneseText: "免税（Tax-Free）の手続きをお願いできますか？",
    furiganaHint: "めんぜいの てつづきを おねがい できますか？",
  },
  {
    id: "card-slow-ja",
    category: "daily",
    titleZh: "请说慢一点",
    japaneseText: "日本語があまり得意ではないので、もう少しゆっくり話していただけますか？",
    furiganaHint: "にほんごが あまり とくいではないので、もうすこし ゆっくり はなして いただけますか？",
  },
  {
    id: "card-medical-allergy",
    category: "medical",
    titleZh: "药物/食物过敏提醒",
    japaneseText: "アレルギーがあります。成分を確認させてください。",
    furiganaHint: "あれるぎーが あります。せいぶんを かくにんさせて ください。",
  },
];

export interface EmergencyContact {
  number: string;
  titleZh: string;
  titleJa: string;
  description: string;
}

export const EMERGENCY_CONTACTS: EmergencyContact[] = [
  { number: "110", titleZh: "报警（警察）", titleJa: "警察", description: "交通事故、失窃、紧急治安求助" },
  { number: "119", titleZh: "急救 / 火警", titleJa: "救急・消防", description: "突发重病、受伤、火灾救援" },
  { number: "#7119", titleZh: "急救安心咨询", titleJa: "救急安心センター", description: "不确定是否需要叫救护车时 24h 咨询" },
  { number: "#9110", titleZh: "警察非紧急咨询", titleJa: "警察相談専用電話", description: "非紧急纠纷、防诈骗咨询" },
  { number: "050-3816-2787", titleZh: "观光厅多语言热线", titleJa: "Japan Visitor Hotline", description: "24 小时中文/英文旅行与灾害应急支援" },
];
