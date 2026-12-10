import React from 'react';
import {AbsoluteFill, Audio, Img, interpolate, random, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {Captions} from './parts';
import {Beat, C, clamp, DATA, ease, FPS, grotesk, inter, sec, wordAt} from './theme';

const TICKERS = ['ZAPP', 'MOONX', 'FROGG', 'KITTY', 'GLRP', 'WAGMI2', 'PUMPR', 'NEKO', 'BLOB', 'DEGEN9', 'TURBO7', 'SNEK', 'RIZZ', 'HYPE', 'MEOWZ', 'YOLO', 'BRRR', 'COPE', 'GIGA', 'BAGZ', 'LAMBO', 'SHIBX', 'PEPO', 'DOGO', 'WOOF', 'BONKK', 'NGMI', 'CHAD', 'GEMZ', 'APEZ', 'RUGME', 'SOLZ', 'MOOO', 'BEANS', 'POOF', 'FOMO', 'TOAD', 'ZOOM', 'QUAK', 'BOOP'];
const HUES = [150, 200, 30, 280, 330, 50, 180, 0, 260, 100];

/** Hook: thousands of tokens -> most crash -> copycats -> Tailcheck. */
export const Hook: React.FC<{beat: Beat}> = ({beat}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const tMost = sec(wordAt(beat, 'Most'));
  const tSome = sec(wordAt(beat, 'some'));
  const tStamp = sec(wordAt(beat, 'famous'));
  const tLogo = sec(DATA.drop - beat.start); // the logo lands on the music drop
  const tTag = sec(wordAt(beat, 'safety'));

  const phaseA = interpolate(f, [tMost - 6, tMost + 4], [1, 0], clamp);
  const phaseB = interpolate(f, [tMost - 4, tMost + 6, tSome - 6, tSome + 4], [0, 1, 1, 0], clamp);
  const phaseC = interpolate(f, [tSome - 4, tSome + 6, tLogo - 6, tLogo + 2], [0, 1, 1, 0], clamp);
  const logoS = spring({frame: f - tLogo, fps, config: {damping: 11, stiffness: 120}});
  const flash = interpolate(f, [tLogo - 2, tLogo, tLogo + 8], [0, 0.55, 0], clamp);

  // token chips
  const chips = TICKERS.map((tk, i) => {
    const appear = 3 + i * 2.4;
    const s = spring({frame: f - appear, fps, config: {damping: 12, stiffness: 180}});
    let x = random(`x${i}`) * 1760 + 80;
    let y = random(`y${i}`) * 900 + 90;
    if (y > 330 && y < 700 && x > 300 && x < 1620) y = y < 515 ? y - 240 : y + 240; // keep the headline clear
    const fall = Math.max(0, f - tMost) / FPS;
    const dy = -((f / FPS) * 14) + 900 * fall * fall * (0.6 + random(`g${i}`));
    const rot = fall * (random(`r${i}`) - 0.5) * 240;
    const grey = interpolate(f, [tMost - 2, tMost + 8], [0, 1], clamp);
    const hue = HUES[i % HUES.length];
    return (
      <div key={tk} style={{position: 'absolute', left: x, top: y + dy, transform: `translate(-50%,-50%) scale(${s * (0.75 + 0.4 * random(`s${i}`))}) rotate(${rot}deg)`, filter: `grayscale(${grey}) brightness(${1 - 0.45 * grey})`, opacity: s * (1 - interpolate(f, [tSome - 10, tSome], [0, 1], clamp)), display: 'flex', alignItems: 'center', gap: 12, padding: '10px 18px 10px 10px', borderRadius: 999, background: C.panel2, border: `1px solid ${C.line}`}}>
        <div style={{width: 44, height: 44, borderRadius: 22, background: `linear-gradient(135deg, hsl(${hue} 80% 62%), hsl(${hue + 40} 70% 42%))`, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: grotesk, fontWeight: 700, fontSize: 22, color: '#081016'}}>{tk[0]}</div>
        <div style={{fontFamily: inter, fontWeight: 700, fontSize: 24, color: C.text}}>${tk}</div>
      </div>
    );
  });

  // crash chart
  const pts: [number, number][] = [];
  for (let i = 0; i <= 40; i++) {
    const x = 100 + (i / 40) * 1720;
    const base = i < 9 ? 300 - i * 18 : 140 + Math.pow((i - 9) / 31, 0.55) * 760;
    pts.push([x, base + (random(`c${i}`) - 0.5) * 50]);
  }
  const d = pts.map((p, i) => `${i ? 'L' : 'M'}${p[0].toFixed(0)},${p[1].toFixed(0)}`).join(' ');
  const draw = interpolate(f, [tMost, tMost + 24], [0, 1], {...clamp, easing: ease});

  // copycat cards
  const cardIn = spring({frame: f - tSome, fps, config: {damping: 14}});
  const stamp = spring({frame: f - tStamp, fps, config: {damping: 9, stiffness: 200}});
  const shake = f >= tStamp && f < tStamp + 8 ? Math.sin(f * 3) * (tStamp + 8 - f) * 1.6 : 0;
  const Card: React.FC<{side: -1 | 1}> = ({side}) => (
    <div style={{position: 'absolute', left: 960 + side * 250, top: 600, transform: `translate(-50%,-50%) translateX(${(1 - cardIn) * side * 700}px) rotate(${side * 3 * (1 - cardIn)}deg)`, width: 430, padding: '28px 30px', borderRadius: 28, background: C.panel2, border: `1px solid ${C.line}`, boxShadow: '0 30px 80px rgba(0,0,0,0.5)'}}>
      <div style={{display: 'flex', alignItems: 'center', gap: 20}}>
        <div style={{width: 84, height: 84, borderRadius: 42, background: side === -1 ? '#f4f4f4' : '#5b6b80', border: side === -1 ? 'none' : '2px solid #8494a8', display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: grotesk, fontWeight: 700, fontSize: 46, color: side === -1 ? '#0b0f14' : '#e8edf3'}}>S</div>
        <div>
          <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 46, color: C.text}}>$SKR</div>
          <div style={{fontFamily: inter, fontWeight: 500, fontSize: 24, color: C.mid}}>Seeker</div>
        </div>
      </div>
      {side === -1 && (
        <div style={{marginTop: 20, display: 'inline-block', padding: '8px 16px', borderRadius: 999, background: C.mintDim, color: C.mint, fontFamily: inter, fontWeight: 700, fontSize: 22, opacity: stamp}}>✓ Listed on CoinGecko</div>
      )}
      {side === 1 && (
        <div style={{marginTop: 20, display: 'inline-block', padding: '8px 16px', borderRadius: 999, background: C.redDim, color: C.red, fontFamily: inter, fontWeight: 700, fontSize: 22, opacity: stamp}}>Same name, different token</div>
      )}
      {side === 1 && stamp > 0.01 && (
        <div style={{position: 'absolute', right: -70, top: -84, transform: `rotate(-12deg) scale(${2.4 - 1.4 * stamp})`, opacity: Math.min(1, stamp * 2), padding: '10px 22px', border: `6px solid ${C.red}`, borderRadius: 14, color: C.red, fontFamily: grotesk, fontWeight: 700, fontSize: 48, letterSpacing: 3, background: 'rgba(7,11,16,0.85)'}}>COPYCAT</div>
      )}
    </div>
  );

  const Big: React.FC<{children: React.ReactNode; o: number; y?: number}> = ({children, o, y = 400}) => (
    <div style={{position: 'absolute', left: 0, right: 0, top: y, textAlign: 'center', opacity: o, transform: `translateY(${(1 - o) * 30}px)`, fontFamily: grotesk, fontWeight: 700, fontSize: 104, lineHeight: 1.04, letterSpacing: -2.5, color: C.text, textShadow: '0 10px 60px rgba(7,11,16,0.9)'}}>{children}</div>
  );

  return (
    <AbsoluteFill style={{transform: `translateX(${shake}px)`}}>
      {chips}
      <svg width={1920} height={1080} style={{position: 'absolute', opacity: phaseB}}>
        <defs>
          <linearGradient id="ar" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stopColor="rgba(255,92,108,0.35)" /><stop offset="1" stopColor="rgba(255,92,108,0)" /></linearGradient>
          <clipPath id="cp"><rect x={0} y={0} width={100 + 1720 * draw} height={1080} /></clipPath>
        </defs>
        <g clipPath="url(#cp)">
          <path d={`${d} L1820,1080 L100,1080 Z`} fill="url(#ar)" />
          <path d={d} stroke={C.red} strokeWidth={7} fill="none" strokeLinejoin="round" style={{filter: 'drop-shadow(0 0 14px rgba(255,92,108,0.8))'}} />
        </g>
      </svg>
      <Big o={phaseA}>Thousands of new tokens.<br /><span style={{color: C.mint}}>Every single day.</span></Big>
      <Big o={phaseB} y={330}>Most lose<br /><span style={{color: C.red}}>almost everything.</span></Big>
      {phaseC > 0 && (
        <AbsoluteFill style={{opacity: phaseC}}>
          <Big o={1} y={170}>Some copy <span style={{color: C.red}}>famous coins.</span></Big>
          <Card side={-1} />
          <Card side={1} />
        </AbsoluteFill>
      )}
      {f >= tLogo - 1 && (
        <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center'}}>
          {[0, 1, 2].map((r) => {
            const rr = interpolate(f, [tLogo + r * 6, tLogo + r * 6 + 40], [0, 1], clamp);
            return <div key={r} style={{position: 'absolute', left: 960, top: 430, width: 240 + 900 * rr, height: 240 + 900 * rr, transform: 'translate(-50%,-50%)', borderRadius: '50%', border: `3px solid ${C.mint}`, opacity: (1 - rr) * 0.6}} />;
          })}
          <Img src={staticFile('icon.png')} style={{position: 'absolute', left: 960, top: 430, width: 230, height: 230, borderRadius: 54, transform: `translate(-50%,-50%) scale(${logoS}) rotate(${(1 - logoS) * -25}deg)`, boxShadow: '0 30px 90px rgba(61,220,151,0.35)'}} />
          <div style={{position: 'absolute', top: 590, left: 0, right: 0, textAlign: 'center', fontFamily: grotesk, fontWeight: 700, fontSize: 120, color: C.text, letterSpacing: -3}}>
            {'Tailcheck'.split('').map((ch, i) => {
              const s = spring({frame: f - tLogo - 4 - i * 1.6, fps, config: {damping: 14, stiffness: 160}});
              return <span key={i} style={{display: 'inline-block', opacity: s, transform: `translateY(${(1 - s) * 60}px)`}}>{ch}</span>;
            })}
          </div>
          <div style={{position: 'absolute', top: 760, left: 0, right: 0, textAlign: 'center', fontFamily: inter, fontWeight: 600, fontSize: 44, color: C.mid, opacity: interpolate(f, [tTag - 4, tTag + 8], [0, 1], clamp)}}>
            The safety check in your phone’s <span style={{color: C.mint}}>share sheet</span>
          </div>
        </AbsoluteFill>
      )}
      <AbsoluteFill style={{background: '#fff', opacity: flash}} />
      <Captions beat={beat} layout="center" />
      <Sequence from={tStamp} durationInFrames={20}><Audio src={staticFile('sfx/stamp.wav')} volume={0.7} /></Sequence>
      <Sequence from={tLogo} durationInFrames={50}><Audio src={staticFile('sfx/boom.wav')} volume={0.6} /></Sequence>
      <Sequence from={tMost} durationInFrames={20}><Audio src={staticFile('sfx/whoosh.wav')} volume={0.22} /></Sequence>
      <Sequence from={tSome} durationInFrames={20}><Audio src={staticFile('sfx/whoosh.wav')} volume={0.22} /></Sequence>
    </AbsoluteFill>
  );
};

/** Under the hood: architecture diagram, test counter, newcomer walkthrough. */
export const Tech: React.FC<{beat: Beat}> = ({beat}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const at = (w: string, n = 0) => sec(wordAt(beat, w, n));
  const tApp = at('native'), tMwa = at('Seeker'), tProxy = at('proxy'), tCg = at('CoinGecko'), tKey = at('key'), t97 = at('hundred') - 12, tEvery = at('hundred') + 24;
  const exitAt = sec(beat.dur) - 12;
  const out = interpolate(f, [exitAt, exitAt + 10], [1, 0], clamp);

  const Node: React.FC<{x: number; y: number; t: number; title: string; lines: string[]; accent?: string; w?: number}> = ({x, y, t, title, lines, accent = C.mint, w = 420}) => {
    const s = spring({frame: f - t, fps, config: {damping: 15, stiffness: 140}});
    // glow peaks as the narrator names the node, then settles
    const g = interpolate(f, [t, t + 8, t + 40], [0, 1, 0.3], clamp);
    const ghost = interpolate(f, [0, 12], [0, 1], clamp) * (1 - s);
    return (
      <>
      {ghost > 0.01 && <div style={{position: 'absolute', left: x, top: y, width: w, height: 150, borderRadius: 26, border: `1.5px dashed rgba(255,255,255,0.14)`, opacity: ghost}} />}
      <div style={{position: 'absolute', left: x, top: y, width: w, padding: '26px 28px', borderRadius: 26, background: C.panel2, border: `1.5px solid ${s > 0.5 ? accent + '66' : C.line}`, boxShadow: `0 20px 60px rgba(0,0,0,0.45), 0 0 ${30 + 70 * g}px ${accent}${Math.round(26 + 60 * g).toString(16).padStart(2, '0')}`, opacity: s, transform: `translateY(${(1 - s) * 40}px) scale(${0.9 + 0.1 * s + 0.03 * g})`}}>
        <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 36, color: C.text, marginBottom: 10}}>{title}</div>
        {lines.map((l, i) => (
          <div key={i} style={{fontFamily: inter, fontWeight: 500, fontSize: 23, color: C.mid, lineHeight: 1.45}}>{l}</div>
        ))}
      </div>
      </>
    );
  };
  const Link: React.FC<{x1: number; x2: number; y: number; t: number; label?: string}> = ({x1, x2, y, t, label}) => {
    const p = interpolate(f, [t, t + 14], [0, 1], {...clamp, easing: ease});
    const dots = [0, 1, 2].map((k) => ((f / FPS) * 0.9 + k / 3) % 1);
    return (
      <>
        <div style={{position: 'absolute', left: x1, top: y, width: (x2 - x1) * p, height: 3, background: `linear-gradient(90deg, ${C.mint}, rgba(61,220,151,0.3))`}} />
        {p >= 1 && dots.map((d, k) => <div key={k} style={{position: 'absolute', left: x1 + (x2 - x1) * d - 6, top: y - 5, width: 13, height: 13, borderRadius: 7, background: C.mint, boxShadow: `0 0 14px ${C.mint}`}} />)}
        {label && <div style={{position: 'absolute', left: x1, width: x2 - x1, top: y - 42, textAlign: 'center', fontFamily: inter, fontWeight: 600, fontSize: 19, color: C.mint, opacity: p}}>{label}</div>}
      </>
    );
  };
  const keyS = spring({frame: f - tKey, fps, config: {damping: 14}});
  const n = Math.round(interpolate(f, [t97, t97 + 30], [0, 103], clamp));
  const evS = spring({frame: f - tEvery, fps, config: {damping: 15}});
  const kS = spring({frame: f - 2, fps, config: {damping: 200}});

  return (
    <AbsoluteFill style={{opacity: out}}>
      <div style={{position: 'absolute', left: 120, top: 130, fontFamily: inter, fontWeight: 700, fontSize: 22, letterSpacing: 4, color: C.mint, display: 'flex', alignItems: 'center', gap: 14, opacity: kS}}>
        <div style={{width: 36, height: 3, background: C.mint}} />10 · UNDER THE HOOD
      </div>
      <Node x={120} y={250} w={500} t={tApp} title="Tailcheck app" lines={['Native Kotlin + Jetpack Compose', 'Seeker Connect · Mobile Wallet Adapter']} />
      <Link x1={620} x2={710} y={345} t={tProxy} />
      <Node x={710} y={250} w={500} t={tProxy} title="Small proxy" lines={['Verdict engine · cache · rate limit', 'Cloudflare Worker']} />
      <Link x1={1210} x2={1300} y={345} t={tCg} />
      <Node x={1300} y={250} w={500} t={tCg} title="CoinGecko API" lines={['tokens/{addr}/info · holders_chart', 'pools/{addr}/ohlcv · trending · new', '/search + /coins/{id}: copycats']} />
      <Node x={120} y={500} t={tMwa} w={500} title="Solana" lines={['Sign In With Solana', 'sign & send in your wallet']} accent="#9B8CFF" />
      <Node x={710} y={500} t={tProxy + 10} w={500} title="Jupiter" lines={['Live sell quote for the exit check']} accent="#F5B544" />
      {/* the key lives on the server */}
      <div style={{position: 'absolute', left: 760, top: 205, padding: '8px 16px', borderRadius: 999, background: C.mint, color: C.ink, fontFamily: inter, fontWeight: 700, fontSize: 20, opacity: keyS, transform: `translateY(${(1 - keyS) * -40}px)`, display: 'flex', alignItems: 'center', gap: 8}}>
        <svg width="20" height="20" viewBox="0 0 24 24"><circle cx="8" cy="12" r="4" stroke={C.ink} strokeWidth="2.5" fill="none" /><path d="M12 12h9M18 12v3M21 12v2" stroke={C.ink} strokeWidth="2.5" strokeLinecap="round" /></svg>
        API key stays here, never in the app
      </div>
      {/* tests */}
      {f >= t97 && (
        <div style={{position: 'absolute', left: 1300, top: 500, width: 500, padding: '24px 28px', borderRadius: 26, background: C.panel2, border: `1.5px solid rgba(61,220,151,0.4)`}}>
          <div style={{display: 'flex', alignItems: 'baseline', gap: 14}}>
            <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 78, color: C.mint, lineHeight: 1}}>{n}</div>
            <div style={{fontFamily: inter, fontWeight: 600, fontSize: 26, color: C.text}}>tests passing</div>
          </div>
          <div style={{display: 'flex', flexWrap: 'wrap', gap: 5, marginTop: 14}}>
            {Array.from({length: 103}).map((_, i) => (
              <div key={i} style={{width: 15, height: 15, borderRadius: 4, background: i < n ? C.mint : 'rgba(255,255,255,0.08)'}} />
            ))}
          </div>
        </div>
      )}
      {evS > 0.01 && (
        <div style={{position: 'absolute', left: 120, top: 790, width: 1680, display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 26, opacity: evS, transform: `translateY(${(1 - evS) * 30}px)`}}>
          {['Your phone', 'Tailcheck proxy', 'CoinGecko + Jupiter', 'Verdict in seconds'].map((t, i) => (
            <React.Fragment key={i}>
              {i > 0 && <svg width="46" height="24"><path d="M2 12h36M28 3l10 9-10 9" stroke={C.mint} strokeWidth="3.5" fill="none" strokeLinecap="round" /></svg>}
              <div style={{padding: '16px 26px', borderRadius: 18, background: i === 3 ? C.mint : C.panel2, color: i === 3 ? C.ink : C.text, border: `1px solid ${C.line}`, fontFamily: grotesk, fontWeight: 700, fontSize: 32}}>{t}</div>
            </React.Fragment>
          ))}
        </div>
      )}
      <Captions beat={beat} layout="center" />
      <Sequence from={t97} durationInFrames={45}><Audio src={staticFile('sfx/tick.wav')} volume={0.5} /></Sequence>
      {[tApp, tProxy, tCg, tMwa].map((t, i) => (
        <Sequence key={i} from={t + 3} durationInFrames={10}><Audio src={staticFile('sfx/pop.wav')} volume={0.25} /></Sequence>
      ))}
    </AbsoluteFill>
  );
};

/** Closing card with QR code to the site. */
export const Close: React.FC<{beat: Beat}> = ({beat}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const s = spring({frame: f, fps, config: {damping: 13}});
  const tKnow = sec(wordAt(beat, 'Know'));
  const k = spring({frame: f - tKnow, fps, config: {damping: 16}});
  const q = spring({frame: f - tKnow - 18, fps, config: {damping: 14}});
  const chips = ['Powered by CoinGecko API', 'Built for Solana Seeker', 'github.com/bchuazw/tailcheck'];
  return (
    <AbsoluteFill>
      <Img src={staticFile('icon.png')} style={{position: 'absolute', left: 170, top: 250, width: 150, height: 150, borderRadius: 36, transform: `scale(${s})`, boxShadow: '0 30px 80px rgba(61,220,151,0.3)'}} />
      <div style={{position: 'absolute', left: 170, top: 420, fontFamily: grotesk, fontWeight: 700, fontSize: 130, color: C.text, letterSpacing: -3, opacity: s}}>Tailcheck</div>
      <div style={{position: 'absolute', left: 174, top: 580, fontFamily: grotesk, fontWeight: 700, fontSize: 64, color: C.mint, opacity: k, transform: `translateY(${(1 - k) * 30}px)`}}>Know what you’re buying.</div>
      <div style={{position: 'absolute', left: 174, top: 720, display: 'flex', gap: 14, opacity: q}}>
        {chips.map((c, i) => (
          <div key={i} style={{padding: '12px 22px', borderRadius: 999, background: C.panel2, border: `1px solid ${C.line}`, fontFamily: inter, fontWeight: 600, fontSize: 24, color: C.text}}>{c}</div>
        ))}
      </div>
      <div style={{position: 'absolute', right: 190, top: 250, width: 420, padding: 30, borderRadius: 34, background: '#fff', textAlign: 'center', opacity: q, transform: `translateY(${(1 - q) * 60}px) rotate(${(1 - q) * 4}deg)`, boxShadow: '0 40px 100px rgba(0,0,0,0.5)'}}>
        <Img src={staticFile('qr.png')} style={{width: 340, height: 340}} />
        <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 38, color: C.ink, marginTop: 10}}>Get the app</div>
        <div style={{fontFamily: inter, fontWeight: 600, fontSize: 26, color: '#3b4656'}}>tailcheck.pages.dev</div>
      </div>
      <Captions beat={beat} layout="center" />
      <Sequence from={tKnow + 18} durationInFrames={40}><Audio src={staticFile('sfx/chime.wav')} volume={0.45} /></Sequence>
    </AbsoluteFill>
  );
};
