import { useEffect, useState } from 'react';
import { PendingTier2Item, PersistedProtectorState, Tier2FieldKey } from '../types';
import { formatCountdown, isValidTimeFormat } from '../utils/sastClock';

interface SettingsViewProps {
  state: PersistedProtectorState;
  trustedNowMs: number;
  onSaveTier2Setting: (key: Tier2FieldKey, value: number | boolean | null) => { ok: boolean; message: string };
  onCancelPendingTier2Setting: (key: Tier2FieldKey) => void;
  onSaveSessionTimes: (payload: {
    londonStart: string;
    londonEnd: string;
    newYorkStart: string;
    newYorkEnd: string;
  }) => { ok: boolean; message: string };
  onCancelPendingSessionTimes: () => void;
}

export function SettingsView({
  state,
  trustedNowMs,
  onSaveTier2Setting,
  onCancelPendingTier2Setting,
  onSaveSessionTimes,
  onCancelPendingSessionTimes,
}: SettingsViewProps) {
  const active = state.activeRules;
  const pending = state.pendingTier2Items;
  const pendingT1 = state.pendingSessionTimes;
  const londonLabel = active.londonStart || '08:50';

  const [defaultLotSize, setDefaultLotSize] = useState(
    pending.defaultLotSize
      ? pending.defaultLotSize.value != null
        ? String(pending.defaultLotSize.value)
        : ''
      : active.defaultLotSize != null
        ? String(active.defaultLotSize)
        : ''
  );
  const [propRisk, setPropRisk] = useState(
    String(typeof pending.propRiskUsd?.value === 'number' ? pending.propRiskUsd.value : active.propRiskUsd)
  );
  const [countdownMins, setCountdownMins] = useState(
    String(typeof pending.countdownMinutes?.value === 'number' ? pending.countdownMinutes.value : active.countdownMinutes)
  );
  const [liveDeposits, setLiveDeposits] = useState(
    String(
      typeof pending.liveDepositsPerSession?.value === 'number'
        ? pending.liveDepositsPerSession.value
        : active.liveDepositsPerSession
    )
  );
  const [propFirmMode, setPropFirmMode] = useState(
    typeof pending.propFirmModeEnabled?.value === 'boolean'
      ? pending.propFirmModeEnabled.value
      : active.propFirmModeEnabled
  );

  const [londonStart, setLondonStart] = useState(pendingT1?.londonStart ?? active.londonStart);
  const [londonEnd, setLondonEnd] = useState(pendingT1?.londonEnd ?? active.londonEnd);
  const [nyStart, setNyStart] = useState(pendingT1?.newYorkStart ?? active.newYorkStart);
  const [nyEnd, setNyEnd] = useState(pendingT1?.newYorkEnd ?? active.newYorkEnd);

  const [feedbackMap, setFeedbackMap] = useState<Partial<Record<Tier2FieldKey, { ok: boolean; text: string }>>>({});
  const [tier1Feedback, setTier1Feedback] = useState<{ ok: boolean; text: string } | null>(null);

  useEffect(() => {
    const p = pending.defaultLotSize;
    setDefaultLotSize(
      p ? (p.value != null ? String(p.value) : '') : active.defaultLotSize != null ? String(active.defaultLotSize) : ''
    );
  }, [active.defaultLotSize, pending.defaultLotSize]);

  useEffect(() => {
    setPropRisk(String(typeof pending.propRiskUsd?.value === 'number' ? pending.propRiskUsd.value : active.propRiskUsd));
  }, [active.propRiskUsd, pending.propRiskUsd]);

  useEffect(() => {
    setCountdownMins(
      String(typeof pending.countdownMinutes?.value === 'number' ? pending.countdownMinutes.value : active.countdownMinutes)
    );
  }, [active.countdownMinutes, pending.countdownMinutes]);

  useEffect(() => {
    setLiveDeposits(
      String(
        typeof pending.liveDepositsPerSession?.value === 'number'
          ? pending.liveDepositsPerSession.value
          : active.liveDepositsPerSession
      )
    );
  }, [active.liveDepositsPerSession, pending.liveDepositsPerSession]);

  useEffect(() => {
    setPropFirmMode(
      typeof pending.propFirmModeEnabled?.value === 'boolean'
        ? pending.propFirmModeEnabled.value
        : active.propFirmModeEnabled
    );
  }, [active.propFirmModeEnabled, pending.propFirmModeEnabled]);

  useEffect(() => {
    setLondonStart(pendingT1?.londonStart ?? active.londonStart);
    setLondonEnd(pendingT1?.londonEnd ?? active.londonEnd);
    setNyStart(pendingT1?.newYorkStart ?? active.newYorkStart);
    setNyEnd(pendingT1?.newYorkEnd ?? active.newYorkEnd);
  }, [active.londonStart, active.londonEnd, active.newYorkStart, active.newYorkEnd, pendingT1]);

  const setFieldFeedback = (key: Tier2FieldKey, ok: boolean, text: string) => {
    setFeedbackMap((prev) => ({ ...prev, [key]: { ok, text } }));
  };

  const t1RemSec = pendingT1 ? Math.max(0, Math.ceil((pendingT1.appliesAtEpochMs - trustedNowMs) / 1000)) : 0;

  return (
    <div className="space-y-8">
      <div className="border-b border-[#283040] pb-6 space-y-2">
        <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9]">
          Rules Settings
        </h1>
        <p className="text-sm text-[#CBD5E1] max-w-2xl leading-relaxed">
          Every setting is editable at any time — no unlock windows and no confirmation step. Press Save to start its pending countdown; the new value applies automatically when due. Opening/entry rules live on the FOMO page.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
        {/* TIER 2: Auto-applies next London start */}
        <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#FFAB40]/40 p-6 space-y-5">
          <div className="space-y-1 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#FFAB40]">
              Tier 2 — Risk &amp; Account Rules (Next London {londonLabel} SAST)
            </h2>
            <p className="text-xs text-[#CBD5E1] leading-relaxed">
              Saved before {londonLabel} SAST applies today. Saved during/after London applies tomorrow {londonLabel} SAST. Never NY, never mid-session.
            </p>
          </div>

          <SettingRowCard
            title="Lot Size Rule"
            activeValue={active.defaultLotSize != null ? String(active.defaultLotSize) : 'Not set'}
            pendingItem={pending.defaultLotSize}
            trustedNowMs={trustedNowMs}
            feedback={feedbackMap.defaultLotSize}
            onCancel={() => onCancelPendingTier2Setting('defaultLotSize')}
            onSave={() => {
              const trim = defaultLotSize.trim();
              const val = trim === '' ? null : Number(trim);
              if (trim !== '' && (!Number.isFinite(val) || (val as number) <= 0)) {
                setFieldFeedback('defaultLotSize', false, 'Lot size must be greater than 0.');
                return;
              }
              const res = onSaveTier2Setting('defaultLotSize', val);
              setFieldFeedback('defaultLotSize', res.ok, res.message);
            }}
          >
            <input
              type="number"
              step="any"
              min="0.001"
              placeholder="Not set"
              value={defaultLotSize}
              onChange={(e) => setDefaultLotSize(e.target.value)}
              className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
          </SettingRowCard>

          <SettingRowCard
            title="Risk Amount / SL Warning Threshold ($)"
            activeValue={`$${active.propRiskUsd.toFixed(2)}`}
            pendingItem={pending.propRiskUsd}
            trustedNowMs={trustedNowMs}
            feedback={feedbackMap.propRiskUsd}
            onCancel={() => onCancelPendingTier2Setting('propRiskUsd')}
            onSave={() => {
              const val = Number(propRisk);
              if (!Number.isFinite(val) || val < 1) {
                setFieldFeedback('propRiskUsd', false, 'Risk / SL threshold must be at least $1.');
                return;
              }
              const res = onSaveTier2Setting('propRiskUsd', val);
              setFieldFeedback('propRiskUsd', res.ok, res.message);
            }}
          >
            <input
              type="number"
              step="0.01"
              min="1"
              value={propRisk}
              onChange={(e) => setPropRisk(e.target.value)}
              className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
          </SettingRowCard>

          <SettingRowCard
            title="SL Warning Countdown Timer (minutes)"
            activeValue={`${active.countdownMinutes} min`}
            pendingItem={pending.countdownMinutes}
            trustedNowMs={trustedNowMs}
            feedback={feedbackMap.countdownMinutes}
            onCancel={() => onCancelPendingTier2Setting('countdownMinutes')}
            onSave={() => {
              const val = Number(countdownMins);
              if (!Number.isInteger(val) || val < 1 || val > 60) {
                setFieldFeedback('countdownMinutes', false, 'SL timer must be a whole number between 1 and 60.');
                return;
              }
              const res = onSaveTier2Setting('countdownMinutes', val);
              setFieldFeedback('countdownMinutes', res.ok, res.message);
            }}
          >
            <input
              type="number"
              step="1"
              min="1"
              max="60"
              value={countdownMins}
              onChange={(e) => setCountdownMins(e.target.value)}
              className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
          </SettingRowCard>

          <SettingRowCard
            title="Live Deposits per Session"
            activeValue={`${active.liveDepositsPerSession}`}
            pendingItem={pending.liveDepositsPerSession}
            trustedNowMs={trustedNowMs}
            feedback={feedbackMap.liveDepositsPerSession}
            onCancel={() => onCancelPendingTier2Setting('liveDepositsPerSession')}
            onSave={() => {
              const val = Number(liveDeposits);
              if (!Number.isInteger(val) || val < 1 || val > 10) {
                setFieldFeedback('liveDepositsPerSession', false, 'Live deposits must be between 1 and 10.');
                return;
              }
              const res = onSaveTier2Setting('liveDepositsPerSession', val);
              setFieldFeedback('liveDepositsPerSession', res.ok, res.message);
            }}
          >
            <input
              type="number"
              step="1"
              min="1"
              max="10"
              value={liveDeposits}
              onChange={(e) => setLiveDeposits(e.target.value)}
              className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
          </SettingRowCard>

          <SettingRowCard
            title="Prop Firm Mode"
            activeValue={active.propFirmModeEnabled ? 'ON' : 'OFF'}
            pendingItem={pending.propFirmModeEnabled}
            trustedNowMs={trustedNowMs}
            feedback={feedbackMap.propFirmModeEnabled}
            onCancel={() => onCancelPendingTier2Setting('propFirmModeEnabled')}
            onSave={() => {
              const res = onSaveTier2Setting('propFirmModeEnabled', propFirmMode);
              setFieldFeedback('propFirmModeEnabled', res.ok, res.message);
            }}
          >
            <div className="flex items-center justify-between gap-4 rounded-lg bg-[#090B0F] border border-[#283040] px-3 py-2.5">
              <span className="text-xs text-[#CBD5E1]">
                {propFirmMode
                  ? 'ON — Prompts Prop Firm or Live Account each session'
                  : 'OFF — Sessions auto-lock to Live Account'}
              </span>
              <button
                type="button"
                role="switch"
                aria-checked={propFirmMode}
                onClick={() => setPropFirmMode((v) => !v)}
                className={`min-h-[34px] px-4 rounded-lg text-xs font-bold transition-colors cursor-pointer shrink-0 ${
                  propFirmMode
                    ? 'bg-[#FF5722] text-white'
                    : 'bg-[#1B202B] text-[#CBD5E1] border border-[#283040]'
                }`}
              >
                {propFirmMode ? 'ON' : 'OFF'}
              </button>
            </div>
          </SettingRowCard>
        </section>

        {/* TIER 1: Session Times — ALWAYS EDITABLE, AUTO-APPLIES EXACTLY 24H AFTER SAVE */}
        <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#FF4D4F]/50 p-6 space-y-5">
          <div className="space-y-1 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#FF4D4F]">
              Tier 1 — Session Times (Auto-applies 24h after Save)
            </h2>
            <p className="text-xs text-[#CBD5E1] leading-relaxed">
              Type new London/NY times anytime and press Save. The 24-hour countdown starts immediately and the new times apply automatically when it reaches 00:00:00 — no unlock window, no confirm step.
            </p>
          </div>

          <div className="rounded-lg bg-[#0C0E12]/75 border border-[#283040] p-4 space-y-3">
            <div className="space-y-1">
              <div className="text-xs font-mono-tabular text-[#2ECC71]">
                Active: London {active.londonStart}-{active.londonEnd} | NY {active.newYorkStart}-{active.newYorkEnd}
              </div>
              {pendingT1 && (
                <div className="flex flex-col gap-2 rounded-md bg-[#1F1A12] border border-[#FFAB40]/45 px-3 py-2.5">
                  <div className="text-xs font-mono-tabular text-[#FFAB40]">
                    Pending: London {pendingT1.londonStart}-{pendingT1.londonEnd} | NY {pendingT1.newYorkStart}-{pendingT1.newYorkEnd}
                  </div>
                  <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
                    <span className="text-xs font-mono-tabular text-[#FFAB40]">
                      Applies: {pendingT1.appliesLabelSast} ({formatCountdown(t1RemSec)} left)
                    </span>
                    <button
                      type="button"
                      onClick={() => {
                        onCancelPendingSessionTimes();
                        setTier1Feedback({ ok: true, text: 'Pending Session Times cancelled — Active times kept.' });
                      }}
                      className="px-3 py-1.5 rounded-md bg-[#1B202B] border border-[#2ECC71]/60 text-[#2ECC71] text-[11px] font-bold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer whitespace-nowrap shrink-0"
                    >
                      Cancel Pending
                    </button>
                  </div>
                </div>
              )}
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <label className="space-y-1.5 text-xs">
                <span className="text-[#CBD5E1] font-medium block">London Start (HH:mm)</span>
                <input
                  type="text"
                  value={londonStart}
                  onChange={(e) => setLondonStart(e.target.value)}
                  placeholder="08:50"
                  className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                />
              </label>

              <label className="space-y-1.5 text-xs">
                <span className="text-[#CBD5E1] font-medium block">London End (HH:mm)</span>
                <input
                  type="text"
                  value={londonEnd}
                  onChange={(e) => setLondonEnd(e.target.value)}
                  placeholder="11:00"
                  className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                />
              </label>

              <label className="space-y-1.5 text-xs">
                <span className="text-[#CBD5E1] font-medium block">New York Start (HH:mm)</span>
                <input
                  type="text"
                  value={nyStart}
                  onChange={(e) => setNyStart(e.target.value)}
                  placeholder="14:50"
                  className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                />
              </label>

              <label className="space-y-1.5 text-xs">
                <span className="text-[#CBD5E1] font-medium block">New York End (HH:mm)</span>
                <input
                  type="text"
                  value={nyEnd}
                  onChange={(e) => setNyEnd(e.target.value)}
                  placeholder="16:30"
                  className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                />
              </label>
            </div>

            {tier1Feedback && (
              <p className={`text-xs font-medium ${tier1Feedback.ok ? 'text-[#FFAB40]' : 'text-[#FF4D4F]'}`}>
                {tier1Feedback.text}
              </p>
            )}

            <button
              type="button"
              onClick={() => {
                if (
                  !isValidTimeFormat(londonStart) ||
                  !isValidTimeFormat(londonEnd) ||
                  !isValidTimeFormat(nyStart) ||
                  !isValidTimeFormat(nyEnd)
                ) {
                  setTier1Feedback({ ok: false, text: 'Session times must use HH:mm format (e.g. 08:50, 11:00).' });
                  return;
                }
                const res = onSaveSessionTimes({
                  londonStart: londonStart.trim(),
                  londonEnd: londonEnd.trim(),
                  newYorkStart: nyStart.trim(),
                  newYorkEnd: nyEnd.trim(),
                });
                setTier1Feedback({ ok: res.ok, text: res.message });
              }}
              className="min-h-[48px] w-full px-5 py-2.5 rounded-lg bg-[#B71C1C] text-white text-sm font-semibold hover:bg-[#C62828] transition-colors cursor-pointer"
            >
              {pendingT1 ? 'Save & Restart 24h Timer (Tier 1)' : 'Save Session Times (Applies +24h)'}
            </button>
          </div>
        </section>
      </div>
    </div>
  );
}

interface SettingRowCardProps {
  title: string;
  activeValue: string;
  pendingItem?: PendingTier2Item;
  trustedNowMs: number;
  feedback?: { ok: boolean; text: string };
  onSave: () => void;
  onCancel: () => void;
  children: React.ReactNode;
}

function SettingRowCard({
  title,
  activeValue,
  pendingItem,
  trustedNowMs,
  feedback,
  onSave,
  onCancel,
  children,
}: SettingRowCardProps) {
  const remSec = pendingItem ? Math.max(0, Math.ceil((pendingItem.appliesAtEpochMs - trustedNowMs) / 1000)) : 0;
  return (
    <div className="rounded-lg bg-[#0C0E12]/75 border border-[#283040] p-4 space-y-3">
      <div className="space-y-1">
        <div className="text-sm font-semibold text-[#F1F5F9]">{title}</div>
        <div className="text-xs font-mono-tabular text-[#2ECC71]">Active: {activeValue}</div>
        {pendingItem && (
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2 rounded-md bg-[#1F1A12] border border-[#FFAB40]/40 px-3 py-2">
            <div className="text-xs font-mono-tabular text-[#FFAB40]">
              Pending: {pendingItem.displayValue} | Applies: {pendingItem.appliesLabelSast} ({formatCountdown(remSec)} left)
            </div>
            <button
              type="button"
              onClick={onCancel}
              className="px-3 py-1.5 rounded-md bg-[#1B202B] border border-[#2ECC71]/60 text-[#2ECC71] text-[11px] font-bold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer whitespace-nowrap shrink-0"
            >
              Cancel Pending
            </button>
          </div>
        )}
      </div>
      {children}
      {feedback && (
        <p className={`text-xs font-medium ${feedback.ok ? 'text-[#FFAB40]' : 'text-[#FF4D4F]'}`}>
          {feedback.text}
        </p>
      )}
      <button
        type="button"
        onClick={onSave}
        className="min-h-[40px] w-full sm:w-auto px-5 py-2 rounded-lg bg-[#FF5722] text-white text-xs font-semibold hover:bg-[#F4511E] transition-colors cursor-pointer"
      >
        {pendingItem ? 'Save & Restart Pending Timer' : 'Save'}
      </button>
    </div>
  );
}
