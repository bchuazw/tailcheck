// Mint account parsing (jsonParsed, as getAccountInfo / getMultipleAccounts return it): which token
// program owns the mint and, for Token-2022, the extensions that can trap holders.

import { cached } from './cache';
import { Env, num } from './http';
import { rpc, TOKEN_2022_PROGRAM, TOKEN_PROGRAM } from './rpc';

/* eslint-disable @typescript-eslint/no-explicit-any */

export interface Token2022Info {
  /** Extension names exactly as jsonParsed reports them (e.g. "permanentDelegate"). */
  extensions: string[];
  /** Address that can move or burn tokens out of any holder's account, or null. */
  permanentDelegate: string | null;
  /** Transfer fee in basis points (the higher of the current and the scheduled fee), null without a fee config. */
  transferFeeBps: number | null;
  /** Per-transfer fee cap in token units, null when uncapped or unknown. */
  transferFeeMax: number | null;
  /** Program that runs on every transfer, or null. */
  transferHookProgram: string | null;
  nonTransferable: boolean;
  /** New token accounts start frozen (DefaultAccountState = frozen). */
  defaultFrozen: boolean;
  /** Update authority of the on-mint TokenMetadata extension (null when absent or revoked). */
  metadataUpdateAuthority: string | null;
  /** Name / symbol from the on-mint TokenMetadata extension, when present. */
  name: string | null;
  symbol: string | null;
}

export interface MintAccount {
  program: 'token' | 'token2022';
  decimals: number | null;
  mintAuthority: boolean;
  freezeAuthority: boolean;
  /** null for SPL Token (legacy) mints. */
  token2022: Token2022Info | null;
}

/** u64::MAX as jsonParsed renders it (a cap this large means "no cap"). */
const U64_MAX_APPROX = 1.8e19;

export function parseToken2022(info: any): Token2022Info {
  const exts: any[] = Array.isArray(info?.extensions) ? info.extensions : [];
  const find = (name: string) => exts.find((e) => e?.extension === name)?.state ?? null;
  const decimals = num(info?.decimals) ?? 0;

  const pd = find('permanentDelegate');
  const fee = find('transferFeeConfig');
  let transferFeeBps: number | null = null;
  let transferFeeMax: number | null = null;
  if (fee) {
    // The newer fee takes effect at its epoch; without the current epoch, report the higher one.
    const fees = [fee.olderTransferFee, fee.newerTransferFee].filter(Boolean).map((f: any) => ({ bps: num(f.transferFeeBasisPoints) ?? 0, max: num(f.maximumFee) ?? 0 }));
    // A fee capped at 0 charges nothing.
    const effective = fees.filter((f) => f.bps > 0 && f.max > 0).sort((a, b) => b.bps - a.bps)[0];
    transferFeeBps = effective ? effective.bps : 0;
    if (effective && effective.max < U64_MAX_APPROX) transferFeeMax = effective.max / 10 ** decimals;
  }
  const hook = find('transferHook');
  const das = find('defaultAccountState');
  const meta = find('tokenMetadata');
  return {
    extensions: exts.map((e) => String(e?.extension ?? '')).filter(Boolean),
    permanentDelegate: typeof pd?.delegate === 'string' ? pd.delegate : null,
    transferFeeBps,
    transferFeeMax,
    transferHookProgram: typeof hook?.programId === 'string' ? hook.programId : null,
    nonTransferable: exts.some((e) => e?.extension === 'nonTransferable'),
    defaultFrozen: das?.accountState === 'frozen',
    metadataUpdateAuthority: typeof meta?.updateAuthority === 'string' ? meta.updateAuthority : null,
    name: typeof meta?.name === 'string' && meta.name.trim() ? meta.name.trim() : null,
    symbol: typeof meta?.symbol === 'string' && meta.symbol.trim() ? meta.symbol.trim() : null,
  };
}

/** Parse a jsonParsed mint account; null when it is not a mint of either token program. */
export function parseMintAccount(acc: any): MintAccount | null {
  const parsed = acc?.data?.parsed;
  if (!parsed || parsed.type !== 'mint') return null;
  const owner = acc.owner;
  if (owner !== TOKEN_PROGRAM && owner !== TOKEN_2022_PROGRAM) return null;
  const info = parsed.info ?? {};
  return {
    program: owner === TOKEN_PROGRAM ? 'token' : 'token2022',
    decimals: num(info.decimals),
    mintAuthority: info.mintAuthority != null,
    freezeAuthority: info.freezeAuthority != null,
    token2022: owner === TOKEN_2022_PROGRAM ? parseToken2022(info) : null,
  };
}

/**
 * Read one mainnet mint account (cached 5 minutes; a non-mint caches as null). Throws when the RPC
 * cannot be reached, so failures are never cached.
 */
export function readMint(env: Env, mint: string, ctx?: ExecutionContext): Promise<MintAccount | null> {
  return cached(
    `mint:${mint}`,
    300,
    async () => {
      const r = await rpc<{ value: any[] }>(env, 'mainnet', 'getMultipleAccounts', [[mint], { encoding: 'jsonParsed', commitment: 'confirmed' }], 6000, 4);
      return parseMintAccount(r?.value?.[0]);
    },
    ctx,
  );
}

/** Public shape of `token2022` in API responses. */
export function token2022Json(t: Token2022Info | null | undefined) {
  if (!t) return null;
  return {
    extensions: t.extensions,
    permanentDelegate: t.permanentDelegate,
    transferFeeBps: t.transferFeeBps,
    transferFeeMax: t.transferFeeMax,
    transferHookProgram: t.transferHookProgram,
    nonTransferable: t.nonTransferable,
    defaultFrozen: t.defaultFrozen,
    metadataUpdateAuthority: t.metadataUpdateAuthority,
  };
}
