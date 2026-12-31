from lib import *
import threading
setup(); sh(f'cmd package compile -m speed -f {PKG}', 900); sh('setprop security.perf_harden 0')
def perf(name, f, s):
    p = pid(); r = {}
    th = threading.Thread(target=lambda: r.update(o=run(['adb', 'shell', f'simpleperf record -p {p} -f 1000 -g --duration {s} -o /data/local/tmp/{name}.data'], s + 120))); th.start(); time.sleep(1.5); f(); th.join()
    say('=====', name, r['o'].stderr[-160:].replace('\n', ' '))
    print(sh(f'simpleperf report -i /data/local/tmp/{name}.data --sort symbol --percent-limit 0.6 2>/dev/null | cut -c1-170 | head -60', 200))
    print(sh(f'simpleperf report -i /data/local/tmp/{name}.data --children --sort symbol --percent-limit 2 2>/dev/null | grep -E "streamme|Regex|Matcher|Normalizer|okhttp|InputStreamReader|HashMap" | cut -c1-190 | head -50', 200), flush=True)
    print(sh(f'simpleperf report -i /data/local/tmp/{name}.data --sort comm --percent-limit 1 2>/dev/null | head -20'), flush=True)
signin('small'); bench('notour'); time.sleep(5)
bench('signout'); time.sleep(3); t = uptime()
perf('load', lambda: bench(f'signin|{HOST}|large|pass'), 30); log.wait('home-shown', 300, t); say(log.marks()[-8:]); bench('notour'); time.sleep(10)
perf('search', lambda: (bench('query|test'), time.sleep(6), bench('query|silent r')), 12); say(log.marks()[-4:]); bench('closeall'); time.sleep(2)
def fling(): bench('page|LIVE'); time.sleep(2); [(sh('input swipe 500 1500 500 400 150'), time.sleep(.4)) for _ in range(12)]
perf('scroll', fling, 14)
bench('closeall'); time.sleep(1)
bench('play|movie:3'); time.sleep(3); th = sh(f'top -H -b -n 1 -p {pid()} | head -20'); print(th); print(sh(f'ls -la /proc/{pid()}/fd | grep -E "font|cache|system" | head -20'))
perf('vlc', lambda: None, 12); say([y for _, y in log.marks()][-5:]); print('\n'.join(y for y in adb('logcat', '-d', '-v', 'time').splitlines() if 'VLC' in y)[-9000:])
