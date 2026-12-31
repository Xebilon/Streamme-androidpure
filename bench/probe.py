from lib import *
setup(); log.clear(); print(start()); time.sleep(8); print(ui()); shot('probe-start'); print(run('pgrep -af qemu-system').stdout[:300])
p = run('pgrep -f qemu-system').stdout.split()[-1]; print(sorted(open(f'/proc/{p}/task/{t}/comm').read().strip() for t in os.listdir(f'/proc/{p}/task')))
print(run('mount | grep cgroup; cat /sys/fs/cgroup/cgroup.controllers').stdout)
print(signin('small')); time.sleep(8); print(log.marks()); shot('probe-home'); print(texts()[:60]); mem('home'); check_crash('probe')
