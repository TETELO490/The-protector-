export type AppView = 'home' | 'live' | 'fomo' | 'settings' | 'guard' | 'setup';

export type SessionType = 'LONDON' | 'NEW_YORK' | 'CLOSED';

export type AccountMode = 'NONE' | 'PROP_FIRM' | 'LIVE_ACCOUNT';

export type AppLockMethod = 'BOTH' | 'EITHER' | 'PIN_ONLY' | 'PATTERN_ONLY';

export interface AppLockConfig {
  enabled: boolean;
  lockMt5Enabled: boolean;
  method: AppLockMethod;
  pinHash: string;
  patternHash: string;
  failedAttempts: number;
  lockoutUntilEpochMs: number;
}

export interface RegisteredTradingAccount {
  accountNumber: string;
  label: string;
  riskPerSetupUsd: number | null;
  lockedThisSession: boolean;
  lockReason: string;
  lockedAtEpochMs: number;
}

export type BypassRequestType =
  | 'UNINSTALL'
  | 'DISABLE_ACCESSIBILITY'
  | 'FORCE_STOP'
  | 'CLEAR_DATA'
  | 'SESSION_TIMES'
  | 'TIME_CHANGE';

export type GuardControlKey =
  | 'UNINSTALL'
  | 'DISABLE_ACCESSIBILITY'
  | 'FORCE_STOP'
  | 'CLEAR_DATA'
  | 'TIME_CHANGE';

export const GUARD_CONTROL_KEYS: GuardControlKey[] = [
  'UNINSTALL',
  'DISABLE_ACCESSIBILITY',
  'FORCE_STOP',
  'CLEAR_DATA',
  'TIME_CHANGE',
];

export const BYPASS_REQUEST_META: Record<
  BypassRequestType,
  { label: string; description: string }
> = {
  UNINSTALL: {
    label: 'Allow Deactivate / Uninstall',
    description: 'Blocks Device Admin deactivation, App Info, Uninstall dialog & Accessibility disable. Opens a 30-min window 24h after Save.',
  },
  DISABLE_ACCESSIBILITY: {
    label: 'Accessibility Disable Protection',
    description: 'Blocks turning off Protector Accessibility Service in Settings. Opens a 30-min window 24h after Save.',
  },
  FORCE_STOP: {
    label: 'Force Stop Protection',
    description: 'Blocks Android App Info Force Stop / Disable for The Protector. Opens a 30-min window 24h after Save.',
  },
  CLEAR_DATA: {
    label: 'Clear Data / Storage Protection',
    description: 'Blocks Android App Info Clear Storage / Clear Data for The Protector. Opens a 30-min window 24h after Save.',
  },
  SESSION_TIMES: {
    label: 'Session Times',
    description: 'London and New York session windows (applies 24h after Save).',
  },
  TIME_CHANGE: {
    label: 'Time-Change Lock Review',
    description: 'Clears manual clock-tamper lock automatically 24h after Save.',
  },
};

export const UNKNOWN_MT5_TEXT = 'UNKNOWN - Open MT5 Trade tab';
export const MT5_PACKAGE_NAME = 'net.metaquotes.metatrader5';

export interface RulesConfig {
  propRiskUsd: number;
  countdownMinutes: number;
  londonStart: string;
  londonEnd: string;
  newYorkStart: string;
  newYorkEnd: string;
  setupsPerSession: number;
  liveDepositsPerSession: number;
  ratioFirstPct: number;
  ratioSecondPct: number;
  riskDistance: number | null;
  openingPrice: number | null;
  defaultLotSize: number | null;
  propFirmModeEnabled: boolean;
  effectiveDateSast: string;
  effectiveEpochMs: number;
}

export type Tier2FieldKey =
  | 'ratio'
  | 'openingPrice'
  | 'riskDistance'
  | 'setupsPerSession'
  | 'defaultLotSize'
  | 'propRiskUsd'
  | 'countdownMinutes'
  | 'liveDepositsPerSession'
  | 'propFirmModeEnabled';

export interface PendingTier2Item {
  key: Tier2FieldKey;
  label: string;
  displayValue: string;
  /** Encoded value: for 'ratio' uses ratioFirstPct number; booleans for propFirmModeEnabled; number|null for rest. */
  value: number | boolean | null;
  savedAtEpochMs: number;
  savedAtSast: string;
  appliesAtEpochMs: number;
  appliesDateSast: string;
  appliesLabelSast: string;
}

export interface PendingSessionTimes {
  londonStart: string;
  londonEnd: string;
  newYorkStart: string;
  newYorkEnd: string;
  savedAtEpochMs: number;
  savedAtSast: string;
  appliesAtEpochMs: number;
  appliesLabelSast: string;
}

export interface GuardControlState {
  key: GuardControlKey;
  active: boolean;
  pendingOff: boolean;
  savedAtEpochMs: number;
  savedAtSast: string;
  appliesAtEpochMs: number;
  appliesLabelSast: string;
  windowExpiresAtEpochMs?: number;
  windowExpiresLabelSast?: string;
}

export interface PermissionChecklist {
  accessibilityEnabled: boolean;
  overlayGranted: boolean;
  usageAccessGranted: boolean;
  notificationsGranted: boolean;
  deviceAdminEnabled: boolean;
  ignoringBatteryOptimizations: boolean;
  vibratorAvailable: boolean;
}

export interface EventLogEntry {
  id: string;
  timestampEpochMs: number;
  dateTimeSast: string;
  category:
    | 'SYSTEM'
    | 'RULES'
    | 'MODE'
    | 'SECURITY'
    | 'PERMISSION'
    | 'ANTI_BYPASS'
    | 'TAMPER'
    | 'TIER 1'
    | 'TIER 2'
    | 'FOMO'
    | 'MULTI_ACCOUNT';
  message: string;
}

export interface PersistedProtectorState {
  permissions: PermissionChecklist;
  protectionStarted: boolean;
  sessionKey: string;
  accountMode: AccountMode;
  activeRules: RulesConfig;
  pendingTier2Items: Partial<Record<Tier2FieldKey, PendingTier2Item>>;
  pendingSessionTimes: PendingSessionTimes | null;
  guardControls: Record<GuardControlKey, GuardControlState>;
  fomoProtectionEnabled: boolean;
  fomoPendingOff: boolean;
  fomoSavedAtEpochMs: number;
  fomoSavedAtSast: string;
  fomoPendingOffDateSast: string;
  fomoPendingOffEpochMs: number;
  fomoPendingOffLabelSast: string;
  timeTamperDetected: boolean;
  timeTamperReason: string;
  /** Temporary testing bypass: suppresses all Guard logs and lifts all locks/gates while ON. Defaults to false. */
  testingBypassEnabled: boolean;
  appLock: AppLockConfig;
  multiAccountModeEnabled: boolean;
  registeredAccounts: RegisteredTradingAccount[];
  multiAccountSessionKey: string;
  events: EventLogEntry[];
}
