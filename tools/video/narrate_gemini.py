"""Narration per beat with Gemini TTS (voice Charon). Writes out/narr/<id>.wav and out/narration.json.
    python tools/video/narrate_gemini.py <env file with GEMINI_API_KEY> [beat ids...]
Only the listed beats are regenerated (default: all). Requests are spaced out for free-tier limits."""
import base64, json, os, re, subprocess, sys, time, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out', 'narr'); os.makedirs(OUT, exist_ok=True)
MODEL, VOICE = os.environ.get('TTS_MODEL', 'gemini-3.1-flash-tts-preview'), 'Charon'
STYLE = 'Say warmly and confidently, like an upbeat product-launch narrator: '
SAY = [(re.compile(r'\bSOL\b'), 'sol'), (re.compile(r'\bSKR\b'), 'S K R')]
TRIM = 'silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.05'

env = open(sys.argv[1], encoding='utf-8').read()
key = re.search(r'^(?:GEMINI_API_KEY|GOOGLE_API_KEY)\s*=\s*"?([^"\s]+)', env, re.M).group(1)
only = set(sys.argv[2:])
beats = json.load(open(os.path.join(HERE, 'script.json'), encoding='utf-8'))['beats']
meta_path = os.path.join(HERE, 'out', 'narration.json')
meta = json.load(open(meta_path)) if os.path.exists(meta_path) else {}


def tts(text):
    body = {'contents': [{'parts': [{'text': STYLE + text}]}],
            'generationConfig': {'responseModalities': ['AUDIO'], 'speechConfig': {'voiceConfig': {'prebuiltVoiceConfig': {'voiceName': VOICE}}}}}
    url = f'https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent?key={key}'
    for i in range(8):
        try:
            r = json.load(urllib.request.urlopen(urllib.request.Request(url, data=json.dumps(body).encode(), headers={'Content-Type': 'application/json'}), timeout=300))
            return base64.b64decode(r['candidates'][0]['content']['parts'][0]['inlineData']['data'])
        except urllib.error.HTTPError as e:
            if e.code not in (429, 500, 503) or i == 7:
                raise
            time.sleep(20 * (i + 1))


for n, b in enumerate(beats):
    if only and b['id'] not in only:
        continue
    text = b['narration']
    for p, r in SAY:
        text = p.sub(r, text)
    data = tts(text)
    raw = os.path.join(OUT, b['id'] + '.raw.wav'); fin = os.path.join(OUT, b['id'] + '.wav')
    if data[:4] == b'RIFF':
        open(raw, 'wb').write(data)
    else:  # raw 24 kHz 16-bit PCM
        import wave
        with wave.open(raw, 'wb') as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000); w.writeframes(data)
    subprocess.run(['ffmpeg', '-y', '-v', 'error', '-i', raw, '-af', f'{TRIM},areverse,{TRIM},areverse,aresample=48000', '-ac', '1', fin], check=True)
    os.remove(raw)
    d = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', fin], capture_output=True, text=True).stdout)
    meta[b['id']] = {'file': fin, 'seconds': d}
    json.dump(meta, open(meta_path, 'w'), indent=1)
    print(f"{b['id']:13} {d:5.2f}s", flush=True)
    time.sleep(8)
print('total', round(sum(v['seconds'] for v in meta.values()), 1))
