import { AppLockMethod } from '../types';

export const MIN_PIN_LENGTH = 4;
export const MAX_PIN_LENGTH = 6;
export const MIN_PATTERN_DOTS = 4;
export const MAX_FAILED_ATTEMPTS = 5;
export const LOCKOUT_DURATION_MS = 30_000;

export const APP_LOCK_METHOD_LABELS: Record<AppLockMethod, string> = {
  BOTH: 'PIN + Pattern (Both)',
  EITHER: 'PIN or Pattern',
  PIN_ONLY: 'PIN Only',
  PATTERN_ONLY: 'Pattern Only',
};

export function isValidPin(pin: string): boolean {
  return pin.length >= MIN_PIN_LENGTH && pin.length <= MAX_PIN_LENGTH && /^\d+$/.test(pin);
}

export function isValidPattern(dots: number[]): boolean {
  if (dots.length < MIN_PATTERN_DOTS) return false;
  const unique = new Set(dots);
  if (unique.size !== dots.length) return false;
  return dots.every((d) => Number.isInteger(d) && d >= 0 && d <= 8);
}

export function patternToKey(dots: number[]): string {
  return dots.join('-');
}

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes)
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

function hexToBytes(hex: string): Uint8Array {
  const clean = hex.trim();
  const out = new Uint8Array(Math.floor(clean.length / 2));
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16) || 0;
  }
  return out;
}

function constantTimeEqualHex(a: string, b: string): boolean {
  if (a.length !== b.length || a.length === 0) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function fallbackSaltedHash(raw: string, saltHex: string): string {
  // Deterministic iterated mixing fallback only if Web Crypto subtle API is unavailable
  let h1 = 0xdeadbeef ^ raw.length;
  let h2 = 0x41c6ce57 ^ saltHex.length;
  const input = `${saltHex}:${raw}:the-protector-lock`;
  for (let round = 0; round < 2048; round++) {
    for (let i = 0; i < input.length; i++) {
      const ch = input.charCodeAt(i) ^ (round & 0xff);
      h1 = Math.imul(h1 ^ ch, 2654435761);
      h2 = Math.imul(h2 ^ ch, 1597334677);
    }
    h1 = (h1 ^ (h1 >>> 16)) >>> 0;
    h2 = (h2 ^ (h2 >>> 13)) >>> 0;
  }
  return `${h1.toString(16).padStart(8, '0')}${h2.toString(16).padStart(8, '0')}`;
}

export async function hashLockSecret(raw: string): Promise<string> {
  const salt = new Uint8Array(16);
  if (typeof crypto !== 'undefined' && crypto.getRandomValues) {
    crypto.getRandomValues(salt);
  } else {
    for (let i = 0; i < salt.length; i++) {
      salt[i] = Math.floor(Math.random() * 256);
    }
  }
  const saltHex = bytesToHex(salt);

  if (typeof crypto !== 'undefined' && crypto.subtle) {
    const enc = new TextEncoder();
    const keyMaterial = await crypto.subtle.importKey(
      'raw',
      enc.encode(raw),
      { name: 'PBKDF2' },
      false,
      ['deriveBits']
    );
    const derived = await crypto.subtle.deriveBits(
      { name: 'PBKDF2', salt, iterations: 12000, hash: 'SHA-256' },
      keyMaterial,
      256
    );
    return `pbkdf2:${saltHex}:${bytesToHex(new Uint8Array(derived))}`;
  }

  return `fb:${saltHex}:${fallbackSaltedHash(raw, saltHex)}`;
}

export async function verifyLockSecret(raw: string, stored: string): Promise<boolean> {
  if (!raw || !stored) return false;
  const parts = stored.split(':');
  if (parts.length !== 3) return false;
  const [scheme, saltHex, expectedHex] = parts;
  if (!saltHex || !expectedHex) return false;

  if (scheme === 'pbkdf2' && typeof crypto !== 'undefined' && crypto.subtle) {
    try {
      const salt = hexToBytes(saltHex);
      const enc = new TextEncoder();
      const keyMaterial = await crypto.subtle.importKey(
        'raw',
        enc.encode(raw),
        { name: 'PBKDF2' },
        false,
        ['deriveBits']
      );
      const derived = await crypto.subtle.deriveBits(
        { name: 'PBKDF2', salt: salt as unknown as BufferSource, iterations: 12000, hash: 'SHA-256' },
        keyMaterial,
        256
      );
      const actualHex = bytesToHex(new Uint8Array(derived));
      return constantTimeEqualHex(expectedHex, actualHex);
    } catch {
      return false;
    }
  }

  if (scheme === 'fb') {
    return constantTimeEqualHex(expectedHex, fallbackSaltedHash(raw, saltHex));
  }

  return false;
}
