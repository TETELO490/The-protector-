import { useEffect, useState } from 'react';
import { PendingTier2Item, PersistedProtectorState, Tier2FieldKey } from '../types';
import { formatCountdown } from '../utils/sastClock';

interface FomoViewProps {
  state: PersistedProtectorState;
  trustedNowMs: number;
  onSetFomoProtection: (turnOn: boolean) => { ok: boolean; message: string };
  onCancelPendingFomoOff: () => void;
  onSaveTier2Setting: (key: Tier2FieldKey, value: number | boolean | null) => { ok: boolean; message: string };
  onCancelPendingTier2Setting: (key: Tier2FieldKey) => void;
}

export function FomoView({
  state,
  trustedNowMs,
  onSetFomoProtection,
  onCancelPendingFomoOff,
  onSaveTier2Setting,
  onCancelPendingTier2Setting,
}: FomoViewProps) {
  const active = state.activeRules;
  const pending = state.pendingTier2Items;
  const londonLabel = active.londonStart || '08:50';

  const getSeed = (k: Tier2FieldKey): PendingTier2Item | undefined => pending[k];

  const [ratioFirst, setRatioFirst] = useState(
    String(typeof getSeed('ratio')?.value === 'number' ? getSeed('ratio')?.value : active.ratioFirstPct)
  );
  const [openingPrice, setOpeningPrice] = useState(
    getSeed('openingPrice')
      ? getSeed('openingPrice')?.value != null
        ? String(getSeed('openingPrice')?.value)
        : ''
      : active.openingPrice != null
        ? String(active.openingPrice)
        : ''
  );
  const [riskDistance, setRiskDistance] = useState(
    getSeed('riskDistance')
      ? getSeed('riskDistance')?.value != null
        ? String(getSeed('riskDistance')?.value)
        : ''
      : active.riskDistance != null
        ? String(active.riskDistance)
        : ''
  );
  const [setupsPerSession, setSetupsPerSession] = useState(
    String(
      typeof getSeed('setupsPerSession')?.value === 'number'
        ? getSeed('setupsPerSession')?.value
        : active.setupsPerSession
    )
  );

  const [toggleFeedback, setToggleFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const [feedbackMap, setFeedbackMap] = useState<Partial<Record<Tier2FieldKey, { ok: boolean; text: string }>>>({});

  useEffect(() => {
    const pRatio = pending.ratio;
    setRatioFirst(String(typeof pRatio?.value === 'number' ? pRatio.value : active.ratioFirstPct));
  }, [active.ratioFirstPct, pending.ratio]);

  useEffect(() => {
    const pOpen = pending.openingPrice;
    setOpeningPrice(
      pOpen
        ? pOpen.value != null
          ? String(pOpen.value)
          : ''
        : active.openingPrice != null
          ? String(active.openingPrice)
          : ''
    );
  }, [active.openingPrice, pending.openingPrice]);

  useEffect(() => {
    const pDist = pending.riskDistance;
    setRiskDistance(
      pDist
        ? pDist.value != null
          ? String(pDist.value)
          : ''
        : active.riskDistance != null
          ? String(active.riskDistance)
          : ''
    );
  }, [active.riskDistance, pending.riskDistance]);

  useEffect(() => {
    const pSetups = pending.setupsPerSession;
    setSetupsPerSession(String(typeof pSetups?.value === 'number' ? pSetups.value : active.setupsPerSession));
  }, [active.setupsPerSession, pending.setupsPerSession]);

  const setFieldFeedback = (key: Tier2FieldKey, ok: boolean, text: string) => {
    setFeedbackMap((prev) => ({ ...prev, [key]: { ok, text } }));
  };

  const parsedRatioFirst = Number.isFinite(Number(ratioFirst))
    ? Math.max(0, Math.min(100, Math.round(Number(ratioFirst))))
    : active.ratioFirstPct;
  const derivedRatioSecond = 100 - parsedRatioFirst;

  const fomoPendingRemSec = state.fomoPendingOff
    ? Math.max(0, Math.ceil((state.fomoPendingOffEpochMs - trustedNowMs) / 1000))
    : 0;

  const handleSaveRatio = () => {
    const rFirst = Number(ratioFirst);
    if (!Number.isInteger(rFirst) || rFirst < 0 || rFirst > 100) {
      setFieldFeedback('ratio', false, 'Ratio first % must be a whole number between 0 and 100.');
      return;
    }
    const res = onSaveTier2Setting('ratio', rFirst);
    setFieldFeedback('ratio', res.ok, res.message);
  };

  const handleSaveOpeningPrice = () => {
    const trimmed = openingPrice.trim();
    const val = trimmed === '' ? null : Number(trimmed);
    if (trimmed !== '' && (!Number.isFinite(val) || (val as number) < 0)) {
      setFieldFeedback('openingPrice', false, 'Opening price must be 0 or greater.');
      return;
    }
    const res = onSaveTier2Setting('openingPrice', val);
    setFieldFeedback('openingPrice', res.ok, res.message);
  };

  const handleSaveRiskDistance = () => {
    const trimmed = riskDistance.trim();
    const val = trimmed === '' ? null : Number(trimmed);
    if (trimmed !== '' && (!Number.isFinite(val) || (val as number) < 0)) {
      setFieldFeedback('riskDistance', false, 'Entry zone distance must be 0 or greater.');
      return;
    }
    const res = onSaveTier2Setting('riskDistance', val);
    setFieldFeedback('riskDistance', res.ok, res.message);
  };

  const handleSaveSetups = () => {
    const setups = Number(setupsPerSession);
    if (!Number.isInteger(setups) || setups < 1 || setups > 10) {
      setFieldFeedback('setupsPerSession', false, 'Max trades per session must be between 1 and 10.');
      return;
    }
    const res = onSaveTier2Setting('setupsPerSession', setups);
    setFieldFeedback('setupsPerSession', res.ok, res.message);
  };

  const statusColor = state.fomoPendingOff
    ? 'text-[#FFAB40]'
    : state.fomoProtectionEnabled
      ? 'text-[#2ECC71]'
      : 'text-[#94A3B8]';

  const cardBorder = state.fomoPendingOff
    ? 'border-[#FFAB40]/60'
    : state.fomoProtectionEnabled
      ? 'border-[#2ECC71]/50'
      : 'border-[#332D22]';

  return (
    <div className="space-y-8">
      <div className="border-b border-[#283040] pb-6 space-y-2">
        <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9]">
          FOMO (Fear Of Missing Out)
        </h1>
        <p className="text-sm text-[#CBD5E1] max-w-2xl leading-relaxed">
          Edit any entry rule anytime and press Save. Turning FOMO Protection ON applies immediately. Turning OFF and all entry rule edits are Tier 2 and apply automatically at the next London start ({londonLabel} SAST) — no confirmation needed, never at NY, never mid-session.
        </p>
      </div>

      {/* Big FOMO Protection Toggle Card */}
      <section className={`rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border p-6 space-y-4 ${cardBorder}`}>
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
          <div className="space-y-1.5">
            <div className="text-xs font-semibold tracking-wider text-[#94A3B8] uppercase">
              FOMO Protection
            </div>
            <div className={`text-2xl font-bold ${statusColor}`}>
              Active: {state.fomoProtectionEnabled ? 'ON' : 'OFF'}
            </div>
            {state.fomoPendingOff ? (
              <div className="text-xs font-mono-tabular font-semibold text-[#FFAB40]">
                Active: ON | Pending: OFF | Applies: {state.fomoPendingOffLabelSast} ({formatCountdown(fomoPendingRemSec)} left)
              </div>
            ) : (
              <div className="text-xs text-[#CBD5E1]">
                {state.fomoProtectionEnabled
                  ? 'All FOMO entry location rules are fully enforced.'
                  : 'Default is OFF. Turn ON anytime to re-enable immediately.'}
              </div>
            )}
          </div>

          <button
            type="button"
            role="switch"
            aria-checked={state.fomoProtectionEnabled && !state.fomoPendingOff}
            onClick={() => {
              if (!state.fomoProtectionEnabled) {
                const res = onSetFomoProtection(true);
                setToggleFeedback({ ok: res.ok, text: res.message });
              } else {
                const res = onSetFomoProtection(false);
                setToggleFeedback({ ok: res.ok, text: res.message });
              }
            }}
            className={`min-h-[54px] min-w-[210px] px-6 py-3 rounded-xl text-sm font-bold tracking-wide transition-colors cursor-pointer whitespace-nowrap shrink-0 ${
              !state.fomoProtectionEnabled
                ? 'bg-[#2ECC71] text-black hover:bg-[#27AE60]'
                : 'bg-[#B71C1C] text-white hover:bg-[#C62828]'
            }`}
          >
            {!state.fomoProtectionEnabled
              ? 'TURN FOMO ON (NOW)'
              : state.fomoPendingOff
                ? 'RESTART PENDING OFF'
                : 'SAVE FOMO OFF (NEXT LONDON)'}
          </button>
        </div>

        {state.fomoPendingOff && (
          <div className="rounded-lg bg-[#1F1A12] border border-[#FFAB40]/45 p-4 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
            <p className="text-xs text-[#FFAB40] leading-relaxed">
              Pending OFF applies automatically at {state.fomoPendingOffLabelSast}. All FOMO entry rules stay fully enforced until then.
            </p>
            <button
              type="button"
              onClick={() => {
                onCancelPendingFomoOff();
                setToggleFeedback({ ok: true, text: 'Pending OFF cancelled — Active stays ON.' });
              }}
              className="min-h-[40px] px-4 py-2 rounded-lg bg-[#1B202B] border border-[#2ECC71]/60 text-[#2ECC71] text-xs font-bold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer whitespace-nowrap shrink-0"
            >
              Cancel Pending
            </button>
          </div>
        )}

        {toggleFeedback && (
          <p className="text-xs font-medium text-[#FFAB40]">{toggleFeedback.text}</p>
        )}
      </section>

      {/* Moved Opening / Entry Rules — Each setting saves & cancels independently */}
      <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#FFAB40]/40 p-6 space-y-6">
        <div className="space-y-1 border-b border-[#283040] pb-3">
          <h2 className="text-base font-semibold text-[#FFAB40]">
            Opening &amp; Entry Rules (Tier 2 — Auto-applies Next London {londonLabel} SAST)
          </h2>
          <p className="text-xs text-[#CBD5E1] leading-relaxed">
            Edit any field and press Save. Saving a pending field again restarts its pending timer. Cancelling keeps the Active value.
          </p>
        </div>

        {/* 1. Ratio */}
        <EntryRuleCard
          title="Ratio (Split)"
          activeValue={`${active.ratioFirstPct}/${active.ratioSecondPct}`}
          pendingItem={pending.ratio}
          trustedNowMs={trustedNowMs}
          onCancel={() => onCancelPendingTier2Setting('ratio')}
          onSave={handleSaveRatio}
          feedback={feedbackMap.ratio}
        >
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <label className="space-y-1 text-xs">
              <span className="text-[#CBD5E1] block">Ratio First % (0-100)</span>
              <input
                type="number"
                step="1"
                min="0"
                max="100"
                value={ratioFirst}
                onChange={(e) => setRatioFirst(e.target.value)}
                className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
            </label>
            <label className="space-y-1 text-xs">
              <span className="text-[#CBD5E1] block">Ratio Second % (auto)</span>
              <input
                type="number"
                disabled
                value={derivedRatioSecond}
                className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#94A3B8] opacity-70"
              />
            </label>
          </div>
        </EntryRuleCard>

        {/* 2. Opening Price */}
        <EntryRuleCard
          title="Opening Price"
          activeValue={active.openingPrice != null ? String(active.openingPrice) : 'Not set'}
          pendingItem={pending.openingPrice}
          trustedNowMs={trustedNowMs}
          onCancel={() => onCancelPendingTier2Setting('openingPrice')}
          onSave={handleSaveOpeningPrice}
          feedback={feedbackMap.openingPrice}
        >
          <input
            type="number"
            step="any"
            min="0"
            placeholder="Not set"
            value={openingPrice}
            onChange={(e) => setOpeningPrice(e.target.value)}
            className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
          />
        </EntryRuleCard>

        {/* 3. Entry Zone Distance */}
        <EntryRuleCard
          title="Entry Zone Distance (from Opening Price)"
          activeValue={active.riskDistance != null ? String(active.riskDistance) : 'Not set'}
          pendingItem={pending.riskDistance}
          trustedNowMs={trustedNowMs}
          onCancel={() => onCancelPendingTier2Setting('riskDistance')}
          onSave={handleSaveRiskDistance}
          feedback={feedbackMap.riskDistance}
        >
          <input
            type="number"
            step="any"
            min="0"
            placeholder="Not set"
            value={riskDistance}
            onChange={(e) => setRiskDistance(e.target.value)}
            className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
          />
        </EntryRuleCard>

        {/* 4. Max Trades / Setups per Session */}
        <EntryRuleCard
          title="Max Trades / Setups per Session"
          activeValue={`${active.setupsPerSession}`}
          pendingItem={pending.setupsPerSession}
          trustedNowMs={trustedNowMs}
          onCancel={() => onCancelPendingTier2Setting('setupsPerSession')}
          onSave={handleSaveSetups}
          feedback={feedbackMap.setupsPerSession}
        >
          <input
            type="number"
            step="1"
            min="1"
            max="10"
            value={setupsPerSession}
            onChange={(e) => setSetupsPerSession(e.target.value)}
            className="w-full min-h-[42px] rounded-lg bg-[#0C0E12] border border-[#283040] px-3 text-sm font-mono-tabular text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
          />
        </EntryRuleCard>
      </section>
    </div>
  );
}

interface EntryRuleCardProps {
  title: string;
  activeValue: string;
  pendingItem?: PendingTier2Item;
  trustedNowMs: number;
  onSave: () => void;
  onCancel: () => void;
  feedback?: { ok: boolean; text: string };
  children: React.ReactNode;
}

function EntryRuleCard({
  title,
  activeValue,
  pendingItem,
  trustedNowMs,
  onSave,
  onCancel,
  feedback,
  children,
}: EntryRuleCardProps) {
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
