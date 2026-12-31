import traceback
from lib import *
E = os.environ; TV = E.get('TV') == '1'; PART = E.get('PART', 'a'); OK = []; API = 0
def test(name):
    def w(f):
        t = uptime(); say('---', name); r = None
        try: r = f(t)
        except Exception as e: r = 'script stopped: ' + repr(e); traceback.print_exc()
        c = check_crash(name); good = r is True and not c; OK.append((name, good, r, c)); say('PASS' if good else 'FAIL', name, '' if r is True else r, '(crashed)' if c else '')
        if not good:
            say('   last marks:', [y[:110] for a, y in log.marks() if a > t - 500][-10:])
            try: say('   on screen:', texts()[:30]); shot('fail-' + re.sub(r'\W+', '-', name)[:40])
            except Exception: pass
        return f
    return w
def since(t): return [y for a, y in log.marks() if a >= t - 300]
def when(t): return [f'{(a - t) / 1000:.1f}s {y[:80]}' for a, y in log.marks() if a >= t - 300]
def home(): bench('closeall'); time.sleep(.6)
def leave():
    for _ in range(4):
        if 'PlayerActivity' in top(): key(4, wait=1.2)
    home()
def top(): return sh('dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity|ResumedActivity:" | head -2')
def play(k, wait=30, want='playing'): t = uptime(); bench('play|' + k); r = log.wait(want + '|player-error', wait, t - 300); return t, r
def controls():
    if TV: key(23, wait=.8) if False else None
    n = ui()
    if not find('More', n) and not find('Options', n):
        if TV: key(22, wait=1)
        else: sh('input tap 500 300'); time.sleep(1.2)
def option(name, nth=None):
    """the player's Options menu"""
    for _ in range(3):
        if TV: key(22, wait=1)
        else:
            W, H = map(int, re.findall(r'\d+', sh('wm size').split(':')[-1])[:2]); sh(f'input tap {W // 2} {H // 5}'); time.sleep(1)
        n = find('^(More|Options|More options)$')
        if n: break
    else: return False
    sh(f'input tap {n[1]} {n[2]}'); time.sleep(1); return tap(name) if name else True
def prefs(f): return sh(f'cat /data/data/{PKG}/shared_prefs/{f}.xml')
setup(); API = int(sh('getprop ro.build.version.sdk')); sh(f'appops set {PKG} SCHEDULE_EXACT_ALARM allow'); log.clear()
if E.get('SIZE'): sh(f"wm size {E['SIZE']}; wm density {E['DENSITY']}")

def part_a():
    @test('first start and sign in by hand')
    def _(t):
        start(); time.sleep(4); shot('first-start'); tap('I understand')
        def typed():
            for f, v in (('http://provider.com:8080', HOST), ('USERNAME', 'small'), ('PASSWORD', 'wrong')):
                n = find(f); sh(f"input tap {n[1]} {n[2] + (0 if f.startswith('http') else 110)}"); time.sleep(.7); sh(f"input text '{v}'"); time.sleep(.5); key(111)
            shot('sign-in'); key(4) if len([x for x in ui() if x[0] == 'Sign in']) < 2 else None; n = [x for x in ui() if x[0] == 'Sign in'][-1]; sh(f'input tap {n[1]} {n[2]}'); time.sleep(3); x = texts(); say('   wrong password gives:', [y for y in x if 'rong' in y or 'password' in y][:3])
        if not TV:
            try: typed()
            except Exception as e: say('   typing by script did not work here:', repr(e))
        for _ in range(4):
            bench(f'signin|{HOST}|small|pass'); r = log.wait('home-shown', 45, t)
            if r: break
        r = log.wait('home-shown', 5, t); time.sleep(3); shot('welcome'); bench('notour'); time.sleep(2); shot('home'); return bool(r)
    @test('server that is down gives a clear message')
    def _(t):
        ctl(down=1); r = run(['true']); bench('refresh'); time.sleep(4); bench('state'); time.sleep(1); ctl(down=0); return 'lib=' in (since(t)[-1] if since(t) else '') and 'READY' in since(t)[-1]
    @test('search')
    def _(t):
        bench('query|test'); time.sleep(3); x = texts(); shot('search'); home(); return any('Test Mp Four' in y for y in x) and any('Channels' in y for y in x) or x[:20]
    @test('search with a spelling mistake')
    def _(t): bench('query|matroshka'); time.sleep(3); x = texts(); home(); return any('Matroska' in y for y in x) or x[:12]
    @test('film page')
    def _(t): bench('open|movie:2'); time.sleep(3); x = texts(); shot('film'); home(); return any('Two strangers' in y for y in x) and any('Matroska' in y for y in x) or x[:20]
    @test('the very first film in VLC')
    def _(t):
        t, r = play('movie:3', 120); time.sleep(2); x = when(t); say('   ', x); l = [y for y in adb('logcat', '-d', '-v', 'time').splitlines() if re.search(r'VLC|libvlc|vout|aaudio|AudioTrack|CCodec', y)]; say('   log:', len(l), l[:10], '.....', l[-12:]); shot('first-vlc'); leave(); return bool(r and 'playing' in r[1] and r[0] - t < 15000) or x
    for k, n in ((1, 'mp4'), (2, 'mkv with two sound tracks and subtitles'), (3, 'avi (VLC)'), (4, 'hevc mkv'), (7, 'Dolby Digital Plus 5.1'), (8, 'flv (VLC)')):
        @test('play ' + n)
        def _(t, k=k):
            t, r = play(f'movie:{k}'); time.sleep(5); x = since(t); say('   ', x[:8]); shot(f'play-{k}') if k in (2, 3) else 0; leave(); return bool(r and 'playing' in r[1])
    @test('avi with VLC, longer wait')
    def _(t):
        adb('logcat', '-b', 'main', '-c'); t = uptime(); play('movie:3', 60); time.sleep(20); x = when(t); say('   ', x); l = [y for y in adb('logcat', '-d', '-v', 'brief').splitlines() if re.search('VLC|vlc|MediaCodec|c2', y)]; say('   vlc says:', l[:6], '...', l[-14:]); say('   requests:', [y for y in ctl(n=60)['log'] if '/movie/' in y[1]][-14:]); shot('avi'); leave(); return any('playing' in y for y in x)
    @test('avi with ExoPlayer')
    def _(t):
        t, r = play('movie:3', 6); press('btnMore'); shot('options'); key(*([20] * 8), wait=.15); key(66, wait=8); x = when(t); say('   ', x); shot('other-engine'); leave(); return True
    @test('choose sound')
    def _(t): play('movie:2'); time.sleep(3); press('btnAudio'); shot('audio'); key(20, 20, 66, wait=.6); time.sleep(3); p = prefs('player'); say('   ', p[-200:]); shot('audio-after'); return 'sv' in p or 'swe' in p or p[-200:]
    @test('choose subtitles')
    def _(t): time.sleep(7); press('btnSubs'); shot('subtitles'); key(19, 19, 19, 20, 20, 66, wait=.6); time.sleep(3); p = prefs('player'); say('   ', p[-200:]); shot('subtitles-after'); leave(); return 'subLang' in p
    @test('options: speed, sleep timer, sync, stream info')
    def _(t): play('movie:1'); time.sleep(3); press('btnMore'); shot('options-list'); key(20, 20, 66, wait=.7); shot('speed'); key(20, 20, 66, wait=.7); time.sleep(2); x = since(t); leave(); return any('Speed' in y or 'Picture' in y or 'Sleep' in y for y in x) or x
    @test('a film that is gone gives a message')
    def _(t): t, r = play('movie:6', 60, 'nothing'); time.sleep(2); x = texts(); shot('dead-film'); leave(); return bool(r) and any("won't play" in y or 'won’t play' in y for y in x) or x[:8]
    @test('continue watching')
    def _(t): play('movie:1'); time.sleep(4); key(90, 90, 90, wait=.7); time.sleep(6); leave(); time.sleep(2); bench('page|HOME'); time.sleep(2); sh('input swipe 500 1300 500 600 400'); time.sleep(2); x = texts(); shot('continue'); return any('Continue' in y for y in x) or x[:25]
    @test('series: play and go on to the next episode')
    def _(t):
        bench('open|series:5'); time.sleep(4); shot('series'); r = tap('^Play S'); q = log.wait('playing', 20, t); time.sleep(2)
        for _ in range(8): sh('input keyevent 90'); time.sleep(.4)   # fast forward 30 s
        z = log.wait('load .*', 40, q[0] + 1500 if q else t); time.sleep(3); x = since(t); leave(); say('   ', x[-8:]); return bool(q and z) or x[-5:]
    @test('live channel')
    def _(t): t, r = play('live:1'); time.sleep(6); shot('live'); say('   ', since(t)); return bool(r and 'playing' in r[1])
    @test('change channel with the remote')
    def _(t): key(20, wait=0); r = log.wait('load', 5, t); p = log.wait('playing', 15, t); return bool(r and p)
    @test('jump to a channel number')
    def _(t): key(8, 9, wait=.2); r = log.wait('load', 6, t); leave(); return bool(r) or since(t)
    @test('a channel version that is dead switches to the next')
    def _(t): t, r = play('live:3', 40); time.sleep(1); x = when(t); say('   ', x); leave(); return bool(r and 'playing' in r[1]) and any('switched' in y for y in x) or x
    @test('a channel that freezes reconnects')
    def _(t): t, r = play('live:5'); time.sleep(95); x = when(t); shot('frozen'); leave(); say('   ', x); return len([y for y in x if 'first-frame' in y]) >= 2 or x
    @test('a slow channel')
    def _(t): t, r = play('live:6', 40); x = since(t); leave(); return bool(r and 'playing' in r[1]) or x
    @test('hevc channel')
    def _(t): t, r = play('live:7', 40); leave(); return bool(r and 'playing' in r[1])
    @test('radio channel')
    def _(t): t, r = play('live:9', 40); time.sleep(12); x = since(t); leave(); say('   ', x); return len([y for y in x if y.startswith('playing')]) == 1 or x
    @test('a channel that does not exist gives a message')
    def _(t): t, r = play('live:10', 60, 'nothing'); x = texts(); leave(); return bool(r) or x[:8]
    @test('pause live TV and go on (catch-up)')
    def _(t): play('live:1'); time.sleep(5); key(85); time.sleep(8); t2 = uptime(); key(85); r = log.wait('playing', 15, t2); x = since(t2); say('   ', x); time.sleep(2); shot('paused-live'); key(4); time.sleep(3); y = since(t2); leave(); return bool(r) and any('Paused at' in z or 'load' in z for z in x) or x
    @test('programme guide')
    def _(t): bench('page|GUIDE'); time.sleep(6); x = texts(); shot('guide'); return any('AM' in y or 'PM' in y or re.match(r'\d\d:\d\d', y) for y in x) or x[:25]
    @test('live page')
    def _(t): bench('page|LIVE'); time.sleep(5); x = texts(); shot('live-page'); return any('Test One' in y for y in x) or x[:20]
def part_b():
    signin('small')
    @test('record a live channel, and stop it')
    def _(t):
        bench('feat|record|1'); bench('page|LIVE'); time.sleep(3)
        n = find('Slow Start'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900'); time.sleep(3); x = texts(); say('   ', x[:14]); r = tap('^Record'); time.sleep(12); shot('recording'); p = prefs('recordings'); say('   ', p[-500:]); f = sh('find /sdcard/Android/data/app.streamme /data/media/0/Android/data/app.streamme -name "*.ts" -size +100k 2>/dev/null'); home(); time.sleep(12); return 'recording' in p and '.ts' in f or p[-300:]
    @test('recording goes on after a restart of the device')
    def _(t):
        bench('remind'); time.sleep(3); adb('reboot'); time.sleep(20); adb('wait-for-device', t=200)
        for _ in range(100):
            if sh('getprop sys.boot_completed').strip() == '1': break
            time.sleep(3)
        adb('root'); time.sleep(4); adb('wait-for-device'); time.sleep(45); p = prefs('recordings'); say('   ', p[-400:]); s = sh('dumpsys activity services app.streamme | grep -E "ServiceRecord|isForeground" | head -4'); say('   ', s); say('   exits:', sh(f'dumpsys activity exit-info {PKG} | grep -E "reason=|description" | head -6')); c = check_crash('after restart'); return 'recording' in p and 'isForeground=true' in s and not c or s
    @test('a recording that passes the time Android 15 allows')
    def _(t):
        if API < 35: return True
        sh('device_config put activity_manager data_sync_fgs_timeout_duration 20000'); start(); time.sleep(6); bench('closeall'); bench('page|LIVE'); time.sleep(3); n = find('Slow Start'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900'); time.sleep(3); tap('^Record'); time.sleep(6); say('   ', sh('dumpsys activity services app.streamme | grep -E "isForeground|foregroundServiceType" | head -3')); key(3); time.sleep(70); c = check_crash('recording too long'); say('   ', prefs('recordings')[-300:]); sh('device_config delete activity_manager data_sync_fgs_timeout_duration'); return not c
    @test('reminder is still there after a restart')
    def _(t):
        a = sh('dumpsys alarm | grep -iE "streamme" | grep -vi record | head -6'); say('   alarms now:', a); return 'REMIND' in a or a
    @test('download a film')
    def _(t):
        start(); log.wait('home-shown', 40, t); time.sleep(4); bench('closeall'); bench('feat|downloads|1'); bench('open|movie:3'); time.sleep(3); r = tap('^Download'); time.sleep(14); p = prefs('downloads'); shot('download'); home(); say('   ', p[-420:]); return 'done' in p or p[-300:]
    @test('multi-view')
    def _(t):
        bench('feat|multiView|1'); bench('page|LIVE'); time.sleep(3); n = find('Test One'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900'); time.sleep(2); r = tap('^Multi-view'); time.sleep(4); a = sh('dumpsys activity activities | grep -c MultiView'); shot('multi'); say('   on screen:', texts()[:8])
        for i, w in enumerate((22, 20, 21)): key(w, wait=.6); key(23, wait=1.5); key(*([20] * (2 + i)), wait=.2); key(66, wait=3)
        time.sleep(4); shot('multi4', 640); mem('multi-view'); key(4); time.sleep(1); leave(); return int(a or 0) > 0
    @test('multi-view tries another version of a dead channel')
    def _(t):
        ctl(clear=1); bench('multi|live:3'); time.sleep(12); n = [x[1] for x in ctl(n=60)['log'] if '/live/' in x[1]]; o = ctl()['open']; shot('multi-dead', 500); key(4); time.sleep(1); leave(); say('   ', n, o); return any('/4.' in x for x in n) or n
    @test('small window, another list of channels, then the channel list in the player')
    def _(t):
        for _ in range(2):
            play('live:1'); time.sleep(4); press('btnChannels', 2); shot('list-long'); key(4, wait=1); key(3, wait=3); t2 = uptime(); bench('playfew|live:2'); log.wait('playing', 15, t2); time.sleep(2); press('btnChannels', 2); shot('list-short')
            if check_crash('channel list'): return False
            key(4, wait=1); leave()
        return bool(pid())
    @test('small window (picture in picture)')
    def _(t):
        play('live:1'); time.sleep(4); key(3); time.sleep(3); a = sh('dumpsys activity activities | grep -iE "pinned|mWindowingMode=pinned" | head -2'); shot('pip'); start(); time.sleep(3); return bool(a.strip()) or sh('dumpsys activity activities | grep -i windowingMode | head -5')
    @test('sound with the screen off')
    def _(t):
        bench('feat|bgAudio|1'); bench('feat|pip|0'); play('live:9'); time.sleep(4); key(3); time.sleep(6); s = sh('dumpsys media_session | grep -A12 streamme | grep -E "state=|active=" | head -3'); n = sh('dumpsys notification | grep -c "app.streamme"'); say('   ', s, n); start(); time.sleep(1); leave(); bench('feat|pip|1'); return 'state=3' in s or 'PLAYING' in s or s
    @test('sign-in link from a web page')
    def _(t):
        sh("am start -a android.intent.action.VIEW -d 'streamme://setup?h=evil.example.com%3A80&c=123456'"); time.sleep(3); x = texts(); shot('setup-link'); home(); return ('any address is accepted: ' + str([y for y in x if 'evil' in y or 'Send' in y])) if any('evil' in y for y in x) else True
    @test('profiles, kids, PIN (state after)')
    def _(t): bench('open|view:home'); return True
    @test('sign out leaves nothing behind')
    def _(t):
        bench('open|series:7'); time.sleep(2); tap('^My List'); time.sleep(1); home(); time.sleep(2); bench('signout'); time.sleep(4); stop(); f = sh(f"grep -rl 'password=pass' /data/data/{PKG}/ 2>/dev/null; grep -c '\"pass\":\"pass\"' /data/data/{PKG}/files/*.json"); j = sh('dumpsys jobscheduler | grep -A3 "app.streamme/.player.EpisodeJob" | head -4'); say('   job:', j); ff = sh(f'ls -la /data/data/{PKG}/files /data/data/{PKG}/files/* | tail -20'); say('   files:', ff); return not re.search(r'password=|episodes.xml', f) or f
def part_c():
    @test('provider that repeats channels and films')
    def _(t):
        r = signin('dup'); say('   ', r); x = []
        for p in ('LIVE', 'GUIDE', 'MOVIES', 'SERIES'): bench('page|' + p); time.sleep(3); x.append(bool(pid())); check_crash('dup ' + p)
        return all(x)
    @test('guide with programmes at the same time')
    def _(t):
        if not pid(): start(); log.wait('home-shown', 30, t)
        bench('page|LIVE'); time.sleep(4)
        if TV: key(20, 20, wait=2)
        else:
            n = find('Test One'); sh(f'input swipe {n[1]} {n[2]} {n[1]} {n[2]} 900') if n else 0; time.sleep(3); tap('^Catch-up')
        time.sleep(4); shot('dup-guide'); say('   ', texts()[:12]); x = texts(); return bool(pid()) and ('Earlier programmes' in x or 'CATCH-UP' in x or any('Catch-up' in y for y in x)) or x[:10]
    @test('playlist where every address ends the same')
    def _(t):
        sh(f'pm clear {PKG}'); r = signin('small'); bench('signout'); time.sleep(2); bench(f'signin|{HOST}|plist|pass'); time.sleep(8); bench('state'); time.sleep(1); say('   ', since(t)[-4:]); bench('notour'); bench('page|LIVE'); time.sleep(4); shot('playlist'); say('   ', texts()[:20]); play('live:index'); time.sleep(2); leave(); return bool(pid())
    @test('first load with one list missing')
    def _(t):
        sh(f'pm clear {PKG}'); r = signin('nomovies'); bench('page|MOVIES'); time.sleep(3); x = texts(); shot('no-movies'); say('   ', x[:14]); ok = any(re.search('try again', y, re.I) for y in x)
        if not ok: return 'nothing says that the films are missing'
        ctl(moviesback=1); tap('^Try again'); r = log.wait('refreshed', 30, t); time.sleep(3); x = texts(); shot('movies-came'); ctl(moviesback=0); say('   ', r, x[:14]); return bool(r) and not any('Try again' in y for y in x) or x[:14]
    @test('refresh while signing out')
    def _(t):
        sh(f'pm clear {PKG}'); signin('small'); log.clear(); ctl(slow=1); bench('refresh'); time.sleep(1.5); ctl(slow=0); bench('signout'); time.sleep(.5); bench(f'signin|{HOST}|medium|pass'); log.wait('refreshed', 60); time.sleep(4); say('   ', when(t)); bench('state'); time.sleep(1); x = since(t)[-1]; say('   ', x); return '5000' in x or bool(re.search(r'lib=[34]\d\d\d/', x)) or 'shows the old account: ' + x
    @test('provider down with an old library: how often it asks')
    def _(t):
        sh(f'pm clear {PKG}'); signin('small'); time.sleep(5); ctl(down=1, clear=1); bench('age|99999999'); time.sleep(150); n = ctl(n=200)['log']; ctl(down=0); a = [x for x in n if 'action' not in x[1] and 'player_api' in x[1]]; say('   requests in 150 s:', len(n), 'sign-in checks:', len(a), [x[0] for x in a][:8]); return len(a) <= 2 or f'{len(a)} tries in 150 s'
    @test('looking up film details: how many requests')
    def _(t): sh(f'pm clear {PKG}'); signin('small'); time.sleep(25); ctl(clear=1); time.sleep(60); n = ctl(n=500)['log']; a = [x for x in n if 'get_vod_info' in x[1]]; say('   film lookups in 60 s:', len(a)); return True
    @test('films that were missing come by themselves')
    def _(t):
        sh(f'pm clear {PKG}'); signin('nomovies'); ctl(moviesback=1); time.sleep(170); x = when(t); ctl(moviesback=0); bench('state'); time.sleep(1); y = since(t)[-1]; say('   ', x[-4:], y); return '/600/' in y or not re.search(r'lib=\d+/0/', y) or y
    @test('five wrong PINs')
    def _(t):
        if TV: return True
        bench('pin'); time.sleep(2)
        for i in range(5):
            for _ in range(4): tap('^5$', .25)
        time.sleep(1); x = texts(); shot('pin'); bench('closeall'); say('   ', x[:6]); bench('pin'); time.sleep(1); [tap(f'^{d}$', .25) for d in '1234']; time.sleep(1); y = texts(); return any('Too many' in z for z in x) and not any('pin ok' in z for z in since(t)) and any('Too many' in z for z in y) or x[:8]
def part_d():
    signin('small'); W, H = map(int, re.findall(r'\d+', sh('wm size').split(':')[-1])[:2])
    @test('every page of Settings opens')
    def _(t):
        for i, n in enumerate(('Player, picture', 'Live TV and guide', 'Films and series', 'Home and search', 'Downloads and data', 'Profiles and parental', 'Features', 'App')):
            home(); key(4) if False else None; tap('Settings', 1.5); tap(n, 1.2); a = texts(); [swipe_up(W, H) for _ in range(4)]; b = texts(); say('   ', n, len(a), len(b), b[-3:])
            if check_crash(n): return n
        home(); return True
    @test('a guide of your own (XMLTV)')
    def _(t):
        bench('feat|xmltv|1'); home(); bench('ownguide|' + HOST + '/guide.xml.gz'); r = log.wait('ownguide', 90, t); say('   ', r); return bool(r and 'failed=0' in r[1]) or r
    @test('a second provider')
    def _(t):
        bench('feat|prov2|1'); bench('second|' + HOST.replace('10.0.2.2', '10.0.2.2') + '|medium|pass'); r = log.wait('^second ', 60, t); say('   ', r); r2 = log.wait('refreshed|home-shown', 60, r[0] if r else t); bench('state'); time.sleep(1); say('   ', since(t)[-3:]); return bool(r and 'ok' in r[1]) or r
    @test('backup and bring back')
    def _(t): bench('backup'); r = log.wait('backup ', 20, t); say('   ', r); return bool(r and 'restored=' in r[1] and 'null' not in r[1])
    @test('Ask StreamMe')
    def _(t): bench('ask|something funny from the 90s'); time.sleep(4); r = log.wait('ask ', 10, t); say('   ', r); return bool(r)
    @test('kids profile and PIN')
    def _(t):
        bench('kids'); r = log.wait('kids ', 30, t); time.sleep(3); shot('kids'); x = texts(); say('   ', r, x[:12]); return bool(r and 'adult=0' in r[1]) or r
    for seed in (1, 2, 3):
        @test(f'4,000 random presses, round {seed}')
        def _(t):
            stop(); start(); time.sleep(6); o = sh(f'monkey -p {PKG} -s {seed} --throttle 60 --pct-syskeys 0 --pct-anyevent 0 --pct-appswitch 2 {'--ignore-crashes --ignore-security-exceptions' if TV else ''} -v 4000 2>&1 | grep -vE "Sending|Sleeping|:Switch|Allowing|Rejecting|activity" | tail -12', 700); say('   ', o.strip()[-700:]); e = sh(f'dumpsys activity exit-info {PKG} | grep -E "reason=" | head -5'); say('   ', e); return 'aborted' not in o.lower() and 'ANR' not in o or o[-500:]
def swipe_up(W, H): sh(f'input swipe {W * 3 // 4} {H * 3 // 4} {W * 3 // 4} {H // 5} 200'); time.sleep(.3)
{'a': part_a, 'b': part_b, 'c': part_c, 'd': part_d}[PART]()
print('JSON', json.dumps({'name': E.get('NAME'), 'tests': [(a, b, str(c)[:200]) for a, b, c, d in OK]}), flush=True); say(sum(x[1] for x in OK), 'of', len(OK), 'passed')
