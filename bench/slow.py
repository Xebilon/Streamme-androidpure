"""Makes the emulator as slow as the device it stands for."""
import threading
from lib import *
E = os.environ; CORE = int(E.get('CORE') or 0); RAM = int(E.get('RAM') or 0); HEAP = E.get('HEAP', '')
def rec(k, v): say('RESULT', k, '=', v)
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
def limit():
    sh('settings put global development_settings_enabled 1')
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
