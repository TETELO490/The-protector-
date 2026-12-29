import { useState } from 'react';
import {
  BYPASS_REQUEST_META,
  BypassRequestType,
  PersistedProtectorState,
} from '../types';
import { formatCountdown } from '../utils/sastClock';

interface GuardViewProps {
  state: PersistedProtectorState;
  networkSynced: boolean;
  networkSource: string;
  uninstallRemainingSeconds: number;
  awaitSecondConfirmation: boolean;
  windowRemainingSeconds: number;
  onSyncNetworkUtc: () => Promise<boolean>;
  onStartAntiBypassRequest: (type: BypassRequestType) => void;
  onConfirmSecondStep: (typedText: string) => { ok: boolean; message: string };
  onClearTamperFlag: () => void;
  onCancelAntiBypass: () => void;
  onOpenSetup: () => void;
}

const REQUEST_TYPES: BypassRequestType[] = [
  'UNINSTALL',
  'DISABLE_ACCESSIBILITY',
  'FORCE_STOP',
  'CLEAR_DATA',
  'RULE_CHANGE',
  'TIME_CHANGE',
];

export function GuardView({
  state,
  networkSynced,
  networkSource,
  uninstallRemainingSeconds,
  awaitSecondConfirmation,
  windowRemainingSeconds,
  onSyncNetworkUtc,
  onStartAntiBypassRequest,
  onConfirmSecondStep,
  onClearTamperFlag,
  onCancelAntiBypass,
  onOpenSetup,
}: GuardViewProps) {
  const [selectedType, setSelectedType] = useState<BypassRequestType>('UNINSTALL');
  const [typedConfirm, setTypedConfirm] = useState('');
  const [confirmFeedback, setConfirmFeedback] = useState<{ ok: boolean; message: string } | null>(null);
  const [syncMessage, setSyncMessage] = useState('');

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
          Uninstall, disable Accessibility, Force Stop, Clear Data, rule changes, and time-change bypass all require a 24-hour request inside this app, followed by typing UNINSTALL / CONFIRM to open a strict 5-minute window.
        </p>
      </div>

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

        {/* 24h Anti-Bypass Delay + Typed Second Confirmation + 5m Window */}
        <section
          className={`rounded-xl bg-[#090B0F]/56 backdrop-blur-[2px] border p-6 space-y-4 ${
            state.unlockWindowActive
              ? 'border-[#FFAB40]/60'
              : state.uninstallRequestActive
                ? 'border-[#FF4D4F]/60'
                : 'border-[#332D22]'
          }`}
        >
          <div className="border-b border-[#283040] pb-3">
            <h2 className="text-base font-semibold text-[#F1F5F9]">
              24-Hour Anti-Bypass Request
            </h2>
          </div>

          {!state.uninstallRequestActive && !state.unlockWindowActive && (
            <div className="space-y-4">
              <p className="text-xs text-[#CBD5E1] leading-relaxed">
                Select what you want to request. Protection stays fully active during the 24-hour wait, and Accessibility blocks Android Settings pages for The Protector (Force Stop, Clear Data, Uninstall, Accessibility, Device Admin).
              </p>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {REQUEST_TYPES.map((rt) => {
                  const active = selectedType === rt;
                  return (
                    <button
                      key={rt}
                      type="button"
                      onClick={() => setSelectedType(rt)}
                      className={`min-h-[44px] px-3 py-2 rounded-lg border text-xs font-medium text-left transition-colors cursor-pointer ${
                        active
                          ? 'bg-[#FF5722]/20 border-[#FF5722] text-[#FFAB40]'
                          : 'bg-[#0C0E12]/70 border-[#283040] text-[#CBD5E1] hover:border-[#64748B]'
                      }`}
                    >
                      {BYPASS_REQUEST_META[rt].label}
                    </button>
                  );
                })}
              </div>

              <button
                type="button"
                onClick={() => {
                  setConfirmFeedback(null);
                  setTypedConfirm('');
                  onStartAntiBypassRequest(selectedType);
                }}
                className="min-h-[48px] w-full px-5 py-2.5 rounded-lg bg-[#B71C1C] text-white text-sm font-semibold hover:bg-[#C62828] transition-colors cursor-pointer"
              >
                Start 24h Request ({BYPASS_REQUEST_META[selectedType].label})
              </button>
            </div>
          )}

          {state.uninstallRequestActive && !awaitSecondConfirmation && (
            <div className="space-y-4 pt-1">
              <div className="text-xs font-semibold text-[#FF4D4F]">
                Active request: {BYPASS_REQUEST_META[state.uninstallRequestType].label}
              </div>
              <div className="space-y-1">
                <span className="text-xs text-[#CBD5E1]">Time remaining (monotonic UTC)</span>
                <div className="text-3xl font-bold font-mono-tabular text-[#FFAB40]">
                  {formatCountdown(uninstallRemainingSeconds)}
                </div>
              </div>
              <p className="text-xs text-[#CBD5E1] leading-relaxed">
                Protection stays fully active. On Android, Accessibility blocks Settings pages for The Protector (App Info, Force Stop, Clear Data, Uninstall, Accessibility, Device Admin) and shows this remaining countdown.
              </p>
              <button
                type="button"
                onClick={onCancelAntiBypass}
                className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#1B202B] border border-[#2ECC71]/50 text-[#2ECC71] text-sm font-semibold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer"
              >
                Cancel Request and Keep Protection ON
              </button>
            </div>
          )}

          {awaitSecondConfirmation && (
            <div className="space-y-4 pt-1">
              <div className="text-xs font-semibold text-[#FFAB40]">
                24 hours complete — Second confirmation required
              </div>
              <p className="text-xs text-[#CBD5E1]">
                Type <strong className="font-mono text-white">{BYPASS_REQUEST_META[state.uninstallRequestType].requiredKeyword}</strong> exactly in capital letters to unlock a strict 5-minute window.
              </p>
              <input
                type="text"
                value={typedConfirm}
                onChange={(e) => setTypedConfirm(e.target.value)}
                placeholder={`Type ${BYPASS_REQUEST_META[state.uninstallRequestType].requiredKeyword}`}
                className="w-full min-h-[44px] rounded-lg bg-[#0C0E12] border border-[#332D22] px-3 text-sm font-mono text-[#F1F5F9] focus:outline-none focus:border-[#FF5722]"
              />
              {confirmFeedback && (
                <p className={`text-xs font-medium ${confirmFeedback.ok ? 'text-[#2ECC71]' : 'text-[#FF4D4F]'}`}>
                  {confirmFeedback.message}
                </p>
              )}
              <button
                type="button"
                onClick={() => {
                  const res = onConfirmSecondStep(typedConfirm);
                  setConfirmFeedback(res);
                  if (res.ok) setTypedConfirm('');
                }}
                className="min-h-[48px] w-full px-4 py-2.5 rounded-lg bg-[#FF5722] text-white text-sm font-semibold hover:bg-[#F4511E] transition-colors cursor-pointer"
              >
                Confirm and Open 5-Minute Window
              </button>
              <button
                type="button"
                onClick={onCancelAntiBypass}
                className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#1B202B] border border-[#2ECC71]/50 text-[#2ECC71] text-sm font-semibold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer"
              >
                Cancel and Stay Protected
              </button>
            </div>
          )}

          {state.unlockWindowActive && (
            <div className="space-y-4 pt-1">
              <div className="text-xs font-semibold text-[#FFAB40]">
                5-minute window active ({BYPASS_REQUEST_META[state.uninstallRequestType].label})
              </div>
              <div className="text-3xl font-bold font-mono-tabular text-[#FF4D4F]">
                {formatCountdown(windowRemainingSeconds)}
              </div>
              <p className="text-xs text-[#CBD5E1]">
                Window closes automatically at 0:00 and full protection re-locks immediately.
              </p>
              {state.timeTamperDetected && (
                <button
                  type="button"
                  onClick={onClearTamperFlag}
                  className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#1B202B] border border-[#FFAB40]/60 text-[#FFAB40] text-sm font-semibold hover:bg-[#FFAB40]/10 transition-colors cursor-pointer"
                >
                  Clear Time-Tamper Lock (5m Window)
                </button>
              )}
              <button
                type="button"
                onClick={onCancelAntiBypass}
                className="min-h-[44px] w-full px-4 py-2 rounded-lg bg-[#1B202B] border border-[#2ECC71]/50 text-[#2ECC71] text-sm font-semibold hover:bg-[#2ECC71]/10 transition-colors cursor-pointer"
              >
                Re-lock Protection Now
              </button>
            </div>
          )}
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
            No events logged yet. Anti-bypass requests, tamper attempts, and rule updates are recorded here.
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
                      ev.category === 'SECURITY' || ev.category === 'TAMPER' || ev.category === 'ANTI_BYPASS'
                        ? 'text-[#FF4D4F]'
                        : ev.category === 'RULES'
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
