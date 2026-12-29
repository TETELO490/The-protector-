import { PermissionChecklist } from '../types';

interface SetupViewProps {
  permissions: PermissionChecklist;
  requiredReady: boolean;
  protectionStarted: boolean;
  onTogglePermission: (key: keyof PermissionChecklist, label: string) => void;
  onStartProtection: () => void;
}

interface PermissionItem {
  key: keyof PermissionChecklist;
  title: string;
  description: string;
  requirement: string;
  settingsTarget: string;
  isRequired: boolean;
}

const ITEMS: PermissionItem[] = [
  {
    key: 'accessibilityEnabled',
    title: '1. Accessibility Service',
    description:
      'Detects MetaTrader 5 and reads real Balance, Equity, Margin, Free margin, floating PnL, open positions, S/L, T/P, and the New Order screen.',
    requirement: 'Required',
    settingsTarget: 'Settings -> Accessibility -> The Protector MT5 Watcher',
    isRequired: true,
  },
  {
    key: 'overlayGranted',
    title: '2. Display Over Other Apps',
    description:
      'Shows full session locks, the Prop Firm / Live Account prompt, the non-blocking -$20 countdown banner, and the Monitor Lock banner over MT5.',
    requirement: 'Required',
    settingsTarget: 'Settings -> Apps -> Special app access -> Display over other apps',
    isRequired: true,
  },
  {
    key: 'usageAccessGranted',
    title: '3. Usage Access',
    description:
      'Backup foreground detector that keeps checking whether net.metaquotes.metatrader5 is open if Accessibility is interrupted or turned off.',
    requirement: 'Backup',
    settingsTarget: 'Settings -> Apps -> Special app access -> Usage access',
    isRequired: false,
  },
  {
    key: 'notificationsGranted',
    title: '4. Notifications & Foreground Service',
    description:
      'Keeps background monitoring running during trading sessions and sends an urgent alert if Accessibility Service is turned off.',
    requirement: 'Recommended',
    settingsTarget: 'Settings -> Apps -> The Protector -> Notifications',
    isRequired: false,
  },
  {
    key: 'deviceAdminEnabled',
    title: '5. Device Admin',
    description:
      'Prevents accidental uninstall of The Protector while discipline rules and the 24-hour disable countdown are active.',
    requirement: 'Anti-cheat',
    settingsTarget: 'Settings -> Security -> Device admin apps',
    isRequired: false,
  },
  {
    key: 'ignoringBatteryOptimizations',
    title: '6. Ignore Battery Optimization',
    description:
      'Stops Android Doze mode from terminating the watcher service while you are trading London or New York sessions.',
    requirement: 'Recommended',
    settingsTarget: 'Settings -> Apps -> The Protector -> Battery -> Unrestricted',
    isRequired: false,
  },
  {
    key: 'vibratorAvailable',
    title: '7. Vibration Alerts',
    description:
      'Triggers immediate haptic alerts when floating PnL breaches your risk limit and starts the hard SL countdown.',
    requirement: 'Hardware',
    settingsTarget: 'Device vibration hardware',
    isRequired: false,
  },
];

export function SetupView({
  permissions,
  requiredReady,
  protectionStarted,
  onTogglePermission,
  onStartProtection,
}: SetupViewProps) {
  const enabledCount = ITEMS.filter((item) => permissions[item.key]).length;

  return (
    <div className="space-y-8">
      <div className="flex flex-col gap-3 md:flex-row md:items-end md:justify-between border-b border-[#283040] pb-6">
        <div className="max-w-2xl">
          <h1 className="text-2xl md:text-3xl font-bold tracking-tight text-[#F1F5F9] [text-wrap:balance]">
            Permission Setup Checklist
          </h1>
          <p className="text-sm text-[#94A3B8] mt-2 leading-relaxed">
            On Android, each button opens the exact system settings page. Toggle items below to preview the gating flow: protection stays locked until Accessibility Service and Display Over Other Apps are both ON.
          </p>
        </div>
        <div className="text-sm text-[#94A3B8] tabular-nums whitespace-nowrap shrink-0">
          {enabledCount} of {ITEMS.length} enabled
        </div>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {ITEMS.map((item) => {
          const isOn = permissions[item.key];
          return (
            <div
              key={item.key}
              className={`rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border p-5 flex flex-col justify-between gap-4 transition-colors ${
                isOn
                  ? 'border-[#2ECC71]/40'
                  : item.isRequired
                    ? 'border-[#FF5722]/45'
                    : 'border-[#283040]'
              }`}
            >
              <div className="space-y-2">
                <div className="flex items-start justify-between gap-4">
                  <h2 className="text-base font-semibold text-[#F1F5F9] leading-snug">
                    {item.title}
                  </h2>
                  <span
                    className={`text-xs font-semibold tracking-wide whitespace-nowrap shrink-0 ${
                      isOn
                        ? 'text-[#2ECC71]'
                        : item.isRequired
                          ? 'text-[#FF4D4F]'
                          : 'text-[#FFAB40]'
                    }`}
                  >
                    {isOn ? 'ON' : 'OFF'}
                  </span>
                </div>
                <p className="text-xs text-[#94A3B8] leading-relaxed">
                  {item.requirement} · {item.description}
                </p>
              </div>

              <div className="pt-3 border-t border-[#283040] flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
                <span className="text-[11px] font-mono text-[#64748B] truncate">
                  {item.settingsTarget}
                </span>
                <button
                  type="button"
                  onClick={() => onTogglePermission(item.key, item.title)}
                  className={`min-h-[44px] px-4 py-2 rounded-lg text-xs font-semibold whitespace-nowrap shrink-0 transition-colors cursor-pointer ${
                    isOn
                      ? 'bg-[#1B202B] text-[#CBD5E1] border border-[#283040] hover:border-[#94A3B8]'
                      : 'bg-[#FF5722] text-white hover:bg-[#F4511E]'
                  }`}
                >
                  {isOn ? 'Set OFF (Preview)' : 'Set ON (Preview)'}
                </button>
              </div>
            </div>
          );
        })}
      </div>

      <div className="rounded-xl bg-[#090B0F]/52 backdrop-blur-[2px] border border-[#283040] p-6 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <h3 className="text-base font-semibold text-[#F1F5F9]">
            {requiredReady
              ? protectionStarted
                ? 'Protection checklist ready'
                : 'Required permissions are ON'
              : 'Waiting on Accessibility and Overlay'}
          </h3>
          <p className="text-xs text-[#94A3B8] mt-1">
            On Android 13–15 sideloaded APKs, open App info -&gt; Allow restricted settings before enabling Accessibility Service.
          </p>
        </div>
        <button
          type="button"
          onClick={onStartProtection}
          disabled={!requiredReady}
          className={`min-h-[48px] px-6 py-2.5 rounded-lg text-sm font-semibold whitespace-nowrap shrink-0 transition-colors ${
            requiredReady
              ? 'bg-[#FF5722] text-white hover:bg-[#F4511E] cursor-pointer'
              : 'bg-[#1B202B] text-[#64748B] border border-[#283040] cursor-not-allowed'
          }`}
        >
          {protectionStarted ? 'Return to Home' : 'Start Protection'}
        </button>
      </div>
    </div>
  );
}
