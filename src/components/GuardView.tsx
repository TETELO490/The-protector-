import { useState } from 'react';
import {
  BYPASS_REQUEST_META,
  GUARD_CONTROL_KEYS,
  GuardControlKey,
  PersistedProtectorState,
} from '../types';
import { formatCountdown } from '../utils/sastClock';

interface GuardViewProps {
  state: PersistedProtectorState;
  trustedNowMs: number;
  networkSynced: boolean;
  networkSource: string;
  onSyncNetworkUtc: () => Promise<boolean>;
  onSaveGuardProtection: (key: GuardControlKey, turnOn: boolean) => { ok: boolean; message: string };
  onCancelPendingGuardProtection: (key: GuardControlKey) => void;
  onSetTestingBypass: (enabled: boolean) => void;
  onApplyAllPendingNow: () => string;
  onOpenSetup: () => void;
}

export function GuardView({
  state,
  trustedNowMs,
  networkSynced,
  networkSource,
  onSyncNetworkUtc,
  onSaveGuardProtection,
  onCancelPendingGuardProtection,
  onSetTestingBypass,
  onApplyAllPendingNow,
  onOpenSetup,
}: GuardViewProps) {
  const [feedbackMap, setFeedbackMap] = useState<Partial<Record<GuardControlKey, string>>>({});
  const [syncMessage, setSyncMessage] = useState('');
  const [bypassMessage, setBypassMessage] = useState('');

  const handleSync = async () => {
    setSyncMessage('Syncing UTC...');
    const ok = await onSyncNetworkUtc();
    setSyncMessage(ok ? 'UTC synced.' : 'Offline — monotonic anchor active.');
    setTimeout(() => setSyncMessage(''), 2500);
  };

  return (
    <div className="space-y-8">
      <div className="border-b border-[#283040] pb-6 space-y-2">
        <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9]">
          Anti-Bypass &amp; Security
        </h1>
        <p className="text-sm text-[#CBD5E1] max-w-2xl leading-relaxed">
          No unlock windows and no confirmation step. Turning a protection ON applies immediately. Saving a protection OFF starts a 24-hour countdown and applies automatically when it reaches 00:00:00.
        </p>
      </div>

      {/* Temporary Testing Bypass (Default OFF — easy to clear or remove later) */}
      <section
        className={`rounded-xl backdrop-blur-[2px] border p-6 space-y-4 ${
          state.testingBypassEnabled
            ? 'bg-[#211A0E]/85 border-[#FFAB40]'
            : 'bg-[#090B0F]/56 border-dashed border-[#FFAB40]/45'
        }`}
      >
        <div className="flex flex-col sm:flex-row sm:items-start sm:justify-between gap-3 border-b border-[#283040] pb-3">
          <div className="space-y-1">
            <h2 className="text-base font-semibold text-[#FFAB40]">
              Temporary Testing Bypass
            </h2>
            <p className="text-xs text-[#CBD5E1] max-w-2xl leading-relaxed">
              {state.testingBypassEnabled
                ? 'ACTIVE — All Guard event logs are paused, locks and overlays are bypassed, and you can apply pending rules instantly for testing. Admin app approval is always required on Android. Clear this bypass when finished.'
                : 'OFF — Real protection and Guard logging are active. Turn this ON only while testing to pause all logging and bypass locks and setup gates. Admin app approval is always required on Android.'}
            </p>
          </div>
          <span
            className={`text-xs font-mono-tabular font-bold whitespace-nowrap shrink-0 ${
              state.testingBypassEnabled ? 'text-[#FFAB40]' : 'text-[#2ECC71]'
            }`}
          >
            {state.testingBypassEnabled ? 'ACTIVE (LOGS PAUSED)' : 'OFF (PROTECTED)'}
          </span>
        </div>

        <div className="flex flex-wrap gap-3">
          {state.testingBypassEnabled ? (
            <>
              <button
                type="button"
                onClick={() => {
                  onSetTestingBypass(false);
                  setBypassMessage('Testing bypass cleared — full protection and logging restored.');
                }}
                className="min-h-[42px] px-5 py-2 rounded-lg bg-[#2ECC71] text-black text-xs font-bold hover:bg-[#27AE60] transition-colors cursor-pointer"
              >
                Clear Bypass &amp; Restore Protection
              </button>
              <button
                type="button"
                onClick={() => {
                  const msg = onApplyAllPendingNow();
                  setBypassMessage(msg);
                }}
                className="min-h-[42px] px-5 py-2 rounded-lg bg-[#FFAB40] text-black text-xs font-bold hover:bg-[#FFB74D] transition-colors cursor-pointer"
              >
                Apply All Pending Changes Now
              </button>
            </>
          ) : (
            <button
              type="button"
              onClick={() => {
                onSetTestingBypass(true);
                setBypassMessage('Testing bypass enabled — no new events will be logged until cleared.');
              }}
              className="min-h-[42px] px-5 py-2 rounded-lg bg-[#1B202B] border border-[#FFAB40]/70 text-[#FFAB40] text-xs font-bold hover:bg-[#FFAB40]/10 transition-colors cursor-pointer"
            >
              Enable Testing Bypass
            </button>
          )}
        </div>

        {bypassMessage && (
          <p className="text-xs text-[#FFAB40] font-medium">{bypassMessage}</p>
        )}
      </section>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6 items-start">
        {/* Security & Network Time Integrity */}
        <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-4">
          <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">Security &amp; Time Integrity</h2>
            <button
              type="button"
              onClick={onOpenSetup}
              className="text-xs font-medium text-[#FFAB40] hover:underline whitespace-nowrap shrink-0 cursor-pointer"
            >
              Open checklist
            </button>
          </div>

          <dl className="divide-y divide-[#283040] text-sm">
            {[
              { label: 'Accessibility Service', on: state.permissions.accessibilityEnabled, req: true },
              { label: 'Display Over Other Apps', on: state.permissions.overlayGranted, req: true },
              { label: 'Device Admin', on: state.permissions.deviceAdminEnabled, req: false },
            ].map((row) => (
              <div key={row.label} className="py-3 flex items-center justify-between gap-4">
                <dt className="text-[#CBD5E1]">{row.label}</dt>
                <dd
                  className={`text-xs font-semibold ${
                    row.on ? 'text-[#2ECC71]' : row.req ? 'text-[#FF4D4F]' : 'text-[#FFAB40]'
                  }`}
                >
                  {row.on ? 'ON' : 'OFF'}
                </dd>
              </div>
            ))}
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#CBD5E1]">Network UTC Time</dt>
              <dd className={`text-xs font-semibold ${networkSynced ? 'text-[#2ECC71]' : 'text-[#FFAB40]'}`}>
                {networkSynced ? networkSource : 'Monotonic local'}
              </dd>
            </div>
            <div className="py-3 flex items-center justify-between gap-4">
              <dt className="text-[#CBD5E1]">Clock Integrity</dt>
              <dd className={`text-xs font-semibold ${state.timeTamperDetected ? 'text-[#FF4D4F]' : 'text-[#2ECC71]'}`}>
                {state.timeTamperDetected ? 'TAMPER LOCKED' : 'VERIFIED'}
              </dd>
            </div>
          </dl>

          {state.timeTamperDetected && (
            <p className="text-xs text-[#FF4D4F] font-medium">
              {state.timeTamperReason || 'Manual clock change detected — staying locked.'}
            </p>
          )}

          <div className="flex items-center justify-between gap-3 pt-1">
            <button
              type="button"
              onClick={handleSync}
              className="min-h-[40px] px-4 py-2 rounded-lg bg-[#1B202B] border border-[#332D22] text-xs font-semibold text-[#F1F5F9] hover:border-[#FF5722] transition-colors cursor-pointer"
            >
              Sync Network UTC
            </button>
            {syncMessage && <span className="text-xs text-[#FFAB40]">{syncMessage}</span>}
          </div>
        </section>

        {/* Tier 1 Protection Controls (Direct Save -> Auto-apply 24h after Save) */}
        <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#FF4D4F]/45 p-6 space-y-4">
          <div className="border-b border-[#283040] pb-3 space-y-1">
            <h2 className="text-base font-semibold text-[#FF4D4F]">
              Tier 1 Protection Controls (24h after Save)
            </h2>
            <p className="text-xs text-[#CBD5E1]">
              Protection stays fully active during the 24h countdown and changes automatically when due.
            </p>
          </div>

          <div className="space-y-3">
            {GUARD_CONTROL_KEYS.map((key) => {
              const ctrl = state.guardControls[key];
              const meta = BYPASS_REQUEST_META[key];
              const isTimeChange = key === 'TIME_CHANGE';
              const windowOpen = !isTimeChange && !ctrl.active && (ctrl.windowExpiresAtEpochMs ?? 0) > 0;
              const remSec = ctrl.pendingOff
                ? Math.max(0, Math.ceil((ctrl.appliesAtEpochMs - trustedNowMs) / 1000))
                : 0;
              const winRemSec = windowOpen
                ? Math.max(0, Math.ceil(((ctrl.windowExpiresAtEpochMs ?? 0) - trustedNowMs) / 1000))
                : 0;
              const activeLabel = isTimeChange
                ? state.timeTamperDetected
                  ? 'LOCKED'
                  : 'VERIFIED'
                : windowOpen
                  ? 'Allowed (30-min window)'
                  : ctrl.active
                    ? 'Blocked'
                    : 'Allowed';
              const activeColor = isTimeChange
                ? state.timeTamperDetected
                  ? 'text-[#FF4D4F]'
                  : 'text-[#2ECC71]'
                : windowOpen
                  ? 'text-[#FFAB40]'
                  : ctrl.active
                    ? 'text-[#2ECC71]'
                    : 'text-[#94A3B8]';

              return (
                <div
                  key={key}
                  className={`rounded-lg bg-[#0C0E12]/75 border p-4 space-y-2.5 ${
                    windowOpen ? 'border-[#FF4D4F]' : ctrl.pendingOff ? 'border-[#FFAB40]' : 'border-[#283040]'
                  }`}
                >
                  <div className="space-y-0.5">
                    <div className="text-sm font-semibold text-[#F1F5F9]">{meta.label}</div>
                    <p className="text-[11px] text-[#94A3B8]">{meta.description}</p>
                    <div className={`text-xs font-mono-tabular font-semibold ${activeColor}`}>
                      Active: {activeLabel}
                    </div>
                  </div>

                  {windowOpen && (
                    <div className="rounded-md bg-[#2A1214] border border-[#FF4D4F]/60 px-3 py-2 text-xs font-mono-tabular font-bold text-[#FF4D4F]">
                      Window closes automatically at: {ctrl.windowExpiresLabelSast} ({formatCountdown(winRemSec)} left)
                    </div>
                  )}

                  {ctrl.pendingOff && (
                    <div className="rounded-md bg-[#1F1A12] border border-[#FFAB40]/45 px-3 py-2 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
                      <span className="text-xs font-mono-tabular text-[#FFAB40]">
                        Active: {activeLabel} | Pending: {isTimeChange ? 'CLEARED' : 'Allowed'} | Applies: {ctrl.appliesLabelSast} ({formatCountdown(remSec)} left)
                      </span>
                      <button
                        type="button"
                        onClick={() => {
                          onCancelPendingGuardProtection(key);
                          setFeedbackMap((prev) => ({
                            ...prev,
                            [key]: `Cancelled pending request — Active stays ${activeLabel}.`,
                          }));
                        }}
                        className="px-3 py-1.5 rounded-md bg-[#1B202B] border border-[#2ECC71]/60 text-[#2ECC71] text-[11px] font-bold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer whitespace-nowrap shrink-0"
                      >
                        Cancel Pending
                      </button>
                    </div>
                  )}

                  {feedbackMap[key] && (
                    <p className="text-xs text-[#FFAB40]">{feedbackMap[key]}</p>
                  )}

                  <div className="flex flex-wrap gap-2">
                    {!isTimeChange && !ctrl.active && (
                      <button
                        type="button"
                        onClick={() => {
                          const res = onSaveGuardProtection(key, true);
                          setFeedbackMap((prev) => ({ ...prev, [key]: res.message }));
                        }}
                        className="min-h-[38px] px-4 py-1.5 rounded-lg bg-[#2ECC71] text-black text-xs font-bold hover:bg-[#27AE60] transition-colors cursor-pointer"
                      >
                        Re-Block Now
                      </button>
                    )}

                    {(!isTimeChange && ctrl.active) || (isTimeChange && state.timeTamperDetected) ? (
                      <button
                        type="button"
                        onClick={() => {
                          const res = onSaveGuardProtection(key, false);
                          setFeedbackMap((prev) => ({ ...prev, [key]: res.message }));
                        }}
                        className="min-h-[38px] px-4 py-1.5 rounded-lg bg-[#B71C1C] text-white text-xs font-semibold hover:bg-[#C62828] transition-colors cursor-pointer"
                      >
                        {ctrl.pendingOff
                          ? 'Save & Restart 24h Timer'
                          : isTimeChange
                            ? 'Save Clear Tamper Lock (+24h)'
                            : 'Save / Request Allow (+24h)'}
                      </button>
                    ) : null}
                  </div>
                </div>
              );
            })}
          </div>
        </section>
      </div>

      {/* Real Event Log */}
      <section className="rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border border-[#332D22] p-6 space-y-4">
        <div className="flex items-baseline justify-between gap-4 border-b border-[#283040] pb-3">
          <h2 className="text-base font-semibold text-[#F1F5F9]">Event Log</h2>
          <span className="text-xs text-[#CBD5E1] tabular-nums">{state.events.length} recorded</span>
        </div>

        {state.events.length === 0 ? (
          <p className="text-sm text-[#CBD5E1] py-2">
            No events logged yet. All saves, cancellations, tamper attempts, and activations are recorded here.
          </p>
        ) : (
          <div className="divide-y divide-[#283040]">
            {state.events.map((ev) => (
              <div
                key={ev.id}
                className="py-3 flex flex-col sm:flex-row sm:items-baseline sm:justify-between gap-1 text-sm"
              >
                <div className="space-y-0.5">
                  <span
                    className={`text-xs font-semibold mr-2 ${
                      ev.category === 'SECURITY' ||
                      ev.category === 'TAMPER' ||
                      ev.category === 'ANTI_BYPASS' ||
                      ev.category === 'TIER 1'
                        ? 'text-[#FF4D4F]'
                        : ev.category === 'RULES' || ev.category === 'TIER 2' || ev.category === 'FOMO'
                          ? 'text-[#FFAB40]'
                          : 'text-[#2ECC71]'
                    }`}
                  >
                    {ev.category}
                  </span>
                  <span className="text-[#F1F5F9]">{ev.message}</span>
                </div>
                <span className="text-xs font-mono-tabular text-[#94A3B8] whitespace-nowrap shrink-0">
                  {ev.dateTimeSast}
                </span>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}
