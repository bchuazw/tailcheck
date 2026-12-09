"""Prepares the motion edit: beat timeline, word-timed captions, original music and sound effects.
    python tools/video/motion/prep.py
Reads tools/video/script.json, tools/video/out/narration.json and tools/video/out/words/<beat>.json
(Whisper word timings from `npx remotion whisper transcribe ... --raw`).
Writes motion/src/data.json, motion/public/music.wav and motion/public/sfx/*.wav."""
import difflib, json, os, re, wave
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
VIDEO = os.path.dirname(HERE)
PUB = os.path.join(HERE, 'public'); os.makedirs(os.path.join(PUB, 'sfx'), exist_ok=True)
SR = 44100
FPS = 30

script = json.load(open(os.path.join(VIDEO, 'script.json'), encoding='utf-8'))['beats']
narr = json.load(open(os.path.join(VIDEO, 'out', 'narration.json')))

PRE = {'v01-hook': 0.6}
POST = {'v11-close': 3.8, 'v10-built': 0.8}


def norm(w):
    return re.sub(r'[^a-z0-9]', '', w.lower())


def align(text, words):
    """Script words with times taken from the Whisper words (which misspell names), interpolating gaps."""
    sw = text.split()
    ww = [(norm(w['text']), w['startInSeconds'], w['endInSeconds']) for w in words]
    # Whisper splits "Tailcheck" into "Tail check" and "CoinGecko" into "Coin Gecko": merge them for matching.
    merged = []
    i = 0
    while i < len(ww):
        if i + 1 < len(ww) and (ww[i][0] + ww[i + 1][0]) in ('tailcheck', 'coingecko', 'signin', 'highrisk', 'riskchecked', 'twominute'):
            merged.append((ww[i][0] + ww[i + 1][0], ww[i][1], ww[i + 1][2])); i += 2
        else:
            merged.append(ww[i]); i += 1
    a = [norm(w) for w in sw]
    b = [m[0] for m in merged]
    times = [None] * len(sw)
    sm = difflib.SequenceMatcher(a=a, b=b, autojunk=False)
    for blk in sm.get_matching_blocks():
        for k in range(blk.size):
            times[blk.a + k] = (merged[blk.b + k][1], merged[blk.b + k][2])
    # fill gaps by interpolation between known neighbours
    known = [i for i, t in enumerate(times) if t]
    for i in range(len(sw)):
        if times[i]:
            continue
        prev = max([k for k in known if k < i], default=None)
        nxt = min([k for k in known if k > i], default=None)
        s = times[prev][1] if prev is not None else 0.0
        e = times[nxt][0] if nxt is not None else (words[-1]['endInSeconds'] if words else s + 0.3)
        gap = [k for k in range(prev + 1 if prev is not None else 0, nxt if nxt is not None else len(sw))]
        n = len(gap); j = gap.index(i)
        times[i] = (s + (e - s) * j / n, s + (e - s) * (j + 1) / n)
    return [{'w': w, 's': round(t[0], 3), 'e': round(t[1], 3)} for w, t in zip(sw, times)]


beats, t = [], 0.0
for b in script:
    bid = b['id']
    pre, post = PRE.get(bid, 0.4), POST.get(bid, 0.5)
    n = narr[bid]['seconds']
    words = json.load(open(os.path.join(VIDEO, 'out', 'words', bid + '.json')))['words']
    dur = round(pre + n + post, 3)
    beats.append({'id': bid, 'title': b['title'], 'start': round(t, 3), 'dur': dur, 'pre': pre, 'narr': n,
                  'audio': f'narr/{bid}.wav', 'words': align(b['narration'], words)})
    t += dur
total = round(t, 3)
json.dump({'fps': FPS, 'total': total, 'beats': beats}, open(os.path.join(HERE, 'src', 'data.json'), 'w', encoding='utf-8'), indent=1)
print('total', total, 's')
for b in beats:
    print(f"{b['id']:13} start {b['start']:6.2f}  dur {b['dur']:5.2f}")


# ---------------------------------------------------------------- audio synthesis
def write(path, x):
    x = np.clip(x, -1, 1)
    if x.ndim == 1:
        x = np.stack([x, x], 1)
    with wave.open(path, 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((x * 32767).astype(np.int16).tobytes())


def lowpass(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.empty_like(x); acc = 0.0
    for i in range(len(x)):  # small signals only (sfx)
        acc = (1 - a) * x[i] + a * acc; y[i] = acc
    return y


def lp_fast(x, cutoff, order=2):
    """FFT brick-ish low-pass for long signals."""
    X = np.fft.rfft(x, axis=0)
    f = np.fft.rfftfreq(x.shape[0], 1 / SR)
    g = 1 / (1 + (f / cutoff) ** (2 * order))
    return np.fft.irfft(X * (g[:, None] if x.ndim == 2 else g), n=x.shape[0], axis=0)


rng = np.random.default_rng(7)
N = int((total + 1) * SR)
tt = np.arange(N) / SR
BPM = 96; beat = 60 / BPM; bar = beat * 4
midi = lambda m: 440 * 2 ** ((m - 69) / 12)
# Am - F - C - G, two bars each
prog = [[57, 60, 64], [53, 57, 60], [48, 52, 55], [55, 59, 62]]
roots = [45, 41, 48, 43]
pad = np.zeros((N, 2)); arp = np.zeros(N); bass = np.zeros(N); drums = np.zeros(N)
chord_len = bar * 2
hook_end = beats[0]['dur']
for ci in range(int(total / chord_len) + 2):
    c0 = ci * chord_len
    chord = prog[ci % 4]
    i0, i1 = int(c0 * SR), min(N, int((c0 + chord_len + 0.6) * SR))
    if i0 >= N:
        break
    seg = tt[i0:i1] - c0
    env = np.minimum(1, seg / 0.8) * np.exp(-np.maximum(0, seg - chord_len) / 0.3)
    for k, m in enumerate(chord + [chord[0] + 12]):
        for det, ch in ((-0.11, 0), (0.11, 1)):
            f = midi(m) * 2 ** (det / 12)
            saw = 2 * ((seg * f + 0.37 * k) % 1) - 1
            pad[i0:i1, ch] += 0.05 * env * saw
    # sub bass: root on every beat, soft
    for q in range(8):
        s0 = c0 + q * beat
        j0, j1 = int(s0 * SR), min(N, int((s0 + beat) * SR))
        if j0 >= N:
            break
        sg = tt[j0:j1] - s0
        bass[j0:j1] += 0.22 * np.sin(2 * np.pi * midi(roots[ci % 4]) * sg) * np.exp(-sg / 0.35) * np.minimum(1, sg / 0.01)
    # pluck arpeggio in 8ths (after the hook)
    for q in range(16):
        s0 = c0 + q * beat / 2
        if s0 < hook_end - 2.5:
            continue
        j0, j1 = int(s0 * SR), min(N, int((s0 + 0.5) * SR))
        if j0 >= N:
            break
        sg = tt[j0:j1] - s0
        m = (chord + [chord[1] + 12])[[0, 1, 2, 3, 2, 1, 3, 1][q % 8]] + 12
        arp[j0:j1] += 0.07 * np.sin(2 * np.pi * midi(m) * sg) * np.exp(-sg / 0.16) * np.minimum(1, sg / 0.004)
# drums from the logo reveal onward
for q in range(int(total / beat) + 1):
    s0 = q * beat
    if s0 < hook_end - 0.2 or s0 > total - 3:
        continue
    j0 = int(s0 * SR); L = int(0.35 * SR)
    if j0 + L >= N:
        break
    sg = np.arange(L) / SR
    if q % 2 == 0:  # kick
        f = 45 + 80 * np.exp(-sg / 0.04)
        drums[j0:j0 + L] += 0.38 * np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-sg / 0.18)
    # hats on 8ths
    for h in (0, beat / 2):
        k0 = int((s0 + h) * SR); HL = int(0.05 * SR)
        if k0 + HL < N:
            nz = rng.standard_normal(HL)
            nz = nz - np.convolve(nz, np.ones(8) / 8, 'same')
            drums[k0:k0 + HL] += 0.05 * nz * np.exp(-np.arange(HL) / SR / 0.012)
pad = lp_fast(pad, 1500)
mono = arp + bass + drums
music = pad + np.stack([mono, mono], 1)
# riser into the logo reveal (hook "Tailcheck is ...")
logo_t = beats[0]['pre'] + 7.9
r0, r1 = int((logo_t - 2.2) * SR), int(logo_t * SR)
nz = rng.standard_normal(r1 - r0); ramp = np.linspace(0, 1, r1 - r0) ** 2
riser = lp_fast(nz * ramp, 4000)[:, None] * 0.18
music[r0:r1] += np.repeat(riser, 2, 1)
# ducking under narration
duck = np.full(N, 1.0)
for b in beats:
    s = b['start'] + b['pre'] - 0.15; e = b['start'] + b['pre'] + b['narr'] + 0.1
    duck[int(s * SR):int(e * SR)] = 0.42
k = int(0.25 * SR)
cs = np.concatenate([[0], np.cumsum(np.pad(duck, (k // 2, k - k // 2), mode='edge'))])
duck = (cs[k:] - cs[:-k])[:N] / k  # moving average (np.convolve is far too slow at this length)
fade = np.minimum(1, tt / 1.5) * np.minimum(1, np.maximum(0, (total + 0.2 - tt) / 3.0))
music *= (duck * fade)[:, None]
music *= 0.55 / max(1e-6, np.abs(music).max())
write(os.path.join(PUB, 'music.wav'), music[: int(total * SR)])


def env(L, a, d):
    s = np.arange(L) / SR
    return np.minimum(1, s / a) * np.exp(-s / d)


L = int(0.6 * SR); s = np.arange(L) / SR
whoosh = lowpass(rng.standard_normal(L) * np.sin(np.pi * s / s[-1]) ** 2, 2500) * 0.9
write(os.path.join(PUB, 'sfx', 'whoosh.wav'), whoosh)
L = int(0.12 * SR); s = np.arange(L) / SR
write(os.path.join(PUB, 'sfx', 'pop.wav'), 0.5 * np.sin(2 * np.pi * (700 + 500 * np.exp(-s / 0.02)) * s) * env(L, 0.002, 0.035))
L = int(0.5 * SR); s = np.arange(L) / SR
thud = 0.9 * np.sin(2 * np.pi * np.cumsum(50 + 120 * np.exp(-s / 0.03)) / SR) * env(L, 0.001, 0.12)
thud += lowpass(rng.standard_normal(L), 1800) * env(L, 0.001, 0.05) * 1.2
write(os.path.join(PUB, 'sfx', 'stamp.wav'), thud)
L = int(1.2 * SR); s = np.arange(L) / SR
chime = sum(0.25 * np.sin(2 * np.pi * f * s) * env(L, 0.003, 0.45) for f in (880, 1318.5, 1760))
write(os.path.join(PUB, 'sfx', 'chime.wav'), chime)
L = int(0.05 * SR); s = np.arange(L) / SR
write(os.path.join(PUB, 'sfx', 'tick.wav'), 0.35 * np.sin(2 * np.pi * 1800 * s) * env(L, 0.001, 0.01))
L = int(1.6 * SR); s = np.arange(L) / SR
boom = 0.8 * np.sin(2 * np.pi * np.cumsum(38 + 60 * np.exp(-s / 0.08)) / SR) * env(L, 0.002, 0.5)
write(os.path.join(PUB, 'sfx', 'boom.wav'), boom)
print('audio ok')
