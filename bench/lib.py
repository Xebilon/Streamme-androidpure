import base64, json, os, re, statistics as st, subprocess, sys, time, urllib.request, xml.etree.ElementTree as ET
PKG = 'app.streamme'; HOST = 'http://10.0.2.2:8099'
def run(c, t=60):
    try: return subprocess.run(c, shell=isinstance(c, str), capture_output=True, text=True, timeout=t, errors='replace')
    except subprocess.TimeoutExpired: return subprocess.CompletedProcess(c, 124, '', 'timeout')
def adb(*a, t=60): return run(['adb', *a], t).stdout
def sh(c, t=60): return run(['adb', 'shell', c], t).stdout.replace('\r', '')
def say(*a): print('>>', *a, flush=True)
def ctl(**k): return json.load(urllib.request.urlopen('http://127.0.0.1:8099/ctl?' + '&'.join(f'{a}={b}' for a, b in k.items())))
def bench(x): sh(f"am broadcast -a app.streamme.BENCH -p {PKG} --es x '{x}'")
class Log:
    """everything the app writes with the BENCH tag, plus crashes"""
    def clear(self): adb('logcat', '-c')
    def marks(self): return [(int(m[1]), m[2]) for m in re.finditer(r'BENCH\s*(?:\(\s*\d+\))?:\s+(\d+) (.*)', adb('logcat', '-d', '-v', 'brief', '-s', 'BENCH:I'))]
    def wait(self, what, t=60, after=0):
        end = time.time() + t
        while time.time() < end:
            for a, x in self.marks():
                if a > after and re.search(what, x): return a, x
            time.sleep(.4)
        return None
    def crashes(self):
        o = adb('logcat', '-d', '-b', 'crash', '-v', 'brief'); return [l.split('): ', 1)[-1] for l in o.splitlines() if 'E/AndroidRuntime' in l or 'F/DEBUG' in l or 'F/libc' in l]
log = Log()
def uptime(): return int(float(sh('cat /proc/uptime').split()[0]) * 1000)
def check_crash(where):
    c = log.crashes()
    if c and 'streamme' not in ' '.join(c): adb('logcat', '-b', 'crash', '-c'); return False   # another app
    if c: say('CRASH', where, '|', ' / '.join(x.strip() for x in c[:26])[:3400]); adb('logcat', '-b', 'crash', '-c')
    return bool(c)
def ui():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml', 40); x = sh('cat /sdcard/u.xml')
        if x.startswith('<?xml'):
            out = []
            for n in ET.fromstring(x).iter('node'):
                b = list(map(int, re.findall(r'\d+', n.get('bounds'))));
                if len(b) == 4 and (n.get('text') or n.get('content-desc')): out.append(((n.get('text') or n.get('content-desc')).strip(), (b[0] + b[2]) // 2, (b[1] + b[3]) // 2, n.get('focused') == 'true', b))
            bad = [n for n in out if "isn't responding" in n[0]]
            if bad:
                c = [n for n in out if n[0] in ('Close app', 'Wait')]
                if 'StreamMe' in bad[0][0]: print('>> ANR', bad[0][0], flush=True)
                if c: sh(f'input tap {c[0][1]} {c[0][2]}'); time.sleep(1.5); continue
            return out
        time.sleep(1)
    return []
def texts(): return [x[0] for x in ui()]
def find(what, nodes=None):
    nodes = ui() if nodes is None else nodes
    for f in (lambda t: t == what, lambda t: t.lower().startswith(what.lower()), lambda t: re.search(what, t, re.I)):
        for n in nodes:
            if f(n[0]): return n
def tap(what, wait=1.2, t=6):
    end = time.time() + t
    while True:
        n = find(what)
        if n: sh(f'input tap {n[1]} {n[2]}'); time.sleep(wait); return True
        if time.time() > end: say('   (not found on screen:', what, ')'); return False
        time.sleep(.5)
def key(*k, wait=.25):
    for x in k: sh(f'input keyevent {x}'); time.sleep(wait)
def views():
    """the player's own buttons: id -> (x, y, shown, text)"""
    o = sh(f'dumpsys activity {PKG}/.player.PlayerActivity', 40); out = {}; st = []
    for l in o.splitlines():
        m = re.match(r'( *)([\w.$]+)\{\w+ (\S+) \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(.*)', l)
        if not m: continue
        d = len(m[1]); a, b, c, e = map(int, (m[4], m[5], m[6], m[7]))
        while st and st[-1][0] >= d: st.pop()
        x, y, v = (st[-1][1:] if st else (0, 0, True)); x += a; y += b; v = v and m[3][0] == 'V'; st.append((d, x, y, v)); i = re.search(r'app:id/(\w+)', m[8])
        if i: out[i[1]] = (x + (c - a) // 2, y + (e - b) // 2, v)
    return out
def press(i, wait=1.5):
    v = views().get(i)
    if not v or not v[2]:
        key(85, wait=1); v = views().get(i)   # pausing brings the buttons up
    if not v or not v[2]: say('   (no button', i, v, ')'); return False
    sh(f'input tap {v[0]} {v[1]}'); time.sleep(wait); return True
def shot(name, w=360):
    open('/tmp/s.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)
    run(f'ffmpeg -y -loglevel error -i /tmp/s.png -vf scale={w}:-2 -q:v 9 /tmp/s.jpg'); print('PIC', name + '.jpg', base64.b64encode(open('/tmp/s.jpg', 'rb').read()).decode(), flush=True)
def mem(label):
    o = sh(f'dumpsys meminfo {PKG}', 60); g = lambda k: (re.search(k + r':?\s+([\d,]+)', o) or [0, '0'])[1].replace(',', '')
    f = {k: int(g(k)) // 1024 for k in ('Java Heap', 'Native Heap', 'Graphics', 'Code', 'Private Other')}; tot = int(g('TOTAL PSS') if 'TOTAL PSS' in o else g('TOTAL')) // 1024
    a = int((re.search(r'MemAvailable:\s+(\d+)', sh('cat /proc/meminfo')) or re.search(r'MemFree:\s+(\d+)', sh('cat /proc/meminfo')))[1]) // 1024
    say(f'MEM {label}: total {tot} MB', f, f'| free on the device {a} MB'); return tot
def pid(): return sh(f'pidof {PKG}').strip()
def start(extra=''): return sh(f'am start -W -n {PKG}/.MainActivity {extra}', 120)
def stop(): sh(f'am force-stop {PKG}'); time.sleep(1.5)
def setup():
    adb('root'); time.sleep(3); adb('wait-for-device'); sh('settings put global window_animation_scale 1; svc power stayon true; settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000')
    r = run(['adb', 'install', '-r', '-g', '/tmp/app/app-release.apk'], 300); say('install', (r.stdout + r.stderr).strip()[-120:]); sh('logcat -G 4M')
    say('device: Android', sh('getprop ro.build.version.release').strip(), 'API', sh('getprop ro.build.version.sdk').strip(), sh('uname -m').strip(), '| root:', sh('id -u').strip(), '|', sh('cat /proc/meminfo | head -1').strip(), '| cores', sh('nproc').strip(), '| heap', sh('getprop dalvik.vm.heapgrowthlimit').strip(), '/', sh('getprop dalvik.vm.heapsize').strip(), '|', sh('wm size').strip(), sh('wm density').strip())
def signin(user, trial=False):
    if os.environ.get('STILL'): sh('settings put global animator_duration_scale 0')
    log.clear(); start(); log.wait('activity', 60); time.sleep(3)
    if trial: bench('trial|1')
    for _ in range(3):
        if not pid(): start(); time.sleep(8)
        bench(f'signin|{HOST}|{user}|pass'); r = log.wait('home-shown', 400 if user == 'large' else 300 if user in ('medium', 'real') else 45)
        if r: break
        say('   signing in again'); time.sleep(10)
        print('\n'.join(y[:200] for y in adb('logcat', '-d', '-b', 'all', '-v', 'time').splitlines() if re.search(r'lowmemory|lmkd|OutOfMemory|am_kill|am_proc_died|am_anr|ANR in|Killing|has died|BENCH', y) and ('streamme' in y or 'BENCH' in y or 'OutOf' in y))[-2500:])
    time.sleep(1); bench('notour'); time.sleep(2); return r
