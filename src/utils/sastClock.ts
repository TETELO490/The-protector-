import { RulesConfig, SessionType } from '../types';

export interface SastEvaluation {
  dateSast: string;
  timeSast: string;
  dateTimeSast: string;
  sessionType: SessionType;
  sessionLabel: string;
  sessionKey: string;
  nextSessionLabel: string;
  nextSessionCountdownSeconds: number;
}

function getSastParts(epochMs: number) {
  const formatter = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Africa/Johannesburg',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
  const parts = formatter.formatToParts(new Date(epochMs));
  const map: Record<string, string> = {};
  for (const p of parts) {
    map[p.type] = p.value;
  }
  const hour = map.hour === '24' ? '00' : map.hour;
  return {
    year: Number(map.year),
    month: Number(map.month),
    day: Number(map.day),
    hour: Number(hour),
    minute: Number(map.minute),
    second: Number(map.second),
    dateStr: `${map.year}-${map.month}-${map.day}`,
    timeStr: `${hour}:${map.minute}:${map.second}`,
  };
}

function toMinutes(hhMm: string, fallback: number): number {
  const m = /^(\d{2}):(\d{2})$/.exec(hhMm.trim());
  if (!m) return fallback;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h < 0 || h > 23 || min < 0 || min > 59) return fallback;
  return h * 60 + min;
}

export function isValidTimeFormat(value: string): boolean {
  const m = /^(\d{2}):(\d{2})$/.exec(value.trim());
  if (!m) return false;
  const h = Number(m[1]);
  const min = Number(m[2]);
  return h >= 0 && h <= 23 && min >= 0 && min <= 59;
}

export function getTodayDateSast(epochMs: number): string {
  return getSastParts(epochMs).dateStr;
}

export function getTomorrowDateSast(epochMs: number): string {
  return getSastParts(epochMs + 24 * 60 * 60 * 1000).dateStr;
}

/**
 * Tier 2 timing (strictly next London 08:50 SAST, never NY, never mid-session):
 * - Before London start today -> applies TODAY at London start (stays for NY same day)
 * - During London, during NY, or after London -> applies TOMORROW at London start
 */
export function getNextLondonEffective(
  epochMs: number,
  londonStartHhMm = '08:50'
): { effectiveDateSast: string; effectiveEpochMs: number; londonLabel: string } {
  const p = getSastParts(epochMs);
  const nowMinutes = p.hour * 60 + p.minute;
  const nowSecondsOfDay = nowMinutes * 60 + p.second;
  const londonStartMin = toMinutes(londonStartHhMm, 8 * 60 + 50);
  const beforeLondon = nowMinutes < londonStartMin;
  const targetDate = beforeLondon ? p.dateStr : getTomorrowDateSast(epochMs);
  const deltaSeconds = beforeLondon
    ? londonStartMin * 60 - nowSecondsOfDay
    : 24 * 3600 - nowSecondsOfDay + londonStartMin * 60;
  const label = isValidTimeFormat(londonStartHhMm) ? londonStartHhMm.trim() : '08:50';
  return {
    effectiveDateSast: targetDate,
    effectiveEpochMs: Math.floor(epochMs / 1000) * 1000 + Math.max(0, deltaSeconds) * 1000,
    londonLabel: label,
  };
}

export function formatDateTimeSast(epochMs: number): string {
  const p = getSastParts(epochMs);
  return `${p.dateStr} ${p.timeStr} SAST`;
}

export function formatCountdown(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  if (hours > 0) {
    return `${String(hours).padStart(2, '0')}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${mins}:${String(secs).padStart(2, '0')}`;
}

export function evaluateSastSession(epochMs: number, rules: RulesConfig): SastEvaluation {
  const p = getSastParts(epochMs);
  const nowMinutes = p.hour * 60 + p.minute;
  const nowSecondsOfDay = nowMinutes * 60 + p.second;

  const londonStart = toMinutes(rules.londonStart, 8 * 60 + 50);
  const londonEnd = toMinutes(rules.londonEnd, 11 * 60);
  const nyStart = toMinutes(rules.newYorkStart, 14 * 60 + 50);
  const nyEnd = toMinutes(rules.newYorkEnd, 16 * 60 + 30);

  const inLondon = nowMinutes >= londonStart && nowMinutes < londonEnd;
  const inNy = nowMinutes >= nyStart && nowMinutes < nyEnd;

  let sessionType: SessionType = 'CLOSED';
  let sessionLabel = 'Closed';
  if (inLondon) {
    sessionType = 'LONDON';
    sessionLabel = 'London';
  } else if (inNy) {
    sessionType = 'NEW_YORK';
    sessionLabel = 'New York';
  }

  let nextSessionLabel = '';
  let nextCountdownSec = 0;

  if (nowMinutes < londonStart) {
    nextSessionLabel = `Today ${rules.londonStart} SAST (London)`;
    nextCountdownSec = londonStart * 60 - nowSecondsOfDay;
  } else if (inLondon || (nowMinutes >= londonEnd && nowMinutes < nyStart)) {
    nextSessionLabel = `Today ${rules.newYorkStart} SAST (New York)`;
    nextCountdownSec = nyStart * 60 - nowSecondsOfDay;
  } else {
    nextSessionLabel = `Tomorrow ${rules.londonStart} SAST (London)`;
    nextCountdownSec = 24 * 3600 - nowSecondsOfDay + londonStart * 60;
  }

  return {
    dateSast: p.dateStr,
    timeSast: p.timeStr,
    dateTimeSast: `${p.dateStr} ${p.timeStr} SAST`,
    sessionType,
    sessionLabel,
    sessionKey: `${p.dateStr}_${sessionType}`,
    nextSessionLabel,
    nextSessionCountdownSeconds: Math.max(0, nextCountdownSec),
  };
}
