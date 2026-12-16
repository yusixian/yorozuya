import {
  DEFAULT_COMMUNICATION_CARDS,
  EMERGENCY_CONTACTS,
  KANA_TABLE,
  calculateJapanTax,
  convertAreaFromSqm,
  gregorianToJapaneseEra,
  type CommunicationCard,
} from "@yorozuya/core";
import { Calculator, Maximize2, PhoneCall, X } from "lucide-react";
import { useState } from "react";

export function PocketPage() {
  const [price, setPrice] = useState("5500");
  const [taxRate, setTaxRate] = useState<0.08 | 0.1>(0.1);
  const [taxIncluded, setTaxIncluded] = useState(false);
  const [jpyPerCny, setJpyPerCny] = useState("21.5");
  const [yearInput, setYearInput] = useState("2026");
  const [sqmInput, setSqmInput] = useState("25");
  const [activeCard, setActiveCard] = useState<CommunicationCard | null>(null);

  const amount = Number(price) || 0;
  const tax = calculateJapanTax(amount, taxRate, taxIncluded);
  const rateCny = Number(jpyPerCny) || 21.5;
  const cnyApprox = (tax.totalWithTax / rateCny).toFixed(2);
  const era = gregorianToJapaneseEra(Number(yearInput) || 2026);
  const area = convertAreaFromSqm(Number(sqmInput) || 0);

  return (
    <div className="h-full overflow-y-auto bg-[var(--bg-canvas)] p-6">
      <div className="mx-auto max-w-5xl space-y-6">
        <header>
          <h1 className="text-lg font-semibold">便携离线小工具（Pocket）</h1>
          <p className="text-xs text-[var(--ink-secondary)]">
            全部由 <code>@yorozuya/core</code> 离线计算，PWA 安装后无网环境下随时可用。
          </p>
        </header>

        {/* Bright communication cards */}
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <h2 className="mb-3 text-sm font-semibold">大字亮屏沟通卡（点击全屏展示给店员/医生）</h2>
          <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
            {DEFAULT_COMMUNICATION_CARDS.map((card) => (
              <button
                key={card.id}
                type="button"
                onClick={() => setActiveCard(card)}
                className="flex flex-col justify-between rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-3.5 text-left transition hover:border-[var(--accent-primary)]"
              >
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-[var(--accent-primary)]">
                    {card.titleZh}
                  </span>
                  <Maximize2 className="h-3.5 w-3.5 text-[var(--ink-muted)]" />
                </div>
                <p className="mt-2 text-sm font-medium">{card.japaneseText}</p>
              </button>
            ))}
          </div>
        </section>

        <div className="grid gap-4 md:grid-cols-2">
          {/* Tax & FX */}
          <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
            <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold">
              <Calculator className="h-4 w-4 text-[var(--accent-primary)]" />
              日本消费税 &amp; 汇率速算
            </h2>
            <div className="grid grid-cols-2 gap-2.5">
              <div>
                <label className="text-[11px] text-[var(--ink-muted)]">日元金额（JPY）</label>
                <input
                  value={price}
                  onChange={(e) => setPrice(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="text-[11px] text-[var(--ink-muted)]">汇率（1 CNY = ? JPY）</label>
                <input
                  value={jpyPerCny}
                  onChange={(e) => setJpyPerCny(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                />
              </div>
            </div>
            <div className="mt-3 flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => setTaxRate(0.1)}
                className={`rounded-lg px-3 py-1 text-xs ${taxRate === 0.1 ? "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]" : "bg-[var(--bg-elevated)]"}`}
              >
                标准 10%
              </button>
              <button
                type="button"
                onClick={() => setTaxRate(0.08)}
                className={`rounded-lg px-3 py-1 text-xs ${taxRate === 0.08 ? "bg-[var(--accent-primary)] text-[var(--accent-primary-ink)]" : "bg-[var(--bg-elevated)]"}`}
              >
                轻减 8%（外带食品）
              </button>
              <button
                type="button"
                onClick={() => setTaxIncluded((v) => !v)}
                className="rounded-lg border border-[var(--border-hairline)] px-3 py-1 text-xs"
              >
                输入为：{taxIncluded ? "含税价" : "税抜价"}
              </button>
            </div>
            <div className="mt-4 grid grid-cols-3 gap-2 rounded-xl bg-[var(--bg-canvas)] p-3 text-center">
              <div>
                <div className="text-[11px] text-[var(--ink-muted)]">税抜</div>
                <div className="font-mono text-sm font-semibold">¥{tax.baseAmount}</div>
              </div>
              <div>
                <div className="text-[11px] text-[var(--ink-muted)]">含税总价</div>
                <div className="font-mono text-sm font-semibold text-[var(--accent-primary)]">
                  ¥{tax.totalWithTax}
                </div>
              </div>
              <div>
                <div className="text-[11px] text-[var(--ink-muted)]">约合人民币</div>
                <div className="font-mono text-sm font-semibold">¥{cnyApprox}</div>
              </div>
            </div>
            <p className="mt-2 text-xs text-[var(--ink-secondary)]">
              {tax.taxFreeEligible ? "✅ 已达 5,000 日元免税门槛" : "未满 5,000 日元免税门槛"}
            </p>
          </section>

          {/* Era & Area */}
          <section className="space-y-4 rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
            <div>
              <h2 className="mb-2 text-sm font-semibold">和历换算（西历 ↔ 令和/平成/昭和）</h2>
              <div className="flex items-center gap-3">
                <input
                  value={yearInput}
                  onChange={(e) => setYearInput(e.target.value)}
                  className="w-28 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                />
                <span className="text-sm font-semibold text-[var(--accent-primary)]">
                  {era ? `${era.displayJa}（${era.eraCode}${era.eraYear}）` : "超出换算范围"}
                </span>
              </div>
            </div>
            <div className="border-t border-[var(--border-hairline)] pt-4">
              <h2 className="mb-2 text-sm font-semibold">租房面积换算（㎡ / 坪 / 畳）</h2>
              <div className="flex items-center gap-3">
                <input
                  value={sqmInput}
                  onChange={(e) => setSqmInput(e.target.value)}
                  className="w-28 rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] px-3 py-2 text-sm"
                />
                <span className="text-xs text-[var(--ink-secondary)]">
                  ㎡ ＝ <b>{area.tsubo}</b> 坪 ＝ <b>{area.tatamiEdo}</b> 畳（江户间）
                </span>
              </div>
            </div>
          </section>
        </div>

        {/* Emergency Contacts */}
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold">
            <PhoneCall className="h-4 w-4 text-[var(--accent-secondary)]" />
            在日应急求助电话
          </h2>
          <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
            {EMERGENCY_CONTACTS.map((c) => (
              <div
                key={c.number}
                className="rounded-xl border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-3"
              >
                <div className="flex items-baseline justify-between">
                  <span className="text-sm font-semibold">{c.titleZh}</span>
                  <span className="font-mono text-base font-bold text-[var(--accent-secondary)]">
                    {c.number}
                  </span>
                </div>
                <p className="mt-1 text-xs text-[var(--ink-muted)]">{c.description}</p>
              </div>
            ))}
          </div>
        </section>

        {/* Kana quick reference */}
        <section className="rounded-2xl border border-[var(--border-hairline)] bg-[var(--bg-surface)] p-5">
          <h2 className="mb-3 text-sm font-semibold">五十音速查（平假名 / 片假名 / 罗马音）</h2>
          <div className="grid grid-cols-5 gap-2 sm:grid-cols-10">
            {KANA_TABLE.map((k) => (
              <div
                key={k.romaji}
                className="rounded-lg border border-[var(--border-hairline)] bg-[var(--bg-canvas)] p-2 text-center"
              >
                <div className="text-sm font-semibold">
                  {k.hiragana} <span className="text-[var(--accent-primary)]">{k.katakana}</span>
                </div>
                <div className="text-[11px] text-[var(--ink-muted)]">{k.romaji}</div>
              </div>
            ))}
          </div>
        </section>
      </div>

      {/* Fullscreen Communication Card Modal */}
      {activeCard && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-6"
          onClick={() => setActiveCard(null)}
        >
          <div
            className="relative w-full max-w-2xl rounded-3xl bg-[#FAF6EE] p-10 text-[#1F1D1A] shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={() => setActiveCard(null)}
              className="absolute top-5 right-5 rounded-full bg-black/10 p-2"
            >
              <X className="h-5 w-5" />
            </button>
            <div className="text-sm font-semibold text-[#C84B31]">{activeCard.titleZh}</div>
            <div className="mt-4 text-3xl leading-relaxed font-bold sm:text-4xl">
              {activeCard.japaneseText}
            </div>
            <div className="mt-4 text-base text-[#5C554A]">{activeCard.furiganaHint}</div>
          </div>
        </div>
      )}
    </div>
  );
}
