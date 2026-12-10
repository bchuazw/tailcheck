"""Prepares the motion edit: beat timeline, word-timed captions, original music and sound effects.
    python tools/video/motion/prep.py
Reads tools/video/script.json, tools/video/out/narration.json and tools/video/out/words/<beat>.json
(Whisper word timings from `npx remotion whisper transcribe ... --raw`).
Writes motion/src/data.json, motion/public/music.wav and motion/public/sfx/*.wav."""
import difflib, json, math, os, re, wave
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
VIDEO = os.path.dirname(HERE)
PUB = os.path.join(HERE, 'public'); os.makedirs(os.path.join(PUB, 'sfx'), exist_ok=True)
SR = 44100
FPS = 30

script = json.load(open(os.path.join(VIDEO, 'script.json'), encoding='utf-8'))['beats']
narr = json.load(open(os.path.join(VIDEO, 'out', 'narration.json')))

PRE = {'v01-hook': 0.6}
POST = {'v11-close': 3.8, 'v10-built': 2.0, 'v07-watch': 1.1}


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
    BEAT = 60 / 100  # music tempo: every scene change lands on a beat
    dur = round(math.ceil((pre + n + post) / BEAT) * BEAT, 3)
    beats.append({'id': bid, 'title': b['title'], 'start': round(t, 3), 'dur': dur, 'pre': pre, 'narr': n,
                  'audio': f'narr/{bid}.wav', 'words': align(b['narration'], words)})
    t += dur
total = round(t, 3)
logo_word = beats[0]['pre'] + next(w['s'] for w in beats[0]['words'] if w['w'].lower().startswith('tailcheck'))
drop_t = round(round(logo_word / 0.6) * 0.6, 3)  # music drop on the beat nearest the logo word
json.dump({'fps': FPS, 'total': total, 'drop': drop_t, 'beats': beats}, open(os.path.join(HERE, 'src', 'data.json'), 'w', encoding='utf-8'), indent=1)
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
BPM = 100; beat = 60 / BPM; bar = beat * 4
midi = lambda m: 440 * 2 ** ((m - 69) / 12)
# Am9 - Fmaj7 - C(add9) - G6, two bars each (richer voicings)
prog = [[57, 60, 64, 67, 71], [53, 57, 60, 64, 67], [48, 55, 60, 62, 64], [55, 59, 62, 64, 67]]
roots = [45, 41, 48, 43]
chord_len = bar * 2
hook_end = beats[0]['dur']
logo_t = drop_t
drop = logo_t  # full groove starts on the logo reveal
pad = np.zeros((N, 2)); arp = np.zeros(N); bass = np.zeros(N); kick = np.zeros(N); perc = np.zeros((N, 2))
for ci in range(int(total / chord_len) + 2):
    c0 = ci * chord_len
    chord = prog[ci % 4]
    i0, i1 = int(c0 * SR), min(N, int((c0 + chord_len + 0.8) * SR))
    if i0 >= N:
        break
    seg = tt[i0:i1] - c0
    e = np.minimum(1, seg / 1.2) * np.exp(-np.maximum(0, seg - chord_len) / 0.4)
    for k, m in enumerate(chord):
        for det, ch in ((-0.09, 0), (0.09, 1), (0.0, 0), (0.0, 1)):
            f = midi(m) * 2 ** (det / 12)
            ph = (seg * f + 0.37 * k + 0.13 * ch) % 1
            pad[i0:i1, ch] += 0.026 * e * ((2 * ph - 1) * 0.6 + np.sin(2 * np.pi * ph) * 0.4)
    # bass: root 8ths after the drop, long notes before
    for q in range(16):
        s0 = c0 + q * beat / 2
        if s0 < drop and q % 4:
            continue
        L = beat / 2 if s0 >= drop else beat * 2
        j0, j1 = int(s0 * SR), min(N, int((s0 + L) * SR))
        if j0 >= N:
            break
        sg = tt[j0:j1] - s0
        f = midi(roots[ci % 4])
        tone = np.sin(2 * np.pi * f * sg) + 0.25 * np.sin(2 * np.pi * 2 * f * sg)
        bass[j0:j1] += 0.2 * tone * np.minimum(1, sg / 0.008) * np.exp(-sg / (0.22 if s0 >= drop else 0.9))
    # pluck arpeggio in 16ths after the drop, 8ths in the intro
    step = beat / 4 if c0 >= drop - chord_len else beat / 2
    for q in range(int(chord_len / step)):
        s0 = c0 + q * step
        j0, j1 = int(s0 * SR), min(N, int((s0 + 0.45) * SR))
        if j0 >= N:
            break
        sg = tt[j0:j1] - s0
        m = chord[[0, 2, 1, 3, 4, 3, 2, 1][q % 8]] + 12
        arp[j0:j1] += 0.045 * (np.sin(2 * np.pi * midi(m) * sg) + 0.3 * np.sin(4 * np.pi * midi(m) * sg)) * np.exp(-sg / 0.12) * np.minimum(1, sg / 0.003)
# drums
nb = int(total / beat) + 1
for q in range(nb):
    s0 = q * beat
    if s0 > total - 2.5:
        break
    j0 = int(s0 * SR); L = int(0.4 * SR)
    if j0 + L >= N:
        break
    sg = np.arange(L) / SR
    if s0 >= drop:
        f = 42 + 90 * np.exp(-sg / 0.035)
        kick[j0:j0 + L] += 0.5 * np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-sg / 0.2)
        if q % 2 == 1:  # clap on 2 and 4
            CL = int(0.18 * SR); nz = rng.standard_normal(CL); cs_ = np.arange(CL) / SR
            cl = (nz - np.convolve(nz, np.ones(4) / 4, 'same')) * (np.exp(-cs_ / 0.05) + 0.6 * np.exp(-np.maximum(0, cs_ - 0.012) / 0.05) * (cs_ > 0.012))
            perc[j0:j0 + CL, 0] += 0.07 * cl; perc[j0:j0 + CL, 1] += 0.07 * cl
    elif s0 >= 2.0 and q % 4 == 0:  # intro heartbeat
        f = 40 + 50 * np.exp(-sg / 0.03)
        kick[j0:j0 + L] += 0.3 * np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-sg / 0.25)
    # hats: 16ths after the drop with accents, 8ths before
    for h in range(4):
        if s0 < drop and h % 2:
            continue
        k0 = int((s0 + h * beat / 4) * SR); HL = int(0.045 * SR)
        if k0 + HL < N:
            nz = rng.standard_normal(HL); nz = nz - np.convolve(nz, np.ones(6) / 6, 'same')
            v = (0.05 if h == 2 else 0.028) * (1 if s0 >= drop else 0.6)
            pan = 0.35 if h % 2 else -0.2
            perc[k0:k0 + HL, 0] += v * (1 - pan) * nz * np.exp(-np.arange(HL) / SR / 0.011)
            perc[k0:k0 + HL, 1] += v * (1 + pan) * nz * np.exp(-np.arange(HL) / SR / 0.011)
# sidechain pump on pads and arps from the kick
pump = np.ones(N)
for q in range(nb):
    s0 = q * beat
    if s0 < drop or s0 > total:
        continue
    j0 = int(s0 * SR); L = min(int(beat * SR), N - j0)
    if L <= 0:
        break
    pump[j0:j0 + L] = np.minimum(pump[j0:j0 + L], 0.45 + 0.55 * (1 - np.exp(-np.arange(L) / SR / 0.09)))
pad = lp_fast(pad, 2200) * pump[:, None]
# stereo ping-pong delay on the arp (dotted 8th)
d = int(beat * 0.75 * SR)
arpL = arp.copy(); arpR = np.zeros(N)
for k in range(1, 5):
    g = 0.45 ** k
    if k % 2:
        arpR[d * k:] += g * arp[:N - d * k]
    else:
        arpL[d * k:] += g * arp[:N - d * k]
arpS = np.stack([arpL, arpR], 1) * pump[:, None]
music = pad + arpS + perc + np.stack([bass + kick, bass + kick], 1)
# reverb: convolve with a decaying-noise impulse (send on pads + arps)
IRL = int(2.2 * SR); ir = rng.standard_normal((IRL, 2)) * np.exp(-np.arange(IRL) / SR / 0.55)[:, None]
send = pad + arpS
n2 = 1 << int(np.ceil(np.log2(N + IRL)))
wet = np.fft.irfft(np.fft.rfft(send, n2, axis=0) * np.fft.rfft(ir, n2, axis=0), n2, axis=0)[:N]
music += 0.25 * wet / max(1e-6, np.abs(wet).max()) * np.abs(send).max()
# swells (reverse-cymbal style) into every beat change, and a riser + impact on the logo
for b in beats[1:]:
    t1 = b['start']; t0 = t1 - 1.1
    r0, r1 = int(t0 * SR), int(t1 * SR)
    if r0 < 0:
        continue
    nz = rng.standard_normal((r1 - r0, 2)); ramp = np.linspace(0, 1, r1 - r0) ** 3
    music[r0:r1] += lp_fast(nz * ramp[:, None], 6000) * 0.05
r0, r1 = int((logo_t - 2.4) * SR), int(logo_t * SR)
nz = rng.standard_normal((r1 - r0, 2)); ramp = np.linspace(0, 1, r1 - r0) ** 2
music[r0:r1] += lp_fast(nz * ramp[:, None], 5000) * 0.12
# ducking under narration
duck = np.full(N, 1.0)
for b in beats:
    s_ = b['start'] + b['pre'] - 0.15; e_ = b['start'] + b['pre'] + b['narr'] + 0.1
    duck[int(s_ * SR):int(e_ * SR)] = 0.4
k = int(0.25 * SR)
cs = np.concatenate([[0], np.cumsum(np.pad(duck, (k // 2, k - k // 2), mode='edge'))])
duck = (cs[k:] - cs[:-k])[:N] / k  # moving average (np.convolve is far too slow at this length)
fade = np.minimum(1, tt / 1.0) * np.minimum(1, np.maximum(0, (total + 0.3 - tt) / 2.5))
music *= (duck * fade)[:, None]
music = np.tanh(music * 1.4) / 1.4  # gentle glue
music *= 0.6 / max(1e-6, np.abs(music).max())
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
L = int(0.7 * SR); s = np.arange(L) / SR
alert = sum(0.22 * np.sin(2 * np.pi * f * s) for f in (1046.5, 1318.5)) * (s < 0.14) * env(L, 0.003, 0.08)
alert += sum(0.22 * np.sin(2 * np.pi * f * s) for f in (784, 987.8)) * (s >= 0.16) * np.exp(-np.maximum(0, s - 0.16) / 0.12)
write(os.path.join(PUB, 'sfx', 'alert.wav'), alert)
L = int(0.5 * SR); s = np.arange(L) / SR
sweep = 0.25 * np.sin(2 * np.pi * np.cumsum(600 + 2400 * (s / s[-1]) ** 2) / SR) * np.sin(np.pi * s / s[-1])
write(os.path.join(PUB, 'sfx', 'scan.wav'), sweep)
L = int(0.06 * SR); s = np.arange(L) / SR
click = lowpass(rng.standard_normal(L), 5000) * env(L, 0.0005, 0.006) * 0.8 + 0.3 * np.sin(2 * np.pi * 2200 * s) * env(L, 0.0005, 0.01)
write(os.path.join(PUB, 'sfx', 'click.wav'), click)
L = int(1.4 * SR); s = np.arange(L) / SR
succ = np.zeros(L)
for k, fq in enumerate((659.3, 830.6, 987.8, 1318.5)):
    o = int(k * 0.08 * SR); ss = s[: L - o]
    succ[o:] += 0.2 * np.sin(2 * np.pi * fq * ss) * env(L - o, 0.003, 0.4)
write(os.path.join(PUB, 'sfx', 'success.wav'), succ)
print('audio ok')
