"""Narration per beat with local Kokoro-82M (Apache-2.0). Writes out/narr/<id>.wav and out/narration.json.
    <python with kokoro_onnx> tools/video/narrate.py [voice] [speed] [models_dir]"""
import json, os, re, subprocess, sys
import soundfile as sf
from kokoro_onnx import Kokoro

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out', 'narr'); os.makedirs(OUT, exist_ok=True)
VOICE = sys.argv[1] if len(sys.argv) > 1 else 'af_heart'
SPEED = float(sys.argv[2]) if len(sys.argv) > 2 else 1.1
MODELS = sys.argv[3]
k = Kokoro(os.path.join(MODELS, 'kokoro-v1.0.onnx'), os.path.join(MODELS, 'voices-v1.0.bin'))
SAY = [(re.compile(r'\bSOL\b'), 'sol'), (re.compile(r'\bpump fun\b', re.I), 'pump dot fun'), (re.compile(r'\bDexScreener\b'), 'Dex Screener'),
       (re.compile(r'\bSKR\b'), 'S K R'), (re.compile(r'\bTailcheck\b'), 'Tail check'), (re.compile(r'\bCoinGecko\b'), 'Coin Gecko')]
TRIM = 'silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.05'
res = {}
for b in json.load(open(os.path.join(HERE, 'script.json'), encoding='utf-8'))['beats']:
    text = b['narration']
    for p, r in SAY: text = p.sub(r, text)
    samples, sr = k.create(text, voice=VOICE, speed=SPEED, lang='en-us')
    raw = os.path.join(OUT, b['id'] + '.raw.wav'); fin = os.path.join(OUT, b['id'] + '.wav')
    sf.write(raw, samples, sr)
    subprocess.run(['ffmpeg', '-y', '-v', 'error', '-i', raw, '-af', f'{TRIM},areverse,{TRIM},areverse,aresample=48000', '-ac', '1', fin], check=True)
    os.remove(raw)
    d = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', fin], capture_output=True, text=True).stdout)
    res[b['id']] = {'file': fin, 'seconds': d}
    print(f"{b['id']:12} {d:5.2f}s")
json.dump(res, open(os.path.join(HERE, 'out', 'narration.json'), 'w'), indent=1)
print('total', round(sum(v['seconds'] for v in res.values()), 1))
