import React from 'react';
import {Freeze, interpolate, OffthreadVideo, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {C, clamp, FPS, inter, sec} from './theme';

/** A piece of screen recording: play `from`→`to` at `rate`, or hold the frame at `from` for `hold` seconds. */
export type Seg = {clip: string; from: number; to?: number; rate?: number; hold?: number};
/** A spotlight on part of the screen. `c0`/`c1` are clip seconds inside segment `seg` (or seconds into a hold). */
export type Callout = {seg: number; c0: number; c1: number; box: [number, number, number, number]; label: string; tone?: 'mint' | 'red'; zoom?: number; below?: boolean; sfx?: 'alert' | 'scan' | 'success' | 'click' | 'pop' | 'stamp'};

/** Covers part of the screen with a plain label (used to title the devnet test wallet honestly). */
export type Mask = {seg: number; c0: number; c1: number; box: [number, number, number, number]; text: string};

export const SW = 396, SH = 880; // screen size on canvas (1080x2400 recording, 9:20)
const BEZEL = 12;
export const PX = 1370, PY = 540; // phone centre

type Placed = {seg: Seg; start: number; len: number};
export const place = (segs: Seg[]): Placed[] => {
  let t = 0;
  return segs.map((s) => {
    const len = s.hold != null ? s.hold : (s.to! - s.from) / (s.rate ?? 1);
    const p = {seg: s, start: t, len};
    t += len;
    return p;
  });
};
/** Local seconds at which clip time `c` of segment `i` is on screen. */
export const localOf = (placed: Placed[], i: number, c: number) => {
  const p = placed[i];
  return p.seg.hold != null ? p.start + c : p.start + (c - p.seg.from) / (p.seg.rate ?? 1);
};

const Clip: React.FC<{seg: Seg; at?: number}> = ({seg}) => {
  const style: React.CSSProperties = {width: '100%', height: '100%', objectFit: 'cover'};
  const src = staticFile(`clips/${seg.clip}.mp4`);
  if (seg.hold != null)
    return (
      <Freeze frame={0}>
        <OffthreadVideo src={src} trimBefore={Math.round(seg.from * FPS)} muted style={style} />
      </Freeze>
    );
  return <OffthreadVideo src={src} trimBefore={Math.round(seg.from * FPS)} playbackRate={seg.rate ?? 1} muted style={style} />;
};

export const Phone: React.FC<{segs: Seg[]; callouts: Callout[]; masks?: Mask[]; dur: number; enter?: boolean; exit?: boolean}> = ({segs, callouts, masks = [], dur, enter, exit}) => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const placed = place(segs);
  const end = placed[placed.length - 1];
  const total = end.start + end.len;
  const lastAt = end.seg.hold != null ? end.seg.from : end.seg.to!;

  // callout weights (0..1) over time
  const cs = callouts.map((c) => {
    const a = sec(localOf(placed, c.seg, c.c0));
    const b = sec(localOf(placed, c.seg, c.c1));
    // finish fading out before the segment cuts to a different screen
    const segEnd = sec(placed[c.seg].start + placed[c.seg].len);
    const isLast = c.seg === placed.length - 1;
    const e = isLast ? b + 10 : Math.max(a + 31, Math.min(b + 10, segEnd));
    const w = interpolate(f, [a, a + 14, e - 16, e], [0, 1, 1, 0], {...clamp, easing: (x) => x * x * (3 - 2 * x)});
    return {c, a, b, w};
  });
  let wsum = 0, fx = 0, fy = 0, zoom = 1;
  for (const {c, w} of cs) {
    if (w <= 0) continue;
    const cx = ((c.box[0] + c.box[2]) / 2) * SW, cy = ((c.box[1] + c.box[3]) / 2) * SH;
    wsum += w; fx += cx * w; fy += cy * w;
    zoom = Math.max(zoom, 1 + w * ((c.zoom ?? 1.35) - 1));
  }
  const ox = wsum > 0 ? fx / wsum : SW / 2, oy = wsum > 0 ? fy / wsum : SH / 2;
  const focus = Math.min(1, wsum);

  const inS = enter ? spring({frame: f, fps, config: {damping: 15, stiffness: 70, mass: 1}}) : 1;
  const outS = exit ? interpolate(f, [sec(dur) - 16, sec(dur)], [0, 1], {...clamp, easing: (x) => x * x}) : 0;
  const t = f / FPS;
  const tilt = (-9 + 1.2 * Math.sin(t / 1.7)) * (1 - focus) * inS;
  const tiltX = (2.5 + 0.8 * Math.cos(t / 2.1)) * (1 - focus);

  return (
    <div
      style={{
        position: 'absolute',
        left: PX - SW / 2 - BEZEL,
        top: PY - SH / 2 - BEZEL,
        width: SW + 2 * BEZEL,
        height: SH + 2 * BEZEL,
        transformOrigin: `${ox + BEZEL}px ${oy + BEZEL}px`,
        transform: `translateY(${(1 - inS) * 900 + outS * 1000}px) perspective(2400px) rotateY(${tilt}deg) rotateX(${tiltX}deg) rotateZ(${(1 - inS) * 8}deg) scale(${zoom})`,
        opacity: 1 - outS * 0.6,
      }}
    >
      {/* device */}
      <div
        style={{
          position: 'absolute', inset: 0, borderRadius: 60, padding: BEZEL,
          background: 'linear-gradient(160deg, #263142 0%, #0f151d 45%, #1a2230 100%)',
          boxShadow: '0 50px 120px rgba(0,0,0,0.65), 0 0 0 1.5px rgba(255,255,255,0.10) inset, 0 0 90px rgba(61,220,151,0.10)',
        }}
      >
        <div style={{position: 'relative', width: SW, height: SH, borderRadius: 48, overflow: 'hidden', background: '#000'}}>
          {placed.map((p, i) => (
            <Sequence key={i} from={sec(p.start)} durationInFrames={Math.max(1, sec(p.len))} layout="none">
              <div style={{position: 'absolute', inset: 0}}>
                <Clip seg={p.seg} />
              </div>
            </Sequence>
          ))}
          {total < dur && (
            <Sequence from={sec(total)} layout="none">
              <div style={{position: 'absolute', inset: 0}}>
                <Clip seg={{clip: end.seg.clip, from: Math.max(0, lastAt - 0.05), hold: dur - total}} />
              </div>
            </Sequence>
          )}
          {masks.map((m, i) => {
            const a = sec(localOf(placed, m.seg, m.c0)), b = sec(localOf(placed, m.seg, m.c1));
            if (f < a || f > b) return null;
            return (
              <div key={'m' + i} style={{position: 'absolute', left: m.box[0] * SW, top: m.box[1] * SH, width: (m.box[2] - m.box[0]) * SW, height: (m.box[3] - m.box[1]) * SH, background: '#111111', display: 'flex', alignItems: 'center', paddingLeft: 14, fontFamily: inter, fontWeight: 600, fontSize: 15, color: '#e8e8e8'}}>
                {m.text}
              </div>
            );
          })}
          {/* spotlights */}
          {cs.map(({c, w}, i) =>
            w > 0.001 ? (
              <div
                key={i}
                style={{
                  position: 'absolute',
                  left: c.box[0] * SW, top: c.box[1] * SH,
                  width: (c.box[2] - c.box[0]) * SW, height: (c.box[3] - c.box[1]) * SH,
                  borderRadius: 12,
                  border: `${3 / zoom}px solid ${c.tone === 'red' ? C.red : C.mint}`,
                  boxShadow: `0 0 0 2000px rgba(3,6,10,${0.5 * w}), 0 0 ${24 / zoom}px ${c.tone === 'red' ? 'rgba(255,92,108,0.7)' : 'rgba(61,220,151,0.7)'}`,
                  opacity: w,
                  transform: `scale(${1 + 0.06 * (1 - w)})`,
                }}
              />
            ) : null,
          )}
          {/* punch-hole camera */}
          <div style={{position: 'absolute', left: SW / 2 - 7, top: 9, width: 14, height: 14, borderRadius: 7, background: '#05070a', boxShadow: '0 0 0 2px #111'}} />
        </div>
      </div>
      {/* labels: outside the screen clip, counter-scaled to stay a constant size */}
      {cs.map(({c, w, a}, i) => {
        if (w <= 0.001) return null;
        const s = spring({frame: f - a - 6, fps, config: {damping: 14, stiffness: 170}});
        const below = c.below ?? c.box[1] < 0.12;
        const right = c.box[0] > 0.5; // anchor to the box's right edge so the label stays on screen
        const lx = BEZEL + (right ? c.box[2] : c.box[0]) * SW;
        const ly = BEZEL + (below ? c.box[3] * SH + 10 / zoom : c.box[1] * SH - 10 / zoom);
        return (
          <div
            key={i}
            style={{
              position: 'absolute', left: lx, top: ly,
              transformOrigin: `${right ? '100%' : '0'} ${below ? '0' : '100%'}`,
              transform: `translate(${right ? -100 : 0}%, ${below ? 0 : -100}%) scale(${(1 / zoom) * (0.6 + 0.4 * s)})`,
              opacity: Math.min(w * 1.3, s),
              whiteSpace: 'nowrap',
              padding: '9px 18px', borderRadius: 999,
              background: c.tone === 'red' ? C.red : C.mint,
              color: '#061009', fontFamily: inter, fontWeight: 700, fontSize: 25,
              boxShadow: '0 10px 30px rgba(0,0,0,0.45)',
            }}
          >
            {c.label}
          </div>
        );
      })}
    </div>
  );
};
