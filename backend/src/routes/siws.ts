// POST /v1/siws/verify: check a Sign-In-With-Solana signature and, when valid, whether that wallet
// holds a Seeker Genesis Token (holding + proof of wallet control, as Solana Mobile recommends).

import { getAddressEncoder, getBase64Encoder } from '@solana/kit';
import { Env, HttpError } from '../http';
import { isValidAddress } from '../validate';
import { fetchTokenAccounts, seekerGenesisMints } from './wallet';

export const SIWS_DOMAIN = 'tailcheck.pages.dev';
/** Domains a sign-in message may name: the app's public site, and the API host older builds used. */
export const SIWS_DOMAINS = [SIWS_DOMAIN, 'tailcheck-api.brian-aa8.workers.dev'];
const MAX_MESSAGE_BYTES = 4096;

type Failure = 'bad_signature' | 'malformed' | 'address_not_in_message' | 'domain_not_in_message' | 'issued_at_missing' | 'expired';

/** A sign-in is only accepted shortly after it was signed, so an old signature can't be replayed. */
const MAX_AGE_MS = 60 * 60 * 1000;
const MAX_CLOCK_SKEW_MS = 10 * 60 * 1000;

/** The message's "Issued At" time in ms, or null when it has none. */
export function issuedAtMs(text: string): number | null {
  const m = /^Issued At: (\S+)$/m.exec(text);
  if (!m) return null;
  const t = Date.parse(m[1]);
  return Number.isFinite(t) ? t : null;
}

function b64(s: string): Uint8Array | null {
  try {
    return new Uint8Array(getBase64Encoder().encode(s));
  } catch {
    return null;
  }
}

/** ed25519 verify of `signature` over `message` by the 32-byte public key of `address`. */
export async function verifyEd25519(address: string, message: Uint8Array, signature: Uint8Array): Promise<boolean> {
  if (signature.length !== 64) return false;
  try {
    const pub = new Uint8Array(getAddressEncoder().encode(address as never));
    const key = await crypto.subtle.importKey('raw', pub, { name: 'Ed25519' }, false, ['verify']);
    return await crypto.subtle.verify({ name: 'Ed25519' }, key, signature, message);
  } catch {
    return false;
  }
}

export async function verifySiws(env: Env, body: unknown) {
  const b = (body ?? {}) as { address?: unknown; signedMessage?: unknown; signature?: unknown };
  if (!body || typeof body !== 'object') throw new HttpError(400, 'invalid_body', 'Expected a JSON body.');
  if (!isValidAddress(b.address)) throw new HttpError(400, 'invalid_address', 'address must be a valid Solana address.');
  if (typeof b.signedMessage !== 'string' || typeof b.signature !== 'string' || !b.signedMessage || !b.signature) {
    throw new HttpError(400, 'invalid_body', 'signedMessage and signature must be base64 strings.');
  }
  const address = b.address;
  const fail = (reason: Failure) => ({ address, verified: false, seekerGenesis: false, reason });

  const message = b64(b.signedMessage);
  const signature = b64(b.signature);
  if (!message || !signature || message.length === 0 || message.length > MAX_MESSAGE_BYTES) return fail('malformed');

  if (!(await verifyEd25519(address, message, signature))) return fail('bad_signature');
  const text = new TextDecoder().decode(message);
  if (!text.includes(address)) return fail('address_not_in_message');
  if (!SIWS_DOMAINS.some((d) => text.includes(d))) return fail('domain_not_in_message');
  const issued = issuedAtMs(text);
  if (issued === null) return fail('issued_at_missing');
  const now = Date.now();
  if (issued < now - MAX_AGE_MS || issued > now + MAX_CLOCK_SKEW_MS) return fail('expired');

  const accounts = await fetchTokenAccounts(env, 'mainnet', address);
  const sgt = await seekerGenesisMints(env, accounts);
  return { address, verified: true, seekerGenesis: sgt.size > 0 };
}
