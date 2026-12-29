import { MT5_PACKAGE_NAME, PersistedProtectorState, UNKNOWN_MT5_TEXT } from '../types';

interface Mt5LiveViewProps {
  state: PersistedProtectorState;
}

export function Mt5LiveView({ state }: Mt5LiveViewProps) {
  return (
    <div className="space-y-8">
      <div className="border-b border-[#283040] pb-6 space-y-2">
        <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9]">
          Live MT5 Reader
        </h1>
        <p className="text-sm text-[#94A3B8]">
          Target Android package · <span className="font-mono text-[#E2E8F0]">{MT5_PACKAGE_NAME}</span>
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-stretch">
        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-4">
          <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">Account Metrics</h2>
            <span className="text-xs text-[#FFAB40]">Accessibility Only</span>
          </div>

          <dl className="divide-y divide-[#283040] text-sm">
            {[
              'Balance',
              'Equity',
              'Margin',
              'Free Margin',
              'Floating PnL',
              'Open Positions Count',
            ].map((label) => (
              <div key={label} className="py-3 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">{label}</dt>
                <dd className="font-mono text-xs text-[#FFAB40]">{UNKNOWN_MT5_TEXT}</dd>
              </div>
            ))}
          </dl>
        </section>

        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-4">
          <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">Open Positions</h2>
            <span className="text-xs text-[#94A3B8]">
              Trigger threshold -${state.activeRules.propRiskUsd.toFixed(2)}
            </span>
          </div>

          <div className="py-6 space-y-3">
            <p className="text-base font-mono font-semibold text-[#FFAB40]">
              {UNKNOWN_MT5_TEXT}
            </p>
            <p className="text-sm text-[#94A3B8] leading-relaxed">
              Web browsers cannot access another Android app&apos;s Accessibility tree. Once installed on your phone, The Protector reads real MT5 Trade tab rows directly for symbol, buy/sell side, lot size, floating profit, S/L, and T/P.
            </p>
          </div>

          <div className="pt-4 border-t border-[#283040] space-y-2 text-xs text-[#94A3B8]">
            <p className="font-semibold text-[#E2E8F0]">Automatic Discipline Rules Enforced on Android</p>
            <p>
              • Prop Firm: blocks a 2nd setup and locks MT5 until next session after trade closes.
            </p>
            <p>
              • Live Account: 1 deposit per session; locks on 2nd deposit or blown account.
            </p>
            <p>
              • -{`$${state.activeRules.propRiskUsd.toFixed(0)}`} rule: triggers vibration, sound, and a non-cancellable {state.activeRules.countdownMinutes}:00 countdown banner, then enters Monitor Lock Mode if still open.
            </p>
            <p>
              • Monitor Lock Mode: allows watching charts, tightening SL, and closing trades, while blocking New Order screens.
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
