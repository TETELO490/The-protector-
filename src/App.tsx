import { useEffect, useState } from 'react';
import {
  Activity,
  Crosshair,
  Home,
  Settings,
  Shield,
} from 'lucide-react';
import { AppView } from './types';
import { useProtectorStore } from './hooks/useProtectorStore';
import { SetupView } from './components/SetupView';
import { HomeView } from './components/HomeView';
import { Mt5LiveView } from './components/Mt5LiveView';
import { FomoView } from './components/FomoView';
import { SettingsView } from './components/SettingsView';
import { GuardView } from './components/GuardView';
import { AppLockOverlay } from './components/AppLockOverlay';

const NAV_ITEMS: { id: AppView; label: string; icon: typeof Home }[] = [
  { id: 'home', label: 'Home', icon: Home },
  { id: 'live', label: 'MT5 Live', icon: Activity },
  { id: 'fomo', label: 'FOMO', icon: Crosshair },
  { id: 'settings', label: 'Settings', icon: Settings },
  { id: 'guard', label: 'Guard', icon: Shield },
];

export default function App() {
  const store = useProtectorStore();
  const [view, setView] = useState<AppView>('home');
  const [appUnlocked, setAppUnlocked] = useState(false);

  useEffect(() => {
    const onVisChange = () => {
      if (document.visibilityState === 'hidden') {
        setAppUnlocked(false);
      }
    };
    document.addEventListener('visibilitychange', onVisChange);
    return () => document.removeEventListener('visibilitychange', onVisChange);
  }, []);

  const appLockActive =
    store.state.appLock.enabled &&
    (Boolean(store.state.appLock.pinHash) || Boolean(store.state.appLock.patternHash));

  const navigate = (next: AppView) => {
    setView(next);
    window.scrollTo({ top: 0, behavior: 'auto' });
  };

  if (appLockActive && !appUnlocked) {
    return (
      <AppLockOverlay
        appLock={store.state.appLock}
        onVerifyPin={store.verifyAppLockPin}
        onVerifyPattern={store.verifyAppLockPattern}
        onUnlocked={() => setAppUnlocked(true)}
      />
    );
  }

  return (
    <div className="min-h-screen bg-black text-[#F1F5F9] flex flex-col relative isolate">
      {/* Exact user-provided app icon used as full-screen background (not regenerated) */}
      <div
        aria-hidden="true"
        className="fixed inset-0 -z-20 bg-black overflow-hidden pointer-events-none"
      >
        <img
          src="/assets/aistudio/IMG-20261229-WA0002_8511acd3.jpg"
          alt=""
          className="w-full h-full object-contain md:object-center opacity-100"
        />
      </div>
      {/* Lighter scrim so the golden lion shield emblem shines vividly while keeping text legible */}
      <div
        aria-hidden="true"
        className="fixed inset-0 -z-10 bg-gradient-to-b from-black/38 via-black/20 to-black/48 pointer-events-none"
      />

      {/* 3-Zone Top Bar Contract */}
      <header className="sticky top-0 z-30 h-14 border-b border-[#332D22] bg-[#07080B]/85 backdrop-blur-md">
        <div className="max-w-7xl mx-auto h-full px-5 flex items-center justify-between gap-8">
          {/* Zone 1: Single-line wordmark with exact user-provided icon */}
          <button
            type="button"
            onClick={() => navigate('home')}
            className="flex items-center gap-2.5 text-lg font-bold tracking-tight text-[#F1F5F9] whitespace-nowrap shrink-0 cursor-pointer"
          >
            <img
              src="/assets/aistudio/IMG-20261229-WA0002_8511acd3.jpg"
              alt="The Protector icon"
              className="w-8 h-8 rounded-lg object-cover border border-[#332D22] shrink-0"
            />
            <span>The Protector 🔥</span>
          </button>

          {/* Zone 2: Clean single-line text nav links */}
          <nav className="hidden md:flex items-center gap-6 text-sm font-medium">
            {NAV_ITEMS.map((item) => {
              const active = view === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => navigate(item.id)}
                  className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b ${
                    active
                      ? 'text-[#F1F5F9] border-[#FF5722]'
                      : 'text-[#CBD5E1] border-transparent hover:text-[#F1F5F9]'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          {/* Zone 3: Single primary action */}
          <div className="flex items-center shrink-0">
            <button
              type="button"
              onClick={() => navigate('setup')}
              className="px-4 py-2 text-xs font-semibold text-white bg-[#FF5722] rounded-lg hover:bg-[#F4511E] transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              Permissions
            </button>
          </div>
        </div>
      </header>

      {store.state.testingBypassEnabled && (
        <div className="bg-[#211A0E]/95 border-b border-[#FFAB40]/70 px-5 py-2">
          <div className="max-w-7xl mx-auto flex flex-wrap items-center justify-between gap-2 text-xs">
            <span className="font-semibold text-[#FFAB40]">
              Temporary Testing Bypass is ON — Guard logs are paused and locks are bypassed.
            </span>
            <button
              type="button"
              onClick={() => store.setTestingBypass(false)}
              className="px-3 py-1 rounded bg-[#2ECC71] text-black font-bold hover:bg-[#27AE60] transition-colors cursor-pointer"
            >
              Clear Bypass
            </button>
          </div>
        </div>
      )}

      {/* Main Content */}
      <main className="flex-1 w-full max-w-7xl mx-auto px-5 py-8 pb-24 md:pb-12">
        {view === 'home' && (
          <HomeView
            state={store.state}
            sessionEval={store.sessionEval}
            onChooseAccountMode={store.chooseAccountMode}
            onOpenSettings={() => navigate('settings')}
            onOpenLive={() => navigate('live')}
            onOpenSetup={() => navigate('setup')}
          />
        )}

        {view === 'live' && <Mt5LiveView state={store.state} />}

        {view === 'fomo' && (
          <FomoView
            state={store.state}
            trustedNowMs={store.trustedNowMs}
            onSetFomoProtection={store.setFomoProtection}
            onCancelPendingFomoOff={store.cancelPendingFomoOff}
            onSaveTier2Setting={store.saveTier2Setting}
            onCancelPendingTier2Setting={store.cancelPendingTier2Setting}
          />
        )}

        {view === 'settings' && (
          <SettingsView
            state={store.state}
            trustedNowMs={store.trustedNowMs}
            onSaveTier2Setting={store.saveTier2Setting}
            onCancelPendingTier2Setting={store.cancelPendingTier2Setting}
            onSaveSessionTimes={store.saveSessionTimes}
            onCancelPendingSessionTimes={store.cancelPendingSessionTimes}
            onSetAppLockPin={store.setAppLockPin}
            onSetAppLockPattern={store.setAppLockPattern}
            onSetAppLockMethod={store.setAppLockMethod}
            onSetAppLockEnabled={(enabled) => {
              const res = store.setAppLockEnabled(enabled);
              if (res.ok && enabled) setAppUnlocked(true);
              return res;
            }}
            onSetAppLockMt5Enabled={store.setAppLockMt5Enabled}
            onVerifyAppLockPin={store.verifyAppLockPin}
            onVerifyAppLockPattern={store.verifyAppLockPattern}
            sessionActive={store.sessionEval.sessionType !== 'CLOSED'}
            onSetMultiAccountModeEnabled={store.setMultiAccountModeEnabled}
            onAddRegisteredAccount={store.addRegisteredAccount}
            onUpdateRegisteredAccountRisk={store.updateRegisteredAccountRisk}
            onRemoveRegisteredAccount={store.removeRegisteredAccount}
          />
        )}

        {view === 'guard' && (
          <GuardView
            state={store.state}
            trustedNowMs={store.trustedNowMs}
            networkSynced={store.networkSynced}
            networkSource={store.networkSource}
            onSyncNetworkUtc={store.syncNetworkUtc}
            onSaveGuardProtection={store.saveGuardProtection}
            onCancelPendingGuardProtection={store.cancelPendingGuardProtection}
            onSetTestingBypass={store.setTestingBypass}
            onApplyAllPendingNow={store.applyAllPendingNowForTesting}
            onOpenSetup={() => navigate('setup')}
          />
        )}

        {view === 'setup' && (
          <SetupView
            permissions={store.state.permissions}
            requiredReady={store.requiredReady}
            protectionStarted={store.state.protectionStarted}
            onTogglePermission={store.togglePermission}
            onStartProtection={() => {
              if (store.startProtection()) {
                navigate('home');
              }
            }}
          />
        )}
      </main>

      {/* Mobile Bottom Tab Bar (Thumb Zone Navigation) */}
      <nav className="md:hidden fixed bottom-0 left-0 right-0 z-40 h-16 bg-[#0C0E12]/95 backdrop-blur-md border-t border-[#283040] grid grid-cols-5 items-center">
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          const active = view === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => navigate(item.id)}
              className={`min-h-[48px] flex flex-col items-center justify-center gap-1 text-[10px] font-medium transition-colors cursor-pointer ${
                active ? 'text-[#FF5722]' : 'text-[#94A3B8]'
              }`}
            >
              <Icon className="w-5 h-5" />
              <span className="truncate max-w-full px-1">{item.label}</span>
            </button>
          );
        })}
      </nav>
    </div>
  );
}
