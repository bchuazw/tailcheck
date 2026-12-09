// POST /v1/send?cluster=  {tx: base64 signed}  ->  {signature}
// GET  /v1/tx/{signature}?cluster=          ->  {status}

import { getBase64Encoder, getTransactionDecoder } from '@solana/kit';
import { Env, HttpError } from '../http';
import { Cluster, rpc, RpcError } from '../rpc';

const MAX_TX_BYTES = 1232;

/** Map a node's rejection to a short, user-safe reason (no raw upstream text). */
function rejectionReason(e: RpcError): string {
  const m = e.message.toLowerCase();
  if (m.includes('blockhash not found') || m.includes('block height exceeded')) return 'The transaction expired. Build it again and sign it right away.';
  if (m.includes('insufficient') || m.includes('0x1')) return 'Not enough SOL to pay the network fee.';
  if (m.includes('signature verification') || m.includes('missing signature')) return 'The transaction is not correctly signed.';
  if (m.includes('already been processed')) return 'This transaction was already sent.';
  if (m.includes('simulation failed')) return 'The network rejected this transaction during simulation (an account may have changed). Refresh and try again.';
  return 'The network rejected this transaction.';
}

export async function sendTx(env: Env, cluster: Cluster, body: unknown) {
  const tx = (body as { tx?: unknown } | null)?.tx;
  if (typeof tx !== 'string' || tx.length === 0 || tx.length > 2000) throw new HttpError(400, 'invalid_tx', 'tx must be a base64-encoded signed transaction.');
  let bytes: Uint8Array;
  try {
    bytes = getBase64Encoder().encode(tx) as Uint8Array;
  } catch {
    throw new HttpError(400, 'invalid_tx', 'tx is not valid base64.');
  }
  if (bytes.length > MAX_TX_BYTES) throw new HttpError(400, 'invalid_tx', 'Transaction is larger than the 1232-byte limit.');
  let decoded;
  try {
    decoded = getTransactionDecoder().decode(bytes);
  } catch {
    throw new HttpError(400, 'invalid_tx', 'tx is not a valid Solana transaction.');
  }
  const sigs = Object.values(decoded.signatures);
  if (sigs.length === 0 || sigs.some((s) => !s || s.every((b) => b === 0))) {
    throw new HttpError(400, 'unsigned_tx', 'The transaction is missing a signature. Sign it in your wallet first.');
  }
  try {
    const signature = await rpc<string>(env, cluster, 'sendTransaction', [tx, { encoding: 'base64', preflightCommitment: 'confirmed', maxRetries: 5 }], 20000);
    return { signature, cluster };
  } catch (e) {
    if (e instanceof RpcError) throw new HttpError(400, 'tx_rejected', rejectionReason(e));
    throw e;
  }
}

export async function txStatus(env: Env, cluster: Cluster, signature: string) {
  const r = await rpc<{ value: ({ confirmationStatus?: string; err: unknown; slot: number } | null)[] }>(env, cluster, 'getSignatureStatuses', [
    [signature],
    { searchTransactionHistory: true },
  ]);
  const s = r.value?.[0];
  let status: 'notFound' | 'processed' | 'confirmed' | 'finalized' | 'failed' = 'notFound';
  if (s) status = s.err ? 'failed' : ((s.confirmationStatus as 'processed' | 'confirmed' | 'finalized') ?? 'processed');
  return { signature, cluster, status, slot: s?.slot ?? null };
}
