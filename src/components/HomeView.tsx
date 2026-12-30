import { AccountMode, PersistedProtectorState, UNKNOWN_MT5_TEXT } from '../types';
import { SastEvaluation, formatCountdown } from '../utils/sastClock';

interface HomeViewProps {
  state: PersistedProtectorState;
  sessionEval: SastEvaluation;
  onChooseAccountMode: (mode: AccountMode) => void;
  onOpenSettings: () => void;
  onOpenLive: () => void;
  onOpenSetup: () => void;
}

export function HomeView({
  state,
  sessionEval,
  onChooseAccountMode,
  onOpenSettings,
  onOpenLive,
  onOpenSetup,
}: HomeViewProps) {
  const modeLabel =
    state.accountMode === 'PROP_FIRM'
      ? 'PROP FIRM'
      : state.accountMode === 'LIVE_ACCOUNT'
        ? 'LIVE ACCOUNT'
        : 'Not Chosen';

  const isClosed = sessionEval.sessionType === 'CLOSED';
  const needsModeChoice = !isClosed && state.accountMode === 'NONE';
  const missingCorePerms =
    !state.permissions.accessibilityEnabled || !state.permissions.overlayGranted;

  const protectionStatus = state.testingBypassEnabled
    ? 'Testing Bypass ON'
    : missingCorePerms
      ? 'Permissions Required'
      : isClosed
        ? 'MT5 Locked — Outside Session'
        : 'Active Watching';

  return (
    <div className="space-y-8">
      {/* Hero Header */}
      <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between border-b border-[#283040] pb-6">
        <div className="space-y-2">
          <div className="text-xs text-[#94A3B8] tabular-nums">
            {sessionEval.dateSast} · Africa/Johannesburg (SAST) · Live device clock
          </div>
          <h1 className="text-3xl md:text-4xl font-bold tracking-tight text-[#F1F5F9] [text-wrap:balance]">
            The Protector 🔥
          </h1>
        </div>

        <div className="flex flex-col items-start lg:items-end gap-1">
          <span className="text-xs text-[#94A3B8]">Current SAST Time</span>
          <span className="text-3xl md:text-4xl font-bold font-mono-tabular text-[#FFAB40] tracking-tight">
            {sessionEval.timeSast}
          </span>
        </div>
      </div>

      {/* Warning Notice if Core Permissions Off */}
      {missingCorePerms && !state.testingBypassEnabled && (
        <div className="rounded-xl bg-[#1B1416] border border-[#FF4D4F]/45 p-5 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div className="space-y-1">
            <h2 className="text-sm font-semibold text-[#FF4D4F]">
              Accessibility Service or Overlay permission is OFF
            </h2>
            <p className="text-xs text-[#CBD5E1] leading-relaxed">
              The native Android app blocks protection until both Accessibility Service and Display Over Other Apps are enabled.
            </p>
          </div>
          <button
            type="button"
            onClick={onOpenSetup}
            className="min-h-[44px] px-4 py-2 rounded-lg bg-[#FF5722] text-white text-xs font-semibold hover:bg-[#F4511E] whitespace-nowrap shrink-0 cursor-pointer"
          >
            Open Setup
          </button>
        </div>
      )}

      {/* Primary Session KPI Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-5 space-y-1.5">
          <div className="text-xs text-[#94A3B8]">Current Session</div>
          <div
            className={`text-2xl font-bold tracking-tight ${
              isClosed ? 'text-[#FF4D4F]' : 'text-[#2ECC71]'
            }`}
          >
            {sessionEval.sessionLabel}
          </div>
          <div className="text-xs text-[#64748B] tabular-nums">
            {isClosed ? 'MT5 access blocked' : 'Session window open'}
          </div>
        </div>

        <div className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-5 space-y-1.5">
          <div className="text-xs text-[#94A3B8]">Account Mode</div>
          <div
            className={`text-2xl font-bold tracking-tight ${
              state.accountMode === 'PROP_FIRM'
                ? 'text-[#FF5722]'
                : state.accountMode === 'LIVE_ACCOUNT'
                  ? 'text-[#38BDF8]'
                  : 'text-[#CBD5E1]'
            }`}
          >
            {modeLabel}
          </div>
          <div className="text-xs text-[#64748B]">
            {state.accountMode === 'NONE'
              ? 'Chosen once per session'
              : 'Locked for this session'}
          </div>
        </div>

        <div className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-5 space-y-1.5">
          <div className="text-xs text-[#94A3B8]">Next Session</div>
          <div className="text-2xl font-bold font-mono-tabular text-[#F1F5F9]">
            {formatCountdown(sessionEval.nextSessionCountdownSeconds)}
          </div>
          <div className="text-xs text-[#64748B] truncate">{sessionEval.nextSessionLabel}</div>
        </div>

        <div className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-5 space-y-1.5">
          <div className="text-xs text-[#94A3B8]">Protection Status</div>
          <div
            className={`text-lg font-bold leading-snug ${
              state.testingBypassEnabled
                ? 'text-[#FFAB40]'
                : missingCorePerms || isClosed
                  ? 'text-[#FFAB40]'
                  : 'text-[#2ECC71]'
            }`}
          >
            {protectionStatus}
          </div>
          <div className="text-xs text-[#64748B] tabular-nums">
            {state.testingBypassEnabled
              ? 'Logs & locks paused for testing'
              : Object.values(state.guardControls).some((c) => c.pendingOff)
                ? 'Tier 1 pending change active'
                : 'Anti-bypass lock armed'}
          </div>
        </div>
      </div>

      {state.multiAccountModeEnabled && (
        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-5 space-y-3">
          <div className="flex items-center justify-between gap-4 border-b border-[#283040] pb-2.5">
            <h2 className="text-xs font-semibold uppercase tracking-wide text-[#94A3B8]">
              Multi-Account Status
            </h2>
            <span className="text-xs font-mono-tabular font-bold text-[#FFAB40]">
              {state.registeredAccounts.length} registered
            </span>
          </div>
          <div className="divide-y divide-[#283040]">
            {state.registeredAccounts.map((acc) => {
              const riskLabel =
                acc.riskPerSetupUsd != null
                  ? `$${acc.riskPerSetupUsd.toFixed(0)}/setup`
                  : `$${state.activeRules.propRiskUsd.toFixed(0)} def`;
              return (
                <div key={acc.accountNumber} className="py-2 flex items-center justify-between gap-4 text-sm">
                  <span className="font-mono-tabular text-[#F1F5F9]">
                    {acc.label
                      ? `${acc.accountNumber} (${acc.label}) • ${riskLabel}`
                      : `${acc.accountNumber} • ${riskLabel}`}
                  </span>
                  <span
                    className={`text-xs font-bold font-mono-tabular ${
                      acc.lockedThisSession ? 'text-[#FF4D4F]' : 'text-[#2ECC71]'
                    }`}
                  >
                    {acc.lockedThisSession ? 'LOCKED' : 'ACTIVE'}
                  </span>
                </div>
              );
            })}
          </div>
        </section>
      )}

      {/* Main 2-Column Content Split */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-stretch">
        {/* Left: Real MT5 Snapshot (STRICTLY UNKNOWN in web browser) */}
        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 flex flex-col justify-between gap-6">
          <div className="space-y-4">
            <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
              <h2 className="text-base font-semibold text-[#F1F5F9]">MT5 Screen Reading</h2>
              <span className="text-xs font-medium text-[#FFAB40]">Unreadable on web</span>
            </div>

            <div className="space-y-2 py-2">
              <p className="text-lg font-semibold font-mono text-[#FFAB40]">
                {UNKNOWN_MT5_TEXT}
              </p>
              <p className="text-sm text-[#94A3B8] leading-relaxed">
                This app never invents balances, floating PnL, or trades. Real account reading only runs on your Android phone via the Accessibility Service watching MetaTrader 5.
              </p>
            </div>

            <dl className="divide-y divide-[#283040] text-sm">
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Balance</dt>
                <dd className="font-mono-tabular text-[#CBD5E1] text-xs">{UNKNOWN_MT5_TEXT}</dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Equity</dt>
                <dd className="font-mono-tabular text-[#CBD5E1] text-xs">{UNKNOWN_MT5_TEXT}</dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Floating PnL</dt>
                <dd className="font-mono-tabular text-[#CBD5E1] text-xs">{UNKNOWN_MT5_TEXT}</dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Open Positions</dt>
                <dd className="font-mono-tabular text-[#CBD5E1] text-xs">{UNKNOWN_MT5_TEXT}</dd>
              </div>
            </dl>
          </div>

          <button
            type="button"
            onClick={onOpenLive}
            className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#1B202B] border border-[#283040] text-sm font-medium text-[#F1F5F9] hover:border-[#FF5722] transition-colors cursor-pointer"
          >
            Inspect Live MT5 Reader
          </button>
        </section>

        {/* Right: Active Rules & Session Mode Prompt */}
        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 flex flex-col justify-between gap-6">
          <div className="space-y-4">
            <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
              <h2 className="text-base font-semibold text-[#F1F5F9]">Active Rules Today</h2>
              <span className="text-xs text-[#94A3B8] tabular-nums">
                {sessionEval.dateSast} · Locked
              </span>
            </div>

            <dl className="divide-y divide-[#283040] text-sm">
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">London Session (SAST)</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.londonStart} - {state.activeRules.londonEnd}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">New York Session (SAST)</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.newYorkStart} - {state.activeRules.newYorkEnd}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Hard SL Countdown Trigger</dt>
                <dd className="font-mono-tabular text-[#FFAB40]">
                  -${state.activeRules.propRiskUsd.toFixed(2)} ({state.activeRules.countdownMinutes}:00 timer)
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Prop Setups per Session</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.setupsPerSession}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Live Deposits per Session</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.liveDepositsPerSession}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Ratio (Split)</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.ratioFirstPct}/{state.activeRules.ratioSecondPct}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">FOMO Protection</dt>
                <dd
                  className={`font-mono-tabular ${
                    state.fomoPendingOff
                      ? 'text-[#FFAB40]'
                      : state.fomoProtectionEnabled
                        ? 'text-[#2ECC71]'
                        : 'text-[#94A3B8]'
                  }`}
                >
                  {state.fomoPendingOff
                    ? `ON (Pending OFF ${state.fomoPendingOffDateSast})`
                    : state.fomoProtectionEnabled
                      ? 'ON'
                      : 'OFF'}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Entry Zone Distance</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.riskDistance ?? 'Not set'}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Opening Price</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.openingPrice ?? 'Not set'}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Lot Size Rule</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.defaultLotSize ?? 'Not set'}
                </dd>
              </div>
              <div className="py-2.5 flex items-center justify-between gap-4">
                <dt className="text-[#94A3B8]">Prop Firm Mode</dt>
                <dd className="font-mono-tabular text-[#F1F5F9]">
                  {state.activeRules.propFirmModeEnabled ? 'ON' : 'OFF'}
                </dd>
              </div>
            </dl>

            {Object.values(state.pendingTier2Items).length > 0 && (
              <div className="rounded-lg bg-[#1F1A12] border border-[#FFAB40]/35 px-4 py-3 text-xs text-[#FFAB40] space-y-1">
                {Object.values(state.pendingTier2Items).map((item) =>
                  item ? (
                    <div key={item.key}>
                      Pending {item.label}: {item.displayValue} | Applies: {item.appliesLabelSast}
                    </div>
                  ) : null
                )}
              </div>
            )}
            {state.pendingSessionTimes && (
              <div className="rounded-lg bg-[#1F1A12] border border-[#FF4D4F]/35 px-4 py-3 text-xs text-[#FFAB40]">
                Pending Session Times: London {state.pendingSessionTimes.londonStart}-{state.pendingSessionTimes.londonEnd}, NY{' '}
                {state.pendingSessionTimes.newYorkStart}-{state.pendingSessionTimes.newYorkEnd} | Applies:{' '}
                {state.pendingSessionTimes.appliesLabelSast}.
              </div>
            )}

            {needsModeChoice && (
              <div className="pt-2 space-y-2.5">
                <p className="text-xs font-medium text-[#CBD5E1]">
                  What are you trading this session? Choice locks until the next session.
                </p>
                <div className="grid grid-cols-2 gap-3">
                  <button
                    type="button"
                    onClick={() => onChooseAccountMode('PROP_FIRM')}
                    className="min-h-[44px] px-4 py-2 rounded-lg bg-[#FF5722] text-white text-xs font-semibold hover:bg-[#F4511E] transition-colors cursor-pointer"
                  >
                    PROP FIRM
                  </button>
                  <button
                    type="button"
                    onClick={() => onChooseAccountMode('LIVE_ACCOUNT')}
                    className="min-h-[44px] px-4 py-2 rounded-lg bg-[#1E88E5] text-white text-xs font-semibold hover:bg-[#1976D2] transition-colors cursor-pointer"
                  >
                    LIVE ACCOUNT
                  </button>
                </div>
              </div>
            )}
          </div>

          <button
            type="button"
            onClick={onOpenSettings}
            className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#FF5722] text-sm font-semibold text-white hover:bg-[#F4511E] transition-colors cursor-pointer"
          >
            Edit Rules
          </button>
        </section>
      </div>
    </div>
  );
}
