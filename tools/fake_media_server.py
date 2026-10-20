"""Repo-owned fake Jellyfin/Emby server for StreamBox P2.2 checks. Python 3 standard library only.

Never point StreamBox at a real or public media server for testing; use this instead.

Fixtures: user `demo` (password below), a Movies library (2 movies, one with a resume position) and a
Shows library (one series: season 1 with 3 episodes returned deliberately out of order, plus a season 0 special).

Usage:
  python3 tools/fake_media_server.py [--kind jellyfin|emby] [--video build/subtitle-media/subtitle-clip.mov]
                                     [--port 8096] [--expire-tokens]
  python3 tools/fake_media_server.py --selftest

  --kind           switches ProductName and the accepted stream key (`ApiKey` for Jellyfin, `api_key` for Emby).
  --expire-tokens  rejects every token issued before this server process started (forces "Sign in again").

Stdout carries one line per notable request and never a token or password. Progress reports are logged as
`<event> item=<id> ticks=<n> paused=<b>`. Tokens are HMAC-signed so they survive a server restart (the app
keeps its token across a fake restart, like a real server); `session=<x>` is a one-way fingerprint, not the token.
"""
import argparse
import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

FIXTURE_USER = 'demo'
FIXTURE_PASSWORD = 'fakedemo2026'  # letters and digits only: the simulator's TR hardware layout remaps symbols
USER_ID = 'f00dfeed000000000000000000000001'
SERVER_ID = 'fa4e0000000000000000000000000001'
# Fixed signing key: only the fake trusts it, and only on 127.0.0.1.
SIGNING_KEY = b'streambox-fake-media-server'
TICKS_PER_SECOND = 10_000_000
CLIP_TICKS = 12 * TICKS_PER_SECOND
DEFAULT_VIDEO = 'build/subtitle-media/subtitle-clip.mov'

MOVIES = 'a0000000000000000000000000000001'
SHOWS = 'a0000000000000000000000000000002'
SERIES = 'b0000000000000000000000000000001'
SEASON0 = 'c0000000000000000000000000000000'
SEASON1 = 'c0000000000000000000000000000001'
MOVIE1 = 'd0000000000000000000000000000001'
MOVIE2 = 'd0000000000000000000000000000002'
E1 = 'e0000000000000000000000000000001'
E2 = 'e0000000000000000000000000000002'
E3 = 'e0000000000000000000000000000003'
SPECIAL = 'e0000000000000000000000000000000'


def fixture_items():
    def movie(item_id, name, position=0):
        return {'Id': item_id, 'Name': name, 'Type': 'Movie', 'ParentId': MOVIES, 'RunTimeTicks': CLIP_TICKS,
                'UserData': {'PlaybackPositionTicks': position, 'Played': False}}

    def episode(item_id, season_id, season_no, number, name):
        return {'Id': item_id, 'Name': name, 'Type': 'Episode', 'ParentId': season_id, 'SeriesId': SERIES,
                'SeriesName': 'Fake Series', 'ParentIndexNumber': season_no, 'IndexNumber': number,
                'RunTimeTicks': CLIP_TICKS, 'UserData': {'PlaybackPositionTicks': 0, 'Played': False}}

    items = [
        {'Id': MOVIES, 'Name': 'Movies', 'Type': 'CollectionFolder', 'CollectionType': 'movies'},
        {'Id': SHOWS, 'Name': 'Shows', 'Type': 'CollectionFolder', 'CollectionType': 'tvshows'},
        movie(MOVIE1, 'Fake Movie One'),
        movie(MOVIE2, 'Fake Movie Two', position=4 * TICKS_PER_SECOND),
        {'Id': SERIES, 'Name': 'Fake Series', 'Type': 'Series', 'ParentId': SHOWS},
        {'Id': SEASON0, 'Name': 'Specials', 'Type': 'Season', 'ParentId': SERIES, 'IndexNumber': 0,
         'SeriesName': 'Fake Series'},
        {'Id': SEASON1, 'Name': 'Season 1', 'Type': 'Season', 'ParentId': SERIES, 'IndexNumber': 1,
         'SeriesName': 'Fake Series'},
        # Deliberately out of order: the client must sort episodes itself.
        episode(E3, SEASON1, 1, 3, 'E3 Third'),
        episode(E1, SEASON1, 1, 1, 'E1 First'),
        episode(E2, SEASON1, 1, 2, 'E2 Second'),
        episode(SPECIAL, SEASON0, 0, 1, 'Special One'),
    ]
    return {item['Id']: item for item in items}


class State:
    def __init__(self, kind, video, expire_tokens):
        self.kind = kind
        self.video = Path(video)
        self.started = int(time.time())
        self.expire_tokens = expire_tokens
        self.items = fixture_items()
        self.order = list(self.items)
        self.revoked = set()
        self.lock = threading.Lock()
        self.log_lines = []
        self.quiet = False

    def log(self, line):
        with self.lock:
            self.log_lines.append(line)
        if not self.quiet:
            print(line, flush=True)

    @property
    def stream_key(self):
        return 'ApiKey' if self.kind == 'jellyfin' else 'api_key'

    @property
    def wrong_stream_key(self):
        return 'api_key' if self.kind == 'jellyfin' else 'ApiKey'

    def issue_token(self):
        issued = int(time.time())
        nonce = secrets.token_hex(4)
        body = f'{issued}.{nonce}'
        mac = hmac.new(SIGNING_KEY, body.encode(), hashlib.sha256).hexdigest()[:24]
        token = f'{body}.{mac}'
        return token, self.tag(token)

    @staticmethod
    def tag(token):
        """A short one-way fingerprint, so the log can tell sessions apart without printing the token."""
        return hashlib.sha256(token.encode()).hexdigest()[:8]

    def check_token(self, token):
        """Returns the session tag (not the token) or None."""
        if not token:
            return None
        parts = token.split('.')
        if len(parts) != 3:
            return None
        issued, nonce, mac = parts
        expected = hmac.new(SIGNING_KEY, f'{issued}.{nonce}'.encode(), hashlib.sha256).hexdigest()[:24]
        if not hmac.compare_digest(mac, expected) or token in self.revoked:
            return None
        if self.expire_tokens and (not issued.isdigit() or int(issued) < self.started):
            return None
        return self.tag(token)


AUTH_PAIR = re.compile(r'(\w+)="([^"]*)"')


def parse_media_browser(value):
    if not value or not value.startswith('MediaBrowser '):
        return None
    return {k: urllib.parse.unquote(v) for k, v in AUTH_PAIR.findall(value[len('MediaBrowser '):])}


def make_handler(state):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = 'HTTP/1.1'
        server_version = 'FakeMediaServer'

        def log_message(self, *_):  # The default access log prints query strings, which carry the token.
            pass

        # MARK: plumbing

        def send_json(self, code, body):
            data = json.dumps(body).encode()
            self.send_response(code)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            if self.command != 'HEAD':
                self.wfile.write(data)

        def send_empty(self, code):
            self.send_response(code)
            self.send_header('Content-Length', '0')
            self.end_headers()

        def read_json(self):
            length = int(self.headers.get('Content-Length') or 0)
            raw = self.rfile.read(length) if length else b''
            try:
                return json.loads(raw or b'{}')
            except ValueError:
                return None

        def auth_fields(self):
            """The client sends the same MediaBrowser value in both headers. Jellyfin reads `Authorization`,
            Emby reads `X-Emby-Authorization`; the fake requires the one its kind reads and both to match."""
            primary = 'Authorization' if state.kind == 'jellyfin' else 'X-Emby-Authorization'
            fields = parse_media_browser(self.headers.get(primary))
            other = self.headers.get('X-Emby-Authorization' if primary == 'Authorization' else 'Authorization')
            if fields is None or other != self.headers.get(primary):
                return None
            if fields.get('Client') != 'StreamBox':
                return None
            return fields

        def session(self):
            fields = self.auth_fields()
            if fields is None or not fields.get('DeviceId'):
                return None
            header_token = fields.get('Token')
            emby_token = self.headers.get('X-Emby-Token')
            emby_token = urllib.parse.unquote(emby_token) if emby_token else None
            if header_token is None or emby_token != header_token:
                return None
            return state.check_token(header_token)

        def require_session(self, path):
            tag = self.session()
            if tag is None:
                state.log(f'401 {self.command} {path}')
                self.send_empty(401)
            return tag

        def item_view(self, item):
            view = dict(item)
            if 'UserData' in view:
                view['UserData'] = dict(view['UserData'])
            return view

        # MARK: routes

        def do_HEAD(self):
            self.do_GET()

        def do_GET(self):
            url = urllib.parse.urlsplit(self.path)
            path = url.path
            query = urllib.parse.parse_qs(url.query)
            if path == '/System/Info/Public':
                product = 'Jellyfin Server' if state.kind == 'jellyfin' else 'Emby Server'
                return self.send_json(200, {'ProductName': product, 'ServerName': 'StreamBox Fake',
                                            'Version': '10.10.0' if state.kind == 'jellyfin' else '4.8.0.0',
                                            'Id': SERVER_ID, 'LocalAddress': 'http://127.0.0.1:8096'})
            m = re.fullmatch(r'/Videos/([^/]+)/(stream|master\.m3u8)', path)
            if m:
                return self.video(m.group(1), m.group(2), query)
            m = re.fullmatch(r'/Users/([^/]+)/(Views|Items|Items/Resume)', path)
            if m:
                tag = self.require_session(path)
                if tag is None:
                    return
                if m.group(1) != USER_ID:
                    return self.send_empty(404)
                if m.group(2) == 'Views':
                    items = [self.item_view(state.items[i]) for i in (MOVIES, SHOWS)]
                    state.log(f'views session={tag}')
                    return self.send_json(200, {'Items': items, 'TotalRecordCount': len(items)})
                if m.group(2) == 'Items/Resume':
                    with state.lock:
                        items = [self.item_view(i) for i in state.items.values()
                                 if i.get('UserData', {}).get('PlaybackPositionTicks', 0) > 0]
                    names = ','.join(i['Name'] for i in items)
                    state.log(f'resume session={tag} items=[{names}]')
                    return self.send_json(200, {'Items': items, 'TotalRecordCount': len(items)})
                parent = (query.get('ParentId') or [''])[0]
                start = int((query.get('StartIndex') or ['0'])[0])
                limit = int((query.get('Limit') or ['100'])[0])
                with state.lock:
                    # Fixture order, ignoring SortBy on purpose.
                    children = [self.item_view(state.items[i]) for i in state.order
                                if state.items[i].get('ParentId') == parent]
                page = children[start:start + limit]
                state.log(f'items parent={parent} session={tag} order=[{",".join(i["Name"] for i in page)}]')
                return self.send_json(200, {'Items': page, 'TotalRecordCount': len(children)})
            self.send_empty(404)

        def video(self, item_id, endpoint, query):
            token = (query.get(state.stream_key) or [None])[0]
            tag = state.check_token(token)
            if tag is None:
                wrong = ' (wrong key name)' if state.wrong_stream_key in query else ''
                state.log(f'401 video item={item_id}{wrong}')
                return self.send_empty(401)
            if endpoint == 'master.m3u8':
                state.log(f'transcode 404 item={item_id} session={tag}')
                return self.send_empty(404)
            if item_id not in state.items or (query.get('static') or [''])[0] != 'true':
                return self.send_empty(404)
            try:
                data = state.video.read_bytes()
            except OSError:
                state.log('video file missing')
                return self.send_empty(500)
            total = len(data)
            start, end = 0, total - 1
            status = 200
            rng = self.headers.get('Range')
            if rng:
                rm = re.fullmatch(r'bytes=(\d*)-(\d*)', rng.strip())
                if rm:
                    if rm.group(1):
                        start = int(rm.group(1))
                        end = int(rm.group(2)) if rm.group(2) else total - 1
                    elif rm.group(2):
                        start = max(0, total - int(rm.group(2)))
                    end = min(end, total - 1)
                    if start > end:
                        self.send_response(416)
                        self.send_header('Content-Range', f'bytes */{total}')
                        self.send_header('Content-Length', '0')
                        self.end_headers()
                        return
                    status = 206
            chunk = data[start:end + 1]
            if self.command == 'GET' and start == 0:
                state.log(f'stream item={item_id} session={tag} range={rng or "-"}')
            self.send_response(status)
            ctype = 'video/quicktime' if state.video.suffix == '.mov' else 'video/mp4'
            self.send_header('Content-Type', ctype)
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('Content-Length', str(len(chunk)))
            if status == 206:
                self.send_header('Content-Range', f'bytes {start}-{end}/{total}')
            self.end_headers()
            if self.command == 'GET':
                try:
                    self.wfile.write(chunk)
                except (BrokenPipeError, ConnectionResetError):
                    pass

        def do_POST(self):
            path = urllib.parse.urlsplit(self.path).path
            if path == '/Users/AuthenticateByName':
                fields = self.auth_fields()
                body = self.read_json()
                if fields is None or not fields.get('DeviceId') or 'Token' in fields:
                    state.log('400 auth: bad MediaBrowser header')
                    return self.send_empty(400)
                if not isinstance(body, dict) or body.get('Username') != FIXTURE_USER \
                        or body.get('Pw') != FIXTURE_PASSWORD:
                    state.log('401 auth: wrong user or password')
                    return self.send_empty(401)
                token, tag = state.issue_token()
                state.log(f'auth ok user={FIXTURE_USER} session={tag} device={fields.get("Device")}')
                return self.send_json(200, {'User': {'Id': USER_ID, 'Name': FIXTURE_USER, 'ServerId': SERVER_ID},
                                            'AccessToken': token, 'ServerId': SERVER_ID})
            if path == '/Sessions/Logout':
                tag = self.require_session(path)
                if tag is None:
                    return
                state.revoked.add(parse_media_browser(self.headers.get('Authorization')
                                                      or self.headers.get('X-Emby-Authorization'))['Token'])
                state.log(f'logout session={tag}')
                return self.send_empty(204)
            events = {'/Sessions/Playing': 'playing', '/Sessions/Playing/Progress': 'progress',
                      '/Sessions/Playing/Stopped': 'stopped'}
            if path in events:
                tag = self.require_session(path)
                if tag is None:
                    return
                body = self.read_json()
                if not isinstance(body, dict) or not body.get('ItemId') or 'PositionTicks' not in body \
                        or 'IsPaused' not in body or not body.get('PlaySessionId'):
                    state.log(f'400 {events[path]}: incomplete body')
                    return self.send_empty(400)
                item_id = body['ItemId']
                ticks = int(body['PositionTicks'])
                paused = 'true' if body['IsPaused'] else 'false'
                with state.lock:
                    item = state.items.get(item_id)
                    if item and 'UserData' in item and events[path] != 'playing':
                        played = events[path] == 'stopped' and ticks >= item['RunTimeTicks'] * 0.9
                        item['UserData']['PlaybackPositionTicks'] = 0 if played else ticks
                        if played:
                            item['UserData']['Played'] = True
                state.log(f'{events[path]} item={item_id} ticks={ticks} paused={paused}')
                return self.send_empty(204)
            self.send_empty(404)

    return Handler


def serve(state, port):
    server = ThreadingHTTPServer(('127.0.0.1', port), make_handler(state))
    server.daemon_threads = True
    return server


# MARK: self-test


def selftest():
    import tempfile
    tmp = tempfile.NamedTemporaryFile(suffix='.mov', delete=False)
    tmp.write(b'0123456789' * 10)
    tmp.close()
    try:
        for kind in ('jellyfin', 'emby'):
            run_selftest(kind, tmp.name)
    finally:
        os.unlink(tmp.name)
    print('selftest OK')


def run_selftest(kind, video):
    state = State(kind, video, expire_tokens=False)
    state.quiet = True
    server = serve(state, 0)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    base = f'http://127.0.0.1:{server.server_address[1]}'

    def header(token=None, device='Pixel ğ "9", x'):
        value = ('MediaBrowser Client="StreamBox", Device="' + urllib.parse.quote(device, safe='')
                 + '", DeviceId="dev-1", Version="1.0"')
        if token:
            value += f', Token="{urllib.parse.quote(token, safe="")}"'
        h = {'Authorization': value, 'X-Emby-Authorization': value, 'Accept': 'application/json'}
        if token:
            h['X-Emby-Token'] = urllib.parse.quote(token, safe='')
        return h

    def call(method, path, body=None, headers=None, raw=False):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(base + path, data=data, method=method, headers=dict(headers or {}))
        if data is not None:
            req.add_header('Content-Type', 'application/json')
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                return resp.status, (payload if raw else (json.loads(payload) if payload else None))
        except urllib.error.HTTPError as e:
            return e.code, None

    try:
        code, info = call('GET', '/System/Info/Public', headers=header())
        assert code == 200 and ('Jellyfin' if kind == 'jellyfin' else 'Emby') in info['ProductName'], info
        code, _ = call('POST', '/Users/AuthenticateByName', {'Username': 'demo', 'Pw': 'wrong'}, header())
        assert code == 401, code
        code, auth = call('POST', '/Users/AuthenticateByName', {'Username': 'demo', 'Pw': FIXTURE_PASSWORD}, header())
        assert code == 200 and auth['User']['Id'] == USER_ID and auth['AccessToken'], auth
        token = auth['AccessToken']
        h = header(token)
        assert call('GET', f'/Users/{USER_ID}/Views', headers=header())[0] == 401
        assert call('GET', f'/Users/{USER_ID}/Views', headers=header('1.2.3'))[0] == 401
        code, views = call('GET', f'/Users/{USER_ID}/Views', headers=h)
        assert code == 200 and [i['Name'] for i in views['Items']] == ['Movies', 'Shows'], views
        q = 'Fields=UserData%2CRunTimeTicks&EnableImages=false&StartIndex=0&Limit=100'
        code, movies = call('GET', f'/Users/{USER_ID}/Items?ParentId={MOVIES}&SortBy=SortName&{q}', headers=h)
        assert code == 200 and len(movies['Items']) == 2, movies
        code, seasons = call('GET', f'/Users/{USER_ID}/Items?ParentId={SERIES}&SortBy=SortName&{q}', headers=h)
        assert sorted(i['IndexNumber'] for i in seasons['Items']) == [0, 1], seasons
        sort = 'ParentIndexNumber%2CIndexNumber%2CSortName'
        code, eps = call('GET', f'/Users/{USER_ID}/Items?ParentId={SEASON1}&SortBy={sort}&{q}', headers=h)
        assert [i['IndexNumber'] for i in eps['Items']] == [3, 1, 2], eps  # out of order on purpose
        code, resume = call('GET', f'/Users/{USER_ID}/Items/Resume?Limit=20&Fields=UserData%2CRunTimeTicks', headers=h)
        assert [i['Id'] for i in resume['Items']] == [MOVIE2], resume
        report = {'ItemId': E2, 'PositionTicks': 5 * TICKS_PER_SECOND, 'IsPaused': False, 'PlaySessionId': 'ps'}
        assert call('POST', '/Sessions/Playing', report, h)[0] == 204
        assert call('POST', '/Sessions/Playing/Progress', report, h)[0] == 204
        assert call('POST', '/Sessions/Playing/Stopped', dict(report, PositionTicks=6 * TICKS_PER_SECOND), h)[0] == 204
        code, eps = call('GET', f'/Users/{USER_ID}/Items?ParentId={SEASON1}&{q}', headers=h)
        e2 = next(i for i in eps['Items'] if i['Id'] == E2)
        assert e2['UserData']['PlaybackPositionTicks'] == 6 * TICKS_PER_SECOND, e2
        key, wrong = state.stream_key, state.wrong_stream_key
        tq = urllib.parse.quote(token, safe='')
        code, body = call('GET', f'/Videos/{E2}/stream?static=true&{key}={tq}', raw=True)
        assert code == 200 and len(body) == 100, code
        code, body = call('GET', f'/Videos/{E2}/stream?static=true&{key}={tq}', headers={'Range': 'bytes=10-19'},
                          raw=True)
        assert code == 206 and body == b'0123456789', (code, body)
        assert call('GET', f'/Videos/{E2}/stream?static=true&{wrong}={tq}', raw=True)[0] == 401
        assert call('GET', f'/Videos/{E2}/master.m3u8?MediaSourceId={E2}&{key}={tq}', raw=True)[0] == 404
        assert call('POST', '/Sessions/Logout', None, h)[0] == 204
        assert call('GET', f'/Users/{USER_ID}/Views', headers=h)[0] == 401
        expired = State(kind, video, expire_tokens=True)
        expired.started = int(time.time()) + 10
        assert expired.check_token(token) is None
        assert not any(token in line for line in state.log_lines), 'token leaked into the log'
        assert not any(FIXTURE_PASSWORD in line for line in state.log_lines), 'password leaked into the log'
    finally:
        server.shutdown()
        server.server_close()


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--kind', choices=('jellyfin', 'emby'), default='jellyfin')
    parser.add_argument('--video', default=DEFAULT_VIDEO)
    parser.add_argument('--port', type=int, default=8096)
    parser.add_argument('--expire-tokens', action='store_true')
    parser.add_argument('--selftest', action='store_true')
    args = parser.parse_args()
    if args.selftest:
        selftest()
        return
    if not Path(args.video).is_file():
        sys.exit(f'video not found: {args.video} (run: swift tools/make_subtitle_clip.swift)')
    state = State(args.kind, args.video, args.expire_tokens)
    server = serve(state, args.port)
    print(f'fake {args.kind} server on http://127.0.0.1:{args.port} expire_tokens={args.expire_tokens}', flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == '__main__':
    main()
