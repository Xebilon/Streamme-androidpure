from lib import *
E = os.environ; P = E.get('PART')
import importlib, threading
from slow import limit
def kills(what):
    l = [y for y in adb('logcat', '-d', '-b', 'all', '-v', 'time').splitlines() if re.search(r'lowmemorykiller.*(Killing|limit|Free)|lmkd.*Kill|OutOfMemoryError|am_proc_died', y) and ('streamme' in y or 'limit' in y or 'Free' in y or 'OutOf' in y)]
    say('marks', [y[6:18] + y.split(':', 3)[-1][:60] for y in adb('logcat', '-d', '-s', 'BENCH', '-v', 'time').splitlines() if re.search('signin|downloaded|saved|built|home-|films|activity', y)][:30])
    say('RESULT killed', what, sum('Killing' in y and 'streamme' in y for y in l)); [say('   ', y[:200]) for y in l[-9:]]
if P == 'list':
    setup(); signin('small'); say('--- channel list in the player after another list, with the remote')
    for n in range(2):
        bench('play|live:1'); log.wait('playing', 30); time.sleep(6); key(20, wait=2); key(21, wait=2); shot(f'a{n}'); key(4, wait=1.5); t = uptime(); bench('playfew|live:2'); log.wait('playing', 20, t); time.sleep(6); key(21, wait=2); key(21, wait=2); shot(f'b{n}'); say('alive', bool(pid()), 'crash', check_crash('channel list'))
        key(4, wait=1); key(4, wait=1); start(); time.sleep(3)
    for seed in range(11, 19):
        stop(); start(); time.sleep(6); o = sh(f'monkey -p {PKG} -s {seed} --throttle 40 --pct-syskeys 0 --pct-anyevent 0 --pct-appswitch 3 --pct-nav 25 --pct-majornav 20 -v 3000 2>&1 | grep -E "crash|ANR|Short Msg|Long Msg|Events injected" | tail -6', 400); say('seed', seed, o.strip()[:400], check_crash(f'seed {seed}'))
if P == 'net':
    exec(open('bench/bench.py').read().split('time.sleep(5)\na = []; stop()')[0]); sh(f'cmd package compile -m speed -f {PKG}', 900); start(); time.sleep(6)
    run(['curl', '-s', f'http://127.0.0.1:8099/player_api.php?username=large&password=pass&action=get_vod_streams']); run(['curl', '-s', f'http://127.0.0.1:8099/player_api.php?username=large&password=pass&action=get_series'])
    bench(f'micro|{HOST}'); log.wait('micro done', 1500); [say(y) for _, y in log.marks() if 'micro' in y]
if P == 'low':
    exec(open('bench/bench.py').read().split('time.sleep(5)\na = []; stop()')[0]); u = 'large'
    r = signin(u); say('signed in', r); time.sleep(60); kills('low sign in'); say('RESULT low: a minute later', bool(pid()), [y for _, y in log.marks()][-6:])
    for i in range(3): stop(); time.sleep(2); t = uptime(); start(); r = log.wait('home-shown', 120, t - 300); time.sleep(45); say('RESULT low: open again', r and r[0] - t, 'still there after 45 s:', bool(pid()), [y for _, y in log.marks() if 'heap' in y or 'films' in y][-3:])
    for i in range(3):
        p = pid(); t = uptime(); bench('refresh'); r = log.wait('refreshed|refresh-waits|toast', 900, t - 200); say(i, 'refresh', r, 'process', p, '->', pid()); check_crash('refresh')
        l = [y for y in adb('logcat', '-d', '-b', 'all', '-v', 'time').splitlines() if re.search(r'lowmemory|lmkd|OutOfMemory|am_kill|am_proc_died|am_anr|ANR in|Killing|has died|Clamp|WaitForGcToComplete|Alloc|heap', y) and ('streamme' in y or 'lowmem' in y or 'OutOf' in y or p in y)]; say(len(l), '\n'.join(l[-14:])[:3500])
        say(sh('cat /proc/meminfo | head -5').replace('\n', ' ')); say([y for _, y in log.marks() if 'heap' in y][-3:])
        if pid() != p: start(); log.wait('home-shown', 200, uptime() - 500); time.sleep(20)
    kills('low')
if P == 'watch':
    # memory second by second through the first sign-in, of the old and the new version, each right after installing
    setup(); limit(); w = E.get('USERS_', 'large'); sh(f"echo 'while true; do p=$(pidof {PKG}); u=$(cut -d. -f1 /proc/uptime); echo T $u; grep -E \"RssAnon|RssFile|RssShmem\" /proc/$p/status; grep -E \"MemFree|^Cached|^Shmem:|AnonPages|Dirty|Slab\" /proc/meminfo; sleep 1; done' > /data/local/tmp/w.sh")
    for what in ('release', 'old'):
        sh(f'pm uninstall {PKG}'); run(['adb', 'install', '-r', '-d', f'/tmp/app/app-{what}.apk'], 300); sh('logcat -c')
        pr = subprocess.Popen(['adb', 'shell', 'sh /data/local/tmp/w.sh'], stdout=open('/tmp/w.txt', 'w'), stderr=subprocess.DEVNULL); r = signin('large'); bench('notour'); time.sleep(70); pr.kill(); kills('watch ' + what); say('signed in', r, [(a, y) for a, y in log.marks()][-9:])
        rows = []
        for b in open('/tmp/w.txt').read().split('T ')[1:]:
            q = dict(re.findall(r'(\w+):\s+(\d+) kB', b)); rows.append(b.split()[0] + ' ' + ' '.join(f"{k}={int(q.get(k, 0)) // 1024}" for k in ('RssAnon', 'RssFile', 'RssShmem', 'MemFree', 'Cached', 'Shmem', 'AnonPages', 'Dirty', 'Slab')))
        say('SAMPLES', what, len(rows)); print('\n'.join(rows), flush=True)
if P == 'upd':
    setup(); say('api.github.com from here:', run(['curl', '-s', '-o', '/dev/null', '-w', '%{http_code}', 'https://api.github.com/repos/Xebilon/Streamme-androidpure/releases?per_page=12']).stdout)
    for w in ('release',):
        sh(f'pm uninstall {PKG}'); run(['adb', 'install', '-r', '-g', f'/tmp/app/app-{w}.apk'], 300); sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES allow'); signin('small'); stop(); start(); log.wait('home-shown', 60); time.sleep(12)
        x = texts(); say('RESULT upd', w, 'window:', any('NEW VERSION' in y.upper() for y in x), x[:6]); shot(f'{w}-window', 400); tap('^Install$', wait=3); say('   ', texts()[:30])
        for n in range(40):
            time.sleep(4); f = sh('dumpsys activity activities | grep -m1 -E "ResumedActivity"').strip()
            if PKG not in f: break
        time.sleep(4); say('RESULT upd', w, 'then in front:', f[-110:], texts()[:8], sh(f'ls -la /data/data/{PKG}/cache/updates').split()[-5:]); shot(f'{w}-installer', 400); say('crash', check_crash('upd')); key(4, 4, wait=1)
    stop(); start(); log.wait('home-shown', 60); bench('closeall'); time.sleep(6); bench('closeall')
    sh('svc wifi disable; svc data disable; cmd connectivity airplane-mode enable'); time.sleep(8); bench('update'); time.sleep(25); x = texts(); say('RESULT upd no internet:', x[:8]); shot('nonet', 400)
    sh('cmd connectivity airplane-mode disable; svc wifi enable; svc data enable'); time.sleep(20); tap('^Try again$', wait=10); say('RESULT upd internet again:', texts()[:6]); say('crash', check_crash('upd'))
if P == 'guide':
    def turn(n): sh(f'settings put system accelerometer_rotation 0; settings put system user_rotation {n}'); time.sleep(4)
    def count(what, pat): x = texts(); say('RESULT guide', what, 'no guide info:', sum(y == 'No guide info' for y in x), '| programmes:', sum(bool(re.search(pat, y)) for y in x), x[:40])
    sh('settings put secure immersive_mode_confirmations confirmed')
    for w in ('release',):
        for u in ('stale', 'late'):
            pat = 'Own guide' if u == 'stale' else 'River|Mountain|City|Garden|Night|Summer|Winter|House|Road|Ocean|Forest|Island|Kingdom|Letter|Promise|Shadow|Mirror|Journey|Station|Bridge'
            sh(f'pm uninstall {PKG}'); run(['adb', 'install', '-r', '-d', f'/tmp/app/app-{w}.apk'], 300); turn(0); signin(u); bench('notour')
            if u == 'stale': bench('feat|xmltv|1'); time.sleep(1); t = uptime(); bench('ownguide|' + HOST + '/guide.xml.gz'); say(log.wait('ownguide', 60, t - 300)); stop(); start(); log.wait('home-shown', 40); time.sleep(3)
            bench('closeall'); bench('page|GUIDE'); time.sleep(5)
            for _ in range(7): sh('input swipe 500 1500 500 500 600')
            time.sleep(8); count(f'{w} {u} list', pat); shot(f'{w}-{u}-list', 400)
            bench('play|live:30'); log.wait('playing', 30); time.sleep(4); sh('input tap 700 300'); time.sleep(2); count(f'{w} {u} player', pat); shot(f'{w}-{u}-player', 700)
            sh('input tap 700 300'); time.sleep(5); sh('input keyevent 21'); time.sleep(6); count(f'{w} {u} player list', pat); shot(f'{w}-{u}-plist', 700); say('crash', check_crash('guide')); key(4, 4, wait=1); stop()
if P == 'multi':
    setup(); signin('small'); TV = E.get('TV') == '1'; bench('feat|multiView|1'); bench('page|LIVE'); time.sleep(4); n = find('Test One'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900'); time.sleep(2); tap('^Multi-view'); time.sleep(4)
    key(22, wait=1)
    for i, w in enumerate((22, 20, 21) if TV else (22,)): key(w, wait=1); key(66, wait=2); shot(f'pick{i}'); key(*([20] * (2 if i < 1 else 6 + i)), wait=.2); key(66, wait=5)
    time.sleep(6); shot('multi', 700); mem('multi-view'); say('streams open at the provider', ctl()['open']); say(sh(f'dumpsys media.player | grep -c -i "video/avc"').strip()); say('crash', check_crash('multi')); key(4); time.sleep(2); say('streams after closing', ctl()['open'])
if P == 'sign':
    exec(open('bench/bench.py').read().split('time.sleep(5)\na = []; stop()')[0]); time.sleep(5)
    def one(what):
        sh(f'pm clear {PKG}'); r = signin('large'); m = {}
        for t, x in log.marks(): m.setdefault(x.split(' ')[0], t)
        rec(what, {k: m[k] - m['signin'] for k in ('downloaded', 'saved', 'built', 'home-shown') if k in m}); return r
    def micro(what): log.clear(); bench(f'micro|{HOST}'); log.wait('micro done', 1500); [say('  ', what, y) for _, y in log.marks() if 'micro' in y][:4]
    one('just installed'); one('just installed, again'); micro('just installed')
    sh('settings put global animator_duration_scale 0'); one('just installed, nothing moving'); sh('settings put global animator_duration_scale 1')
    say(sh(f'cmd package compile -m speed -f {PKG}', 900).strip()); one('compiled'); one('compiled, again'); micro('compiled')
    sh('settings put global animator_duration_scale 0'); one('compiled, nothing moving')
if P == 'key':
    api = int(sh('getprop ro.build.version.sdk')); setup(); signin('small'); time.sleep(3); bench('state'); time.sleep(1); say('before', log.marks()[-1])
    def put(f): r = run(['adb', 'install', '-r', '/tmp/app/' + f], 300); o = (r.stdout + r.stderr).strip()[-200:]; say('API', api, 'install', f, '->', o); return 'Success' in o
    a = put('app-newkey.apk'); log.clear(); start(); r = log.wait('home-shown', 60); bench('state'); time.sleep(1); say('after the change of key', a, r, log.marks()[-1:]); b = put('app-release.apk'); say('RESULT key', api, 'new over old:', a, 'things kept:', bool(r), 'old over new refused:', not b)
    stop(); sh(f'pm uninstall {PKG}'); say('RESULT key', api, 'fresh install:', put('app-newkey.apk')); start(); time.sleep(4); say('runs', bool(pid()), check_crash('key'))
if P == 'vlc':
    setup(); say(sh('ls /system/fonts | wc -l; ls -laS /system/fonts | head -8'))
    for mode in ('', 'all', 'off'):
        sh(f'pm clear {PKG}'); signin('small'); bench(f'fonts|{mode}|0'); time.sleep(1); x = []
        for i in range(2):
            t = uptime(); bench('play|movie:3'); r = log.wait('^playing', 150, t - 200); x.append(r[0] - t if r else None); time.sleep(3)
            if i == 0: shot('avi-' + (mode or 'some'))
            key(4, 4, wait=1.5); bench('closeall')
            if i == 0: stop(); start(); log.wait('home-shown', 40, uptime() - 300); time.sleep(3); bench(f'fonts|{mode}|0'); time.sleep(1)
        l = [y for y in adb('logcat', '-d', '-v', 'time').splitlines() if re.search(r' ./(VLC|libvlc|BENCHV)', y)]; say(len(l)); print('\n'.join(y[:190] for y in l[:70]))
        say('RESULT vlc fonts', mode or 'some', x, check_crash('vlc'), sh(f'ls /data/data/{PKG}/no_backup/vlcfonts | head -20; find /data/data/{PKG} -newer /data/data/{PKG}/files/streamme.json -name "*cache*" | tr "\n" " "')[:900])
        bench(f'fonts|{mode}|1'); t = uptime(); bench('play|movie:2'); log.wait('^playing', 60, t - 200); time.sleep(3); press('btnSubs'); shot('menu-' + (mode or 'some')); key(20, 20, 20, 66, wait=.6); time.sleep(6); shot('subs-' + (mode or 'some'), 640); say([y for a, y in log.marks()][-5:]); key(4, 4, wait=1); stop()
if P == 'start':
    setup(); signin('small'); bench('notour'); time.sleep(8); sh('setprop security.perf_harden 0; settings put global animator_duration_scale 0')
    for i in range(2):
        stop(); time.sleep(2); r = {}
        th = threading.Thread(target=lambda: r.update(o=run(['adb', 'shell', f'simpleperf record -a -f 2000 -g --duration 7 -o /data/local/tmp/s{i}.data'], 90))); th.start(); time.sleep(2.5); log.clear(); start(); log.wait('home-shown', 30); th.join(); say(log.marks()[:8])
    f = '/data/local/tmp/s1.data'; print(sh(f'simpleperf report -i {f} --sort comm --percent-limit 0.5 | head -30'))
    print(sh(f'simpleperf report -i {f} --comms {PKG} --sort dso,symbol --percent-limit 0.5 | cut -c1-200 | head -70', 200))
    print(sh(f'simpleperf report -i {f} --comms {PKG} --children --sort symbol --percent-limit 1 | cut -c1-210 | head -230', 200), flush=True)
if P == 'home':
    setup(); signin('small'); bench('notour'); time.sleep(6); shot('home-top', 640); key(20, 20, wait=1.2); shot('home-down', 640); key(20, 20, wait=1.2); shot('home-down2', 640); key(19, 19, 19, 19, 19, wait=1); time.sleep(1); shot('home-back', 640); say(check_crash('home'))
if P == 'anr':
    setup(); signin('small'); bench('notour'); sh('rm -rf /data/anr/*'); T = '--ignore-crashes --ignore-security-exceptions --ignore-timeouts'
    for seed in (1, 2, 3, 2, 21, 1, 3):
        stop(); start(); time.sleep(6); t0 = time.time(); o = sh(f'monkey -p {PKG} -s {seed} --throttle 60 --pct-syskeys 0 --pct-anyevent 0 --pct-appswitch 2 {T} -v 4000 2>&1 | grep -E "ANR|NOT RESPONDING|Reason|finished|CRASH" | head -8', 700); say('seed', seed, round(time.time() - t0), o.strip()[:600], check_crash('anr'))
        for f in sh('ls /data/anr').split():
            x = sh(f'cat /data/anr/{f}', 90); say('FILE', f, len(x), re.search(r'Cmd line: (.*)', x)[1] if 'Cmd line' in x else ''); i = x.find('"main"'); print(x[:900] if i < 0 else x[i:i + 5200]); print('\n'.join(y[:160] for y in adb('logcat', '-d', '-v', 'time').splitlines() if 'ANR in' in y or 'Reason:' in y or 'Load:' in y)[-900:])
        sh('rm -rf /data/anr/*')
if P == 'real':
    import urllib.request
    B = 'https://github.com/Xebilon/Streamme-androidpure/releases/download/'
    for u, f in ((B + 'build-4/StreamMe-1.2.apk', '/tmp/r10.apk'), (B + 'build-5/StreamMe-1.2a.apk', '/tmp/r11.apk')): urllib.request.urlretrieve(u, f)
    api = sh('getprop ro.build.version.sdk').strip(); say(sh('getprop ro.product.cpu.abilist').strip()); sh(f'pm uninstall {PKG}')
    def put(f): r = run(['adb', 'install', '-r', f], 400); return (r.stdout + r.stderr).strip()[-160:]
    def ver(): return ' '.join(sh(f'dumpsys package {PKG} | grep -E "versionName|versionCode|firstInstall"').split())
    say('RESULT real', api, '1.1:', put('/tmp/r10.apk'), ver()); sh(f'am start -n {PKG}/.MainActivity'); time.sleep(25); say('runs 1.1', bool(pid()), texts()[:8]); a = sh(f'ls -la /data/data/{PKG}/files | head -5'); sh(f'am force-stop {PKG}; echo kept > /data/data/{PKG}/files/mark.txt')
    say('RESULT real', api, '1.2 over 1.1:', put('/tmp/r11.apk'), ver()); say('RESULT real kept:', sh(f'cat /data/data/{PKG}/files/mark.txt').strip()); sh(f'am start -n {PKG}/.MainActivity'); time.sleep(25); say('RESULT real runs 1.2', bool(pid()), texts()[:10]); shot('real11', 400); say('RESULT real 1.1 over 1.2:', put('/tmp/r10.apk')); say(check_crash('real'))
if P == 'films':
    setup(); limit(); t0 = uptime(); signin('real'); bench('notour'); say('RESULT films signed in', log.marks()[-1]); kills('films sign in'); g = log.wait('^films got', 300); m = log.wait('^films matched', 300); say('RESULT films', g and g[0] - t0, m and (m[0] - t0, m[1]), [y for a, y in log.marks() if 'heap films' in y]); time.sleep(3)
    bench('known'); time.sleep(2); say('RESULT films', log.marks()[-1][1])
    for q in ('something funny', 'a funny film from the 90s', 'thrillers with Tom Hanks', 'films about sharks', 'like Titanic', 'a war film set in Vietnam', 'romantic comedies from the 80s'):
        for i in range(2): t = uptime(); bench('ask|' + q); r = log.wait('^ask ms', 90, t - 100); say('RESULT films ask', q, '->', r and r[1][:170])
    sh('am force-stop ' + PKG); t = uptime(); start(); r = log.wait('home-shown', 60, t - 200); time.sleep(5); bench('known'); time.sleep(2); say('RESULT films open again', r and r[0] - t, log.marks()[-1][1], check_crash('films'))
    tap('^Ask StreamMe$'); time.sleep(3); shot('ask'); x = texts(); say(x[:14])
    # while it's open, while it plays, and at night
    ctl(clear=1); time.sleep(30); n = sum('vod_info' in y[1] for y in ctl(n=400)['log']); bench('closeall'); bench('play|movie:1'); time.sleep(10); ctl(clear=1); time.sleep(40); k = sum('vod_info' in y[1] for y in ctl(n=400)['log']); key(4, 4, wait=1)
    say('RESULT films looked up: asking', n * 2, 'a minute, while playing', k * 60 // 40, 'a minute'); time.sleep(4); bench('known'); time.sleep(1); a = log.marks()[-1][1]
    key(3); time.sleep(12); ctl(clear=1); say(sh(f'cmd jobscheduler run -f {PKG} 4712').strip()); time.sleep(75); k = sum('vod_info' in y[1] for y in ctl(n=900)['log']); say('RESULT films at night:', k, 'in 75 s', sh('dumpsys jobscheduler | grep -A12 "u0a.*/4712: " | head -14')[:600])
    start(); time.sleep(8); bench('known'); time.sleep(1); say('RESULT films before', a, '| after the night', log.marks()[-1][1]); bench('signout'); time.sleep(4); say('RESULT films password left after signing out:', sh(f'grep -rlE "pass2?\\">pass|password=pass" /data/data/{PKG}/shared_prefs /data/data/{PKG}/no_backup /data/data/{PKG}/files | head') or 'no', check_crash('films'))
if P == 'dark':
    setup(); signin('small'); bench('notour')
    for w in ('live:20', 'movie:1', 'movie:40'):
        bench('dark|0'); time.sleep(1); bench('dark|1'); t = uptime(); bench('play|' + w); time.sleep(4); tap('^(Play|Watch).*') if w == 'movie:40' else None; time.sleep(18); say('RESULT dark', w, [(a - t, y) for a, y in log.marks() if a > t and ('load' in y or 'frame' in y or 'playing' in y)][:8], texts()[:6]); shot('dark-' + w.replace(':', '')); key(4, 4, wait=1); bench('closeall'); sh('am force-stop ' + PKG); start(); log.wait('home-shown', 40, uptime() - 200); time.sleep(3)
if P == 'tvstart':
    setup(); limit(); signin('small'); bench('notour'); time.sleep(8)
    def opens(what):
        x = []
        for i in range(4): stop(); time.sleep(2); t = uptime(); start(); r = log.wait('home-shown', 60, t - 300); x.append([(y.split()[0], a - t) for a, y in log.marks() if a > t and y.split()[0] in ('activity', 'cache-read', 'built', 'home-rows', 'home-shown')]); time.sleep(1)
        say('RESULT tvstart', what, x)
    opens('as installed'); say(sh(f'cmd package compile -m speed-profile -f {PKG}').strip()); opens('speed-profile'); say(sh(f'cmd package compile -m speed -f {PKG}').strip()); opens('speed')
    sh('atrace --list_categories | head -40')
    stop(); time.sleep(2); th = threading.Thread(target=lambda: run(['adb', 'shell', f'atrace -b 30000 -t 14 -a {PKG} gfx view dalvik am wm res sched -o /data/local/tmp/tr.txt'], 120)); th.start(); time.sleep(2); log.clear(); t = uptime(); start(); r = log.wait('home-shown', 40); th.join(); say(log.marks()[:8]); p = None
    for l in sh('logcat -d -v threadtime | grep BENCH | tail -3').splitlines(): p = l.split()[2]
    st = {}; out = []; run_ = {}; T0 = None
    for l in sh('cat /data/local/tmp/tr.txt', 120).splitlines():
        m = re.match(r'\s*(.+?)-(\d+)\s+.*?\s([\d.]+): (\w+): (.*)', l)
        if not m: continue
        who, tid, ts, kind, x = m[1].strip(), m[2], float(m[3]) * 1000, m[4], m[5]
        if kind != 'tracing_mark_write': continue
        if x.startswith('B|'):
            q = x.split('|', 2)
            if q[1] != p: st.setdefault(tid, []).append(None); continue
            T0 = T0 or ts; st.setdefault(tid, []).append((ts, q[2], who))
        elif x.startswith('E') and st.get(tid):
            b = st[tid].pop()
            if b and ts - b[0] > 25: out.append((round(b[0] - T0), round(ts - b[0]), len(st[tid]), b[2], b[1][:110]))
    print('\n'.join('%6d +%5d %s%s: %s' % (a, d, '  ' * n, w, x) for a, d, n, w, x in sorted(out)[:220]), flush=True)
if P == 'ab':
    u = (os.environ.get('USERS_') or 'small').split()[0]; setup(); limit(); al = {'old': [], 'new': []}
    for turn in range(3):
        for w in ('old', 'new'):
            sh(f'pm uninstall {PKG}'); r = run(['adb', 'install', '-r', '-d', f"/tmp/app/app-{'old' if w == 'old' else 'release'}.apk"], 300); t = uptime(); signin(u); m = log.wait('home-shown', 200, t); s = m and m[0] - t; bench('notour'); time.sleep(45); x = []
            for i in range(4):
                stop(); time.sleep(3); t = uptime(); start(); r = log.wait('home-shown', 90, t - 300); q = {y.split()[0]: a - t for a, y in reversed(log.marks()) if a > t - 300}; x.append([q.get(k) for k in ('cache-read', 'built', 'home-shown')]); time.sleep(8)
            al[w] += x; say('RESULT ab', u, w, 'sign in', s, 'open', x)
    for w in al: l = [y for y in al[w] if None not in y]; say('RESULT ab', u, w, 'median of', len(l), [sorted(y[k] for y in l)[len(l) // 2] for k in range(3)])
