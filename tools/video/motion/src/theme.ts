import {loadFont as loadInter} from '@remotion/google-fonts/Inter';
import {loadFont as loadGrotesk} from '@remotion/google-fonts/SpaceGrotesk';
import {Easing, interpolate} from 'remotion';
import data from './data.json';

export const inter = loadInter('normal', {weights: ['400', '500', '600', '700'], subsets: ['latin']}).fontFamily;
export const grotesk = loadGrotesk('normal', {weights: ['500', '700'], subsets: ['latin']}).fontFamily;

export const C = {
  ink: '#070B10',
  panel: '#101722',
  panel2: '#162030',
  line: 'rgba(255,255,255,0.08)',
  mint: '#3DDC97',
  mintDim: 'rgba(61,220,151,0.16)',
  red: '#FF5C6C',
  redDim: 'rgba(255,92,108,0.16)',
  amber: '#F5B544',
  text: '#F1F5F9',
  mid: '#9AA7B8',
};

export const FPS = 30;
export const sec = (s: number) => Math.round(s * FPS);
export const clamp = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'} as const;
export const ease = Easing.bezier(0.22, 1, 0.36, 1);
export const ramp = (f: number, a: number, b: number) => interpolate(f, [a, b], [0, 1], {...clamp, easing: ease});

export type Word = {w: string; s: number; e: number};
export type Beat = {id: string; title: string; start: number; dur: number; pre: number; narr: number; audio: string; words: Word[]};
export const DATA = data as {fps: number; total: number; drop: number; beats: Beat[]};

const norm = (s: string) => s.toLowerCase().replace(/[^a-z0-9$]/g, '');
/** Local time (seconds from the beat start) at which the n-th word starting with `prefix` is spoken. */
export const wordAt = (beat: Beat, prefix: string, nth = 0) => {
  const hits = beat.words.filter((w) => norm(w.w).startsWith(norm(prefix)));
  const w = hits[Math.min(nth, hits.length - 1)];
  if (!w) throw new Error(`word "${prefix}" not in ${beat.id}`);
  return beat.pre + w.s;
};
