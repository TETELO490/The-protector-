import { useEffect, useState } from 'react';
import { PersistedProtectorState, RulesConfig } from '../types';
import { SastEvaluation, isValidTimeFormat } from '../utils/sastClock';

interface SettingsViewProps {
  state: PersistedProtectorState;
  sessionEval: SastEvaluation;
  onSavePendingRules: (rules: Omit<RulesConfig, 'effectiveDateSast'>) => string;
}

export function SettingsView({ state, sessionEval, onSavePendingRules }: SettingsViewProps) {
  const seed = state.pendingRules ?? state.activeRules;

  const [propRisk, setPropRisk] = useState(String(seed.propRiskUsd));
  const [countdownMins, setCountdownMins] = useState(String(seed.countdownMinutes));
  const [londonStart, setLondonStart] = useState(seed.londonStart);
  const [londonEnd, setLondonEnd] = useState(seed.londonEnd);
  const [nyStart, setNyStart] = useState(seed.newYorkStart);
  const [nyEnd, setNyEnd] = useState(seed.newYorkEnd);
  const [setupsPerSession, setSetupsPerSession] = useState(String(seed.setupsPerSession));
  const [liveDeposits, setLiveDeposits] = useState(String(seed.liveDepositsPerSession));
  const [feedback, setFeedback] = useState<{ ok: boolean; text: string } | null>(null);

  useEffect(() => {
    const source = state.pendingRules ?? state.activeRules;
    setPropRisk(String(source.propRiskUsd));
    setCountdownMins(String(source.countdownMinutes));
    setLondonStart(source.londonStart);
    setLondonEnd(source.londonEnd);
    setNyStart(source.newYorkStart);
    setNyEnd(source.newYorkEnd);
    setSetupsPerSession(String(source.setupsPerSession));
    setLiveDeposits(String(source.liveDepositsPerSession));
  }, [state.activeRules, state.pendingRules]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const risk = Number(propRisk);
    const mins = Number(countdownMins);
    const setups = Number(setupsPerSession);
    const deposits = Number(liveDeposits);

    if (!Number.isFinite(risk) || risk < 1) {
      setFeedback({ ok: false, text: 'Prop risk limit must be at least $1.' });
      return;
    }
    if (!Number.isInteger(mins) || mins < 1 || mins > 60) {
      setFeedback({ ok: false, text: 'Countdown minutes must be a whole number between 1 and 60.' });
      return;
    }
    if (!Number.isInteger(setups) || setups < 1 || setups > 10) {
      setFeedback({ ok: false, text: 'Setups per session must be between 1 and 10.' });
      return;
    }
    if (!Number.isInteger(deposits) || deposits < 1 || deposits > 10) {
      setFeedback({ ok: false, text: 'Live deposits per session must be between 1 and 10.' });
      return;
    }
    if (
      !isValidTimeFormat(londonStart) ||
      !isValidTimeFormat(londonEnd) ||
      !isValidTimeFormat(nyStart) ||
      !isValidTimeFormat(nyEnd)
    ) {
      setFeedback({ ok: false, text: 'Session times must use HH:mm format (e.g. 08:50, 11:00).' });
      return;
    }

    const effectiveDate = onSavePendingRules({
      propRiskUsd: risk,
      countdownMinutes: mins,
      londonStart: londonStart.trim(),
      londonEnd: londonEnd.trim(),
      newYorkStart: nyStart.trim(),
      newYorkEnd: nyEnd.trim(),
      setupsPerSession: setups,
      liveDepositsPerSession: deposits,
    });
    setFeedback({
      ok: true,
      text: `Pending - Applies Tomorrow (${effectiveDate} SAST). Today's active rules remain unchanged.`,
    });
  };

  return (
    <div className="space-y-8">
      <div className="border-b border-[#283040] pb-6 space-y-2">
        <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9]">
          Rules Settings
        </h1>
        <p className="text-sm text-[#94A3B8] max-w-2xl leading-relaxed">
          Today&apos;s active rules cannot be changed today. Any update you save is stored separately as Pending and automatically takes effect tomorrow in Africa/Johannesburg time.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
        {/* Left: Read-Only Active Today */}
        <section className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-4">
          <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">Active Today (Locked)</h2>
            <span className="text-xs text-[#2ECC71] tabular-nums">{sessionEval.dateSast}</span>
          </div>

          <dl className="divide-y divide-[#283040] text-sm">
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">Prop Risk Limit</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                ${state.activeRules.propRiskUsd.toFixed(2)}
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">Countdown Minutes</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                {state.activeRules.countdownMinutes} min
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">London Session (SAST)</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                {state.activeRules.londonStart} - {state.activeRules.londonEnd}
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">New York Session (SAST)</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                {state.activeRules.newYorkStart} - {state.activeRules.newYorkEnd}
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">Setups per Session</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                {state.activeRules.setupsPerSession}
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#94A3B8]">Live Deposits per Session</dt>
              <dd className="font-mono-tabular text-[#F1F5F9]">
                {state.activeRules.liveDepositsPerSession}
              </dd>
            </div>
          </dl>

          {state.pendingRules && (
            <div className="pt-4 border-t border-[#283040] space-y-1.5">
              <p className="text-xs font-semibold text-[#FFAB40]">
                Pending - Applies Tomorrow ({state.pendingRules.effectiveDateSast} SAST)
              </p>
              <p className="text-xs text-[#CBD5E1] font-mono-tabular leading-relaxed">
                Risk ${state.pendingRules.propRiskUsd.toFixed(2)} · Timer{' '}
                {state.pendingRules.countdownMinutes}:00 · London {state.pendingRules.londonStart}-
                {state.pendingRules.londonEnd} · NY {state.pendingRules.newYorkStart}-
                {state.pendingRules.newYorkEnd} · Setups {state.pendingRules.setupsPerSession} ·
                Deposits {state.pendingRules.liveDepositsPerSession}
              </p>
            </div>
          )}
        </section>

        {/* Right: Editable Pending Rules Form */}
        <form
          onSubmit={handleSubmit}
          className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-5"
        >
          <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">Edit Rules for Tomorrow</h2>
            <span className="text-xs text-[#FFAB40]">Pending - Applies Tomorrow</span>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">Prop Risk ($)</span>
              <input
                type="number"
                step="0.01"
                min="1"
                value={propRisk}
                onChange={(e) => setPropRisk(e.target.value)}
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">Countdown Minutes</span>
              <input
                type="number"
                step="1"
                min="1"
                max="60"
                value={countdownMins}
                onChange={(e) => setCountdownMins(e.target.value)}
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">London Start (HH:mm)</span>
              <input
                type="text"
                value={londonStart}
                onChange={(e) => setLondonStart(e.target.value)}
                placeholder="08:50"
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">London End (HH:mm)</span>
              <input
                type="text"
                value={londonEnd}
                onChange={(e) => setLondonEnd(e.target.value)}
                placeholder="11:00"
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">New York Start (HH:mm)</span>
              <input
                type="text"
                value={nyStart}
                onChange={(e) => setNyStart(e.target.value)}
                placeholder="14:50"
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">New York End (HH:mm)</span>
              <input
                type="text"
                value={nyEnd}
                onChange={(e) => setNyEnd(e.target.value)}
                placeholder="16:30"
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">Setups per Session</span>
              <input
                type="number"
                step="1"
                min="1"
                max="10"
                value={setupsPerSession}
                onChange={(e) => setSetupsPerSession(e.target.value)}
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>

            <label className="space-y-1.5 text-xs">
              <span className="text-[#94A3B8] font-medium block">Live Deposits per Session</span>
              <input
                type="number"
                step="1"
                min="1"
                max="10"
                value={liveDeposits}
                onChange={(e) => setLiveDeposits(e.target.value)}
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>
          </div>

          {feedback && (
            <p
              className={`text-xs font-medium ${
                feedback.ok ? 'text-[#FFAB40]' : 'text-[#FF4D4F]'
              }`}
            >
              {feedback.text}
            </p>
          )}

          <button
            type="submit"
            className="min-h-[48px] w-full px-5 py-2.5 rounded-lg bg-[#FF5722] text-white text-sm font-semibold hover:bg-[#F4511E] transition-colors cursor-pointer"
          >
            Save Pending Rules for Tomorrow
          </button>
        </form>
      </div>
    </div>
  );
}
