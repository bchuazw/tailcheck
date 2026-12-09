// Devnet demo: give an owner wallet some empty token accounts and some tiny "dust" balances so the
// Tailcheck "Clean up wallet" flow (GET /v1/wallet?cluster=devnet -> POST /v1/reclaim/build) has
// something to reclaim. A throwaway payer keypair (gitignored) pays for everything, so the rent
// that the owner later reclaims is "free" demo SOL.
//
// Usage:
//   npx tsx scripts/devnet-demo-wallet.ts <OWNER_ADDRESS> [--empty 3] [--dust 3] [--t22 1] [--fund 0.01]
//   (npm run devnet-demo -- <OWNER_ADDRESS>)
//   --fund N also sends N devnet SOL to the owner so it can pay the cleanup transaction fees.
//
// If the devnet faucet rate-limits the airdrop, fund the printed payer address at
// https://faucet.solana.com (devnet) and run the script again.

import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Connection, Keypair, LAMPORTS_PER_SOL, PublicKey, sendAndConfirmTransaction, SystemProgram, Transaction } from '@solana/web3.js';
import { createMint, getOrCreateAssociatedTokenAccount, mintTo, TOKEN_2022_PROGRAM_ID, TOKEN_PROGRAM_ID } from '@solana/spl-token';

const RPC = process.env.SOLANA_RPC_DEVNET || 'https://api.devnet.solana.com';
const KEY_DIR = join(dirname(fileURLToPath(import.meta.url)), '.keys');
const PAYER_FILE = join(KEY_DIR, 'devnet-payer-keypair.json');

function arg(name: string, def: number): number {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 ? Math.max(0, Number(process.argv[i + 1]) || 0) : def;
}

function loadPayer(): Keypair {
  if (existsSync(PAYER_FILE)) return Keypair.fromSecretKey(Uint8Array.from(JSON.parse(readFileSync(PAYER_FILE, 'utf8'))));
  mkdirSync(KEY_DIR, { recursive: true });
  const kp = Keypair.generate();
  writeFileSync(PAYER_FILE, JSON.stringify(Array.from(kp.secretKey)));
  console.log(`Created throwaway devnet payer ${kp.publicKey.toBase58()} (saved to scripts/.keys/, gitignored)`);
  return kp;
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

async function ensureFunds(conn: Connection, payer: Keypair, minSol: number) {
  let bal = await conn.getBalance(payer.publicKey);
  if (bal >= minSol * LAMPORTS_PER_SOL) return;
  for (let attempt = 1; attempt <= 4; attempt++) {
    try {
      console.log(`Requesting devnet airdrop (attempt ${attempt})...`);
      const sig = await conn.requestAirdrop(payer.publicKey, 1 * LAMPORTS_PER_SOL);
      const bh = await conn.getLatestBlockhash();
      await conn.confirmTransaction({ signature: sig, ...bh }, 'confirmed');
      bal = await conn.getBalance(payer.publicKey);
      if (bal >= minSol * LAMPORTS_PER_SOL) return;
    } catch (e) {
      console.log(`  airdrop failed: ${(e as Error).message.split('\n')[0]}`);
      await sleep(2000 * attempt);
    }
  }
  throw new Error(`Payer ${payer.publicKey.toBase58()} has ${bal / LAMPORTS_PER_SOL} SOL. Fund it at https://faucet.solana.com (devnet) and re-run.`);
}

async function main() {
  const ownerArg = process.argv[2];
  if (!ownerArg || ownerArg.startsWith('--')) {
    console.error('Usage: npx tsx scripts/devnet-demo-wallet.ts <OWNER_ADDRESS> [--empty 3] [--dust 3] [--t22 1]');
    process.exit(1);
  }
  const owner = new PublicKey(ownerArg);
  const nEmpty = arg('empty', 3);
  const nDust = arg('dust', 3);
  const nT22 = arg('t22', 1);
  const fundSol = arg('fund', 0);

  const conn = new Connection(RPC, 'confirmed');
  const payer = loadPayer();
  console.log(`Payer ${payer.publicKey.toBase58()}  ->  owner ${owner.toBase58()}  (${RPC})`);
  await ensureFunds(conn, payer, 0.05 + fundSol + 0.005 * (nEmpty + nDust + nT22));
  if (fundSol > 0) {
    const tx = new Transaction().add(SystemProgram.transfer({ fromPubkey: payer.publicKey, toPubkey: owner, lamports: Math.round(fundSol * LAMPORTS_PER_SOL) }));
    await sendAndConfirmTransaction(conn, tx, [payer], { commitment: 'confirmed' });
    console.log(`  sent ${fundSol} devnet SOL to the owner for fees`);
  }

  const created: { kind: string; mint: string; account: string; program: string; uiAmount: number }[] = [];

  const make = async (kind: 'empty' | 'dust', program: PublicKey, i: number) => {
    const decimals = 6;
    const mint = await createMint(conn, payer, payer.publicKey, null, decimals, Keypair.generate(), { commitment: 'confirmed' }, program);
    const ata = await getOrCreateAssociatedTokenAccount(conn, payer, mint, owner, false, 'confirmed', { commitment: 'confirmed' }, program);
    let ui = 0;
    if (kind === 'dust') {
      const raw = BigInt(1000 + Math.floor(Math.random() * 9000) * (i + 1)); // 0.001-0.03 tokens
      await mintTo(conn, payer, mint, ata.address, payer, raw, [], { commitment: 'confirmed' }, program);
      ui = Number(raw) / 10 ** decimals;
    }
    const prog = program.equals(TOKEN_PROGRAM_ID) ? 'token' : 'token2022';
    created.push({ kind, mint: mint.toBase58(), account: ata.address.toBase58(), program: prog, uiAmount: ui });
    console.log(`  ${kind.padEnd(5)} ${prog.padEnd(9)} account ${ata.address.toBase58()}  mint ${mint.toBase58()}${ui ? `  balance ${ui}` : ''}`);
  };

  for (let i = 0; i < nEmpty; i++) await make('empty', TOKEN_PROGRAM_ID, i);
  for (let i = 0; i < nDust; i++) await make('dust', TOKEN_PROGRAM_ID, i);
  for (let i = 0; i < nT22; i++) await make('empty', TOKEN_2022_PROGRAM_ID, i);

  const left = await conn.getBalance(payer.publicKey);
  console.log(`\nDone: ${created.length} token accounts for ${owner.toBase58()}. Payer has ${(left / LAMPORTS_PER_SOL).toFixed(4)} devnet SOL left.`);
  console.log(`Check it:  GET /v1/wallet/${owner.toBase58()}?cluster=devnet&fresh=1`);
}

main().catch((e) => {
  console.error(e instanceof Error ? e.message : e);
  process.exit(1);
});
