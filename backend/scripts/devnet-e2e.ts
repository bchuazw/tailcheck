// End-to-end check of the cleanup flow on devnet against a deployed API, using a throwaway owner
// keypair (gitignored) in place of the phone wallet:
//   wallet -> reclaim/build -> sign locally -> send -> tx status -> wallet again.
// Run scripts/devnet-demo-wallet.ts for the printed owner first (with --fund 0.01).
// Usage: npx tsx scripts/devnet-e2e.ts [API_BASE]
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Keypair, VersionedTransaction } from '@solana/web3.js';

const API = process.argv[2] || 'https://tailcheck-api.brian-aa8.workers.dev';
const KEY_DIR = join(dirname(fileURLToPath(import.meta.url)), '.keys');
const OWNER_FILE = join(KEY_DIR, 'devnet-owner-keypair.json');

function loadOwner(): Keypair {
  if (existsSync(OWNER_FILE)) return Keypair.fromSecretKey(Uint8Array.from(JSON.parse(readFileSync(OWNER_FILE, 'utf8'))));
  mkdirSync(KEY_DIR, { recursive: true });
  const kp = Keypair.generate();
  writeFileSync(OWNER_FILE, JSON.stringify(Array.from(kp.secretKey)));
  return kp;
}

const j = async (r: Response) => ({ status: r.status, body: (await r.json()) as any });
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

const owner = loadOwner();
const addr = owner.publicKey.toBase58();
if (process.argv.includes('--print-owner')) {
  console.log(addr);
  process.exit(0);
}
console.log('owner', addr);
const w1 = await j(await fetch(`${API}/v1/wallet/${addr}?cluster=devnet&fresh=1`));
console.log('wallet', w1.status, { sol: w1.body.sol, empty: w1.body.emptyAccounts?.length, dust: w1.body.dustAccounts?.length, reclaimableSol: w1.body.reclaimableSol });
const close = w1.body.emptyAccounts.map((a: any) => a.account);
const burnAndClose = w1.body.dustAccounts.map((a: any) => a.account);
const built = await j(await fetch(`${API}/v1/reclaim/build`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ owner: addr, cluster: 'devnet', close, burnAndClose }) }));
console.log('build', built.status, { count: built.body.count, txs: built.body.transactions?.length, reclaimSol: built.body.reclaimSol, error: built.body.error, message: built.body.message });
if (built.status !== 200) process.exit(1);
for (const b64 of built.body.transactions as string[]) {
  const tx = VersionedTransaction.deserialize(Buffer.from(b64, 'base64'));
  tx.sign([owner]);
  const sent = await j(await fetch(`${API}/v1/send?cluster=devnet`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ tx: Buffer.from(tx.serialize()).toString('base64') }) }));
  console.log('send', sent.status, sent.body);
  if (sent.status !== 200) process.exit(1);
  for (let i = 0; i < 20; i++) {
    const st = await j(await fetch(`${API}/v1/tx/${sent.body.signature}?cluster=devnet`));
    if (st.body.status === 'confirmed' || st.body.status === 'finalized' || st.body.status === 'failed') {
      console.log('status', st.body.status);
      break;
    }
    await sleep(1500);
  }
}
await sleep(2000);
const w2 = await j(await fetch(`${API}/v1/wallet/${addr}?cluster=devnet&fresh=1`));
console.log('wallet after', w2.status, { sol: w2.body.sol, empty: w2.body.emptyAccounts?.length, dust: w2.body.dustAccounts?.length, tokens: w2.body.tokens?.length });
