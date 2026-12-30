import React, { useEffect, useRef, useState } from 'react';
import { AppLockConfig, AppLockMethod } from '../types';
import { MAX_PIN_LENGTH, MIN_PIN_LENGTH } from '../utils/appLockCrypto';

interface PinKeypadProps {
  pin: string;
  disabled?: boolean;
  submitLabel?: string;
  onPinChange: (next: string) => void;
  onSubmit: () => void;
}

export function PinKeypad({
  pin,
  disabled = false,
  submitLabel = 'UNLOCK',
  onPinChange,
  onSubmit,
}: PinKeypadProps) {
  const rows = [
    ['1', '2', '3'],
    ['4', '5', '6'],
    ['7', '8', '9'],
    ['C', '0', 'DEL'],
  ];

  const handleKey = (key: string) => {
    if (disabled) return;
    if (key === 'C') {
      onPinChange('');
    } else if (key === 'DEL') {
      onPinChange(pin.slice(0, -1));
    } else if (pin.length < MAX_PIN_LENGTH) {
      onPinChange(pin + key);
    }
  };

  return (
    <div className="w-full space-y-3">
      <div className="flex items-center justify-center gap-3 py-1">
        {Array.from({ length: MAX_PIN_LENGTH }).map((_, idx) => {
          const filled = idx < pin.length;
          return (
            <span
              key={idx}
              className={`w-3.5 h-3.5 rounded-full border transition-colors ${
                filled
                  ? 'bg-[#FF5722] border-[#FF5722]'
                  : 'bg-[#1B202B] border-[#283040]'
              }`}
            />
          );
        })}
      </div>

      <div className="grid grid-cols-3 gap-2">
        {rows.flat().map((key) => (
          <button
            key={key}
            type="button"
            disabled={disabled}
            onClick={() => handleKey(key)}
            className={`min-h-[48px] rounded-xl bg-[#0C0E12] border border-[#283040] font-mono-tabular font-bold transition-colors cursor-pointer hover:border-[#FF5722]/70 disabled:opacity-50 ${
              key.length > 1 ? 'text-xs text-[#94A3B8]' : 'text-lg text-[#F1F5F9]'
            }`}
          >
            {key}
          </button>
        ))}
      </div>

      <button
        type="button"
        disabled={disabled || pin.length < MIN_PIN_LENGTH}
        onClick={onSubmit}
        className="w-full min-h-[46px] rounded-xl bg-[#FF5722] text-white text-sm font-bold hover:bg-[#F4511E] transition-colors cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed"
      >
        {submitLabel}
      </button>
    </div>
  );
}

interface PatternPadProps {
  disabled?: boolean;
  onPatternCompleted: (dots: number[]) => void;
}

export function PatternPad({ disabled = false, onPatternCompleted }: PatternPadProps) {
  const boxRef = useRef<HTMLDivElement | null>(null);
  const selectedRef = useRef<number[]>([]);
  const draggingRef = useRef(false);

  const [selected, setSelected] = useState<number[]>([]);
  const [dragPos, setDragPos] = useState<{ x: number; y: number } | null>(null);

  const getDotCenter = (index: number, width: number, height: number) => {
    const col = index % 3;
    const row = Math.floor(index / 3);
    return {
      x: ((col + 0.5) / 3) * width,
      y: ((row + 0.5) / 3) * height,
    };
  };

  const hitDot = (clientX: number, clientY: number): number | null => {
    const rect = boxRef.current?.getBoundingClientRect();
    if (!rect) return null;
    const x = clientX - rect.left;
    const y = clientY - rect.top;
    const threshold = (rect.width / 6) * 0.8;
    for (let i = 0; i < 9; i++) {
      const c = getDotCenter(i, rect.width, rect.height);
      const dist = Math.hypot(x - c.x, y - c.y);
      if (dist <= threshold) return i;
    }
    return null;
  };

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (disabled) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    draggingRef.current = true;
    const rect = boxRef.current?.getBoundingClientRect();
    const hit = hitDot(e.clientX, e.clientY);
    const next = hit !== null ? [hit] : [];
    selectedRef.current = next;
    setSelected(next);
    if (rect) {
      setDragPos({ x: e.clientX - rect.left, y: e.clientY - rect.top });
    }
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingRef.current || disabled) return;
    const rect = boxRef.current?.getBoundingClientRect();
    if (rect) {
      setDragPos({ x: e.clientX - rect.left, y: e.clientY - rect.top });
    }
    const hit = hitDot(e.clientX, e.clientY);
    if (hit !== null && !selectedRef.current.includes(hit)) {
      const next = [...selectedRef.current, hit];
      selectedRef.current = next;
      setSelected(next);
    }
  };

  const finishDrag = () => {
    if (!draggingRef.current) return;
    draggingRef.current = false;
    setDragPos(null);
    const result = [...selectedRef.current];
    selectedRef.current = [];
    setSelected([]);
    if (result.length > 0) {
      onPatternCompleted(result);
    }
  };

  const size = 240;

  return (
    <div className="flex flex-col items-center gap-2">
      <div
        ref={boxRef}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={finishDrag}
        onPointerCancel={finishDrag}
        className={`relative w-[240px] h-[240px] rounded-2xl bg-[#0C0E12] border border-[#283040] select-none touch-none ${
          disabled ? 'opacity-50 pointer-events-none' : 'cursor-crosshair'
        }`}
      >
        <svg viewBox={`0 0 ${size} ${size}`} className="w-full h-full">
          {selected.slice(0, -1).map((dotIdx, idx) => {
            const start = getDotCenter(dotIdx, size, size);
            const end = getDotCenter(selected[idx + 1], size, size);
            return (
              <line
                key={`${dotIdx}-${selected[idx + 1]}`}
                x1={start.x}
                y1={start.y}
                x2={end.x}
                y2={end.y}
                stroke="#FF5722"
                strokeWidth="5"
                strokeLinecap="round"
              />
            );
          })}
          {selected.length > 0 && dragPos && (() => {
            const start = getDotCenter(selected[selected.length - 1], size, size);
            return (
              <line
                x1={start.x}
                y1={start.y}
                x2={dragPos.x}
                y2={dragPos.y}
                stroke="#FFAB40"
                strokeOpacity="0.7"
                strokeWidth="3.5"
                strokeLinecap="round"
              />
            );
          })()}
          {Array.from({ length: 9 }).map((_, idx) => {
            const c = getDotCenter(idx, size, size);
            const active = selected.includes(idx);
            return (
              <g key={idx}>
                <circle
                  cx={c.x}
                  cy={c.y}
                  r={active ? 16 : 12}
                  fill={active ? 'rgba(255, 87, 34, 0.25)' : '#1A202C'}
                />
                <circle
                  cx={c.x}
                  cy={c.y}
                  r={active ? 6.5 : 4.5}
                  fill={active ? '#FFAB40' : '#64748B'}
                />
              </g>
            );
          })}
        </svg>
      </div>
      <p className="text-[11px] text-[#94A3B8]">Drag across at least 4 dots</p>
    </div>
  );
}

interface AppLockOverlayProps {
  appLock: AppLockConfig;
  title?: string;
  onVerifyPin: (pin: string) => Promise<{ ok: boolean; message: string }>;
  onVerifyPattern: (dots: number[]) => Promise<{ ok: boolean; message: string }>;
  onUnlocked: () => void;
}

export function AppLockOverlay({
  appLock,
  title = 'Unlock The Protector',
  onVerifyPin,
  onVerifyPattern,
  onUnlocked,
}: AppLockOverlayProps) {
  const hasPin = Boolean(appLock.pinHash);
  const hasPattern = Boolean(appLock.patternHash);

  const effectiveMethod: AppLockMethod = (() => {
    if (appLock.method === 'BOTH' && hasPin && hasPattern) return 'BOTH';
    if (appLock.method === 'EITHER' && hasPin && hasPattern) return 'EITHER';
    if (appLock.method === 'PIN_ONLY' && hasPin) return 'PIN_ONLY';
    if (appLock.method === 'PATTERN_ONLY' && hasPattern) return 'PATTERN_ONLY';
    return hasPin ? 'PIN_ONLY' : 'PATTERN_ONLY';
  })();

  const [pinPassed, setPinPassed] = useState(false);
  const [activeTab, setActiveTab] = useState<'PIN' | 'PATTERN'>(
    effectiveMethod === 'PATTERN_ONLY' ? 'PATTERN' : 'PIN'
  );
  const [enteredPin, setEnteredPin] = useState('');
  const [feedback, setFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const lockoutSec = Math.max(0, Math.ceil((appLock.lockoutUntilEpochMs - nowMs) / 1000));

  useEffect(() => {
    if (lockoutSec <= 0) return;
    const t = window.setInterval(() => setNowMs(Date.now()), 500);
    return () => window.clearInterval(t);
  }, [lockoutSec]);

  const showingMode: 'PIN' | 'PATTERN' =
    effectiveMethod === 'BOTH'
      ? pinPassed
        ? 'PATTERN'
        : 'PIN'
      : effectiveMethod === 'PIN_ONLY'
        ? 'PIN'
        : effectiveMethod === 'PATTERN_ONLY'
          ? 'PATTERN'
          : activeTab;

  const subtitle =
    effectiveMethod === 'BOTH'
      ? pinPassed
        ? 'Step 2 of 2 — Draw your Pattern'
        : 'Step 1 of 2 — Enter your PIN'
      : effectiveMethod === 'EITHER'
        ? 'Enter your PIN or draw your Pattern'
        : effectiveMethod === 'PIN_ONLY'
          ? 'Enter your PIN to continue'
          : 'Draw your Pattern to continue';

  return (
    <div className="fixed inset-0 z-50 bg-black flex items-center justify-center p-5">
      <div
        aria-hidden="true"
        className="absolute inset-0 bg-black overflow-hidden pointer-events-none"
      >
        <img
          src="/assets/aistudio/IMG-20261229-WA0002_8511acd3.jpg"
          alt=""
          className="w-full h-full object-contain object-center"
        />
      </div>
      <div
        aria-hidden="true"
        className="absolute inset-0 bg-gradient-to-b from-black/80 via-black/65 to-black/90 pointer-events-none"
      />

      <div className="relative w-full max-w-sm rounded-2xl bg-[#12161E]/95 border border-[#283040] p-6 space-y-4">
        <div className="text-center space-y-1">
          <h2 className="text-xl font-bold text-[#F1F5F9]">{title}</h2>
          <p className={`text-xs ${effectiveMethod === 'BOTH' && pinPassed ? 'text-[#2ECC71]' : 'text-[#94A3B8]'}`}>
            {subtitle}
          </p>
        </div>

        {effectiveMethod === 'EITHER' && (
          <div className="grid grid-cols-2 gap-2">
            <button
              type="button"
              onClick={() => {
                setActiveTab('PIN');
                setFeedback(null);
              }}
              className={`min-h-[38px] rounded-lg border text-xs font-bold cursor-pointer ${
                activeTab === 'PIN'
                  ? 'border-[#FF5722] text-[#FF5722] bg-[#FF5722]/10'
                  : 'border-[#283040] text-[#94A3B8]'
              }`}
            >
              PIN
            </button>
            <button
              type="button"
              onClick={() => {
                setActiveTab('PATTERN');
                setFeedback(null);
              }}
              className={`min-h-[38px] rounded-lg border text-xs font-bold cursor-pointer ${
                activeTab === 'PATTERN'
                  ? 'border-[#FF5722] text-[#FF5722] bg-[#FF5722]/10'
                  : 'border-[#283040] text-[#94A3B8]'
              }`}
            >
              PATTERN
            </button>
          </div>
        )}

        {lockoutSec > 0 ? (
          <p className="text-xs font-semibold text-[#FF4D4F] text-center">
            Locked for {lockoutSec}s due to repeated wrong attempts.
          </p>
        ) : (
          feedback && (
            <p className={`text-xs font-semibold text-center ${feedback.ok ? 'text-[#2ECC71]' : 'text-[#FF4D4F]'}`}>
              {feedback.text}
            </p>
          )
        )}

        {showingMode === 'PIN' ? (
          <PinKeypad
            pin={enteredPin}
            disabled={lockoutSec > 0}
            onPinChange={(next) => {
              setEnteredPin(next);
              if (feedback && !feedback.ok) setFeedback(null);
            }}
            onSubmit={async () => {
              const res = await onVerifyPin(enteredPin);
              setEnteredPin('');
              setNowMs(Date.now());
              if (res.ok) {
                if (effectiveMethod === 'BOTH') {
                  setPinPassed(true);
                  setFeedback({ ok: true, text: 'PIN accepted. Now draw your Pattern.' });
                } else {
                  onUnlocked();
                }
              } else {
                setFeedback({ ok: false, text: res.message });
              }
            }}
          />
        ) : (
          <PatternPad
            disabled={lockoutSec > 0}
            onPatternCompleted={async (dots) => {
              const res = await onVerifyPattern(dots);
              setNowMs(Date.now());
              if (res.ok) {
                onUnlocked();
              } else {
                setFeedback({ ok: false, text: res.message });
              }
            }}
          />
        )}

        <p className="text-[11px] text-[#64748B] text-center">
          Unlocking does not override active session, drawdown, deposit, or 24h Guard locks.
        </p>
      </div>
    </div>
  );
}
