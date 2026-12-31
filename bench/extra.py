from lib import *
E = os.environ; P = E.get('PART')
import importlib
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
    r = signin(u); say('signed in', r); time.sleep(20)
    for i in range(3):
        p = pid(); t = uptime(); bench('refresh'); r = log.wait('refreshed|toast', 900, t - 200); say(i, 'refresh', r, 'process', p, '->', pid()); check_crash('refresh')
        l = [y for y in adb('logcat', '-d', '-b', 'all', '-v', 'time').splitlines() if re.search(r'lowmemory|lmkd|OutOfMemory|am_kill|am_proc_died|am_anr|ANR in|Killing|has died|Clamp|WaitForGcToComplete|Alloc|heap', y) and ('streamme' in y or 'lowmem' in y or 'OutOf' in y or p in y)]; say(len(l), '\n'.join(l[-14:])[:3500])
        say(sh('cat /proc/meminfo | head -5').replace('\n', ' ')); say([y for _, y in log.marks() if 'heap' in y][-3:])
        if pid() != p: start(); log.wait('home-shown', 200, uptime() - 500); time.sleep(20)
if P == 'multi':
    setup(); signin('small'); TV = E.get('TV') == '1'; bench('feat|multiView|1'); bench('page|LIVE'); time.sleep(4); n = find('Test One'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900'); time.sleep(2); tap('^Multi-view'); time.sleep(4)
    key(22, wait=1)
    for i, w in enumerate((22, 20, 21) if TV else (22,)): key(w, wait=1); key(66, wait=2); shot(f'pick{i}'); key(*([20] * (2 if i < 1 else 6 + i)), wait=.2); key(66, wait=5)
    time.sleep(6); shot('multi', 700); mem('multi-view'); say('streams open at the provider', ctl()['open']); say(sh(f'dumpsys media.player | grep -c -i "video/avc"').strip()); say('crash', check_crash('multi')); key(4); time.sleep(2); say('streams after closing', ctl()['open'])
