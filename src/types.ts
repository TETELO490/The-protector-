export type AppView = 'home' | 'live' | 'settings' | 'guard' | 'setup';

export type SessionType = 'LONDON' | 'NEW_YORK' | 'CLOSED';

export type AccountMode = 'NONE' | 'PROP_FIRM' | 'LIVE_ACCOUNT';

export type BypassRequestType =
  | 'UNINSTALL'
  | 'DISABLE_ACCESSIBILITY'
  | 'FORCE_STOP'
  | 'CLEAR_DATA'
  | 'RULE_CHANGE'
  | 'TIME_CHANGE';

export const BYPASS_REQUEST_META: Record<
  BypassRequestType,
  { label: string; requiredKeyword: 'UNINSTALL' | 'CONFIRM' }
> = {
  UNINSTALL: { label: 'Uninstall App', requiredKeyword: 'UNINSTALL' },
  DISABLE_ACCESSIBILITY: { label: 'Disable Accessibility', requiredKeyword: 'UNINSTALL' },
  FORCE_STOP: { label: 'Force Stop', requiredKeyword: 'UNINSTALL' },
  CLEAR_DATA: { label: 'Clear Data / Storage', requiredKeyword: 'UNINSTALL' },
  RULE_CHANGE: { label: 'Rule Change', requiredKeyword: 'CONFIRM' },
  TIME_CHANGE: { label: 'Time-Change Review', requiredKeyword: 'CONFIRM' },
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
  effectiveDateSast: string;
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
  category: 'SYSTEM' | 'RULES' | 'MODE' | 'SECURITY' | 'PERMISSION' | 'ANTI_BYPASS' | 'TAMPER';
  message: string;
}

export interface PersistedProtectorState {
  permissions: PermissionChecklist;
  protectionStarted: boolean;
  sessionKey: string;
  accountMode: AccountMode;
  activeRules: RulesConfig;
  pendingRules: RulesConfig | null;
  uninstallRequestActive: boolean;
  uninstallRequestType: BypassRequestType;
  uninstallTargetEpochMs: number;
  unlockWindowActive: boolean;
  unlockWindowEndEpochMs: number;
  timeTamperDetected: boolean;
  timeTamperReason: string;
  events: EventLogEntry[];
}
