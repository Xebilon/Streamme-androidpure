from lib import *
setup(); log.clear(); print(start()); time.sleep(8); print(ui()); shot('probe-start')
print(signin('small')); time.sleep(8); print(log.marks()); shot('probe-home'); print(texts()[:60]); mem('home'); check_crash('probe')
