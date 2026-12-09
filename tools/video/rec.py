"""Records demo scenes from the emulator with adb screenrecord, driving the UI through uiautomator.
    python tools/video/rec.py <scene id> [<scene id> ...]      (see SCENES)
Each scene is saved to tools/video/out/rec/<id>.mp4."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

ADB = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out', 'rec'); os.makedirs(OUT, exist_ok=True)
HIGH = os.environ.get('HIGH_MINT', '')
LOOKUP = os.environ.get('LOOKUP_WALLET', 'GCzJbpf16dGd4SNbJKd7SjFKW4gXp7xEHbUd9j8F1B9n')
SKR = 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3'


def adb(*a):
    return subprocess.run([ADB, *a], capture_output=True).stdout.decode('utf-8', 'replace')


def nodes():
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    x = adb('shell', 'cat', '/sdcard/ui.xml')
    x = x[x.find('<?xml'):]
    out = []
    for n in ET.fromstring(x).iter('node'):
        b = list(map(int, re.findall(r'\d+', n.get('bounds', ''))))
        if len(b) == 4:
            out.append((n.get('text', '') or n.get('content-desc', ''), (b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    return out


def at(x, y):
    adb('shell', 'input', 'tap', str(x), str(y))


def tap(pattern, tries=6):
    pat = re.compile(pattern, re.I)
    for _ in range(tries):
        hit = [n for n in nodes() if n[0] and pat.search(n[0])]
        if hit:
            adb('shell', 'input', 'tap', str(hit[0][1]), str(hit[0][2]))
            return True
        time.sleep(1)
    print('  not found:', pattern)
    return False


def swipe(y1, y2, ms=900):
    adb('shell', 'input', 'swipe', '540', str(y1), '540', str(y2), str(ms))


def link(uri, pkg='com.tailcheck'):
    adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', uri, pkg)


def text(s):
    adb('shell', 'input', 'text', s)


def wait(s):
    time.sleep(s)


class Rec:
    def __init__(self, sid):
        self.sid = sid
        self.remote = f'/sdcard/tc_{sid}.mp4'

    def __enter__(self):
        adb('shell', 'rm', '-f', self.remote)
        self.p = subprocess.Popen([ADB, 'shell', 'screenrecord', '--bit-rate', '10000000', self.remote])
        time.sleep(1.2)
        return self

    def __exit__(self, *exc):
        time.sleep(0.6)
        adb('shell', 'pkill', '-INT', 'screenrecord')
        self.p.wait(timeout=20)
        for _ in range(20):  # wait until the remote process has finished writing the file
            if 'screenrecord' not in adb('shell', 'ps', '-A'):
                break
            time.sleep(0.5)
        time.sleep(1.0)
        dst = os.path.join(OUT, self.sid + '.mp4')
        subprocess.run([ADB, 'pull', self.remote, dst], capture_output=True)
        print(self.sid, 'saved', os.path.getsize(dst) if os.path.exists(dst) else 'MISSING')


def b01():  # GeckoTerminal page in Chrome -> Share -> Check with Tailcheck
    link(f'https://www.geckoterminal.com/solana/tokens/{HIGH}', 'com.android.chrome'); wait(9)
    tap('^Not Now$', 2)
    with Rec('b01-hook'):
        wait(3.0); at(1017, 209); wait(1.5); at(726, 1309); wait(3.0)
        tap('^Check with Tailcheck$|^Tailcheck$', 3); wait(9)


def b02():  # scroll the high-risk verdict
    with Rec('b02-verdict'):
        wait(4); swipe(1700, 1100); wait(3.5); swipe(1700, 1000); wait(4.5)


def b03():  # SKR: fair verdict, chart, market
    link(f'tailcheck://token/{SKR}'); wait(6)
    with Rec('b03-fair'):
        wait(4.5); swipe(1800, 1000); wait(2.5); swipe(1900, 700, 1200); wait(3.5)


def b04():  # Check tab -> scan -> from a screenshot
    link('tailcheck://check'); wait(2)
    with Rec('b04-scan'):
        wait(2); tap('^Scan a QR code$'); wait(2.5); tap('Scan from a screenshot'); wait(2); tap('Photo taken on'); wait(5)


def b05():  # share card
    with Rec('b05-share'):
        wait(1); tap('Share verdict'); wait(4)
    adb('shell', 'input', 'keyevent', '4')


def b06():  # radar
    link('tailcheck://radar'); wait(1)
    with Rec('b06-radar'):
        wait(4); swipe(1800, 1200); wait(1.5); tap('^New pools$'); wait(3)


def b07():  # watchlist -> test alert -> widget -> quick settings tile
    link('tailcheck://watch'); wait(3)
    with Rec('b07-watch'):
        wait(2); tap('Alert settings'); wait(1.5); tap('Send a test alert'); wait(3); tap('^Save$'); wait(1)
        adb('shell', 'input', 'keyevent', '3'); wait(3)
        adb('shell', 'cmd', 'statusbar', 'expand-settings'); wait(2.5); tap('^Check token'); wait(3)


def b08():  # look up a public wallet
    link('tailcheck://wallet'); wait(2)
    tap('Disconnect', 1)
    with Rec('b08-wallet'):
        wait(1.5); tap('Wallet address'); text(LOOKUP); adb('shell', 'input', 'keyevent', '66'); wait(7); swipe(1800, 1100); wait(2)


SCENES = {'b01': b01, 'b02': b02, 'b03': b03, 'b04': b04, 'b05': b05, 'b06': b06, 'b07': b07, 'b08': b08}

if __name__ == '__main__':
    for s in sys.argv[1:]:
        SCENES[s]()
