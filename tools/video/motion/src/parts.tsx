import React from 'react';
import {AbsoluteFill, Audio, Easing, interpolate, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {Beat, C, clamp, FPS, grotesk, inter, Word} from './theme';

/** Moving glow + dot grid behind everything. */
export const Background: React.FC = () => {
  const t = useCurrentFrame() / FPS;
  return (
    <AbsoluteFill style={{background: C.ink}}>
      <AbsoluteFill style={{background: `radial-gradient(900px 640px at ${28 + 10 * Math.sin(t / 7)}% ${24 + 8 * Math.cos(t / 9)}%, rgba(61,220,151,0.13), transparent 70%)`}} />
      <AbsoluteFill style={{background: `radial-gradient(820px 720px at ${82 + 6 * Math.cos(t / 8)}% ${78 + 6 * Math.sin(t / 6)}%, rgba(96,120,255,0.10), transparent 70%)`}} />
      <AbsoluteFill
        style={{
          backgroundImage: 'radial-gradient(rgba(255,255,255,0.07) 1.3px, transparent 1.3px)',
          backgroundSize: '38px 38px',
          backgroundPosition: `0px ${-((t * 8) % 38)}px`,
          WebkitMaskImage: 'radial-gradient(ellipse at 50% 50%, black 35%, transparent 80%)',
        }}
      />
    </AbsoluteFill>
  );
};

/** Word-by-word rising headline with a small kicker above it. */
export const Headline: React.FC<{kicker: string; text: string; delay?: number; size?: number; x?: number; y?: number; width?: number; exitAt?: number}> = ({
  kicker, text, delay = 4, size = 74, x = 150, y = 170, width = 820, exitAt,
}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const out = exitAt ? interpolate(f, [exitAt, exitAt + 10], [0, 1], clamp) : 0;
  const k = spring({frame: f - delay + 4, fps, config: {damping: 200}});
  let i = 0;
  return (
    <div style={{position: 'absolute', left: x, top: y, width, opacity: 1 - out, transform: `translateY(${-30 * out}px)`}}>
      <div style={{fontFamily: inter, fontWeight: 700, fontSize: 22, letterSpacing: 4, color: C.mint, textTransform: 'uppercase', opacity: k, transform: `translateX(${(1 - k) * -20}px)`, marginBottom: 18, display: 'flex', alignItems: 'center', gap: 14}}>
        <div style={{width: 36 * k, height: 3, background: C.mint, borderRadius: 2}} />
        {kicker}
      </div>
      <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: size, lineHeight: 1.06, color: C.text, letterSpacing: -1.5}}>
        {text.split('\n').map((line, li) => (
          <div key={li}>
            {line.split(' ').map((w, wi) => {
              const s = spring({frame: f - delay - 2.2 * i++, fps, config: {damping: 16, stiffness: 140, mass: 0.7}});
              const mint = w.startsWith('*');
              return (
                <span key={wi} style={{display: 'inline-block', marginRight: size * 0.26, opacity: Math.min(1, s * 1.4), transform: `translateY(${(1 - s) * 50}px)`, color: mint ? C.mint : C.text}}>
                  {mint ? w.slice(1) : w}
                </span>
              );
            })}
          </div>
        ))}
      </div>
    </div>
  );
};

export type Bullet = {at: number; text: string; tone?: 'mint' | 'red' | 'amber'};
const Icon: React.FC<{tone: string}> = ({tone}) => (
  <div style={{width: 40, height: 40, borderRadius: 12, background: tone === 'red' ? C.redDim : tone === 'amber' ? 'rgba(245,181,68,0.16)' : C.mintDim, display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0}}>
    <svg width="22" height="22" viewBox="0 0 24 24">
      {tone === 'red' ? (
        <path d="M6 6l12 12M18 6L6 18" stroke={C.red} strokeWidth="3" strokeLinecap="round" />
      ) : (
        <path d="M5 12.5l4.5 4.5L19 7.5" stroke={tone === 'amber' ? C.amber : C.mint} strokeWidth="3" fill="none" strokeLinecap="round" strokeLinejoin="round" />
      )}
    </svg>
  </div>
);
/** Points that slide in when the narration reaches them. */
export const Bullets: React.FC<{items: Bullet[]; x?: number; y?: number; width?: number; exitAt?: number}> = ({items, x = 150, y = 470, width = 800, exitAt}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const out = exitAt ? interpolate(f, [exitAt, exitAt + 10], [0, 1], clamp) : 0;
  return (
    <div style={{position: 'absolute', left: x, top: y, width, display: 'flex', flexDirection: 'column', gap: 18, opacity: 1 - out}}>
      {items.map((b, i) => {
        const s = spring({frame: f - Math.round(b.at * FPS), fps, config: {damping: 18, stiffness: 160}});
        const tick = (
          <Sequence from={Math.round(b.at * FPS)} durationInFrames={6} layout="none">
            <Audio src={staticFile('sfx/tick.wav')} volume={0.18} />
          </Sequence>
        );
        if (s <= 0.001) return <div key={i} style={{height: 46}}>{tick}</div>;
        return (
          <div key={i} style={{display: 'flex', alignItems: 'center', gap: 18, opacity: s, transform: `translateX(${(1 - s) * -40}px)`}}>
            {tick}
            <Icon tone={b.tone ?? 'mint'} />
            <div style={{fontFamily: inter, fontWeight: 600, fontSize: 32, color: C.text, letterSpacing: -0.3}}>{b.text}</div>
          </div>
        );
      })}
    </div>
  );
};

/** Karaoke captions: the current line, with the spoken word lit up. */
export const Captions: React.FC<{beat: Beat; layout: 'left' | 'center'}> = ({beat, layout}) => {
  const f = useCurrentFrame();
  const t = f / FPS - beat.pre;
  // phrases split at punctuation, packed into lines; sentences always start a new line
  const max = layout === 'left' ? 42 : 58;
  const phrases: {ws: Word[]; end: boolean}[] = [];
  let ph: Word[] = [];
  for (const w of beat.words) {
    ph.push(w);
    if (/[,.?!:;]$/.test(w.w)) {
      phrases.push({ws: ph, end: /[.?!:]$/.test(w.w)}); ph = [];
    }
  }
  if (ph.length) phrases.push({ws: ph, end: true});
  const chars = (ws: Word[]) => ws.reduce((n, w) => n + w.w.length + 1, 0);
  const lines: Word[][] = [];
  let cur: Word[] = [];
  for (const p of phrases) {
    if (cur.length && chars(cur) + chars(p.ws) > max) {
      lines.push(cur); cur = [];
    }
    if (chars(p.ws) > max) {
      for (const w of p.ws) {
        if (cur.length && chars(cur) + w.w.length > max) {
          lines.push(cur); cur = [];
        }
        cur.push(w);
      }
    } else cur.push(...p.ws);
    if (p.end) {
      lines.push(cur); cur = [];
    }
  }
  if (cur.length) lines.push(cur);
  if (!lines.length || t < lines[0][0].s - 0.25) return null;
  let idx = lines.findIndex((_, i) => i === lines.length - 1 || t < lines[i + 1][0].s - 0.04);
  const line = lines[idx];
  const last = lines[lines.length - 1];
  const fadeOut = interpolate(t, [last[last.length - 1].e + 0.5, last[last.length - 1].e + 0.9], [1, 0], clamp);
  const appear = interpolate(t, [line[0].s - 0.2, line[0].s + 0.05], [0, 1], clamp);
  const style: React.CSSProperties =
    layout === 'left'
      ? {position: 'absolute', left: 150, bottom: 64, width: 820, textAlign: 'left'}
      : {position: 'absolute', left: 260, right: 260, bottom: 56, textAlign: 'center'};
  return (
    <div style={{...style, opacity: fadeOut * (0.4 + 0.6 * appear), transform: `translateY(${(1 - appear) * 10}px)`}}>
      <span style={{display: 'inline', padding: '8px 16px', borderRadius: 12, background: 'rgba(7,11,16,0.55)', boxDecorationBreak: 'clone', WebkitBoxDecorationBreak: 'clone', fontFamily: inter, fontWeight: 600, fontSize: 31, lineHeight: 1.55}}>
        {line.map((w, i) => {
          const on = t >= w.s - 0.03;
          const now = on && t < w.e + 0.08;
          return (
            <span key={i} style={{color: now ? C.mint : on ? C.text : 'rgba(241,245,249,0.38)'}}>
              {w.w}{i < line.length - 1 ? ' ' : ''}
            </span>
          );
        })}
      </span>
    </div>
  );
};

/** Small persistent brand marks: logo top-right, CoinGecko attribution bottom-right. */
export const Marks: React.FC<{icon: string}> = ({icon}) => (
  <>
    <div style={{position: 'absolute', right: 56, top: 44, display: 'flex', alignItems: 'center', gap: 12, opacity: 0.9}}>
      <img src={icon} style={{width: 38, height: 38, borderRadius: 10}} />
      <div style={{fontFamily: grotesk, fontWeight: 700, fontSize: 26, color: C.text}}>Tailcheck</div>
    </div>
    <div style={{position: 'absolute', right: 56, bottom: 40, fontFamily: inter, fontWeight: 500, fontSize: 19, color: C.mid, display: 'flex', alignItems: 'center', gap: 8}}>
      <div style={{width: 8, height: 8, borderRadius: 4, background: C.mint}} />
      Powered by CoinGecko API
    </div>
  </>
);

export const easeOut = Easing.bezier(0.16, 1, 0.3, 1);
