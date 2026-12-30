import { useEffect, useState } from 'react';
import { AppLockMethod, PendingTier2Item, PersistedProtectorState, Tier2FieldKey } from '../types';
import { APP_LOCK_METHOD_LABELS, isValidPattern, isValidPin } from '../utils/appLockCrypto';
import { formatCountdown, isValidTimeFormat } from '../utils/sastClock';
import { PatternPad, PinKeypad } from './AppLockOverlay';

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
  onSetAppLockPin: (pin: string) => Promise<{ ok: boolean; message: string }>;
  onSetAppLockPattern: (dots: number[]) => Promise<{ ok: boolean; message: string }>;
  onSetAppLockMethod: (method: AppLockMethod) => { ok: boolean; message: string };
  onSetAppLockEnabled: (enabled: boolean) => { ok: boolean; message: string };
  onSetAppLockMt5Enabled: (enabled: boolean) => { ok: boolean; message: string };
  onVerifyAppLockPin: (pin: string) => Promise<{ ok: boolean; message: string }>;
  onVerifyAppLockPattern: (dots: number[]) => Promise<{ ok: boolean; message: string }>;
  sessionActive: boolean;
  onSetMultiAccountModeEnabled: (enabled: boolean) => { ok: boolean; message: string };
  onAddRegisteredAccount: (accountNumber: string, label?: string, riskPerSetupUsd?: number | null) => { ok: boolean; message: string };
  onUpdateRegisteredAccountRisk: (accountNumber: string, riskPerSetupUsd: number | null) => { ok: boolean; message: string };
  onRemoveRegisteredAccount: (accountNumber: string) => { ok: boolean; message: string };
}

export function SettingsView({
  state,
  trustedNowMs,
  onSaveTier2Setting,
  onCancelPendingTier2Setting,
  onSaveSessionTimes,
  onCancelPendingSessionTimes,
  onSetAppLockPin,
  onSetAppLockPattern,
  onSetAppLockMethod,
  onSetAppLockEnabled,
  onSetAppLockMt5Enabled,
  onVerifyAppLockPin,
  onVerifyAppLockPattern,
  sessionActive,
  onSetMultiAccountModeEnabled,
  onAddRegisteredAccount,
  onUpdateRegisteredAccountRisk,
  onRemoveRegisteredAccount,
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

          <div className="rounded-xl bg-[#0C0E12]/60 border border-[#283040] p-4 space-y-1.5">
            <div className="flex items-center justify-between gap-2">
              <h4 className="text-sm font-semibold text-[#F1F5F9]">Live Deposits per Session</h4>
              <span className="text-xs font-mono-tabular font-semibold text-[#FFAB40]">
                1 (Fixed)
              </span>
            </div>
            <p className="text-xs text-[#94A3B8]">
              Live accounts are strictly limited to 1 deposit per session. A 2nd deposit or top-up in the same session locks MetaTrader until the next session.
            </p>
          </div>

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
                  placeholder="14:30"
                  className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                />
              </label>

              <label className="space-y-1.5 text-xs">
                <span className="text-[#CBD5E1] font-medium block">New York End (HH:mm)</span>
                <input
                  type="text"
                  value={nyEnd}
                  onChange={(e) => setNyEnd(e.target.value)}
                  placeholder="17:00"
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

        <MultiAccountSettingsCard
          state={state}
          sessionActive={sessionActive}
          onSetMultiAccountModeEnabled={onSetMultiAccountModeEnabled}
          onAddRegisteredAccount={onAddRegisteredAccount}
          onUpdateRegisteredAccountRisk={onUpdateRegisteredAccountRisk}
          onRemoveRegisteredAccount={onRemoveRegisteredAccount}
        />

        <AppLockSettingsCard
          state={state}
          onSetAppLockPin={onSetAppLockPin}
          onSetAppLockPattern={onSetAppLockPattern}
          onSetAppLockMethod={onSetAppLockMethod}
          onSetAppLockEnabled={onSetAppLockEnabled}
          onSetAppLockMt5Enabled={onSetAppLockMt5Enabled}
          onVerifyAppLockPin={onVerifyAppLockPin}
          onVerifyAppLockPattern={onVerifyAppLockPattern}
        />
      </div>
    </div>
  );
}

function MultiAccountSettingsCard({
  state,
  sessionActive,
  onSetMultiAccountModeEnabled,
  onAddRegisteredAccount,
  onUpdateRegisteredAccountRisk,
  onRemoveRegisteredAccount,
}: Pick<
  SettingsViewProps,
  | 'state'
  | 'sessionActive'
  | 'onSetMultiAccountModeEnabled'
  | 'onAddRegisteredAccount'
  | 'onUpdateRegisteredAccountRisk'
  | 'onRemoveRegisteredAccount'
>) {
  const anyLocked = state.registeredAccounts.some((a) => a.lockedThisSession);
  const canEdit = !sessionActive && !anyLocked;
  const defaultRisk = state.activeRules.propRiskUsd;
  const [accountNumDraft, setAccountNumDraft] = useState('');
  const [accountLabelDraft, setAccountLabelDraft] = useState('');
  const [accountRiskDraft, setAccountRiskDraft] = useState('');
  const [riskDrafts, setRiskDrafts] = useState<Record<string, string>>({});
  const [feedback, setFeedback] = useState<{ ok: boolean; text: string } | null>(null);

  return (
    <section
      className={`rounded-xl bg-[#12161E]/90 border ${
        state.multiAccountModeEnabled ? 'border-[#2ECC71]/55' : 'border-[#283040]'
      } p-5 space-y-4`}
    >
      <div className="flex items-start justify-between gap-4">
        <div className="space-y-1">
          <h3 className="text-base font-bold text-[#F1F5F9]">Multi-Account Mode</h3>
          <p className={`text-xs ${state.multiAccountModeEnabled ? 'text-[#2ECC71]' : 'text-[#94A3B8]'}`}>
            {state.multiAccountModeEnabled
              ? `ON — ${state.registeredAccounts.length} accounts | Per-account risk & locks`
              : 'OFF — Standard single-account locking'}
          </p>
        </div>
        <button
          type="button"
          disabled={!canEdit}
          onClick={() => {
            const res = onSetMultiAccountModeEnabled(!state.multiAccountModeEnabled);
            setFeedback({ ok: res.ok, text: res.message });
          }}
          className={`px-4 py-1.5 rounded-lg text-xs font-bold transition-colors shrink-0 ${
            !canEdit ? 'opacity-50 cursor-not-allowed' : 'cursor-pointer'
          } ${
            state.multiAccountModeEnabled
              ? 'bg-[#2ECC71] text-black'
              : 'bg-[#1B202B] text-[#CBD5E1] border border-[#283040]'
          }`}
        >
          {state.multiAccountModeEnabled ? 'ON' : 'OFF'}
        </button>
      </div>

      <p className="text-xs text-[#94A3B8] leading-relaxed">
        On Android, MT5 requires tapping ☰ to verify the active account number before trading. Each account has its own risk per setup ($); blank uses the default (${defaultRisk.toFixed(2)}). As soon as that account hits its risk limit, trading on that account is immediately blocked for the session. Full MT5 block triggers only when all registered accounts are locked.
      </p>

      {!canEdit && (
        <p className="text-xs font-semibold text-[#FFAB40]">
          {sessionActive
            ? 'Editing locked while a trading session is active.'
            : 'Editing locked while an account is locked for this session.'}
        </p>
      )}

      {state.registeredAccounts.length > 0 ? (
        <div className="space-y-2.5">
          {state.registeredAccounts.map((acc) => {
            const draftVal =
              riskDrafts[acc.accountNumber] !== undefined
                ? riskDrafts[acc.accountNumber]
                : acc.riskPerSetupUsd != null
                  ? String(acc.riskPerSetupUsd)
                  : '';
            const activeRiskLabel =
              acc.riskPerSetupUsd != null
                ? `$${acc.riskPerSetupUsd.toFixed(2)} / setup`
                : `Default ($${defaultRisk.toFixed(2)})`;
            return (
              <div
                key={acc.accountNumber}
                className="rounded-lg bg-[#0C0E12] border border-[#283040] px-3 py-3 space-y-2.5"
              >
                <div className="flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <div className={`text-sm font-bold font-mono-tabular ${acc.lockedThisSession ? 'text-[#FF4D4F]' : 'text-[#F1F5F9]'}`}>
                      {acc.accountNumber}
                    </div>
                    {acc.label && <div className="text-[11px] text-[#94A3B8] truncate">{acc.label}</div>}
                    <div className="text-[11px] font-mono-tabular text-[#FFAB40]">
                      Risk per setup: {activeRiskLabel}
                    </div>
                    {acc.lockedThisSession && acc.lockReason && (
                      <div className="text-[11px] text-[#FF4D4F]">{acc.lockReason}</div>
                    )}
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <span
                      className={`px-2 py-1 rounded text-[10px] font-bold ${
                        acc.lockedThisSession
                          ? 'bg-[#FF4D4F]/20 text-[#FF4D4F]'
                          : 'bg-[#2ECC71]/20 text-[#2ECC71]'
                      }`}
                    >
                      {acc.lockedThisSession ? 'LOCKED' : 'ACTIVE'}
                    </span>
                    {canEdit && (
                      <button
                        type="button"
                        onClick={() => {
                          const res = onRemoveRegisteredAccount(acc.accountNumber);
                          setFeedback({ ok: res.ok, text: res.message });
                        }}
                        className="px-2.5 py-1 rounded border border-[#283040] text-[11px] text-[#CBD5E1] hover:border-[#FF4D4F] cursor-pointer"
                      >
                        Remove
                      </button>
                    )}
                  </div>
                </div>

                {canEdit && (
                  <div className="flex items-center gap-2">
                    <input
                      type="number"
                      step="any"
                      min="1"
                      placeholder={`Risk / Setup ($) — default $${defaultRisk.toFixed(0)}`}
                      value={draftVal}
                      onChange={(e) =>
                        setRiskDrafts((prev) => ({ ...prev, [acc.accountNumber]: e.target.value }))
                      }
                      className="flex-1 min-h-[38px] rounded-lg bg-[#090B0F] border border-[#283040] px-3 text-xs font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
                    />
                    <button
                      type="button"
                      onClick={() => {
                        const trim = draftVal.trim();
                        const parsed = trim === '' ? null : Number(trim);
                        if (trim !== '' && (!Number.isFinite(parsed) || (parsed as number) < 1)) {
                          setFeedback({
                            ok: false,
                            text: `Risk per setup for ${acc.accountNumber} must be at least $1.`,
                          });
                          return;
                        }
                        const res = onUpdateRegisteredAccountRisk(acc.accountNumber, parsed);
                        setFeedback({ ok: res.ok, text: res.message });
                        if (res.ok) {
                          setRiskDrafts((prev) => {
                            const next = { ...prev };
                            delete next[acc.accountNumber];
                            return next;
                          });
                        }
                      }}
                      className="min-h-[38px] px-3 rounded-lg bg-[#FF5722] text-white text-[11px] font-bold hover:bg-[#F4511E] transition-colors cursor-pointer whitespace-nowrap shrink-0"
                    >
                      Save Risk
                    </button>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      ) : (
        <p className="text-xs text-[#FFAB40]">
          No accounts registered yet. Add at least 2 full account numbers (e.g. 1049856080).
        </p>
      )}

      {canEdit && (
        <div className="space-y-2.5 pt-1">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            <input
              type="text"
              inputMode="numeric"
              placeholder="Account Number (e.g. 1049856080)"
              value={accountNumDraft}
              onChange={(e) => setAccountNumDraft(e.target.value.replace(/\D/g, '').slice(0, 12))}
              className="w-full min-h-[40px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-xs font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
            <input
              type="text"
              placeholder="Label (optional)"
              value={accountLabelDraft}
              onChange={(e) => setAccountLabelDraft(e.target.value.slice(0, 24))}
              className="w-full min-h-[40px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-xs text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
            />
          </div>
          <input
            type="number"
            step="any"
            min="1"
            placeholder={`Risk per Setup ($) — optional, blank = default ($${defaultRisk.toFixed(2)})`}
            value={accountRiskDraft}
            onChange={(e) => setAccountRiskDraft(e.target.value)}
            className="w-full min-h-[40px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-xs font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
          />
          <button
            type="button"
            onClick={() => {
              const trim = accountRiskDraft.trim();
              const parsedRisk = trim === '' ? null : Number(trim);
              if (trim !== '' && (!Number.isFinite(parsedRisk) || (parsedRisk as number) < 1)) {
                setFeedback({ ok: false, text: 'Risk per setup must be at least $1 (or leave blank for default).' });
                return;
              }
              const res = onAddRegisteredAccount(accountNumDraft, accountLabelDraft, parsedRisk);
              setFeedback({ ok: res.ok, text: res.message });
              if (res.ok) {
                setAccountNumDraft('');
                setAccountLabelDraft('');
                setAccountRiskDraft('');
              }
            }}
            className="w-full min-h-[40px] rounded-lg bg-[#FF5722] text-white text-xs font-bold hover:bg-[#F4511E] transition-colors cursor-pointer"
          >
            Register Account
          </button>
        </div>
      )}

      {feedback && (
        <p className={`text-xs font-semibold ${feedback.ok ? 'text-[#2ECC71]' : 'text-[#FF4D4F]'}`}>
          {feedback.text}
        </p>
      )}
    </section>
  );
}

function AppLockSettingsCard({
  state,
  onSetAppLockPin,
  onSetAppLockPattern,
  onSetAppLockMethod,
  onSetAppLockEnabled,
  onSetAppLockMt5Enabled,
  onVerifyAppLockPin,
  onVerifyAppLockPattern,
}: Pick<
  SettingsViewProps,
  | 'state'
  | 'onSetAppLockPin'
  | 'onSetAppLockPattern'
  | 'onSetAppLockMethod'
  | 'onSetAppLockEnabled'
  | 'onSetAppLockMt5Enabled'
  | 'onVerifyAppLockPin'
  | 'onVerifyAppLockPattern'
>) {
  const al = state.appLock;
  const hasPin = Boolean(al.pinHash);
  const hasPattern = Boolean(al.patternHash);

  const [pinSetupStep, setPinSetupStep] = useState<0 | 1 | 2>(0);
  const [pinDraft, setPinDraft] = useState('');
  const [pinConfirm, setPinConfirm] = useState('');
  const [patternSetupStep, setPatternSetupStep] = useState<0 | 1 | 2>(0);
  const [patternDraft, setPatternDraft] = useState<number[]>([]);
  const [confirmDisableMode, setConfirmDisableMode] = useState<'PIN' | 'PATTERN' | null>(null);
  const [disablePinInput, setDisablePinInput] = useState('');
  const [feedback, setFeedback] = useState<{ ok: boolean; text: string } | null>(null);

  const methods: AppLockMethod[] = ['BOTH', 'EITHER', 'PIN_ONLY', 'PATTERN_ONLY'];

  return (
    <section className={`rounded-xl bg-[#12161E]/90 border ${al.enabled ? 'border-[#2ECC71]/55' : 'border-[#283040]'} p-5 space-y-4`}>
      <div className="space-y-1">
        <h3 className="text-base font-bold text-[#F1F5F9]">App & MT5/MT4 Lock (PIN & Pattern)</h3>
        <p className={`text-xs font-mono-tabular ${al.enabled ? 'text-[#2ECC71]' : 'text-[#94A3B8]'}`}>
          Status: {al.enabled ? `ON (${APP_LOCK_METHOD_LABELS[al.method]})` : 'OFF'} | PIN: {hasPin ? 'Set' : 'Not set'} | Pattern: {hasPattern ? 'Set' : 'Not set'}
        </p>
        <p className="text-xs text-[#94A3B8]">
          Protects The Protector app and MetaTrader 5 / MetaTrader 4 with your PIN and Pattern. Unlocking grants access only — active session, drawdown, deposit, and 24h Guard locks still stay enforced.
        </p>
      </div>

      <div className="space-y-3">
        <div className="flex items-center justify-between gap-4 rounded-lg bg-[#0C0E12]/70 border border-[#283040] px-4 py-3">
          <span className="text-sm font-semibold text-[#F1F5F9]">Enable App Lock</span>
          <button
            type="button"
            onClick={() => {
              if (!al.enabled) {
                const res = onSetAppLockEnabled(true);
                setFeedback({ ok: res.ok, text: res.message });
              } else if (hasPin || hasPattern) {
                setConfirmDisableMode(hasPin ? 'PIN' : 'PATTERN');
                setDisablePinInput('');
                setFeedback({ ok: true, text: `Verify your current ${hasPin ? 'PIN' : 'Pattern'} to turn OFF App Lock.` });
              } else {
                const res = onSetAppLockEnabled(false);
                setFeedback({ ok: res.ok, text: res.message });
              }
            }}
            className={`px-4 py-1.5 rounded-lg text-xs font-bold cursor-pointer transition-colors ${
              al.enabled ? 'bg-[#2ECC71] text-black' : 'bg-[#1B202B] text-[#CBD5E1] border border-[#283040]'
            }`}
          >
            {al.enabled ? 'ON' : 'OFF'}
          </button>
        </div>

        {confirmDisableMode && (
          <div className="rounded-lg bg-[#1F1616] border border-[#FF4D4F]/50 p-4 space-y-3">
            <p className="text-xs font-bold text-[#FF4D4F]">
              {confirmDisableMode === 'PIN' ? 'Enter current PIN to disable App Lock' : 'Draw current Pattern to disable App Lock'}
            </p>
            {confirmDisableMode === 'PIN' ? (
              <div className="space-y-2">
                <input
                  type="password"
                  inputMode="numeric"
                  maxLength={6}
                  value={disablePinInput}
                  onChange={(e) => setDisablePinInput(e.target.value.replace(/\D/g, '').slice(0, 6))}
                  placeholder="Current PIN"
                  className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9]"
                />
                <div className="flex gap-2">
                  <button
                    type="button"
                    onClick={async () => {
                      const check = await onVerifyAppLockPin(disablePinInput);
                      if (check.ok) {
                        setConfirmDisableMode(null);
                        setDisablePinInput('');
                        const off = onSetAppLockEnabled(false);
                        setFeedback({ ok: off.ok, text: off.message });
                      } else {
                        setFeedback({ ok: false, text: check.message });
                      }
                    }}
                    className="flex-1 min-h-[38px] rounded-lg bg-[#B71C1C] text-white text-xs font-bold cursor-pointer"
                  >
                    Confirm OFF
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setConfirmDisableMode(null);
                      setDisablePinInput('');
                    }}
                    className="flex-1 min-h-[38px] rounded-lg border border-[#283040] text-[#CBD5E1] text-xs font-semibold cursor-pointer"
                  >
                    Cancel
                  </button>
                </div>
              </div>
            ) : (
              <div className="space-y-2">
                <PatternPad
                  onPatternCompleted={async (dots) => {
                    const check = await onVerifyAppLockPattern(dots);
                    if (check.ok) {
                      setConfirmDisableMode(null);
                      const off = onSetAppLockEnabled(false);
                      setFeedback({ ok: off.ok, text: off.message });
                    } else {
                      setFeedback({ ok: false, text: check.message });
                    }
                  }}
                />
                <button
                  type="button"
                  onClick={() => setConfirmDisableMode(null)}
                  className="w-full min-h-[36px] rounded-lg border border-[#283040] text-[#CBD5E1] text-xs font-semibold cursor-pointer"
                >
                  Cancel
                </button>
              </div>
            )}
          </div>
        )}

        <div className="flex items-center justify-between gap-4 rounded-lg bg-[#0C0E12]/70 border border-[#283040] px-4 py-3">
          <span className="text-sm font-semibold text-[#F1F5F9]">Require Lock on MT5 & MT4</span>
          <button
            type="button"
            onClick={() => {
              const res = onSetAppLockMt5Enabled(!al.lockMt5Enabled);
              setFeedback({ ok: res.ok, text: res.message });
            }}
            className={`px-4 py-1.5 rounded-lg text-xs font-bold cursor-pointer transition-colors ${
              al.lockMt5Enabled ? 'bg-[#FF5722] text-white' : 'bg-[#1B202B] text-[#CBD5E1] border border-[#283040]'
            }`}
          >
            {al.lockMt5Enabled ? 'ON' : 'OFF'}
          </button>
        </div>

        <div className="space-y-2">
          <span className="text-xs font-semibold text-[#94A3B8] block">Unlock Requirement</span>
          <div className="grid grid-cols-2 gap-2">
            {methods.map((method) => {
              const selected = al.method === method;
              return (
                <button
                  key={method}
                  type="button"
                  onClick={() => {
                    const res = onSetAppLockMethod(method);
                    setFeedback({ ok: res.ok, text: res.message });
                  }}
                  className={`min-h-[40px] rounded-lg border px-2 text-xs font-semibold cursor-pointer transition-colors ${
                    selected
                      ? 'border-[#FF5722] text-[#FF5722] bg-[#FF5722]/10'
                      : 'border-[#283040] text-[#CBD5E1] hover:border-[#FF5722]/50'
                  }`}
                >
                  {APP_LOCK_METHOD_LABELS[method]}
                </button>
              );
            })}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            onClick={() => {
              setPatternSetupStep(0);
              setPinSetupStep(1);
              setPinDraft('');
              setPinConfirm('');
              setFeedback(null);
            }}
            className="min-h-[42px] rounded-lg bg-[#FF5722] text-white text-xs font-bold hover:bg-[#F4511E] transition-colors cursor-pointer"
          >
            {hasPin ? 'Change PIN' : 'Set PIN'}
          </button>
          <button
            type="button"
            onClick={() => {
              setPinSetupStep(0);
              setPatternSetupStep(1);
              setPatternDraft([]);
              setFeedback(null);
            }}
            className="min-h-[42px] rounded-lg bg-[#FF5722] text-white text-xs font-bold hover:bg-[#F4511E] transition-colors cursor-pointer"
          >
            {hasPattern ? 'Change Pattern' : 'Set Pattern'}
          </button>
        </div>

        {pinSetupStep > 0 && (
          <div className="rounded-xl bg-[#0C0E12] border border-[#283040] p-4 space-y-3 max-w-xs mx-auto">
            <p className="text-xs font-bold text-[#FFAB40] text-center">
              {pinSetupStep === 1 ? 'Enter new PIN (4–6 digits)' : 'Confirm new PIN'}
            </p>
            <PinKeypad
              pin={pinSetupStep === 1 ? pinDraft : pinConfirm}
              submitLabel={pinSetupStep === 1 ? 'NEXT' : 'SAVE PIN'}
              onPinChange={(next) => (pinSetupStep === 1 ? setPinDraft(next) : setPinConfirm(next))}
              onSubmit={async () => {
                if (pinSetupStep === 1) {
                  if (!isValidPin(pinDraft)) {
                    setFeedback({ ok: false, text: 'PIN must be 4 to 6 digits.' });
                  } else {
                    setPinSetupStep(2);
                    setPinConfirm('');
                  }
                } else if (pinDraft !== pinConfirm) {
                  setFeedback({ ok: false, text: 'PINs do not match. Try again.' });
                  setPinConfirm('');
                } else {
                  const res = await onSetAppLockPin(pinDraft);
                  setPinSetupStep(0);
                  setPinDraft('');
                  setPinConfirm('');
                  setFeedback({ ok: res.ok, text: res.message });
                }
              }}
            />
            <button
              type="button"
              onClick={() => {
                setPinSetupStep(0);
                setPinDraft('');
                setPinConfirm('');
              }}
              className="w-full min-h-[36px] rounded-lg border border-[#283040] text-[#94A3B8] text-xs font-semibold cursor-pointer"
            >
              Cancel
            </button>
          </div>
        )}

        {patternSetupStep > 0 && (
          <div className="rounded-xl bg-[#0C0E12] border border-[#283040] p-4 space-y-3 max-w-xs mx-auto">
            <p className="text-xs font-bold text-[#FFAB40] text-center">
              {patternSetupStep === 1 ? 'Draw new Pattern (at least 4 dots)' : 'Draw Pattern again to confirm'}
            </p>
            <PatternPad
              onPatternCompleted={async (dots) => {
                if (patternSetupStep === 1) {
                  if (!isValidPattern(dots)) {
                    setFeedback({ ok: false, text: 'Pattern must connect at least 4 dots.' });
                  } else {
                    setPatternDraft(dots);
                    setPatternSetupStep(2);
                    setFeedback({ ok: true, text: 'Pattern captured. Draw again to confirm.' });
                  }
                } else if (dots.join('-') !== patternDraft.join('-')) {
                  setFeedback({ ok: false, text: 'Patterns do not match. Draw again.' });
                } else {
                  const res = await onSetAppLockPattern(dots);
                  setPatternSetupStep(0);
                  setPatternDraft([]);
                  setFeedback({ ok: res.ok, text: res.message });
                }
              }}
            />
            <button
              type="button"
              onClick={() => {
                setPatternSetupStep(0);
                setPatternDraft([]);
              }}
              className="w-full min-h-[36px] rounded-lg border border-[#283040] text-[#94A3B8] text-xs font-semibold cursor-pointer"
            >
              Cancel
            </button>
          </div>
        )}

        {feedback && (
          <p className={`text-xs font-semibold ${feedback.ok ? 'text-[#2ECC71]' : 'text-[#FF4D4F]'}`}>
            {feedback.text}
          </p>
        )}
      </div>
    </section>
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
