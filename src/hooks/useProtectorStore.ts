import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AccountMode,
  BYPASS_REQUEST_META,
  BypassRequestType,
  EventLogEntry,
  PermissionChecklist,
  PersistedProtectorState,
  RulesConfig,
} from '../types';
import {
  evaluateSastSession,
  formatCountdown,
  formatDateTimeSast,
  getTodayDateSast,
  getTomorrowDateSast,
} from '../utils/sastClock';

const STORAGE_KEY = 'the_protector_web_preview_v2';
const UNINSTALL_COOLDOWN_MS = 24 * 60 * 60 * 1000; // 24 hours
const UNLOCK_WINDOW_MS = 5 * 60 * 1000; // 5 minutes ONLY
const CLOCK_DRIFT_THRESHOLD_MS = 120_000; // 2 minutes

function createInitialState(nowMs: number): PersistedProtectorState {
  const today = getTodayDateSast(nowMs);
  return {
    permissions: {
      accessibilityEnabled: false,
      overlayGranted: false,
      usageAccessGranted: false,
      notificationsGranted: false,
      deviceAdminEnabled: false,
      ignoringBatteryOptimizations: false,
      vibratorAvailable: true,
    },
    protectionStarted: false,
    sessionKey: '',
    accountMode: 'NONE',
    activeRules: {
      propRiskUsd: 20,
      countdownMinutes: 2,
      londonStart: '08:50',
      londonEnd: '11:00',
      newYorkStart: '14:50',
      newYorkEnd: '16:30',
      setupsPerSession: 1,
      liveDepositsPerSession: 1,
      effectiveDateSast: today,
    },
    pendingRules: null,
    uninstallRequestActive: false,
    uninstallRequestType: 'UNINSTALL',
    uninstallTargetEpochMs: 0,
    unlockWindowActive: false,
    unlockWindowEndEpochMs: 0,
    timeTamperDetected: false,
    timeTamperReason: '',
    events: [],
  };
}

function loadState(): PersistedProtectorState {
  const nowMs = Date.now();
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY) || window.localStorage.getItem('the_protector_web_preview_v1');
    if (!raw) return createInitialState(nowMs);
    const parsed = JSON.parse(raw) as Partial<PersistedProtectorState>;
    const base = createInitialState(nowMs);
    return {
      ...base,
      ...parsed,
      permissions: { ...base.permissions, ...(parsed.permissions ?? {}) },
      activeRules: { ...base.activeRules, ...(parsed.activeRules ?? {}) },
      pendingRules: parsed.pendingRules ?? null,
      events: Array.isArray(parsed.events) ? parsed.events : [],
    };
  } catch {
    return createInitialState(nowMs);
  }
}

function appendLog(
  events: EventLogEntry[],
  category: EventLogEntry['category'],
  message: string,
  nowMs: number
): EventLogEntry[] {
  const entry: EventLogEntry = {
    id: `${nowMs}-${Math.random().toString(36).slice(2, 8)}`,
    timestampEpochMs: nowMs,
    dateTimeSast: formatDateTimeSast(nowMs),
    category,
    message,
  };
  return [entry, ...events].slice(0, 100);
}

export function useProtectorStore() {
  const [state, setState] = useState<PersistedProtectorState>(loadState);
  const [networkSynced, setNetworkSynced] = useState(false);
  const [networkSource, setNetworkSource] = useState('Not synced yet');

  // Monotonic anchor: immune to manual phone/computer clock changes while tab is open
  const anchorEpochRef = useRef<number>(Date.now());
  const anchorPerfRef = useRef<number>(performance.now());
  const [trustedNowMs, setTrustedNowMs] = useState<number>(() => Date.now());

  const getMonotonicNow = useCallback(() => {
    return anchorEpochRef.current + Math.max(0, performance.now() - anchorPerfRef.current);
  }, []);

  const syncNetworkUtc = useCallback(async (): Promise<boolean> => {
    try {
      const resp = await fetch(`${window.location.origin}/index.html`, {
        method: 'HEAD',
        cache: 'no-store',
      });
      const dateHeader = resp.headers.get('Date');
      if (dateHeader) {
        const netMs = Date.parse(dateHeader);
        if (Number.isFinite(netMs) && netMs > 1_700_000_000_000) {
          const wallMs = Date.now();
          anchorEpochRef.current = netMs;
          anchorPerfRef.current = performance.now();
          setTrustedNowMs(netMs);
          setNetworkSynced(true);
          setNetworkSource('Server UTC Date header');
          const skew = Math.abs(wallMs - netMs);
          if (skew > CLOCK_DRIFT_THRESHOLD_MS) {
            setState((prev) => ({
              ...prev,
              timeTamperDetected: true,
              timeTamperReason: `Local clock differs from network UTC by ${Math.round(skew / 1000)}s`,
              events: appendLog(
                prev.events,
                'TAMPER',
                `Manual clock skew detected (${Math.round(skew / 1000)}s vs network UTC) — staying locked`,
                netMs
              ),
            }));
          }
          return true;
        }
      }
    } catch {
      // Offline / header unavailable
    }
    return false;
  }, []);

  // Initial network UTC sync
  useEffect(() => {
    syncNetworkUtc();
  }, [syncNetworkUtc]);

  // Persist to localStorage
  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
    } catch {
      // Ignore storage quota errors
    }
  }, [state]);

  // 1-second monotonic tick: ignores manual clock jumps, expires 5m window, promotes tomorrow rules
  useEffect(() => {
    const id = window.setInterval(() => {
      const monoNow = getMonotonicNow();
      const wallNow = Date.now();
      setTrustedNowMs(monoNow);

      const drift = Math.abs(wallNow - monoNow);

      setState((prev) => {
        let next = prev;
        let changed = false;

        if (drift > CLOCK_DRIFT_THRESHOLD_MS && !prev.timeTamperDetected) {
          const reason = `Clock jumped by ${Math.round(drift / 1000)}s relative to monotonic time`;
          next = {
            ...next,
            timeTamperDetected: true,
            timeTamperReason: reason,
            events: appendLog(next.events, 'TAMPER', `Tamper attempt logged: ${reason} — staying locked`, monoNow),
          };
          changed = true;
        }

        if (next.unlockWindowActive && monoNow >= next.unlockWindowEndEpochMs) {
          next = {
            ...next,
            unlockWindowActive: false,
            unlockWindowEndEpochMs: 0,
            events: appendLog(next.events, 'SECURITY', '5-minute unlock window expired — protection re-locked', monoNow),
          };
          changed = true;
        }

        const today = getTodayDateSast(monoNow);
        if (next.pendingRules && next.pendingRules.effectiveDateSast && today >= next.pendingRules.effectiveDateSast) {
          next = {
            ...next,
            activeRules: { ...next.pendingRules },
            pendingRules: null,
            events: appendLog(next.events, 'RULES', `Pending rules became active for ${today} SAST`, monoNow),
          };
          changed = true;
        }

        return changed ? next : prev;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [getMonotonicNow]);

  const sessionEval = evaluateSastSession(trustedNowMs, state.activeRules);

  useEffect(() => {
    if (sessionEval.sessionType === 'CLOSED') return;
    if (state.sessionKey && state.sessionKey !== sessionEval.sessionKey) {
      setState((prev) => ({
        ...prev,
        sessionKey: sessionEval.sessionKey,
        accountMode: 'NONE',
      }));
    }
  }, [sessionEval.sessionKey, sessionEval.sessionType, state.sessionKey]);

  const togglePermission = useCallback(
    (key: keyof PermissionChecklist, label: string) => {
      const current = getMonotonicNow();
      setState((prev) => {
        const updated = !prev.permissions[key];
        return {
          ...prev,
          permissions: { ...prev.permissions, [key]: updated },
          events: appendLog(prev.events, 'PERMISSION', `${label} set to ${updated ? 'ON' : 'OFF'} (web preview)`, current),
        };
      });
    },
    [getMonotonicNow]
  );

  const startProtection = useCallback(() => {
    const current = getMonotonicNow();
    let ok = false;
    setState((prev) => {
      if (!prev.permissions.accessibilityEnabled || !prev.permissions.overlayGranted) return prev;
      ok = true;
      return {
        ...prev,
        protectionStarted: true,
        sessionKey: sessionEval.sessionKey,
        events: appendLog(prev.events, 'SYSTEM', 'Protection started in preview', current),
      };
    });
    return ok;
  }, [getMonotonicNow, sessionEval.sessionKey]);

  const chooseAccountMode = useCallback(
    (mode: AccountMode) => {
      if (mode === 'NONE') return;
      const current = getMonotonicNow();
      setState((prev) => {
        if (prev.accountMode !== 'NONE' && prev.sessionKey === sessionEval.sessionKey) return prev;
        const label = mode === 'PROP_FIRM' ? 'PROP FIRM' : 'LIVE ACCOUNT';
        return {
          ...prev,
          sessionKey: sessionEval.sessionKey,
          accountMode: mode,
          events: appendLog(prev.events, 'MODE', `Session mode locked to ${label} for ${sessionEval.sessionLabel}`, current),
        };
      });
    },
    [getMonotonicNow, sessionEval.sessionKey, sessionEval.sessionLabel]
  );

  const savePendingRules = useCallback(
    (rules: Omit<RulesConfig, 'effectiveDateSast'>) => {
      const current = getMonotonicNow();
      const tomorrow = getTomorrowDateSast(current);
      setState((prev) => ({
        ...prev,
        pendingRules: { ...rules, effectiveDateSast: tomorrow },
        events: appendLog(prev.events, 'RULES', `Saved pending rules (Pending - Applies Tomorrow: ${tomorrow} SAST)`, current),
      }));
      return tomorrow;
    },
    [getMonotonicNow]
  );

  const startAntiBypassRequest = useCallback(
    (type: BypassRequestType) => {
      const current = getMonotonicNow();
      setState((prev) => {
        if (prev.uninstallRequestActive || prev.unlockWindowActive) return prev;
        return {
          ...prev,
          uninstallRequestActive: true,
          uninstallRequestType: type,
          uninstallTargetEpochMs: current + UNINSTALL_COOLDOWN_MS,
          events: appendLog(
            prev.events,
            'ANTI_BYPASS',
            `24h request started for ${BYPASS_REQUEST_META[type].label} — protection stays active & Settings blocked`,
            current
          ),
        };
      });
    },
    [getMonotonicNow]
  );

  const confirmSecondStepAndOpen5MinWindow = useCallback(
    (typedText: string): { ok: boolean; message: string } => {
      const current = getMonotonicNow();
      if (!state.uninstallRequestActive) {
        return { ok: false, message: 'No active 24-hour request.' };
      }
      const remSec = Math.max(0, Math.ceil((state.uninstallTargetEpochMs - current) / 1000));
      if (remSec > 0) {
        return { ok: false, message: `24-hour countdown not finished (${formatCountdown(remSec)} left).` };
      }
      const expected = BYPASS_REQUEST_META[state.uninstallRequestType].requiredKeyword;
      if (typedText.trim() !== expected) {
        setState((prev) => ({
          ...prev,
          events: appendLog(
            prev.events,
            'TAMPER',
            `Incorrect second confirmation entered for ${BYPASS_REQUEST_META[prev.uninstallRequestType].label}`,
            current
          ),
        }));
        return { ok: false, message: `Type ${expected} exactly in capital letters to unlock the 5-minute window.` };
      }

      setState((prev) => ({
        ...prev,
        uninstallRequestActive: false,
        uninstallTargetEpochMs: 0,
        unlockWindowActive: true,
        unlockWindowEndEpochMs: current + UNLOCK_WINDOW_MS,
        events: appendLog(
          prev.events,
          'SECURITY',
          `Second confirmation (${expected}) accepted — 5-minute window opened`,
          current
        ),
      }));
      return { ok: true, message: '5-minute window active. Protection re-locks automatically when timer hits 0:00.' };
    },
    [getMonotonicNow, state.uninstallRequestActive, state.uninstallRequestType, state.uninstallTargetEpochMs]
  );

  const clearTamperFlagDuringUnlockWindow = useCallback(() => {
    const current = getMonotonicNow();
    setState((prev) => {
      if (!prev.unlockWindowActive) return prev;
      return {
        ...prev,
        timeTamperDetected: false,
        timeTamperReason: '',
        events: appendLog(prev.events, 'SECURITY', 'Time-tamper lock cleared during authorized 5-minute window', current),
      };
    });
  }, [getMonotonicNow]);

  const cancelAntiBypass = useCallback(() => {
    const current = getMonotonicNow();
    setState((prev) => ({
      ...prev,
      uninstallRequestActive: false,
      uninstallTargetEpochMs: 0,
      unlockWindowActive: false,
      unlockWindowEndEpochMs: 0,
      events: appendLog(prev.events, 'SECURITY', 'Anti-bypass request / 5m window cancelled — full protection active', current),
    }));
  }, [getMonotonicNow]);

  const requiredReady =
    state.permissions.accessibilityEnabled && state.permissions.overlayGranted;

  const uninstallRemainingSeconds = state.uninstallRequestActive
    ? Math.max(0, Math.ceil((state.uninstallTargetEpochMs - trustedNowMs) / 1000))
    : 0;

  const awaitSecondConfirmation = state.uninstallRequestActive && uninstallRemainingSeconds <= 0;

  const windowRemainingSeconds = state.unlockWindowActive
    ? Math.max(0, Math.ceil((state.unlockWindowEndEpochMs - trustedNowMs) / 1000))
    : 0;

  return {
    state,
    sessionEval,
    networkSynced,
    networkSource,
    requiredReady,
    uninstallRemainingSeconds,
    awaitSecondConfirmation,
    windowRemainingSeconds,
    togglePermission,
    startProtection,
    chooseAccountMode,
    savePendingRules,
    syncNetworkUtc,
    startAntiBypassRequest,
    confirmSecondStepAndOpen5MinWindow,
    clearTamperFlagDuringUnlockWindow,
    cancelAntiBypass,
  };
}
