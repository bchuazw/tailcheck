"""Records demo scenes from the emulator with adb screenrecord, driving the UI through uiautomator.
    python tools/video/rec.py <scene id> [<scene id> ...]      (see SCENES)
Each scene is saved to tools/video/out/rec/<id>.mp4."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

ADB = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out', 'rec'); os.makedirs(OUT, exist_ok=True)
HIGH = os.environ.get('HIGH_MINT', '')
POOL = os.environ.get('HIGH_POOL', '')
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


def find(pattern, tries=6):
    pat = re.compile(pattern, re.I)
    for _ in range(tries):
        hit = [n for n in nodes() if n[0] and pat.search(n[0])]
        if hit:
            return hit[0][1], hit[0][2]
        time.sleep(1)
    print('  not found:', pattern)
    return None


def at(x, y):
    adb('shell', 'input', 'tap', str(x), str(y))


def tap(pattern, tries=6):
    p = find(pattern, tries)
    if p:
        at(*p)
    return bool(p)


def swipe(y1, y2, ms=900):
    adb('shell', 'input', 'swipe', '540', str(y1), '540', str(y2), str(ms))


def link(uri, pkg='com.tailcheck'):
    adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', uri, pkg)


def text(s):
    adb('shell', 'input', 'text', s)


def key(k):
    adb('shell', 'input', 'keyevent', str(k))


def wait(s):
    time.sleep(s)


def home_app(tab=None):
    """Bring the app to the front on a tab, from a clean in-app state."""
    adb('shell', 'am', 'start', '-n', 'com.tailcheck/.MainActivity', '-f', '0x10008000')  # NEW_TASK | CLEAR_TASK
    wait(3)
    for _ in range(3):  # back out of any detail screen
        if find('^(Check|Radar|Watchlist|Wallet)$', 1):
            break
        key(4); wait(1)
    if tab:
        tap(f'^{tab}$'); wait(2)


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
        for _ in range(20):
            if 'screenrecord' not in adb('shell', 'ps', '-A'):
                break
            time.sleep(0.5)
        time.sleep(1.0)
        dst = os.path.join(OUT, self.sid + '.mp4')
        subprocess.run([ADB, 'pull', self.remote, dst], capture_output=True)
        print(self.sid, 'saved', os.path.getsize(dst) if os.path.exists(dst) else 'MISSING')


def b01():  # GeckoTerminal pool page in Chrome -> Share -> Check with Tailcheck
    link(f'https://www.geckoterminal.com/solana/pools/{POOL}' if POOL else f'https://www.geckoterminal.com/solana/tokens/{HIGH}', 'com.android.chrome'); wait(10)
    tap('^Not Now$', 1)
    with Rec('b01-hook'):
        wait(3.0); at(1017, 209); wait(1.5); tap('^Share'); wait(3.0)
        tap('^Check with Tailcheck$|^Tailcheck$', 3); wait(9)


def b02():  # scroll the high-risk verdict (reasons with points)
    with Rec('b02-verdict'):
        wait(4); swipe(1600, 1000); wait(4); swipe(1600, 1100); wait(4)


def b03():  # SKR: fair verdict, chart, market
    link(f'tailcheck://token/{SKR}'); wait(7)
    with Rec('b03-fair'):
        wait(4.5); swipe(1700, 900); wait(3); swipe(1800, 800, 1200); wait(3.5)


def b04():  # Check tab -> scan -> from a screenshot
    home_app('Check')
    with Rec('b04-scan'):
        wait(2); tap('^Scan a QR code$'); wait(3); tap('Scan from a screenshot'); wait(2.5); tap('Photo taken on'); wait(6)


def b05():  # share card
    with Rec('b05-share'):
        wait(1); tap('Share verdict'); wait(4.5)
    key(4)


def b06():  # radar
    home_app('Radar')
    with Rec('b06-radar'):
        wait(4); swipe(1700, 1200); wait(1.5); tap('^(New pools|Just launched)$'); wait(4)


def b07():  # watchlist -> test alert -> widget -> quick settings tile -> scanner
    home_app('Watchlist')
    with Rec('b07-watch'):
        wait(2); tap('Alert settings'); wait(1.5); tap('Send a test alert'); wait(3.5); tap('^Cancel$'); wait(1)
        key(3); wait(3.5)
        adb('shell', 'cmd', 'statusbar', 'expand-settings'); wait(2.5); tap('^Check token'); wait(7)


def b08():  # look up a public wallet (mainnet, disconnected)
    home_app('Wallet')
    with Rec('b08-wallet'):
        wait(1.5); tap('Wallet address'); text(LOOKUP); key(66); wait(8); swipe(1700, 1100); wait(2.5)


def b09a():  # devnet: Connect wallet with Sign In With Solana
    home_app('Wallet')
    tap('Close this wallet', 1); wait(1)
    with Rec('b09a-connect'):
        wait(1.5); tap('^Connect wallet$|^Connect with Seeker$'); wait(3.5); tap('^SIGN IN$'); wait(7)


def b09b():  # devnet: clean up -> approve -> done
    home_app('Wallet')
    tap('^Refresh$', 2); wait(6)
    with Rec('b09b-reclaim'):
        wait(1.5); tap('^Clean up$'); wait(2.5); swipe(1500, 1000, 700); wait(1.2); tap(r'^\$TEST$', 2); wait(1.5); tap('^Reclaim ~'); wait(5)
        tap('^AUTHORIZE$'); wait(3); tap('SEND TRANSACTION TO CLUSTER'); wait(12)


SCENES = {'b01': b01, 'b02': b02, 'b03': b03, 'b04': b04, 'b05': b05, 'b06': b06, 'b07': b07, 'b08': b08,
          'b09a': b09a, 'b09b': b09b}


def v01():
    b01()
    os.replace(os.path.join(OUT, 'b01-hook.mp4'), os.path.join(OUT, 'v01-hook.mp4'))


def v02():  # verdict scroll, then explain a word
    with Rec('v02-verdict'):
        wait(3.5); swipe(1600, 1100); wait(3); tap('Explain', 2); wait(4); key(4); wait(1.5)


def v03():  # search a name -> copycat -> check the real one
    home_app('Check')
    with Rec('v03-copycat'):
        wait(1); tap('Paste an address or link'); text('bonk'); wait(5); key(4); wait(1)
        tap('Copycat'); wait(8); tap('Check the real one'); wait(8)


def v03s():  # search "skr" -> the copycat named "Seeker" -> check the real SKR
    home_app('Check')
    with Rec('v03s-copycat'):
        wait(1); tap('Address, link, or a name|Paste an address or link'); text('skr'); wait(5); key(4); wait(1.5)
        tap('Copycat'); wait(8); swipe(1500, 1150, 900); wait(2.5); swipe(1150, 1500, 900); wait(1.5)
        tap('Check the real one'); wait(8)


def v04():  # exit check on the real BONK
    link('tailcheck://token/DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263'); wait(8)
    with Rec('v04-exit'):
        wait(1.5); swipe(1800, 900, 1100); wait(1.5); swipe(1600, 1100); wait(1.5); tap('^Details'); wait(4)


def v05():
    b04()
    os.replace(os.path.join(OUT, 'b04-scan.mp4'), os.path.join(OUT, 'v05-scan.mp4'))


def v06():
    b06()
    os.replace(os.path.join(OUT, 'b06-radar.mp4'), os.path.join(OUT, 'v06-radar.mp4'))


def v07():
    b07()
    os.replace(os.path.join(OUT, 'b07-watch.mp4'), os.path.join(OUT, 'v07-watch.mp4'))


def v08():  # 3 rules card + the 2-minute guide
    home_app('Check')
    with Rec('v08-beginner'):
        wait(1.5); swipe(1500, 1100); wait(1)
        if not find('Check the exact address', 1):
            tap('3 rules to avoid scams', 2)
        wait(4.5); swipe(700, 1600); wait(1)
        tap('Help and info', 2); wait(1.5); tap('Crypto safety basics', 2)
        wait(3)
        adb('shell', 'input', 'swipe', '900', '1100', '150', '1100', '300'); wait(2.5)
        adb('shell', 'input', 'swipe', '900', '1100', '150', '1100', '300'); wait(2.5)


def v06n():  # 1.3.2 Radar: trending (high risk hidden) -> Seeker tab -> open a fake SKR
    home_app('Radar')
    tap('^Trending$', 2); wait(5)
    with Rec('v06n-radar'):
        wait(2.5); swipe(1700, 1100, 900); wait(1.5); swipe(1100, 1700, 900); wait(1.5)
        at(905, 485); wait(6.5)              # Seeker tab
        at(540, 1560); wait(4.5)             # the first fake SKR
        swipe(1500, 1250, 700); wait(1.2); swipe(1250, 1500, 700); wait(2)


SCENES.update({'v03s': v03s, 'v01': v01, 'v02': v02, 'v03': v03, 'v04': v04, 'v05': v05, 'v06': v06, 'v07': v07, 'v08': v08, 'v06n': v06n})

if __name__ == '__main__':
    for s in sys.argv[1:]:
        SCENES[s]()
