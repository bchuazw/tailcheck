import { isAddress, isSignature } from '@solana/kit';

/** Valid base58 32-byte Solana address. */
export function isValidAddress(s: unknown): s is string {
  return typeof s === 'string' && s.length >= 32 && s.length <= 44 && isAddress(s);
}

/** Valid base58 64-byte transaction signature. */
export function isValidSignature(s: unknown): s is string {
  return typeof s === 'string' && s.length >= 64 && s.length <= 88 && isSignature(s);
}
