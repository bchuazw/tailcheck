import React from 'react';
import {Audio, interpolate, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {Bullet, Bullets, Captions, Headline, Marks} from './parts';
import {Callout, localOf, Mask, Phone, place, Seg} from './Phone';
import {Beat, C, clamp, FPS, grotesk, inter, sec, wordAt} from './theme';

type Cfg = {
  kicker: string;
  title: string;
  bullets: (b: Beat) => Bullet[];
  segs: Seg[];
  callouts: Callout[];
  masks?: Mask[];
  extra?: (b: Beat) => React.ReactNode;
  enter?: boolean;
  exit?: boolean;
  bulletsY?: number;
};

/** Big animated "Sell $100 -> get back $98.84" card for the exit beat. */
const QuoteCard: React.FC<{at: number}> = ({at}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const s = spring({frame: f - sec(at), fps, config: {damping: 16}});
  const v = interpolate(f, [sec(at) + 8, sec(at) + 30], [100, 98.84], clamp);
  if (s <= 0) return null;
  return (
    <div style={{position: 'absolute', left: 150, top: 640, display: 'flex', alignItems: 'center', gap: 26, opacity: s, transform: `translateY(${(1 - s) * 30}px)`}}>
      <div style={{padding: '18px 26px', borderRadius: 20, background: C.panel2, border: `1px solid ${C.line}`}}>
        <div style={{fontFamily: inter, fontSize: 20, color: C.mid, fontWeight: 600}}>YOU SELL</div>
        <div style={{fontFamily: grotesk, fontSize: 56, color: C.text, fontWeight: 700}}>$100</div>
      </div>
      <svg width="60" height="30"><path d="M2 15h50M40 4l12 11-12 11" stroke={C.mint} strokeWidth="4" fill="none" strokeLinecap="round" /></svg>
      <div style={{padding: '18px 26px', borderRadius: 20, background: C.mintDim, border: `1px solid rgba(61,220,151,0.4)`}}>
        <div style={{fontFamily: inter, fontSize: 20, color: C.mint, fontWeight: 600}}>YOU GET BACK</div>
        <div style={{fontFamily: grotesk, fontSize: 56, color: C.text, fontWeight: 700}}>${v.toFixed(2)}</div>
      </div>
    </div>
  );
};

/** Balance ticking up after the clean-up. */
const Balance: React.FC<{at: number}> = ({at}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const s = spring({frame: f - sec(at), fps, config: {damping: 16}});
  const v = interpolate(f, [sec(at) + 6, sec(at) + 26], [0.051, 0.054], clamp);
  if (s <= 0) return null;
  return (
    <div style={{position: 'absolute', left: 150, top: 700, display: 'flex', alignItems: 'center', gap: 20, opacity: s, transform: `scale(${0.9 + 0.1 * s})`, transformOrigin: 'left center'}}>
      <div style={{padding: '10px 18px', borderRadius: 999, background: 'rgba(245,181,68,0.16)', color: C.amber, fontFamily: inter, fontWeight: 700, fontSize: 22}}>REAL DEVNET TRANSACTION</div>
      <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 52, color: C.text}}>
        {v.toFixed(4)} <span style={{color: C.mint}}>SOL</span>
      </div>
    </div>
  );
};

/** Three numbered rule cards for the beginner beat. */
const Rules: React.FC<{beat: Beat}> = ({beat}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const t0 = wordAt(beat, 'three') + 0.3;
  const rules = [
    {at: t0, t: 'Check the exact address', d: 'Copycats copy names and logos'},
    {at: t0 + 1.2, t: 'Make sure you can sell', d: 'Some tokens can never be sold'},
    {at: t0 + 2.4, t: 'Never share your recovery phrase', d: 'No real app will ever ask for it'},
  ];
  return (
    <div style={{position: 'absolute', left: 150, top: 470, width: 800, display: 'flex', flexDirection: 'column', gap: 16}}>
      {rules.map((r, i) => {
        const s = spring({frame: f - sec(r.at), fps, config: {damping: 15, stiffness: 150}});
        return (
          <div key={i} style={{display: 'flex', gap: 22, alignItems: 'center', padding: '16px 22px', borderRadius: 18, background: C.panel2, border: `1px solid ${C.line}`, opacity: s, transform: `translateX(${(1 - s) * -60}px)`}}>
            <div style={{width: 52, height: 52, borderRadius: 26, background: C.mint, color: C.ink, fontFamily: grotesk, fontWeight: 700, fontSize: 30, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>{i + 1}</div>
            <div>
              <div style={{fontFamily: inter, fontWeight: 700, fontSize: 30, color: C.text}}>{r.t}</div>
              <div style={{fontFamily: inter, fontWeight: 500, fontSize: 21, color: C.mid}}>{r.d}</div>
            </div>
          </div>
        );
      })}
    </div>
  );
};

/** Four ways in, as tiles, for the scan beat. */
const Ways: React.FC<{beat: Beat}> = ({beat}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const ways = [
    {at: wordAt(beat, 'camera'), t: 'Camera', d: 'Point at a QR code', g: 'M4 8V5a1 1 0 011-1h3M16 4h3a1 1 0 011 1v3M20 16v3a1 1 0 01-1 1h-3M8 20H5a1 1 0 01-1-1v-3M8 9h3v3H8zM13 13h3v3h-3z'},
    {at: wordAt(beat, 'screenshot'), t: 'Screenshot', d: 'QR in your photos', g: 'M4 6h16v12H4zM8 14l3-3 3 3 2-2 2 2'},
    {at: wordAt(beat, 'Paste'), t: 'Paste', d: 'An address or link', g: 'M8 4h8v3H8zM6 6H5v14h14V6h-1'},
    {at: wordAt(beat, 'select'), t: 'Select text', d: 'In any app', g: 'M5 6h14M5 12h10M5 18h7M19 14v6'},
  ];
  return (
    <div style={{position: 'absolute', left: 150, top: 470, width: 800, display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 18}}>
      {ways.map((w, i) => {
        const s = spring({frame: f - sec(w.at), fps, config: {damping: 14, stiffness: 160}});
        return (
          <div key={i} style={{padding: '20px 22px', borderRadius: 20, background: C.panel2, border: `1px solid ${s > 0.5 ? 'rgba(61,220,151,0.35)' : C.line}`, opacity: 0.25 + 0.75 * s, transform: `scale(${0.92 + 0.08 * s})`, display: 'flex', gap: 18, alignItems: 'center'}}>
            <div style={{width: 58, height: 58, borderRadius: 16, background: C.mintDim, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
              <svg width="32" height="32" viewBox="0 0 24 24"><path d={w.g} stroke={C.mint} strokeWidth="2" fill="none" strokeLinecap="round" strokeLinejoin="round" /></svg>
            </div>
            <div>
              <div style={{fontFamily: inter, fontWeight: 700, fontSize: 29, color: C.text}}>{w.t}</div>
              <div style={{fontFamily: inter, fontWeight: 500, fontSize: 21, color: C.mid}}>{w.d}</div>
            </div>
          </div>
        );
      })}
    </div>
  );
};

export const CFG: Record<string, Cfg> = {
  'v02-verdict': {
    kicker: '02 · The verdict',
    title: 'Share a link.\n*Get a verdict.',
    enter: true,
    bullets: (b) => [
      {at: wordAt(b, 'plain'), text: 'Plain-English risk verdict'},
      {at: wordAt(b, 'CoinGecko'), text: 'CoinGecko on-chain pool + token data'},
      {at: wordAt(b, 'Every'), text: 'Every reason shows its points'},
      {at: wordAt(b, 'question'), text: 'Tap ? on any word you don’t know'},
    ],
    segs: [
      {clip: 'v01-hook', from: 9.4, to: 13.7},
      {clip: 'v01-hook', from: 14.4, to: 14.9},
      {clip: 'v02-verdict', from: 0.3, to: 2.6},
      {clip: 'v02-verdict', from: 3.0, hold: 5.2},
      {clip: 'v02-verdict', from: 3.0, to: 7.6, rate: 3.0},
      {clip: 'v02-verdict', from: 7.6, hold: 1.5},
      {clip: 'v02-verdict', from: 7.6, to: 11.6, rate: 5.0},
      {clip: 'v02-verdict', from: 12.0, hold: 2.6},
    ],
    callouts: [
      {seg: 0, c0: 10.5, c1: 13.1, box: [0.165, 0.845, 0.3, 0.94], label: 'Share → Tailcheck', zoom: 1.55, sfx: 'click'},
      {seg: 2, c0: 0.5, c1: 2.6, box: [0.03, 0.295, 0.97, 0.385], label: 'Plain-English verdict · score 32/100', zoom: 1.3},
      {seg: 3, c0: 0.0, c1: 2.3, box: [0.03, 0.203, 0.97, 0.278], label: 'A pool link → its token, all its pools', zoom: 1.35},
      {seg: 3, c0: 2.4, c1: 5.2, box: [0.03, 0.4, 0.97, 0.57], label: 'Minutes old · little money behind it', zoom: 1.3},
      {seg: 5, c0: 0.0, c1: 1.5, box: [0.8, 0.2, 0.885, 0.31], label: 'Points add up to the score', zoom: 1.55},
      {seg: 6, c0: 10.6, c1: 21.0, box: [0.0, 0.7, 1.0, 0.965], label: 'Tap ? to learn the word', zoom: 1.25},
    ],
  },
  'v03-copycat': {
    kicker: '03 · Copycats',
    title: 'Copycats,\n*caught.',
    bullets: (b) => [
      {at: wordAt(b, 'flags'), text: 'Flagged right in search'},
      {at: wordAt(b, 'calls'), text: 'Even named “Seeker”', tone: 'red'},
      {at: wordAt(b, 'not'), text: '“Not the real $SKR”', tone: 'red'},
      {at: wordAt(b, 'hides'), text: 'Trading hidden', tone: 'red'},
      {at: wordAt(b, 'takes'), text: 'One tap to the real coin'},
    ],
    segs: [
      {clip: 'v03s-copycat', from: 4.6, to: 13.6},
      {clip: 'v03s-copycat', from: 14.6, to: 19.6},
      {clip: 'v03r-real', from: 1.2, to: 9.0, rate: 1.5},
    ],
    callouts: [
      {seg: 0, c0: 6.9, c1: 10.3, box: [0.03, 0.432, 0.97, 0.512], label: 'Copycat, flagged before you open it', tone: 'red', zoom: 1.4},
      {seg: 0, c0: 10.4, c1: 13.6, box: [0.03, 0.338, 0.97, 0.512], label: 'Same name, same ticker. Only one is real', tone: 'red', zoom: 1.3, sfx: 'pop'},
      {seg: 1, c0: 15.5, c1: 18.0, box: [0.03, 0.122, 0.97, 0.268], label: 'Not the real $SKR', tone: 'red', zoom: 1.45, sfx: 'stamp'},
      {seg: 1, c0: 18.1, c1: 19.6, box: [0.6, 0.91, 0.975, 0.965], label: 'Trading hidden', tone: 'red', zoom: 1.6, sfx: 'pop'},
      {seg: 2, c0: 1.2, c1: 2.4, box: [0.58, 0.22, 0.965, 0.258], label: 'One tap to the real one', zoom: 1.6, sfx: 'click'},
      {seg: 2, c0: 4.1, c1: 6.6, box: [0.03, 0.203, 0.62, 0.229], label: 'The real $SKR · Lower risk', zoom: 1.5, sfx: 'success'},
    ],
  },
  'v04-exit': {
    kicker: '04 · Exit check',
    title: 'Can you get your\n*money out?',
    bulletsY: 840,
    bullets: (b) => [{at: wordAt(b, 'red'), text: 'No way to sell? Red flag.', tone: 'red'}],
    extra: (b) => <QuoteCard at={wordAt(b, 'hundred')} />,
    segs: [
      {clip: 'v04-exit', from: 0.5, to: 4.8, rate: 1.2},
      {clip: 'v04-exit', from: 4.8, hold: 4.2},
      {clip: 'v03s-copycat', from: 17.0, hold: 3.6},
    ],
    callouts: [
      {seg: 1, c0: 0.0, c1: 4.2, box: [0.03, 0.505, 0.95, 0.55], label: 'Live sell quote from Jupiter', zoom: 1.5},
      {seg: 2, c0: 0.2, c1: 3.6, box: [0.03, 0.563, 0.97, 0.627], label: 'No way to sell → red flag', tone: 'red', zoom: 1.45},
    ],
  },
  'v05-scan': {
    kicker: '05 · Check from anywhere',
    title: 'Scan it. Paste it.\n*Share it.',
    bullets: () => [],
    extra: (b) => <Ways beat={b} />,
    segs: [
      {clip: 'v05-scan', from: 5.6, to: 7.2, rate: 0.8},
      {clip: 'v05-scan', from: 10.6, to: 17.9, rate: 1.25},
      {clip: 'v05-scan', from: 17.9, hold: 1.8},
    ],
    callouts: [
      {seg: 0, c0: 5.7, c1: 7.2, box: [0.2, 0.625, 0.8, 0.675], label: 'Camera or screenshot', zoom: 1.35},
      {seg: 1, c0: 11.8, c1: 14.0, box: [0.0, 0.615, 0.345, 0.775], label: 'A QR in your photos', zoom: 1.45, sfx: 'scan'},
      {seg: 2, c0: 0.0, c1: 1.8, box: [0.03, 0.2, 0.97, 0.29], label: 'One tap → verdict', zoom: 1.3},
    ],
  },
  'v06-radar': {
    kicker: '06 · Radar',
    title: "What's moving,\n*already checked.",
    bullets: (b) => [
      {at: wordAt(b, 'moving'), text: 'Trending and just-launched tokens'},
      {at: wordAt(b, 'risk'), text: 'Every one risk-checked'},
      {at: wordAt(b, 'hidden'), text: 'High-risk hidden by default'},
      {at: wordAt(b, 'Seeker'), text: 'Seeker tab: the real $SKR vs every fake'},
    ],
    segs: [
      {clip: 'v06n-radar', from: 0.4, to: 3.0, rate: 0.9},
      {clip: 'v06n-radar', from: 3.0, to: 7.4, rate: 2.2},
      {clip: 'v06n-radar', from: 7.4, hold: 2.4},
      {clip: 'v06n-radar', from: 8.3, to: 9.3},
      {clip: 'v06n-radar', from: 10.0, hold: 4.9},
    ],
    callouts: [
      {seg: 0, c0: 1.0, c1: 3.0, box: [0.03, 0.178, 0.97, 0.227], label: 'Trending · Just launched · Seeker', zoom: 1.3},
      {seg: 2, c0: 0.5, c1: 2.4, box: [0.03, 0.245, 0.97, 0.405], label: 'High risk hidden by default', zoom: 1.3},
      {seg: 3, c0: 8.35, c1: 9.3, box: [0.64, 0.185, 0.975, 0.222], label: 'Seeker tab', zoom: 1.55, sfx: 'click'},
      {seg: 4, c0: 0.3, c1: 2.0, box: [0.03, 0.435, 0.97, 0.548], label: 'The real $SKR · listed on CoinGecko', zoom: 1.35, sfx: 'success'},
      {seg: 4, c0: 2.1, c1: 4.9, box: [0.03, 0.6, 0.97, 0.852], label: 'Every fake $SKR, flagged', tone: 'red', zoom: 1.3},
    ],
  },
  'v07-watch': {
    kicker: '07 · Watchlist',
    title: 'It keeps watching\n*after you buy.',
    bullets: (b) => [
      {at: wordAt(b, 'every'), text: 'Re-checked every 15 minutes'},
      {at: wordAt(b, 'push'), text: 'Push alerts: price, liquidity, minting'},
      {at: wordAt(b, 'widget'), text: 'Home-screen widget'},
      {at: wordAt(b, 'quick'), text: 'Quick Settings scanner'},
    ],
    segs: [
      {clip: 'v07-watch', from: 0.5, to: 5.0},
      {clip: 'v07-watch', from: 6.0, to: 9.0, rate: 1.5},
      {clip: 'v07-watch', from: 9.0, hold: 3.9},
      {clip: 'v07-watch', from: 12.4, to: 15.4, rate: 2.0},
      {clip: 'v07-watch', from: 16.2, to: 18.0, rate: 1.5},
      {clip: 'v07-watch', from: 20.3, to: 22.8, rate: 1.5},
    ],
    callouts: [
      {seg: 0, c0: 1.0, c1: 4.6, box: [0.03, 0.145, 0.97, 0.385], label: 'Re-checked every 15 min', zoom: 1.25},
      {seg: 2, c0: 0.3, c1: 3.9, box: [0.15, 0.3, 0.86, 0.57], label: 'Price · liquidity · new red flags', zoom: 1.3},
      {seg: 3, c0: 12.5, c1: 15.4, box: [0.02, 0.055, 0.98, 0.14], label: 'A real push alert', zoom: 1.3, below: true, sfx: 'scan'},
      {seg: 4, c0: 16.2, c1: 18.0, box: [0.04, 0.06, 0.96, 0.19], label: 'Home-screen widget', zoom: 1.3, below: true},
      {seg: 5, c0: 20.5, c1: 23.8, box: [0.04, 0.215, 0.48, 0.315], label: 'Quick Settings button', zoom: 1.4},
    ],
  },
  'v08-beginner': {
    kicker: '08 · New to crypto?',
    title: 'Start with\n*3 simple rules.',
    bullets: () => [],
    extra: (b) => <Rules beat={b} />,
    segs: [
      {clip: 'v08-beginner', from: 17.5, to: 26.0, rate: 1.52},
      {clip: 'v08-beginner', from: 11.0, hold: 4.0},
    ],
    callouts: [
      {seg: 0, c0: 19.3, c1: 22.5, box: [0.5, 0.122, 0.985, 0.18], label: 'Crypto safety basics', zoom: 1.45},
      {seg: 0, c0: 23.0, c1: 26.0, box: [0.03, 0.19, 0.97, 0.53], label: '2-minute guide', zoom: 1.2},
      {seg: 1, c0: 0.1, c1: 1.3, box: [0.03, 0.225, 0.97, 0.275], label: 'Rule 1', zoom: 1.45},
      {seg: 1, c0: 1.3, c1: 2.5, box: [0.03, 0.28, 0.97, 0.32], label: 'Rule 2', zoom: 1.45},
      {seg: 1, c0: 2.5, c1: 4.0, box: [0.03, 0.325, 0.97, 0.375], label: 'Rule 3', zoom: 1.45},
    ],
  },
  'v09-wallet': {
    kicker: '09 · Wallet',
    title: 'Clean up your wallet\n*in one approval.',
    exit: true,
    bullets: (b) => [
      {at: wordAt(b, 'Mobile'), text: 'Mobile Wallet Adapter · Sign In With Solana'},
      {at: wordAt(b, 'flags'), text: 'Finds risky tokens, old approvals, empty accounts'},
      {at: wordAt(b, 'returns'), text: 'One approval → your SOL back'},
      {at: wordAt(b, 'Solscan'), text: 'Verified on Solscan'},
    ],
    extra: (b) => <Balance at={wordAt(b, 'real')} />,
    segs: [
      {clip: 'b09a-connect', from: 3.4, to: 5.5},
      {clip: 'b09a-connect', from: 5.5, hold: 1.4},
      {clip: 'b09a-connect', from: 5.5, to: 10.4, rate: 1.4},
      {clip: 'b09e-solscan', from: 3.5, to: 10.5, rate: 1.75},
      {clip: 'b09e-solscan', from: 20.0, to: 24.0, rate: 2.5},
      {clip: 'b09e-solscan', from: 33.5, to: 35.5, rate: 1.2},
      {clip: 'b09f-solscan', from: 7.5, to: 9.0, rate: 1.5},
      {clip: 'b09f-solscan', from: 9.0, hold: 1.6},
      {clip: 'b09f-solscan', from: 9.0, to: 13.0, rate: 3.0},
    ],
    callouts: [
      {seg: 0, c0: 3.5, c1: 4.45, box: [0.03, 0.235, 0.97, 0.3], label: 'Read-only: nothing moves without your OK', zoom: 1.35},
      {seg: 1, c0: 0.0, c1: 1.4, box: [0.07, 0.05, 0.87, 0.53], label: 'Mobile Wallet Adapter', zoom: 1.1},
      {seg: 2, c0: 7.0, c1: 10.4, box: [0.02, 0.36, 0.98, 0.5], label: 'Free signature, no transaction', zoom: 1.3},
      {seg: 3, c0: 3.6, c1: 5.3, box: [0.03, 0.45, 0.97, 0.56], label: 'SOL locked in empty accounts', zoom: 1.3},
      {seg: 3, c0: 6.5, c1: 10.5, box: [0.11, 0.38, 0.9, 0.645], label: 'Tick what to close', zoom: 1.25},
      {seg: 4, c0: 20.0, c1: 24.0, box: [0.02, 0.255, 0.24, 0.3], label: 'Approve in your wallet', zoom: 1.4},
      {seg: 5, c0: 33.6, c1: 35.5, box: [0.11, 0.385, 0.89, 0.645], label: 'Done: 0.0030 SOL back', zoom: 1.3, sfx: 'success'},
      {seg: 7, c0: 0.0, c1: 1.6, box: [0.03, 0.6, 0.97, 0.642], label: 'Confirmed on Solscan (devnet)', zoom: 1.4},
    ],
    masks: [
      {seg: 2, c0: 5.8, c1: 10.4, box: [0, 0.045, 1, 0.115], text: 'Solana Mobile test wallet · devnet'},
      {seg: 2, c0: 5.8, c1: 10.4, box: [0, 0.652, 1, 1], text: ''},
      {seg: 4, c0: 19.8, c1: 24.0, box: [0, 0.045, 1, 0.115], text: 'Solana Mobile test wallet · devnet'},
      {seg: 4, c0: 19.8, c1: 24.0, box: [0, 0.335, 1, 1], text: ''},
    ],
  },
};

export const PhoneBeat: React.FC<{beat: Beat}> = ({beat}) => {
  const cfg = CFG[beat.id];
  const placed = place(cfg.segs);
  const exitAt = sec(beat.dur) - 12;
  return (
    <>
      <Headline kicker={cfg.kicker} text={cfg.title} exitAt={exitAt} />
      <Bullets items={cfg.bullets(beat)} y={cfg.bulletsY ?? 470} exitAt={exitAt} />
      {cfg.extra && <ExitFade at={exitAt}>{cfg.extra(beat)}</ExitFade>}
      <Marks icon={staticFile('icon.png')} />
      <SeekerChip />
      <Phone segs={cfg.segs} callouts={cfg.callouts} masks={cfg.masks} dur={beat.dur} enter={cfg.enter} exit={cfg.exit} />
      <Captions beat={beat} layout="left" />
      <Sequence durationInFrames={20}><Audio src={staticFile('sfx/whoosh.wav')} volume={0.16} /></Sequence>
      {cfg.callouts.map((c, i) => {
        const fx = c.sfx ?? (c.tone === 'red' ? 'alert' : 'pop');
        return (
          <Sequence key={i} from={sec(localOf(placed, c.seg, c.c0)) + 4} durationInFrames={40}>
            <Audio src={staticFile(`sfx/${fx}.wav`)} volume={fx === 'pop' ? 0.25 : 0.32} />
          </Sequence>
        );
      })}
    </>
  );
};

/** Small chip under the phone: what it runs on. */
const SeekerChip: React.FC = () => {
  const f = useCurrentFrame();
  return (
    <div style={{position: 'absolute', left: 1370, top: 1012, transform: 'translateX(-50%)', padding: '7px 16px', borderRadius: 999, background: 'rgba(16,23,34,0.8)', border: `1px solid ${C.line}`, fontFamily: inter, fontWeight: 600, fontSize: 18, color: C.mid, whiteSpace: 'nowrap', opacity: interpolate(f, [6, 16], [0, 1], clamp)}}>
      Native Android · built for <span style={{color: C.text}}>Solana Seeker</span>
    </div>
  );
};

const ExitFade: React.FC<{at: number; children: React.ReactNode}> = ({at, children}) => {
  const f = useCurrentFrame();
  const o = interpolate(f, [at, at + 10], [1, 0], clamp);
  return <div style={{position: 'absolute', inset: 0, opacity: o}}>{children}</div>;
};

export {FPS};
