import glob, threading
from lib import *
E = os.environ; CORE = int(E.get('CORE') or 0); RAM = int(E.get('RAM') or 0); HEAP = E.get('HEAP', ''); TV = E.get('TV') == '1'; USERS = E.get('USERS_', 'small large').split()
RES = {}
def rec(k, v): RES[k] = v; say('RESULT', k, '=', v)
def coremark(): o = sh('/data/local/tmp/coremark 0x0 0x0 0x66 0 7 1 2000', 300); m = re.search(r'Iterations/Sec\s*:\s*([\d.]+)', o); return float(m[1]) if m else (say('coremark?', o[-300:]), 0)[1]
def throttle(part):
    p = max(run('pgrep qemu-system').stdout.split(), key=lambda x: len(os.listdir(f'/proc/{x}/task')))
    def used(): return {t: sum(map(int, open(f'/proc/{p}/task/{t}/stat').read().rsplit(')', 1)[1].split()[11:13])) for t in os.listdir(f'/proc/{p}/task')}
    c = int(sh('nproc 2>/dev/null || grep -c ^processor /proc/cpuinfo') or 4); a = used(); sh(f'for i in $(seq {c}); do (timeout 4 sh -c "while :; do :; done" &) ; done; sleep 4.5'); b = used()
    v = sorted(b, key=lambda t: a.get(t, 0) - b[t])[:c]; say('processor threads', [(open(f'/proc/{p}/task/{t}/comm').read().strip(), b[t] - a.get(t, 0)) for t in sorted(b, key=lambda t: a.get(t, 0) - b[t])[:c + 2]])
    run('sudo sh -c "echo +cpu > /sys/fs/cgroup/cgroup.subtree_control; mkdir -p /sys/fs/cgroup/bench"'); r = run(f'sudo sh -c "echo {p} > /sys/fs/cgroup/bench/cgroup.procs"'); e = r.stderr
    for i, t in enumerate(v):
        d = f'/sys/fs/cgroup/bench/c{i}'; e += run(f'sudo sh -c "mkdir -p {d}; echo threaded > {d}/cgroup.type"').stderr + run('sudo sh -c "echo +cpu > /sys/fs/cgroup/bench/cgroup.subtree_control"').stderr + run(f'sudo sh -c "echo {t} > {d}/cgroup.threads; echo {max(1000, int(10000 * part))} 10000 > {d}/cpu.max"').stderr
    say('limited', len(v), 'processor threads to', round(part, 3), e.strip()[:400])
WH = [0, 0]
def swipe(n, up=True, ms=250):
    if not WH[0]: WH[:] = map(int, re.findall(r'(\d+)x(\d+)', sh('wm size'))[-1])
    W, H = WH
    if sh('dumpsys window displays | grep -m1 cur=').find(f'cur={H}x{W}') >= 0: W, H = H, W
    a, b = (int(H * .78), int(H * .25)) if up else (int(H * .3), int(H * .85))
    for _ in range(n): sh(f'input swipe {W // 2} {a} {W // 2} {b} {ms}'); time.sleep(.5)
def frames(name, f): bench('frames0'); time.sleep(.5); f(); time.sleep(1); bench('frames|' + name); r = log.wait('frames ' + name, 20); rec('frames ' + name, r[1].split(' ', 2)[2] if r else None)
def move(down, n):   # a remote held down, or a thumb
    if TV: sh('; '.join([f'input keyevent {20 if down else 19}'] * n), 120)
    else: swipe(max(3, n // 3), down)
def again():
    time.sleep(3); stop(); time.sleep(1); log.clear(); t = uptime(); start(); log.wait('home-shown', 150, t); m = [(y, x) for y, x in log.marks() if y >= t]; q = {x.split(' ')[0]: (y, x) for y, x in reversed(m)}
    if 'activity' not in q: return None
    p = q['activity'][0] - max(0, int(q['activity'][1].split('=')[1])); return {k: q[k][0] - p for k in ('activity', 'cache-read', 'built', 'home-shown') if k in q}
setup(); sh('settings put global development_settings_enabled 1')
adb('push', '/tmp/native/.', '/data/local/tmp/'); sh('chmod 755 /data/local/tmp/coremark /data/local/tmp/hog')
if HEAP:
    a, b = HEAP.split('/'); sh(f'setprop dalvik.vm.heapgrowthlimit {a}; setprop dalvik.vm.heapsize {b}; stop; start'); time.sleep(25)
    for _ in range(60):
        if 'Physical size' in sh('wm size') and sh('getprop init.svc.bootanim').strip() == 'stopped': break
        time.sleep(2)
    time.sleep(15); sh('input keyevent 82; svc power stayon true')
    say('heap now', sh('getprop dalvik.vm.heapgrowthlimit; getprop dalvik.vm.heapsize').split())
sh('wm size'); time.sleep(1)
if E.get('SIZE'): sh(f"wm size {E['SIZE']}; wm density {E['DENSITY']}")
time.sleep(20); full = max(coremark() for _ in range(3)); rec('coremark full', round(full))
if RAM:
    tot = int(re.search(r'\d+', sh('cat /proc/meminfo | head -1'))[0]) // 1024; hog = tot - RAM
    if hog > 60: say(sh(f'/data/local/tmp/hog {hog}', 60).strip()); time.sleep(10)
    say('memory', tot, 'MB, taken away', max(0, hog)); say(sh('cat /proc/meminfo | head -3').replace('\n', ' '))
if CORE and full > CORE * 1.05: throttle(CORE / full); rec('coremark limited', round(coremark()))
time.sleep(5)
a = []; stop()
for i in range(4): log.clear(); o = start(); m = re.search(r'TotalTime: (\d+)', o); a.append(int(m[1]) if m else -1); time.sleep(3); stop()
rec('start empty ms (first draw)', a); check_crash('empty start')
for u in USERS:
    say('=====', u); sh(f'pm clear {PKG}'); sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS'); r = signin(u); marks = dict((x.split(' ')[0], t) for t, x in reversed(log.marks()))
    if check_crash('sign in ' + u) or not r: say('sign in failed', [x for _, x in log.marks()][-6:]); bench('state'); time.sleep(2); say(log.marks()[-1:]); continue
    s = marks['signin']; rec(u + ' sign in ms', {k: marks[k] - s for k in ('downloaded', 'saved', 'built', 'home-shown', 'home-rows') if k in marks}); say([x for _, x in log.marks() if x.startswith('heap')]); time.sleep(12); rec(u + ' memory after sign in MB', mem(u))
    # opening it again
    a = []
    for i in range(5):
        a.append(again())
    rec(u + ' open again ms', a); check_crash('open again')
    bench('notour'); time.sleep(12); rec(u + ' memory at home MB', mem('home'))
    if TV: key(20, 20)
    frames(u + ' home', lambda: (move(True, 14), move(False, 14)))
    def pages(p): bench('page|' + p); r = log.wait({'MOVIES': 'browse', 'SERIES': 'browse', 'LIVE': 'live', 'GUIDE': 'guide'}[p] + ' ms', 40, uptime() - 300); time.sleep(2.5); return int(r[1].split('=')[1]) if r else None
    x = {}
    for p in ('MOVIES', 'SERIES', 'LIVE', 'GUIDE', 'MOVIES', 'LIVE'): x.setdefault(p, []).append(pages(p))
    rec(u + ' change page ms', x)
    for p in ('MOVIES', 'LIVE', 'GUIDE'):
        pages(p); time.sleep(1)
        if TV: key(20, 20)
        frames(f'{u} {p.lower()}', lambda: (move(True, 18), move(False, 9)))
    check_crash('scrolling'); x = {}
    for w in ('test', 'silent river', 'zzxqy', 'anna berg12', 'channel 44'): t = uptime(); bench('query|' + w); r = log.wait('search ms', 60, t - 300); x[w] = int(r[1].split('=')[1]) if r else None; time.sleep(1)
    rec(u + ' search ms (180 of it is waiting)', x); bench('closeall'); time.sleep(1); check_crash('search'); rec(u + ' memory after use MB', mem('used'))
    # watching
    def go(k, wait=25): t = uptime(); bench('play|' + k); r = log.wait('first-frame|player-error', wait, t - 500); m = [(a, y) for a, y in log.marks() if a > t - 500]; o = next((a for a, y in m if y == 'player-open'), None); return (r[0] - t if r else None, [y[:70] for _, y in m][-8:])
    if u == USERS[-1]:
        r = go('live:1'); rec('first live channel ms', r[0]); time.sleep(6); z = []
        for i in range(8):
            t = uptime(); key(20 if i % 2 == 0 else 19, wait=0); l = log.wait('load', 10, t - 200); f = log.wait('first-frame', 20, t - 200) if l else None; z.append(f[0] - l[0] if f else None); time.sleep(3)
        rec('change channel ms (load to picture)', z); rec('memory live MB', mem('live')); check_crash('live'); key(4); time.sleep(3)
        r = go('movie:1'); rec('film ms', r[0]); time.sleep(5); key(4); key(4); time.sleep(3)
        r = go('movie:5', 60); rec('film of 40 Mbit/s ms', r[0])
        for i in range(4): time.sleep(12); say(mem('big film'))
        say([y for _, y in log.marks()][-6:]); check_crash('big film'); say('still running:', bool(pid())); key(4); key(4); time.sleep(3)
    log.clear(); bench('gc'); time.sleep(3); t = uptime(); bench('refresh'); r = log.wait('refreshed', 300, t - 200); _ = [say('  log', y[:220]) for y in adb('logcat', '-d', '-b', 'all', '-v', 'time').splitlines() if re.search('OutOfMemory|am_proc_died|am_kill|lowmemorykiller|has died|Killing', y) and 'streamme' in y][-6:] if not pid() else 0; rec(u + ' update of the library ms', r[0] - t if r else None); say('still running:', bool(pid())); say([y for _, y in log.marks() if 'heap' in y]); check_crash('refresh')
    say('killed by Android:', len(re.findall(r'(?i)kill.*app\.streamme|lowmemorykiller.*streamme', adb('logcat', '-d')))); stop()
# the same with the trial changes: names read on every core, and search without patterns
if E.get('TRIAL') == '1':
    u = USERS[-1]
    for on in (0, 1):
        sh(f'pm clear {PKG}'); r = signin(u, on == 1); marks = dict((x.split(' ')[0], t) for t, x in reversed(log.marks())); k0 = marks.get('signin', 0)
        rec(f'{u} trial={on} sign in ms', {k: marks[k] - k0 for k in ('downloaded', 'saved', 'built', 'home-shown') if k in marks}); time.sleep(8); x = {}
        for w in ('test', 'silent river', 'zzxqy', 'silent'): t = uptime(); bench('query|' + w); r = log.wait('search ms', 90, t - 300); x[w] = int(r[1].split('=')[1]) if r else None; time.sleep(1)
        rec(f'{u} trial={on} search ms', x); check_crash('trial')
print('JSON', json.dumps({'name': E.get('NAME'), 'res': RES}), flush=True)
