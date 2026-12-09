"""Builds the demo video: phone footage on the left, title + caption on the right, local narration.
    python tools/video/assemble.py            -> tools/video/out/tailcheck-demo.mp4"""
import json, os, subprocess
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out')
REC = os.path.join(OUT, 'rec')
TMP = os.path.join(OUT, 'build'); os.makedirs(TMP, exist_ok=True)
W, H, FPS = 1920, 1080, 30
INK, PANEL, MINT, TEXT, MID = (11, 15, 20), (26, 34, 48), (61, 220, 151), (241, 245, 249), (154, 167, 184)
script = {b['id']: b for b in json.load(open(os.path.join(HERE, 'script.json'), encoding='utf-8'))['beats']}
narr = json.load(open(os.path.join(OUT, 'narration.json')))

# Per beat: list of (clip, start, end) segments and a speed factor (>1 = faster).
SEG = {
    'v01-hook': ([('v01-hook', 2.0, 16.0)], 1.3),
    'v02-verdict': ([('v02-verdict', 0.5, 15.1)], 1.0),
    'v03-copycat': ([('v03-copycat', 4.5, 13.5), ('v03-copycat', 14.0, 18.0)], 1.0),
    'v04-exit': ([('v04-exit', 0.5, 10.5)], 1.05),
    'v05-scan': ([('v05-scan', 5.5, 7.0), ('v05-scan', 10.5, 17.9)], 1.38),
    'v06-radar': ([('v06-radar', 0.5, 10.5)], 1.35),
    'v07-watch': ([('v07-watch', 0.5, 4.5), ('v07-watch', 5.5, 10.0), ('v07-watch', 15.5, 18.5), ('v07-watch', 19.5, 25.5)], 1.6),
    'v08-beginner': ([('v08-beginner', 3.0, 7.5), ('v08-beginner', 18.0, 28.5)], 1.4),
    'v09-wallet': ([('b09a-connect', 3.5, 11.7), ('b09b-reclaim', 2.0, 7.0), ('b09b-reclaim', 19.5, 26.0), ('b09c-done', 0.5, 4.5)], 1.6),
}


def font(size, bold=False):
    for f in (['C:/Windows/Fonts/segoeuib.ttf'] if bold else ['C:/Windows/Fonts/segoeui.ttf']) + ['C:/Windows/Fonts/arial.ttf']:
        try:
            return ImageFont.truetype(f, size)
        except OSError:
            pass
    return ImageFont.load_default()


def wrap(d, text, f, width):
    lines = []
    for para in text.split('\n'):
        line = ''
        for word in para.split(' '):
            t = (line + ' ' + word).strip()
            if d.textlength(t, font=f) <= width:
                line = t
            else:
                lines.append(line); line = word
        lines.append(line)
    return lines


def card(beat_id, n, phone=True):
    b = script[beat_id]
    img = Image.new('RGB', (W, H), INK)
    d = ImageDraw.Draw(img)
    if phone:
        d.rounded_rectangle([170, 22, 170 + 486 + 24, 22 + 1036], radius=44, fill=PANEL)
    x = 760 if phone else 200
    tw = W - x - 160
    d.text((x, 300), f'{n:02d}', font=font(30, True), fill=MINT)
    y = 350
    for line in wrap(d, b['title'], font(76, True), tw):
        d.text((x, y), line, font=font(76, True), fill=TEXT); y += 92
    y += 24
    for line in wrap(d, b['caption'], font(40), tw):
        d.text((x, y), line, font=font(40), fill=MID); y += 56
    d.ellipse([x, H - 92, x + 22, H - 70], fill=MINT)
    d.text((x + 36, H - 100), 'Tailcheck  ·  Powered by CoinGecko API  ·  Solana Seeker', font=font(28), fill=MID)
    p = os.path.join(TMP, beat_id + '.png'); img.save(p)
    return p


def run(args):
    subprocess.run(['ffmpeg', '-y', '-v', 'error', *args], check=True)


def beat_video(beat_id, n):
    bg = card(beat_id, n, phone=beat_id in SEG)
    voice = narr[beat_id]['file']
    vlen = narr[beat_id]['seconds']
    out = os.path.join(TMP, beat_id + '.mp4')
    if beat_id in SEG:
        segs, speed = SEG[beat_id]
        parts = []
        for i, (clip, s, e) in enumerate(segs):
            pth = os.path.join(TMP, f'{beat_id}-{i}.mp4')
            run(['-ss', str(s), '-to', str(e), '-i', os.path.join(REC, clip + '.mp4'),
                 '-vf', f'fps={FPS},scale=486:1080:force_original_aspect_ratio=decrease,pad=486:1080:(ow-iw)/2:(oh-ih)/2:color=0x1A2230,setsar=1,setpts=PTS/{speed}',
                 '-an', '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '18', pth])
            parts.append(pth)
        lst = os.path.join(TMP, beat_id + '-parts.txt')
        open(lst, 'w').write(''.join(f"file '{p.replace(os.sep, '/')}'\n" for p in parts))
        phone = os.path.join(TMP, beat_id + '-phone.mp4')
        run(['-f', 'concat', '-safe', '0', '-i', lst, '-c', 'copy', phone])
        plen = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', phone], capture_output=True, text=True).stdout)
        dur = max(vlen + 0.7, plen)
        run(['-loop', '1', '-i', bg, '-i', phone, '-i', voice,
             '-filter_complex', f'[1:v]tpad=stop_mode=clone:stop_duration=30[p];[0:v][p]overlay=182:-0:shortest=0,trim=0:{dur:.2f},setpts=PTS-STARTPTS,format=yuv420p[v];'
                                f'[2:a]adelay=300|300,apad,atrim=0:{dur:.2f}[a]',
             '-map', '[v]', '-map', '[a]', '-r', str(FPS), '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '18',
             '-c:a', 'aac', '-b:a', '192k', '-ar', '48000', '-ac', '2', out])
    else:
        dur = vlen + (2.2 if beat_id == 'v11-close' else 1.0)
        run(['-loop', '1', '-i', bg, '-i', voice,
             '-filter_complex', f'[0:v]trim=0:{dur:.2f},setpts=PTS-STARTPTS,format=yuv420p[v];[1:a]adelay=300|300,apad,atrim=0:{dur:.2f}[a]',
             '-map', '[v]', '-map', '[a]', '-r', str(FPS), '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '18',
             '-c:a', 'aac', '-b:a', '192k', '-ar', '48000', '-ac', '2', out])
    print(f'{beat_id:14} {dur:5.1f}s')
    return out


def main():
    order = list(script)
    outs = [beat_video(b, i + 1) for i, b in enumerate(order)]
    lst = os.path.join(TMP, 'all.txt')
    open(lst, 'w').write(''.join(f"file '{p.replace(os.sep, '/')}'\n" for p in outs))
    final = os.path.join(OUT, 'tailcheck-demo.mp4')
    run(['-f', 'concat', '-safe', '0', '-i', lst, '-c:v', 'libx264', '-preset', 'medium', '-crf', '20', '-c:a', 'aac', '-b:a', '192k',
         '-movflags', '+faststart', final])
    d = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', final], capture_output=True, text=True).stdout)
    print('final', final, f'{d:.1f}s')


if __name__ == '__main__':
    main()
