import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AccountMode,
  AppLockConfig,
  AppLockMethod,
  BYPASS_REQUEST_META,
  EventLogEntry,
  GUARD_CONTROL_KEYS,
  GuardControlKey,
  GuardControlState,
  PendingSessionTimes,
  PendingTier2Item,
  PermissionChecklist,
  PersistedProtectorState,
  RegisteredTradingAccount,
  RulesConfig,
  Tier2FieldKey,
} from '../types';
import {
  evaluateSastSession,
  formatDateTimeSast,
  getNextLondonEffective,
  getTodayDateSast,
} from '../utils/sastClock';
import {
  LOCKOUT_DURATION_MS,
  MAX_FAILED_ATTEMPTS,
  hashLockSecret,
  isValidPattern,
  isValidPin,
  patternToKey,
  verifyLockSecret,
} from '../utils/appLockCrypto';

const STORAGE_KEY = 'the_protector_web_preview_v3';
const TIER1_DELAY_MS = 24 * 60 * 60 * 1000; // Exact 24h after Save
const TIER1_ALLOW_WINDOW_MS = 30 * 60 * 1000; // 30-min limited window after 24h
const CLOCK_DRIFT_THRESHOLD_MS = 120_000; // 2 minutes

function defaultGuardControls(): Record<GuardControlKey, GuardControlState> {
  return {
    UNINSTALL: { key: 'UNINSTALL', active: true, pendingOff: false, savedAtEpochMs: 0, savedAtSast: '', appliesAtEpochMs: 0, appliesLabelSast: '' },
    DISABLE_ACCESSIBILITY: { key: 'DISABLE_ACCESSIBILITY', active: true, pendingOff: false, savedAtEpochMs: 0, savedAtSast: '', appliesAtEpochMs: 0, appliesLabelSast: '' },
    FORCE_STOP: { key: 'FORCE_STOP', active: true, pendingOff: false, savedAtEpochMs: 0, savedAtSast: '', appliesAtEpochMs: 0, appliesLabelSast: '' },
    CLEAR_DATA: { key: 'CLEAR_DATA', active: true, pendingOff: false, savedAtEpochMs: 0, savedAtSast: '', appliesAtEpochMs: 0, appliesLabelSast: '' },
    TIME_CHANGE: { key: 'TIME_CHANGE', active: true, pendingOff: false, savedAtEpochMs: 0, savedAtSast: '', appliesAtEpochMs: 0, appliesLabelSast: '' },
  };
}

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
      newYorkStart: '14:30',
      newYorkEnd: '17:00',
      setupsPerSession: 1,
      liveDepositsPerSession: 1,
      ratioFirstPct: 40,
      ratioSecondPct: 60,
      riskDistance: null,
      openingPrice: null,
      defaultLotSize: null,
      propFirmModeEnabled: true,
      effectiveDateSast: today,
      effectiveEpochMs: 0,
    },
    pendingTier2Items: {},
    pendingSessionTimes: null,
    guardControls: defaultGuardControls(),
    fomoProtectionEnabled: false,
    fomoPendingOff: false,
    fomoSavedAtEpochMs: 0,
    fomoSavedAtSast: '',
    fomoPendingOffDateSast: '',
    fomoPendingOffEpochMs: 0,
    fomoPendingOffLabelSast: '',
    timeTamperDetected: false,
    timeTamperReason: '',
    testingBypassEnabled: false,
    appLock: {
      enabled: false,
      lockMt5Enabled: true,
      method: 'BOTH',
      pinHash: '',
      patternHash: '',
      failedAttempts: 0,
      lockoutUntilEpochMs: 0,
    },
    multiAccountModeEnabled: false,
    registeredAccounts: [],
    multiAccountSessionKey: '',
    events: [],
  };
}

function loadState(): PersistedProtectorState {
  const nowMs = Date.now();
  try {
    const raw =
      window.localStorage.getItem(STORAGE_KEY) ||
      window.localStorage.getItem('the_protector_web_preview_v2') ||
      window.localStorage.getItem('the_protector_web_preview_v1');
    if (!raw) return createInitialState(nowMs);
    const parsed = JSON.parse(raw) as Partial<PersistedProtectorState>;
    const base = createInitialState(nowMs);
    const guards = defaultGuardControls();
    if (parsed.guardControls) {
      for (const k of GUARD_CONTROL_KEYS) {
        if (parsed.guardControls[k]) {
          guards[k] = { ...guards[k], ...parsed.guardControls[k], key: k };
        }
      }
    }
    return {
      ...base,
      ...parsed,
      permissions: { ...base.permissions, ...(parsed.permissions ?? {}) },
      activeRules: { ...base.activeRules, ...(parsed.activeRules ?? {}), liveDepositsPerSession: 1 },
      pendingTier2Items: (() => {
        const cleaned = { ...(parsed.pendingTier2Items ?? {}) };
        delete cleaned.liveDepositsPerSession;
        return cleaned;
      })(),
      pendingSessionTimes: parsed.pendingSessionTimes ?? null,
      guardControls: guards,
      fomoProtectionEnabled: parsed.fomoProtectionEnabled ?? false,
      fomoPendingOff: parsed.fomoPendingOff ?? false,
      fomoSavedAtEpochMs: parsed.fomoSavedAtEpochMs ?? 0,
      fomoSavedAtSast: parsed.fomoSavedAtSast ?? '',
      fomoPendingOffDateSast: parsed.fomoPendingOffDateSast ?? '',
      fomoPendingOffEpochMs: parsed.fomoPendingOffEpochMs ?? 0,
      fomoPendingOffLabelSast: parsed.fomoPendingOffLabelSast ?? '',
      testingBypassEnabled: parsed.testingBypassEnabled ?? false,
      appLock: {
        enabled: parsed.appLock?.enabled ?? false,
        lockMt5Enabled: parsed.appLock?.lockMt5Enabled ?? true,
        method: parsed.appLock?.method ?? 'BOTH',
        pinHash: parsed.appLock?.pinHash ?? '',
        patternHash: parsed.appLock?.patternHash ?? '',
        failedAttempts: parsed.appLock?.failedAttempts ?? 0,
        lockoutUntilEpochMs: parsed.appLock?.lockoutUntilEpochMs ?? 0,
      },
      multiAccountModeEnabled: parsed.multiAccountModeEnabled ?? false,
      registeredAccounts: Array.isArray(parsed.registeredAccounts)
        ? parsed.registeredAccounts
            .filter(
              (a): a is RegisteredTradingAccount =>
                Boolean(a) && typeof a.accountNumber === 'string' && /^\d{6,12}$/.test(a.accountNumber)
            )
            .map((a) => ({
              ...a,
              riskPerSetupUsd:
                typeof a.riskPerSetupUsd === 'number' && Number.isFinite(a.riskPerSetupUsd) && a.riskPerSetupUsd >= 1
                  ? a.riskPerSetupUsd
                  : null,
            }))
        : [],
      multiAccountSessionKey: parsed.multiAccountSessionKey ?? '',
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
  nowMs: number,
  bypassEnabled = false
): EventLogEntry[] {
  if (bypassEnabled) return events;
  const entry: EventLogEntry = {
    id: `${nowMs}-${Math.random().toString(36).slice(2, 8)}`,
    timestampEpochMs: nowMs,
    dateTimeSast: formatDateTimeSast(nowMs),
    category,
    message,
  };
  return [entry, ...events].slice(0, 150);
}

function formatActiveTier2Value(key: Tier2FieldKey, rules: RulesConfig): string {
  switch (key) {
    case 'ratio':
      return `${rules.ratioFirstPct}/${rules.ratioSecondPct}`;
    case 'openingPrice':
      return rules.openingPrice != null ? String(rules.openingPrice) : 'Not set';
    case 'riskDistance':
      return rules.riskDistance != null ? String(rules.riskDistance) : 'Not set';
    case 'setupsPerSession':
      return String(rules.setupsPerSession);
    case 'defaultLotSize':
      return rules.defaultLotSize != null ? String(rules.defaultLotSize) : 'Not set';
    case 'propRiskUsd':
      return `$${rules.propRiskUsd.toFixed(2)}`;
    case 'countdownMinutes':
      return `${rules.countdownMinutes} min`;
    case 'liveDepositsPerSession':
      return String(rules.liveDepositsPerSession);
    case 'propFirmModeEnabled':
      return rules.propFirmModeEnabled ? 'ON' : 'OFF';
  }
}

function getTier2Label(key: Tier2FieldKey): string {
  switch (key) {
    case 'ratio':
      return 'Ratio (Split)';
    case 'openingPrice':
      return 'Opening Price';
    case 'riskDistance':
      return 'Entry Zone Distance';
    case 'setupsPerSession':
      return 'Max Trades / Setups per Session';
    case 'defaultLotSize':
      return 'Lot Size Rule';
    case 'propRiskUsd':
      return 'Risk / SL Threshold';
    case 'countdownMinutes':
      return 'SL Countdown Timer';
    case 'liveDepositsPerSession':
      return 'Live Deposits per Session';
    case 'propFirmModeEnabled':
      return 'Prop Firm Mode';
  }
}

function getTier2Category(key: Tier2FieldKey): EventLogEntry['category'] {
  return key === 'ratio' || key === 'openingPrice' || key === 'riskDistance' || key === 'setupsPerSession'
    ? 'FOMO'
    : 'TIER 2';
}

function formatRawTier2Value(key: Tier2FieldKey, value: number | boolean | null): string {
  if (key === 'ratio') {
    const first = typeof value === 'number' ? Math.max(0, Math.min(100, Math.round(value))) : 40;
    return `${first}/${100 - first}`;
  }
  if (key === 'propFirmModeEnabled') {
    return value ? 'ON' : 'OFF';
  }
  if (key === 'propRiskUsd') {
    return `$${Number(value ?? 20).toFixed(2)}`;
  }
  if (key === 'countdownMinutes') {
    return `${Number(value ?? 2)} min`;
  }
  if (value === null || value === undefined) return 'Not set';
  return String(value);
}

function applyTier2ItemToRules(rules: RulesConfig, item: PendingTier2Item): RulesConfig {
  switch (item.key) {
    case 'ratio': {
      const first = typeof item.value === 'number' ? Math.max(0, Math.min(100, Math.round(item.value))) : rules.ratioFirstPct;
      return { ...rules, ratioFirstPct: first, ratioSecondPct: 100 - first };
    }
    case 'openingPrice':
      return { ...rules, openingPrice: typeof item.value === 'number' ? item.value : null };
    case 'riskDistance':
      return { ...rules, riskDistance: typeof item.value === 'number' ? item.value : null };
    case 'setupsPerSession':
      return { ...rules, setupsPerSession: typeof item.value === 'number' ? Math.max(1, Math.min(10, Math.round(item.value))) : rules.setupsPerSession };
    case 'defaultLotSize':
      return { ...rules, defaultLotSize: typeof item.value === 'number' && item.value > 0 ? item.value : null };
    case 'propRiskUsd':
      return { ...rules, propRiskUsd: typeof item.value === 'number' ? Math.max(1, item.value) : rules.propRiskUsd };
    case 'countdownMinutes':
      return { ...rules, countdownMinutes: typeof item.value === 'number' ? Math.max(1, Math.min(60, Math.round(item.value))) : rules.countdownMinutes };
    case 'liveDepositsPerSession':
      return { ...rules, liveDepositsPerSession: 1 };
    case 'propFirmModeEnabled':
      return { ...rules, propFirmModeEnabled: Boolean(item.value) };
  }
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
            setState((prev) =>
              prev.testingBypassEnabled
                ? prev
                : {
                    ...prev,
                    timeTamperDetected: true,
                    timeTamperReason: `Local clock differs from network UTC by ${Math.round(skew / 1000)}s`,
                    events: appendLog(
                      prev.events,
                      'TAMPER',
                      `Manual clock skew detected (${Math.round(skew / 1000)}s vs network UTC) — staying locked`,
                      netMs,
                      prev.testingBypassEnabled
                    ),
                  }
            );
          }
          return true;
        }
      }
    } catch {
      // Offline / header unavailable
    }
    return false;
  }, []);

  useEffect(() => {
    syncNetworkUtc();
  }, [syncNetworkUtc]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
    } catch {
      // Ignore storage quota errors
    }
  }, [state]);

  // 1-second monotonic tick: auto-applies ALL pending Tier 1 (exact Save+24h) and Tier 2 (next London start) changes
  useEffect(() => {
    const id = window.setInterval(() => {
      const monoNow = getMonotonicNow();
      const wallNow = Date.now();
      setTrustedNowMs(monoNow);

      const drift = Math.abs(wallNow - monoNow);

      setState((prev) => {
        let next = prev;
        let changed = false;

        if (drift > CLOCK_DRIFT_THRESHOLD_MS && !prev.timeTamperDetected && !prev.testingBypassEnabled) {
          const reason = `Clock jumped by ${Math.round(drift / 1000)}s relative to monotonic time`;
          next = {
            ...next,
            timeTamperDetected: true,
            timeTamperReason: reason,
            events: appendLog(next.events, 'TAMPER', `Tamper attempt logged: ${reason} — staying locked`, monoNow, next.testingBypassEnabled),
          };
          changed = true;
        }

        // 1. Auto-apply Tier 1 Session Times EXACTLY 24h after Save (no return/confirm required)
        if (next.pendingSessionTimes && monoNow >= next.pendingSessionTimes.appliesAtEpochMs) {
          const ps = next.pendingSessionTimes;
          const oldStr = `London ${next.activeRules.londonStart}-${next.activeRules.londonEnd}, NY ${next.activeRules.newYorkStart}-${next.activeRules.newYorkEnd}`;
          const newStr = `London ${ps.londonStart}-${ps.londonEnd}, NY ${ps.newYorkStart}-${ps.newYorkEnd}`;
          next = {
            ...next,
            activeRules: {
              ...next.activeRules,
              londonStart: ps.londonStart,
              londonEnd: ps.londonEnd,
              newYorkStart: ps.newYorkStart,
              newYorkEnd: ps.newYorkEnd,
            },
            pendingSessionTimes: null,
            events: appendLog(
              next.events,
              'TIER 1',
              `ACTIVATED Session Times | Old: ${oldStr} | New: ${newStr} | Saved: ${ps.savedAtSast} | Scheduled: ${ps.appliesLabelSast} | Activated: ${formatDateTimeSast(monoNow)}`,
              monoNow,
              next.testingBypassEnabled
            ),
          };
          changed = true;
        }

        // 2. Auto-apply Tier 1 Guard Protections EXACTLY 24h after Save (no return/confirm required)
        let updatedGuards = next.guardControls;
        let guardsChanged = false;
        let nextTamper = next.timeTamperDetected;
        let nextTamperReason = next.timeTamperReason;
        let nextEvents = next.events;

        for (const key of GUARD_CONTROL_KEYS) {
          const ctrl = next.guardControls[key];
          if (
            !ctrl.active &&
            key !== 'TIME_CHANGE' &&
            (ctrl.windowExpiresAtEpochMs ?? 0) > 0 &&
            monoNow >= (ctrl.windowExpiresAtEpochMs ?? 0)
          ) {
            if (!guardsChanged) {
              updatedGuards = { ...next.guardControls };
              guardsChanged = true;
            }
            updatedGuards[key] = {
              ...ctrl,
              active: true,
              pendingOff: false,
              windowExpiresAtEpochMs: 0,
              windowExpiresLabelSast: '',
            };
            nextEvents = appendLog(
              nextEvents,
              'TIER 1',
              `WINDOW EXPIRED ${BYPASS_REQUEST_META[key].label} | Blocking resumed automatically | Closed: ${ctrl.windowExpiresLabelSast ?? ''} | At: ${formatDateTimeSast(monoNow)}`,
              monoNow,
              next.testingBypassEnabled
            );
            continue;
          }
          if (ctrl.pendingOff && ctrl.appliesAtEpochMs > 0 && monoNow >= ctrl.appliesAtEpochMs) {
            if (!guardsChanged) {
              updatedGuards = { ...next.guardControls };
              guardsChanged = true;
            }
            if (key === 'TIME_CHANGE') {
              updatedGuards[key] = {
                ...ctrl,
                active: true,
                pendingOff: false,
                savedAtEpochMs: 0,
                savedAtSast: '',
                appliesAtEpochMs: 0,
                appliesLabelSast: '',
              };
              nextTamper = false;
              nextTamperReason = '';
              nextEvents = appendLog(
                nextEvents,
                'TIER 1',
                `ACTIVATED ${BYPASS_REQUEST_META[key].label} | Old: LOCKED | New: CLEARED | Saved: ${ctrl.savedAtSast} | Scheduled: ${ctrl.appliesLabelSast} | Activated: ${formatDateTimeSast(monoNow)}`,
                monoNow,
                next.testingBypassEnabled
              );
            } else {
              const winEnd = monoNow + TIER1_ALLOW_WINDOW_MS;
              const winLabel = formatDateTimeSast(winEnd);
              updatedGuards[key] = {
                ...ctrl,
                active: false,
                pendingOff: false,
                savedAtEpochMs: 0,
                savedAtSast: '',
                appliesAtEpochMs: 0,
                appliesLabelSast: '',
                windowExpiresAtEpochMs: winEnd,
                windowExpiresLabelSast: winLabel,
              };
              nextEvents = appendLog(
                nextEvents,
                'TIER 1',
                `WINDOW OPENED (30m) ${BYPASS_REQUEST_META[key].label} | Active: Allowed until ${winLabel} | Saved: ${ctrl.savedAtSast} | Activated: ${formatDateTimeSast(monoNow)}`,
                monoNow,
                next.testingBypassEnabled
              );
            }
          }
        }
        if (guardsChanged) {
          next = {
            ...next,
            guardControls: updatedGuards,
            timeTamperDetected: nextTamper,
            timeTamperReason: nextTamperReason,
            events: nextEvents,
          };
          changed = true;
        }

        // 3. Auto-apply Tier 2 items strictly at next London start (never NY, never mid-session)
        const evalNow = evaluateSastSession(monoNow, next.activeRules);
        const safeToPromote =
          evalNow.sessionType === 'CLOSED' ||
          next.accountMode === 'NONE' ||
          next.sessionKey !== evalNow.sessionKey;
        if (safeToPromote) {
          const keys = Object.keys(next.pendingTier2Items) as Tier2FieldKey[];
          let rulesNext = next.activeRules;
          let pendingNext = next.pendingTier2Items;
          let tier2Changed = false;
          let eventsT2 = next.events;

          for (const k of keys) {
            const item = next.pendingTier2Items[k];
            if (!item) continue;
            if (monoNow >= item.appliesAtEpochMs) {
              if (!tier2Changed) {
                pendingNext = { ...next.pendingTier2Items };
                tier2Changed = true;
              }
              const oldVal = formatActiveTier2Value(k, rulesNext);
              rulesNext = applyTier2ItemToRules(rulesNext, item);
              delete pendingNext[k];
              eventsT2 = appendLog(
                eventsT2,
                getTier2Category(k),
                `ACTIVATED ${item.label} | Old: ${oldVal} | New: ${item.displayValue} | Saved: ${item.savedAtSast} | Scheduled: ${item.appliesLabelSast} | Activated: ${formatDateTimeSast(monoNow)}`,
                monoNow,
                next.testingBypassEnabled
              );
            }
          }
          if (tier2Changed) {
            next = {
              ...next,
              activeRules: rulesNext,
              pendingTier2Items: pendingNext,
              events: eventsT2,
            };
            changed = true;
          }

          // 4. Auto-apply pending FOMO OFF at next London start
          if (next.fomoPendingOff && next.fomoPendingOffEpochMs > 0 && monoNow >= next.fomoPendingOffEpochMs) {
            next = {
              ...next,
              fomoProtectionEnabled: false,
              fomoPendingOff: false,
              fomoSavedAtEpochMs: 0,
              fomoSavedAtSast: '',
              fomoPendingOffDateSast: '',
              fomoPendingOffEpochMs: 0,
              fomoPendingOffLabelSast: '',
              events: appendLog(
                next.events,
                'FOMO',
                `ACTIVATED FOMO Protection | Old: ON | New: OFF | Saved: ${next.fomoSavedAtSast || 'unknown'} | Scheduled: ${next.fomoPendingOffLabelSast} | Activated: ${formatDateTimeSast(monoNow)}`,
                monoNow,
                next.testingBypassEnabled
              ),
            };
            changed = true;
          }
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
      setState((prev) => {
        const hadLocked = prev.multiAccountModeEnabled && prev.registeredAccounts.some((a) => a.lockedThisSession);
        return {
          ...prev,
          sessionKey: sessionEval.sessionKey,
          accountMode: prev.activeRules.propFirmModeEnabled ? 'NONE' : 'LIVE_ACCOUNT',
          multiAccountSessionKey: prev.multiAccountModeEnabled ? sessionEval.sessionKey : prev.multiAccountSessionKey,
          registeredAccounts: prev.multiAccountModeEnabled
            ? prev.registeredAccounts.map((a) => ({ ...a, lockedThisSession: false, lockReason: '', lockedAtEpochMs: 0 }))
            : prev.registeredAccounts,
          events: hadLocked
            ? appendLog(
                prev.events,
                'MULTI_ACCOUNT',
                `Multi-Account session reset (${sessionEval.sessionLabel}): all accounts unlocked`,
                getMonotonicNow(),
                prev.testingBypassEnabled
              )
            : prev.events,
        };
      });
    } else if (!state.activeRules.propFirmModeEnabled && state.accountMode === 'NONE') {
      setState((prev) => ({
        ...prev,
        sessionKey: sessionEval.sessionKey,
        accountMode: 'LIVE_ACCOUNT',
        events: appendLog(prev.events, 'MODE', 'Prop Firm mode OFF — session locked to LIVE ACCOUNT', getMonotonicNow(), prev.testingBypassEnabled),
      }));
    }
  }, [sessionEval.sessionKey, sessionEval.sessionType, state.sessionKey, state.activeRules.propFirmModeEnabled, state.accountMode, getMonotonicNow]);

  const togglePermission = useCallback(
    (key: keyof PermissionChecklist, label: string) => {
      const current = getMonotonicNow();
      setState((prev) => {
        const updated = !prev.permissions[key];
        return {
          ...prev,
          permissions: { ...prev.permissions, [key]: updated },
          events: appendLog(prev.events, 'PERMISSION', `${label} set to ${updated ? 'ON' : 'OFF'} (web preview)`, current, prev.testingBypassEnabled),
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
        events: appendLog(prev.events, 'SYSTEM', 'Protection started in preview', current, prev.testingBypassEnabled),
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
          events: appendLog(prev.events, 'MODE', `Session mode locked to ${label} for ${sessionEval.sessionLabel}`, current, prev.testingBypassEnabled),
        };
      });
    },
    [getMonotonicNow, sessionEval.sessionKey, sessionEval.sessionLabel]
  );

  // ---- FOMO PROTECTION TOGGLE (ON immediate, OFF pending next London) ----
  const setFomoProtection = useCallback(
    (turnOn: boolean): { ok: boolean; message: string } => {
      const current = getMonotonicNow();
      const savedSast = formatDateTimeSast(current);
      const londonLabel = state.activeRules.londonStart || '08:50';
      if (turnOn) {
        setState((prev) => ({
          ...prev,
          fomoProtectionEnabled: true,
          fomoPendingOff: false,
          fomoSavedAtEpochMs: 0,
          fomoSavedAtSast: '',
          fomoPendingOffDateSast: '',
          fomoPendingOffEpochMs: 0,
          fomoPendingOffLabelSast: '',
          events: appendLog(
            prev.events,
            'FOMO',
            prev.fomoPendingOff
              ? `CANCELLED Pending FOMO Protection OFF | Active stays: ON | Cancelled at: ${savedSast}`
              : `ACTIVATED FOMO Protection | Old: OFF | New: ON (immediate) | Saved: ${savedSast} | Activated: ${savedSast}`,
            current,
            prev.testingBypassEnabled
          ),
        }));
        return { ok: true, message: 'FOMO Protection is ON immediately.' };
      }

      const { effectiveDateSast, effectiveEpochMs } = getNextLondonEffective(current, londonLabel);
      const appliesLabel = `${effectiveDateSast} ${londonLabel} SAST`;
      setState((prev) => {
        if (!prev.fomoProtectionEnabled) return prev;
        const restarted = prev.fomoPendingOff;
        return {
          ...prev,
          fomoPendingOff: true,
          fomoSavedAtEpochMs: current,
          fomoSavedAtSast: savedSast,
          fomoPendingOffDateSast: effectiveDateSast,
          fomoPendingOffEpochMs: effectiveEpochMs,
          fomoPendingOffLabelSast: appliesLabel,
          events: appendLog(
            prev.events,
            'FOMO',
            `${restarted ? 'PENDING RESTARTED' : 'PENDING SAVED'} FOMO Protection | Old: ON | New: OFF | Saved: ${savedSast} | Applies: ${appliesLabel}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });
      return { ok: true, message: `Pending: OFF | Applies: ${appliesLabel}` };
    },
    [getMonotonicNow, state.activeRules.londonStart]
  );

  const cancelPendingFomoOff = useCallback(() => {
    const current = getMonotonicNow();
    const cancelledSast = formatDateTimeSast(current);
    setState((prev) => {
      if (!prev.fomoPendingOff) return prev;
      return {
        ...prev,
        fomoPendingOff: false,
        fomoSavedAtEpochMs: 0,
        fomoSavedAtSast: '',
        fomoPendingOffDateSast: '',
        fomoPendingOffEpochMs: 0,
        fomoPendingOffLabelSast: '',
        events: appendLog(
          prev.events,
          'FOMO',
          `CANCELLED Pending FOMO Protection | Active stays: ON | Cancelled Pending: OFF (was ${prev.fomoPendingOffLabelSast}) | At: ${cancelledSast}`,
          current,
          prev.testingBypassEnabled
        ),
      };
    });
  }, [getMonotonicNow]);

  // ---- TIER 2 PER-SETTING SAVE / RESTART / CANCEL ----
  const saveTier2Setting = useCallback(
    (key: Tier2FieldKey, value: number | boolean | null): { ok: boolean; message: string } => {
      if (key === 'liveDepositsPerSession') {
        return { ok: false, message: 'Live accounts are locked to strictly 1 deposit per session.' };
      }
      const current = getMonotonicNow();
      const savedSast = formatDateTimeSast(current);
      const { effectiveDateSast, effectiveEpochMs, londonLabel } = getNextLondonEffective(
        current,
        state.activeRules.londonStart || '08:50'
      );
      const appliesLabel = `${effectiveDateSast} ${londonLabel} SAST`;
      const displayValue = formatRawTier2Value(key, value);
      const label = getTier2Label(key);

      setState((prev) => {
        const oldActive = formatActiveTier2Value(key, prev.activeRules);
        const alreadyPending = prev.pendingTier2Items[key];
        const updatedPending = { ...prev.pendingTier2Items };

        // If saving same value as currently Active, clear pending and keep Active
        if (displayValue === oldActive) {
          if (!alreadyPending) return prev;
          delete updatedPending[key];
          return {
            ...prev,
            pendingTier2Items: updatedPending,
            events: appendLog(
              prev.events,
              getTier2Category(key),
              `CANCELLED Pending ${label} (matches Active ${oldActive}) | Cancelled at: ${savedSast}`,
              current,
              prev.testingBypassEnabled
            ),
          };
        }

        const item: PendingTier2Item = {
          key,
          label,
          displayValue,
          value,
          savedAtEpochMs: current,
          savedAtSast: savedSast,
          appliesAtEpochMs: effectiveEpochMs,
          appliesDateSast: effectiveDateSast,
          appliesLabelSast: appliesLabel,
        };
        updatedPending[key] = item;
        return {
          ...prev,
          pendingTier2Items: updatedPending,
          events: appendLog(
            prev.events,
            getTier2Category(key),
            `${alreadyPending ? 'PENDING RESTARTED' : 'PENDING SAVED'} ${label} | Old: ${oldActive} | New: ${displayValue} | Saved: ${savedSast} | Applies: ${appliesLabel}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });

      return { ok: true, message: `${label} saved — Pending: ${displayValue} | Applies: ${appliesLabel}` };
    },
    [getMonotonicNow, state.activeRules.londonStart]
  );

  const cancelPendingTier2Setting = useCallback(
    (key: Tier2FieldKey) => {
      const current = getMonotonicNow();
      const cancelledSast = formatDateTimeSast(current);
      setState((prev) => {
        const item = prev.pendingTier2Items[key];
        if (!item) return prev;
        const oldActive = formatActiveTier2Value(key, prev.activeRules);
        const updatedPending = { ...prev.pendingTier2Items };
        delete updatedPending[key];
        return {
          ...prev,
          pendingTier2Items: updatedPending,
          events: appendLog(
            prev.events,
            getTier2Category(key),
            `CANCELLED Pending ${item.label} | Active stays: ${oldActive} | Cancelled Pending: ${item.displayValue} (was ${item.appliesLabelSast}) | At: ${cancelledSast}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });
    },
    [getMonotonicNow]
  );

  // ---- TIER 1 SESSION TIMES (ALWAYS EDITABLE, AUTO-APPLIES EXACTLY 24H AFTER SAVE) ----
  const saveSessionTimes = useCallback(
    (payload: {
      londonStart: string;
      londonEnd: string;
      newYorkStart: string;
      newYorkEnd: string;
    }): { ok: boolean; message: string } => {
      const current = getMonotonicNow();
      const savedSast = formatDateTimeSast(current);
      const appliesAt = current + TIER1_DELAY_MS;
      const appliesLabel = formatDateTimeSast(appliesAt);

      const ls = payload.londonStart.trim();
      const le = payload.londonEnd.trim();
      const ns = payload.newYorkStart.trim();
      const ne = payload.newYorkEnd.trim();

      setState((prev) => {
        const a = prev.activeRules;
        const oldStr = `London ${a.londonStart}-${a.londonEnd}, NY ${a.newYorkStart}-${a.newYorkEnd}`;
        const newStr = `London ${ls}-${le}, NY ${ns}-${ne}`;

        if (ls === a.londonStart && le === a.londonEnd && ns === a.newYorkStart && ne === a.newYorkEnd) {
          if (!prev.pendingSessionTimes) return prev;
          return {
            ...prev,
            pendingSessionTimes: null,
            events: appendLog(
              prev.events,
              'TIER 1',
              `CANCELLED Pending Session Times (matches Active: ${oldStr}) | At: ${savedSast}`,
              current,
              prev.testingBypassEnabled
            ),
          };
        }

        const restarted = Boolean(prev.pendingSessionTimes);
        const pending: PendingSessionTimes = {
          londonStart: ls,
          londonEnd: le,
          newYorkStart: ns,
          newYorkEnd: ne,
          savedAtEpochMs: current,
          savedAtSast: savedSast,
          appliesAtEpochMs: appliesAt,
          appliesLabelSast: appliesLabel,
        };
        return {
          ...prev,
          pendingSessionTimes: pending,
          events: appendLog(
            prev.events,
            'TIER 1',
            `${restarted ? 'PENDING RESTARTED' : 'PENDING SAVED'} Session Times | Old: ${oldStr} | New: ${newStr} | Saved: ${savedSast} | Applies: ${appliesLabel}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });

      return { ok: true, message: `Pending Session Times saved — Applies automatically: ${appliesLabel}` };
    },
    [getMonotonicNow]
  );

  const cancelPendingSessionTimes = useCallback(() => {
    const current = getMonotonicNow();
    const cancelledSast = formatDateTimeSast(current);
    setState((prev) => {
      const ps = prev.pendingSessionTimes;
      if (!ps) return prev;
      const a = prev.activeRules;
      return {
        ...prev,
        pendingSessionTimes: null,
        events: appendLog(
          prev.events,
          'TIER 1',
          `CANCELLED Pending Session Times | Active stays: London ${a.londonStart}-${a.londonEnd}, NY ${a.newYorkStart}-${a.newYorkEnd} | Cancelled Pending: London ${ps.londonStart}-${ps.londonEnd}, NY ${ps.newYorkStart}-${ps.newYorkEnd} | At: ${cancelledSast}`,
          current,
          prev.testingBypassEnabled
        ),
      };
    });
  }, [getMonotonicNow]);

  // ---- TIER 1 GUARD PROTECTIONS (DIRECT SAVE -> AUTO-APPLY 24H AFTER SAVE, ON IMMEDIATE) ----
  const saveGuardProtection = useCallback(
    (key: GuardControlKey, turnOn: boolean): { ok: boolean; message: string } => {
      const current = getMonotonicNow();
      const savedSast = formatDateTimeSast(current);
      const label = BYPASS_REQUEST_META[key].label;

      if (turnOn) {
        setState((prev) => {
          const ctrl = prev.guardControls[key];
          if (ctrl.active && !ctrl.pendingOff) return prev;
          return {
            ...prev,
            guardControls: {
              ...prev.guardControls,
              [key]: {
                key,
                active: true,
                pendingOff: false,
                savedAtEpochMs: 0,
                savedAtSast: '',
                appliesAtEpochMs: 0,
                appliesLabelSast: '',
                windowExpiresAtEpochMs: 0,
                windowExpiresLabelSast: '',
              },
            },
            events: appendLog(
              prev.events,
              'TIER 1',
              ctrl.pendingOff
                ? `CANCELLED Pending ${label} | Active stays: Blocked | At: ${savedSast}`
                : `RE-BLOCKED ${label} | Active: Blocked (immediate) | At: ${savedSast}`,
              current,
              prev.testingBypassEnabled
            ),
          };
        });
        return { ok: true, message: `${label} is now Blocked immediately.` };
      }

      const appliesAt = current + TIER1_DELAY_MS;
      const appliesLabel = formatDateTimeSast(appliesAt);
      setState((prev) => {
        const ctrl = prev.guardControls[key];
        if (!ctrl.active && key !== 'TIME_CHANGE') return prev;
        const restarted = ctrl.pendingOff;
        return {
          ...prev,
          guardControls: {
            ...prev.guardControls,
            [key]: {
              ...ctrl,
              pendingOff: true,
              savedAtEpochMs: current,
              savedAtSast: savedSast,
              appliesAtEpochMs: appliesAt,
              appliesLabelSast: appliesLabel,
            },
          },
          events: appendLog(
            prev.events,
            'TIER 1',
            `${restarted ? 'PENDING RESTARTED' : 'PENDING SAVED'} ${label} | Old: ${key === 'TIME_CHANGE' ? 'LOCKED' : 'ON'} | New: ${key === 'TIME_CHANGE' ? 'CLEARED' : 'OFF'} | Saved: ${savedSast} | Applies: ${appliesLabel}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });
      return { ok: true, message: `Pending: ${key === 'TIME_CHANGE' ? 'CLEARED' : 'OFF'} | Applies automatically: ${appliesLabel}` };
    },
    [getMonotonicNow]
  );

  const cancelPendingGuardProtection = useCallback(
    (key: GuardControlKey) => {
      const current = getMonotonicNow();
      const cancelledSast = formatDateTimeSast(current);
      const label = BYPASS_REQUEST_META[key].label;
      setState((prev) => {
        const ctrl = prev.guardControls[key];
        if (!ctrl.pendingOff) return prev;
        return {
          ...prev,
          guardControls: {
            ...prev.guardControls,
            [key]: {
              ...ctrl,
              pendingOff: false,
              savedAtEpochMs: 0,
              savedAtSast: '',
              appliesAtEpochMs: 0,
              appliesLabelSast: '',
            },
          },
          events: appendLog(
            prev.events,
            'TIER 1',
            `CANCELLED Pending ${label} | Active stays: ${key === 'TIME_CHANGE' ? 'LOCKED' : 'ON'} | Cancelled was: ${ctrl.appliesLabelSast} | At: ${cancelledSast}`,
            current,
            prev.testingBypassEnabled
          ),
        };
      });
    },
    [getMonotonicNow]
  );

  // ---- TEMPORARY TESTING BYPASS (DEFAULT OFF; SUPPRESSES LOGS & LOCKS) ----
  const setTestingBypass = useCallback((enabled: boolean) => {
    setState((prev) => ({
      ...prev,
      testingBypassEnabled: enabled,
    }));
  }, []);

  const applyAllPendingNowForTesting = useCallback((): string => {
    if (!state.testingBypassEnabled) {
      return 'Enable Temporary Testing Bypass first.';
    }
    let count = 0;
    if (state.pendingSessionTimes) count += 1;
    count += Object.keys(state.pendingTier2Items).length;
    for (const key of GUARD_CONTROL_KEYS) {
      if (state.guardControls[key].pendingOff) count += 1;
    }
    if (state.fomoPendingOff) count += 1;

    setState((prev) => {
      if (!prev.testingBypassEnabled) return prev;
      let nextRules = prev.activeRules;
      if (prev.pendingSessionTimes) {
        const ps = prev.pendingSessionTimes;
        nextRules = {
          ...nextRules,
          londonStart: ps.londonStart,
          londonEnd: ps.londonEnd,
          newYorkStart: ps.newYorkStart,
          newYorkEnd: ps.newYorkEnd,
        };
      }
      for (const k of Object.keys(prev.pendingTier2Items) as Tier2FieldKey[]) {
        const item = prev.pendingTier2Items[k];
        if (item) {
          nextRules = applyTier2ItemToRules(nextRules, item);
        }
      }

      const nextGuards = { ...prev.guardControls };
      let nextTamper = prev.timeTamperDetected;
      let nextTamperReason = prev.timeTamperReason;
      for (const key of GUARD_CONTROL_KEYS) {
        const ctrl = nextGuards[key];
        if (ctrl.pendingOff) {
          if (key === 'TIME_CHANGE') {
            nextGuards[key] = {
              ...ctrl,
              active: true,
              pendingOff: false,
              savedAtEpochMs: 0,
              savedAtSast: '',
              appliesAtEpochMs: 0,
              appliesLabelSast: '',
            };
            nextTamper = false;
            nextTamperReason = '';
          } else {
            const winEnd = getMonotonicNow() + TIER1_ALLOW_WINDOW_MS;
            nextGuards[key] = {
              ...ctrl,
              active: false,
              pendingOff: false,
              savedAtEpochMs: 0,
              savedAtSast: '',
              appliesAtEpochMs: 0,
              appliesLabelSast: '',
              windowExpiresAtEpochMs: winEnd,
              windowExpiresLabelSast: formatDateTimeSast(winEnd),
            };
          }
        }
      }

      return {
        ...prev,
        activeRules: nextRules,
        pendingSessionTimes: null,
        pendingTier2Items: {},
        guardControls: nextGuards,
        timeTamperDetected: nextTamper,
        timeTamperReason: nextTamperReason,
        fomoProtectionEnabled: prev.fomoPendingOff ? false : prev.fomoProtectionEnabled,
        fomoPendingOff: false,
        fomoSavedAtEpochMs: 0,
        fomoSavedAtSast: '',
        fomoPendingOffDateSast: '',
        fomoPendingOffEpochMs: 0,
        fomoPendingOffLabelSast: '',
      };
    });

    return count > 0
      ? `Applied ${count} pending change${count === 1 ? '' : 's'} immediately (unlogged).`
      : 'No pending changes to apply.';
  }, [
    state.testingBypassEnabled,
    state.pendingSessionTimes,
    state.pendingTier2Items,
    state.guardControls,
    state.fomoPendingOff,
  ]);

  const requiredReady =
    state.permissions.accessibilityEnabled && state.permissions.overlayGranted;

  return {
    state,
    trustedNowMs,
    sessionEval,
    networkSynced,
    networkSource,
    requiredReady,
    togglePermission,
    startProtection,
    chooseAccountMode,
    setFomoProtection,
    cancelPendingFomoOff,
    saveTier2Setting,
    cancelPendingTier2Setting,
    saveSessionTimes,
    cancelPendingSessionTimes,
    saveGuardProtection,
    cancelPendingGuardProtection,
    setTestingBypass,
    applyAllPendingNowForTesting,
    syncNetworkUtc,
    setAppLockPin: useCallback(async (pin: string): Promise<{ ok: boolean; message: string }> => {
      const clean = pin.trim();
      if (!isValidPin(clean)) return { ok: false, message: 'PIN must be 4 to 6 digits.' };
      const hash = await hashLockSecret(clean);
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        appLock: { ...prev.appLock, pinHash: hash },
        events: appendLog(prev.events, 'SECURITY', 'App Lock PIN updated', now, prev.testingBypassEnabled),
      }));
      return { ok: true, message: 'PIN saved.' };
    }, [getMonotonicNow]),
    setAppLockPattern: useCallback(async (dots: number[]): Promise<{ ok: boolean; message: string }> => {
      if (!isValidPattern(dots)) return { ok: false, message: 'Pattern must connect at least 4 dots.' };
      const hash = await hashLockSecret(patternToKey(dots));
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        appLock: { ...prev.appLock, patternHash: hash },
        events: appendLog(prev.events, 'SECURITY', 'App Lock Pattern updated', now, prev.testingBypassEnabled),
      }));
      return { ok: true, message: 'Pattern saved.' };
    }, [getMonotonicNow]),
    setAppLockMethod: useCallback((method: AppLockMethod): { ok: boolean; message: string } => {
      const al: AppLockConfig = state.appLock;
      if (method === 'BOTH' && (!al.pinHash || !al.patternHash)) {
        return { ok: false, message: 'Set both a PIN and a Pattern first.' };
      }
      if (method === 'PIN_ONLY' && !al.pinHash) {
        return { ok: false, message: 'Set a PIN first.' };
      }
      if (method === 'PATTERN_ONLY' && !al.patternHash) {
        return { ok: false, message: 'Set a Pattern first.' };
      }
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        appLock: { ...prev.appLock, method },
        events: appendLog(prev.events, 'SECURITY', `App Lock method set to ${method}`, now, prev.testingBypassEnabled),
      }));
      return { ok: true, message: 'Unlock requirement updated.' };
    }, [state.appLock, getMonotonicNow]),
    setAppLockEnabled: useCallback((enabled: boolean): { ok: boolean; message: string } => {
      const al = state.appLock;
      if (enabled && !al.pinHash && !al.patternHash) {
        return { ok: false, message: 'Set a PIN or Pattern before enabling App Lock.' };
      }
      const resolvedMethod: AppLockMethod = enabled
        ? al.pinHash && al.patternHash
          ? al.method
          : al.pinHash
            ? 'PIN_ONLY'
            : 'PATTERN_ONLY'
        : al.method;
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        appLock: { ...prev.appLock, enabled, method: resolvedMethod },
        events: appendLog(
          prev.events,
          'SECURITY',
          enabled ? 'App Lock enabled' : 'App Lock disabled',
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: enabled ? 'App Lock enabled.' : 'App Lock disabled.' };
    }, [state.appLock, getMonotonicNow]),
    setAppLockMt5Enabled: useCallback((enabled: boolean): { ok: boolean; message: string } => {
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        appLock: { ...prev.appLock, lockMt5Enabled: enabled },
        events: appendLog(
          prev.events,
          'SECURITY',
          enabled ? 'MT5/MT4 PIN/Pattern lock enabled' : 'MT5/MT4 PIN/Pattern lock disabled',
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: enabled ? 'MT5/MT4 lock enabled.' : 'MT5/MT4 lock disabled.' };
    }, [getMonotonicNow]),
    verifyAppLockPin: useCallback(async (pin: string): Promise<{ ok: boolean; message: string }> => {
      const now = Date.now();
      const al = state.appLock;
      if (al.lockoutUntilEpochMs > now) {
        const rem = Math.ceil((al.lockoutUntilEpochMs - now) / 1000);
        return { ok: false, message: `Too many wrong attempts. Wait ${rem}s.` };
      }
      if (!al.pinHash) return { ok: false, message: 'No PIN is configured.' };
      const ok = await verifyLockSecret(pin.trim(), al.pinHash);
      if (ok) {
        setState((prev) => ({
          ...prev,
          appLock: { ...prev.appLock, failedAttempts: 0, lockoutUntilEpochMs: 0 },
        }));
        return { ok: true, message: 'PIN verified.' };
      }
      const nextAttempts = al.failedAttempts + 1;
      const lockoutUntil = nextAttempts >= MAX_FAILED_ATTEMPTS ? now + LOCKOUT_DURATION_MS : 0;
      setState((prev) => ({
        ...prev,
        appLock: {
          ...prev.appLock,
          failedAttempts: lockoutUntil > 0 ? 0 : nextAttempts,
          lockoutUntilEpochMs: lockoutUntil,
        },
        events: lockoutUntil > 0
          ? appendLog(prev.events, 'SECURITY', 'App Lock: 5 wrong attempts — locked for 30s', now, prev.testingBypassEnabled)
          : prev.events,
      }));
      if (lockoutUntil > 0) return { ok: false, message: 'Too many wrong attempts. Wait 30s.' };
      const left = Math.max(1, MAX_FAILED_ATTEMPTS - nextAttempts);
      return { ok: false, message: `Incorrect PIN (${left} attempts left before cooldown).` };
    }, [state.appLock]),
    verifyAppLockPattern: useCallback(async (dots: number[]): Promise<{ ok: boolean; message: string }> => {
      const now = Date.now();
      const al = state.appLock;
      if (al.lockoutUntilEpochMs > now) {
        const rem = Math.ceil((al.lockoutUntilEpochMs - now) / 1000);
        return { ok: false, message: `Too many wrong attempts. Wait ${rem}s.` };
      }
      if (!al.patternHash) return { ok: false, message: 'No Pattern is configured.' };
      if (!isValidPattern(dots)) return { ok: false, message: 'Connect at least 4 dots.' };
      const ok = await verifyLockSecret(patternToKey(dots), al.patternHash);
      if (ok) {
        setState((prev) => ({
          ...prev,
          appLock: { ...prev.appLock, failedAttempts: 0, lockoutUntilEpochMs: 0 },
        }));
        return { ok: true, message: 'Pattern verified.' };
      }
      const nextAttempts = al.failedAttempts + 1;
      const lockoutUntil = nextAttempts >= MAX_FAILED_ATTEMPTS ? now + LOCKOUT_DURATION_MS : 0;
      setState((prev) => ({
        ...prev,
        appLock: {
          ...prev.appLock,
          failedAttempts: lockoutUntil > 0 ? 0 : nextAttempts,
          lockoutUntilEpochMs: lockoutUntil,
        },
        events: lockoutUntil > 0
          ? appendLog(prev.events, 'SECURITY', 'App Lock: 5 wrong attempts — locked for 30s', now, prev.testingBypassEnabled)
          : prev.events,
      }));
      if (lockoutUntil > 0) return { ok: false, message: 'Too many wrong attempts. Wait 30s.' };
      const left = Math.max(1, MAX_FAILED_ATTEMPTS - nextAttempts);
      return { ok: false, message: `Incorrect Pattern (${left} attempts left before cooldown).` };
    }, [state.appLock]),
    setMultiAccountModeEnabled: useCallback((enabled: boolean): { ok: boolean; message: string } => {
      if (sessionEval.sessionType !== 'CLOSED') {
        return { ok: false, message: 'Multi-Account settings can only be changed when no session is active.' };
      }
      if (state.registeredAccounts.some((a) => a.lockedThisSession)) {
        return { ok: false, message: 'Cannot change Multi-Account settings while an account is locked.' };
      }
      if (enabled && state.registeredAccounts.length < 2) {
        return { ok: false, message: 'Register at least 2 account numbers before enabling Multi-Account Mode.' };
      }
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        multiAccountModeEnabled: enabled,
        events: appendLog(
          prev.events,
          'MULTI_ACCOUNT',
          enabled
            ? `Multi-Account Mode turned ON (${prev.registeredAccounts.length} registered accounts)`
            : 'Multi-Account Mode turned OFF (single-account mode restored)',
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: enabled ? 'Multi-Account Mode enabled.' : 'Multi-Account Mode disabled.' };
    }, [sessionEval.sessionType, state.registeredAccounts, getMonotonicNow]),
    addRegisteredAccount: useCallback((rawAccountNumber: string, rawLabel = '', rawRiskPerSetupUsd: number | null = null): { ok: boolean; message: string } => {
      if (sessionEval.sessionType !== 'CLOSED') {
        return { ok: false, message: 'New accounts can only be registered when no session is active.' };
      }
      if (state.registeredAccounts.some((a) => a.lockedThisSession)) {
        return { ok: false, message: 'Cannot register accounts while an account is locked.' };
      }
      const clean = rawAccountNumber.replace(/\D/g, '').trim();
      if (!/^\d{6,12}$/.test(clean)) {
        return { ok: false, message: 'Enter a valid full account number (6–12 digits, e.g. 1049856080).' };
      }
      if (state.registeredAccounts.some((a) => a.accountNumber === clean)) {
        return { ok: false, message: `Account ${clean} is already registered.` };
      }
      if (rawRiskPerSetupUsd !== null && (!Number.isFinite(rawRiskPerSetupUsd) || rawRiskPerSetupUsd < 1)) {
        return { ok: false, message: 'Risk per setup must be at least $1 (or leave blank for default).' };
      }
      const label = rawLabel.trim().slice(0, 24);
      const riskVal = rawRiskPerSetupUsd !== null ? rawRiskPerSetupUsd : null;
      const riskNote = riskVal !== null ? ` | Risk/setup: $${riskVal.toFixed(2)}` : '';
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        registeredAccounts: [
          ...prev.registeredAccounts,
          { accountNumber: clean, label, riskPerSetupUsd: riskVal, lockedThisSession: false, lockReason: '', lockedAtEpochMs: 0 },
        ],
        events: appendLog(
          prev.events,
          'MULTI_ACCOUNT',
          `Registered account ${clean}${label ? ` (${label})` : ''}${riskNote}`,
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: `Registered account ${clean}${riskNote}.` };
    }, [sessionEval.sessionType, state.registeredAccounts, getMonotonicNow]),
    updateRegisteredAccountRisk: useCallback((accountNumber: string, rawRiskPerSetupUsd: number | null): { ok: boolean; message: string } => {
      if (sessionEval.sessionType !== 'CLOSED') {
        return { ok: false, message: 'Account risk can only be changed when no session is active.' };
      }
      if (state.registeredAccounts.some((a) => a.lockedThisSession)) {
        return { ok: false, message: 'Cannot change account risk while an account is locked.' };
      }
      if (!state.registeredAccounts.some((a) => a.accountNumber === accountNumber)) {
        return { ok: false, message: 'Account not found.' };
      }
      if (rawRiskPerSetupUsd !== null && (!Number.isFinite(rawRiskPerSetupUsd) || rawRiskPerSetupUsd < 1)) {
        return { ok: false, message: 'Risk per setup must be at least $1 (or leave blank for default).' };
      }
      const riskLabel = rawRiskPerSetupUsd !== null
        ? `$${rawRiskPerSetupUsd.toFixed(2)}`
        : `Default ($${state.activeRules.propRiskUsd.toFixed(2)})`;
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        registeredAccounts: prev.registeredAccounts.map((a) =>
          a.accountNumber === accountNumber ? { ...a, riskPerSetupUsd: rawRiskPerSetupUsd } : a
        ),
        events: appendLog(
          prev.events,
          'MULTI_ACCOUNT',
          `Account ${accountNumber} risk per setup set to ${riskLabel}`,
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: `Account ${accountNumber} risk per setup saved: ${riskLabel}.` };
    }, [sessionEval.sessionType, state.registeredAccounts, state.activeRules.propRiskUsd, getMonotonicNow]),
    removeRegisteredAccount: useCallback((accountNumber: string): { ok: boolean; message: string } => {
      if (sessionEval.sessionType !== 'CLOSED') {
        return { ok: false, message: 'Accounts can only be removed when no session is active.' };
      }
      if (state.registeredAccounts.some((a) => a.lockedThisSession)) {
        return { ok: false, message: 'Cannot remove accounts while an account is locked.' };
      }
      if (state.multiAccountModeEnabled && state.registeredAccounts.length <= 2) {
        return { ok: false, message: 'Keep at least 2 accounts while Multi-Account Mode is ON (or turn it OFF first).' };
      }
      const now = getMonotonicNow();
      setState((prev) => ({
        ...prev,
        registeredAccounts: prev.registeredAccounts.filter((a) => a.accountNumber !== accountNumber),
        events: appendLog(
          prev.events,
          'MULTI_ACCOUNT',
          `Removed registered account ${accountNumber}`,
          now,
          prev.testingBypassEnabled
        ),
      }));
      return { ok: true, message: `Removed account ${accountNumber}.` };
    }, [sessionEval.sessionType, state.registeredAccounts, state.multiAccountModeEnabled, getMonotonicNow]),
  };
}
