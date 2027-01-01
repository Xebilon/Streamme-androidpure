"""A made-up provider (Xtream Codes) with real video files, for testing. The user name picks the size of the library."""
import base64, gzip, hashlib, json, os, random, re, subprocess, sys, threading, time, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
V = sys.argv[1]; PORT = int(sys.argv[2])
SIZES = {'small': (500, 2000, 400), 'medium': (5000, 20000, 5000), 'large': (15000, 80000, 20000), 'dup': (300, 600, 100), 'nomovies': (300, 600, 100), 'real': (3000, 60000, 3000)}
REAL = []
def real():
    if not REAL:
        rnd = random.Random(5)
        with gzip.open('/tmp/app/films.gz', 'rt') as f:
            next(f)
            for n, l in enumerate(f):
                if n > 90000: break
                p = l.rstrip('\n').split('\t'); t = [x for x in p[8].split('|') if x]
                if t and p[2] != '0' and n % 2 == 0: REAL.append(f"{rnd.choice(['EN - ', 'SE| ', '', '|NO| '])}{rnd.choice(t[:3]).title()} ({p[2]}){rnd.choice(['', ' 4K', ' [Multi-Sub]'])}")
    return REAL
FLAG = {'down': 0, 'slow': 0, 'max': 2, 'movies500': 0, 'moviesback': 0}
LOG = []; OPEN = {'n': 0, 'peak': 0}; lock = threading.Lock()
W1 = 'Silent Golden Broken Hidden Last First Dark Bright Frozen Burning Lost Little Great Secret Wild Red Blue Black White Long'.split()
W2 = 'River Mountain City Garden Night Summer Winter House Road Ocean Forest Island Kingdom Letter Promise Shadow Mirror Journey Station Bridge'.split()
W3 = 'of Tomorrow|of the North|Returns|in Paris|and the Wolf|Forever|Part II|on Fire|at Dawn|Without End|of Glass|for Two|Rising|Down Under|by the Sea|'.split('|')
CC = ['SE', 'NO', 'DK', 'FI', 'UK', 'US', 'DE', 'FR', 'ES', 'IT', 'PL', 'NL']
SPECIAL = {1: 'SE: Test One HD', 2: 'SE: Test Two FHD', 3: 'SE: Dead First HD', 4: 'SE: Dead First FHD', 5: 'SE: Freeze HD', 6: 'SE: Slow Start HD', 7: 'SE: Hevc Ten HEVC', 8: 'SE: Big Rate 4K', 9: 'SE: Radio Only', 10: 'SE: No Such Channel', 11: 'SE: Plain Eleven HD'}
FILMS = {1: ('Test Mp Four (2020)', 'mp4'), 2: ('Test Matroska (2021)', 'mkv'), 3: ('Test Avi (1999)', 'avi'), 4: ('Test New Codec (2022)', 'mkv'), 5: ('Test Big Rate (2023)', 'mkv'), 6: ('Test Dead (2010)', 'mp4'), 7: ('Test Dolby (2018)', 'mkv'), 8: ('Test Flv (2005)', 'flv')}
def name(i): r = i * 2654435761 % 2**32; return f"{W1[r % 20]} {W2[r // 20 % 20]} {W3[r // 400 % 16]}".strip() + (f" {r // 6400 % 90 + 2}" if r % 5 == 0 else '')
def base(h): return 'http://' + h.headers.get('Host', '10.0.2.2:%d' % PORT)
cache = {}
def lists(kind, user, host):
    k = (kind, user, host)
    if k in cache: return cache[k]
    L, M, S = SIZES.get(user, SIZES['small']); out = []; now = int(time.time())
    if kind == 'live':
        for i in range(1, L + 1):
            n = SPECIAL.get(i) or (f"##### {CC[i // 120 % 12]} GROUP #####" if i % 120 == 0 else f"{CC[i // 120 % 12]}: Channel {i // 2 if i % 2 else i // 2 - 1 if i % 4 == 0 else i} {['HD', 'FHD', 'SD', '4K', 'HEVC'][i % 5]}")
            out.append({'num': i, 'name': n, 'stream_type': 'live', 'stream_id': i, 'stream_icon': f"{host}/img/c{i % 40}.png", 'epg_channel_id': f"ch{i}.tv", 'added': str(now - i * 60), 'category_id': str(1 + i // max(1, L // 60)), 'tv_archive': 1 if i in (1, 2) or i % 7 == 0 else 0, 'tv_archive_duration': 7 if i in (1, 2) or i % 7 == 0 else 0, 'direct_source': ''})
        if user == 'dup': out += out[:40]
    elif kind == 'vod':
        for i in range(1, M + 1):
            if user == 'real' and i > 10 and i - 11 < len(real()): out.append({'num': i, 'name': real()[i - 11], 'stream_type': 'movie', 'stream_id': i, 'stream_icon': f"{host}/img/m{i % 60}.jpg?{i}", 'rating': str(round(4 + i % 55 / 10, 1)), 'added': str(now - i * 1800), 'category_id': str(1000 + i // 700), 'container_extension': 'mp4'}); continue
            f = FILMS.get(i); y = 1960 + i * 7 % 66
            n = f[0] if f else f"{CC[i % 12]} - {name(i // 3 if i % 6 < 3 else i)} ({y - (i % 3) * 7 % 66 if i % 6 < 3 else y}){[' 4K', ' FHD', '', ' HEVC', '', ' MULTI-SUB'][i % 6]}"
            out.append({'num': i, 'name': n, 'stream_type': 'movie', 'stream_id': i, 'stream_icon': f"{host}/img/m{i % 60}.jpg?{i}", 'rating': str(round(4 + i % 55 / 10, 1)), 'rating_5based': 3.4, 'added': str(now - i * 1800), 'category_id': str(1000 + i // max(1, M // 90)), 'container_extension': f[1] if f else 'mp4', 'direct_source': '', 'tmdb': str(100000 + i)})
        if user == 'dup': out += out[:60]
    else:
        for i in range(1, S + 1):
            out.append({'num': i, 'name': f"{CC[i % 12]} - {name(i + 500000)}" + (' 4K' if i % 9 == 0 else ''), 'series_id': i, 'cover': f"{host}/img/s{i % 60}.jpg?{i}", 'plot': 'A family moves to a small town where nothing is what it seems. ' * 3, 'cast': f"Anna Berg{i % 300}, Karl Lind{i % 200}, Maria Holm{i % 100}", 'director': f"Erik Sand{i % 80}", 'genre': ['Drama', 'Comedy', 'Crime / Drama', 'Action & Adventure', 'Kids'][i % 5], 'releaseDate': f"{1990 + i % 36}-03-01", 'last_modified': str(now - i * 3000), 'rating': str(5 + i % 45 / 10), 'backdrop_path': [f"{host}/img/b{i % 30}.jpg"], 'youtube_trailer': '', 'episode_run_time': '45', 'category_id': str(3000 + i // max(1, S // 40))})
    b = json.dumps(out).encode(); cache[k] = b; return b
def cats(kind, user):
    n, b = {'live': (62, 1), 'vod': (92, 1000), 'series': (42, 3000)}[kind]
    T = ['Sport', 'News', 'Movies', 'Kids', 'Drama', 'Comedy', 'Action', 'Documentary', 'Netflix', 'For Adults 18+']
    return [{'category_id': str(b + i), 'category_name': f"{CC[i % 12]} | {T[i % 10]} {i // 10 or ''}".strip(), 'parent_id': 0} for i in range(n)]
def b64(s): return base64.b64encode(s.encode()).decode()
def epg(ch, limit=None, dup=False):
    now = int(time.time()); out = []; t = now // 1800 * 1800 - (0 if limit else 3 * 86400); n = 0
    while t < now + 2 * 86400 and (limit is None or n < limit):
        L = 1800 * (1 + (t // 1800 + ch) % 3); f = lambda x: time.strftime('%Y-%m-%d %H:%M:%S', time.gmtime(x))
        e = {'id': str(t), 'title': b64(f"{name(t // 1800 + ch)}"), 'description': b64('Tonight: ' + name(t + ch)), 'start': f(t), 'end': f(t + L), 'start_timestamp': str(t), 'stop_timestamp': str(t + L), 'has_archive': 1 if t + L < now else 0, 'now_playing': 0}
        out.append(e)
        if dup: out.append(dict(e, title=b64('Same start ' + name(t)), id=str(t) + 'b'))
        t += L; n += 1
    return {'epg_listings': out}
def info(i):
    return {'info': {'movie_image': '', 'backdrop_path': [f"/img/b{i % 30}.jpg"], 'plot': 'Two strangers meet on a train and nothing is the same again. ' * 4, 'cast': f"Anna Berg{i % 300}, Karl Lind{i % 200}", 'director': f"Erik Sand{i % 80}", 'genre': ['Drama', 'Comedy', 'Crime, Drama', 'Action', 'Horror'][i % 5], 'releasedate': '2020-01-01', 'duration_secs': 600, 'duration': '00:10:00', 'rating': 7.1, 'tmdb_id': 100000 + i, 'video': {'codec_name': 'h264', 'width': 1920, 'height': 1080}, 'audio': {'codec_name': 'aac', 'channels': 2}}, 'movie_data': {'stream_id': i, 'container_extension': 'mp4'}}
SEG = 2
class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def out(self, b, t='application/json', code=200, more=()):
        if not isinstance(b, bytes): b = (b if isinstance(b, str) else json.dumps(b)).encode()
        self.send_response(code); self.send_header('Content-Type', t); self.send_header('Content-Length', str(len(b)))
        for k, v in more: self.send_header(k, v)
        self.end_headers()
        slow = FLAG['slow']
        if slow and len(b) > 200000:   # a line of so many Mbit/s
            for i in range(0, len(b), 65536): self.wfile.write(b[i:i + 65536]); time.sleep(65536 * 8 / (slow * 1e6))
        else: self.wfile.write(b)
    def file(self, p, t):
        n = os.path.getsize(p); a, z = 0, n - 1; r = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range', ''))
        if r: a = int(r[1]); z = int(r[2]) if r[2] else z
        if a >= n: return self.out(b'', t, 416)
        self.send_response(206 if r else 200); self.send_header('Content-Type', t); self.send_header('Accept-Ranges', 'bytes'); self.send_header('Content-Length', str(z - a + 1))
        if r: self.send_header('Content-Range', f'bytes {a}-{z}/{n}')
        self.end_headers()
        with open(p, 'rb') as f:
            f.seek(a); left = z - a + 1
            while left > 0:
                b = f.read(min(65536, left)); self.wfile.write(b); left -= len(b)
    def pipe(self, p, stop=None):
        """a live stream: never ends"""
        with lock: OPEN['n'] += 1; OPEN['peak'] = max(OPEN['peak'], OPEN['n'])
        q = subprocess.Popen(['ffmpeg', '-loglevel', 'error', '-re', '-stream_loop', '-1', '-i', p, '-c', 'copy', '-f', 'mpegts', '-'], stdout=subprocess.PIPE)
        self.send_response(200); self.send_header('Content-Type', 'video/mp2t'); self.send_header('Connection', 'close'); self.end_headers(); t = time.time()
        try:
            while True:
                b = q.stdout.read1(65536)
                if not b: break
                if stop and time.time() - t > stop: time.sleep(600)
                self.wfile.write(b)
        finally:
            q.kill(); self.close_connection = True
            with lock: OPEN['n'] -= 1
    def do_GET(self):
        try: self.go()
        except (BrokenPipeError, ConnectionResetError): self.close_connection = True
    do_HEAD = do_GET
    def go(self):
        u = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(u.query)); p = u.path
        if p == '/ctl':
            for k, v in q.items():
                if k in FLAG: FLAG[k] = int(v)
            if 'clear' in q: LOG.clear(); OPEN['peak'] = 0
            return self.out({'flags': FLAG, 'open': OPEN, 'log': LOG[-int(q.get('n', 0)):] if q.get('n') else len(LOG)})
        if not p.startswith('/img'): LOG.append([round(time.time(), 1), self.path.replace('username=', 'u=')[:170]])
        if FLAG['down']: return self.out('{}', code=503)
        if p.startswith('/img/'):
            f = re.match(r'/img/([a-z])(\d+)', p); return self.file(f"{V}/img/{f[1]}{int(f[2]) % 12}.jpg", 'image/jpeg')
        user = q.get('username', '')
        if p == '/player_api.php':
            if user == 'plist': return self.out('no', 'text/plain', 404)
            a = q.get('action', ''); host = base(self)
            if q.get('password') != 'pass': return self.out({'user_info': {'auth': 0}})
            if not a: return self.out({'user_info': {'username': user, 'password': 'pass', 'auth': 1, 'status': 'Active', 'exp_date': str(int(time.time()) + 200 * 86400), 'is_trial': '0', 'active_cons': str(OPEN['n']), 'max_connections': str(FLAG['max']), 'allowed_output_formats': ['m3u8', 'ts']}, 'server_info': {'url': host, 'port': str(PORT), 'https_port': '', 'server_protocol': 'http', 'timezone': 'UTC', 'timestamp_now': int(time.time()), 'time_now': time.strftime('%Y-%m-%d %H:%M:%S', time.gmtime())}})
            if a == 'get_vod_streams' and (user == 'nomovies' and not FLAG['moviesback'] or FLAG['movies500']): return self.out('{}', code=500)
            for k, x in (('live', 'get_live_streams'), ('vod', 'get_vod_streams'), ('series', 'get_series')):
                if a == x: return self.out(lists(k, user, host))
                if a == f'get_{k}_categories': return self.out(cats(k, user))
            if user == 'stale' and 'epg' in a + ('epg' if a == 'get_simple_data_table' else ''): x = epg(int(q['stream_id']), None); x['epg_listings'] = [e for e in x['epg_listings'] if int(e['stop_timestamp']) < time.time() - 7200][-4:]; return self.out(x)
            if user == 'late' and a == 'get_short_epg': return self.out({'epg_listings': []})
            if a == 'get_short_epg': return self.out(epg(int(q['stream_id']), int(q.get('limit', 4)), user == 'dup'))
            if a == 'get_simple_data_table': return self.out(epg(int(q['stream_id']), None, user == 'dup'))
            if a == 'get_vod_info': return self.out(info(int(q['vod_id'])))
            if a == 'get_series_info':
                i = int(q['series_id']); ep = lambda s, e: {'id': str(i * 1000 + s * 100 + e), 'episode_num': e, 'title': f"Show {i} - S{s:02}E{e:02} - {name(i + e)}", 'container_extension': 'mp4', 'season': s, 'info': {'duration_secs': 60, 'duration': '00:01:00', 'plot': 'It begins.', 'movie_image': f"{host}/img/b{e}.jpg"}}
                return self.out({'seasons': [], 'info': {'name': f'Show {i}', 'cover': '', 'plot': 'x', 'tmdb': str(5000 + i), 'backdrop_path': []}, 'episodes': {str(s): [ep(s, e) for e in range(1, 9)] for s in range(1, 4)}})
            return self.out([])
        if p == '/get.php':
            host = base(self); o = ['#EXTM3U']
            for i in range(1, 60): o += [f'#EXTINF:-1 tvg-id="ch{i}" tvg-logo="" group-title="SE | Sport",List Channel {i} HD', f'{host}/play/{i}/index.m3u8']
            return self.out('\n'.join(o), 'audio/x-mpegurl')
        if p == '/list.m3u':
            return self.out(open(V + '/list.m3u').read(), 'audio/x-mpegurl')
        if p == '/xmltv.php' or p == '/guide.xml.gz':
            x = ['<?xml version="1.0"?><tv>'] + [f'<channel id="own{i}"><display-name>Channel {i}</display-name></channel>' for i in range(1, 400)]; now = int(time.time()) // 3600 * 3600
            for i in range(1, 400):
                for h in range(-6, 40): x.append(f'<programme start="{time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(now + h * 3600))}" stop="{time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(now + h * 3600 + 3600))}" channel="own{i}"><title>Own guide {i} {h}</title></programme>')
            return self.out(gzip.compress((''.join(x) + '</tv>').encode()), 'application/gzip')
        m = re.match(r'/live/([^/]+)/([^/]+)/(\d+)\.(ts|m3u8)$', p)
        if m:
            i = int(m[3])
            if i in (4, 10): return self.out('gone', 'text/plain', 404)
            if i == 6: time.sleep(4)
            src = {7: 'hevc', 8: 'big', 9: 'radio'}.get(i, 'live%d' % (i % 3))
            if m[4] == 'ts': return self.pipe(f'{V}/{src}.ts', 12 if i == 5 else None)
            if i in (5, 8, 9): return self.out('no', 'text/plain', 404)   # only ts
            n = len(os.listdir(f'{V}/hls-{src}')); at = int(time.time() / SEG); l = ['#EXTM3U', '#EXT-X-VERSION:3', f'#EXT-X-TARGETDURATION:{SEG}', f'#EXT-X-MEDIA-SEQUENCE:{at - 6}', f'#EXT-X-DISCONTINUITY-SEQUENCE:{(at - 7) // n}']
            for k in range(at - 6, at):
                if k % n == 0: l.append('#EXT-X-DISCONTINUITY')
                l += [f'#EXTINF:{SEG}.0,', f'/hls/{src}/{k % n}.ts?{k}']
            return self.out('\n'.join(l) + '\n', 'application/x-mpegURL')
        m = re.match(r'/hls/(\w+)/(\d+)\.ts', p)
        if m: return self.file(f'{V}/hls-{m[1]}/{m[2]}.ts', 'video/mp2t')
        if re.match(r'/play/\d+/index\.m3u8', p): self.path = '/live/u/p/1.m3u8'; return self.go()
        m = re.match(r'/movie/[^/]+/[^/]+/(\d+)\.(\w+)', p)
        if m:
            i = int(m[1]); f = {2: 'multi.mkv', 3: 'old.avi', 4: 'hevc.mkv', 5: 'big.mkv', 7: 'dolby.mkv', 8: 'old.flv'}.get(i, 'film.mp4')
            return self.out('gone', 'text/plain', 404) if i == 6 else self.file(f'{V}/{f}', 'video/mp4')
        if p.startswith('/series/'): return self.file(f'{V}/ep.mp4', 'video/mp4')
        m = re.match(r'/timeshift/[^/]+/[^/]+/(\d+)/([\d:-]+)/(\d+)\.ts', p)
        if m: return self.file(f'{V}/arc.ts', 'video/mp2t')
        self.out('nothing', 'text/plain', 404)
s = ThreadingHTTPServer(('0.0.0.0', PORT), H); s.daemon_threads = True; print('provider on', PORT, flush=True); s.serve_forever()
