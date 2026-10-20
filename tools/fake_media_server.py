"""Repo-owned fake Jellyfin/Emby/Xtream server for StreamBox P2.2/P2.3 checks. Python 3 standard library only.

Never point StreamBox at a real or public media server or Xtream panel for testing; use this instead.

Fixtures: user `demo` (password below), a Movies library (2 movies, one with a resume position) and a
Shows library (one series: season 1 with 3 episodes returned deliberately out of order, plus a season 0 special).

Xtream fixtures (`--kind xtream`, user and password in XTREAM_USER / XTREAM_PASSWORD below): one live channel,
one movie category with 2 movies (one labelled `.mkv`), one series category with one series whose season 1 has
3 episodes returned out of order and whose season 2 has 1 episode. Movie, episode and live paths
(`/movie|series|live/<user>/<pass>/<id>.<ext>`) all serve the `--video` clip as is (default: the 60 s
`build/av-sync-clip.mp4`, so a 10 s position counts as resumable) (the live `.m3u8` path too;
there is no ffmpeg to cut HLS segments). Unfiltered `get_vod_streams` / `get_series` calls get HTTP 400, so
the log shows if the app ever asks for a whole catalogue.

Usage:
  python3 tools/fake_media_server.py [--kind jellyfin|emby|xtream] [--video build/subtitle-media/subtitle-clip.mov]
                                     [--port 8096] [--expire-tokens]
  python3 tools/fake_media_server.py --selftest

  --kind           switches ProductName and the accepted stream key (`ApiKey` for Jellyfin, `api_key` for Emby),
                   or serves the Xtream `player_api.php` panel instead (`xtream`).
  --expire-tokens  rejects every token issued before this server process started (forces "Sign in again").
                   Ignored by `xtream`.

Stdout carries one line per notable request and never a token or password. Progress reports are logged as
`<event> item=<id> ticks=<n> paused=<b>`. The Xtream mode logs `xtream <action> ...` and
`xtream stream kind=<k> id=<id>` lines, never the username, the password or a request path. Tokens are HMAC-signed so they survive a server restart (the app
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
# Xtream resume needs a clip longer than 20 s: resumeFrom() drops positions under 5 s or in the last 15 s,
# so the 12 s subtitle clip could never show Continue watching. The 60 s clip comes from
# `swift tools/make_av_sync_clip.swift`; episode `duration_secs` below matches it.
DEFAULT_XTREAM_VIDEO = 'build/av-sync-clip.mp4'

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

# Xtream panel fixture account: letters and digits only (the simulator keyboard remaps symbols).
XTREAM_USER = 'xtdemo'
XTREAM_PASSWORD = 'xtfake2026'
XT_LIVE_CATEGORY = '1'
XT_LIVE_STREAM = 101
XT_VOD_CATEGORY = '10'
XT_SERIES_CATEGORY = '20'
XT_SERIES = 301


def xtream_fixtures():
    """Ids are mixed numbers and strings on purpose: real panels do both, and the app reads them leniently."""
    def episode(ep_id, num, title):
        return {'id': ep_id, 'episode_num': num, 'title': title, 'container_extension': 'mp4',
                'info': {'duration_secs': 60, 'duration': '00:01:00'}, 'season': None}

    return {
        'live_categories': [{'category_id': XT_LIVE_CATEGORY, 'category_name': 'Fake Live', 'parent_id': 0}],
        'live_streams': [{'num': 1, 'name': 'Fake Live One', 'stream_type': 'live', 'stream_id': XT_LIVE_STREAM,
                          'stream_icon': '', 'epg_channel_id': None, 'category_id': XT_LIVE_CATEGORY}],
        'vod_categories': [{'category_id': XT_VOD_CATEGORY, 'category_name': 'Fake Movies', 'parent_id': 0}],
        'vod_streams': {XT_VOD_CATEGORY: [
            {'num': 1, 'name': 'Fake Xtream Movie', 'stream_type': 'movie', 'stream_id': 201,
             'container_extension': 'mp4', 'category_id': XT_VOD_CATEGORY, 'rating': '', 'stream_icon': ''},
            {'num': 2, 'name': 'Fake Xtream Mkv', 'stream_type': 'movie', 'stream_id': '202',
             'container_extension': 'mkv', 'category_id': XT_VOD_CATEGORY, 'rating': '', 'stream_icon': ''},
        ]},
        'series_categories': [{'category_id': XT_SERIES_CATEGORY, 'category_name': 'Fake Shows', 'parent_id': 0}],
        'series': {XT_SERIES_CATEGORY: [
            {'num': 1, 'name': 'Fake Xtream Series', 'series_id': XT_SERIES, 'cover': '',
             'category_id': XT_SERIES_CATEGORY},
        ]},
        'series_info': {str(XT_SERIES): {
            'seasons': [{'season_number': 1, 'name': 'Season 1'}, {'season_number': '2', 'name': 'Season 2'}],
            'info': {'name': 'Fake Xtream Series'},
            # Season 1 deliberately out of order: the client must sort episodes itself.
            'episodes': {
                '1': [episode('403', '3', 'S1 E3 Third'), episode(401, 1, 'S1 E1 First'),
                      episode('402', 2, 'S1 E2 Second')],
                '2': [episode('404', 1, 'S2 E1 Return')],
            },
        }},
    }


def xtream_stream_ids():
    fx = xtream_fixtures()
    movies = {str(m['stream_id']) for ms in fx['vod_streams'].values() for m in ms}
    episodes = {str(e['id']) for info in fx['series_info'].values() for eps in info['episodes'].values()
                for e in eps}
    return {'live': {str(XT_LIVE_STREAM)}, 'movie': movies, 'series': episodes}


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
        self.xtream = xtream_fixtures()
        self.xtream_ids = xtream_stream_ids()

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
            if state.kind == 'xtream':
                return self.xtream_get(path, query)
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
            self.send_clip(lambda rng: state.log(f'stream item={item_id} session={tag} range={rng or "-"}'))

        def send_clip(self, log_first):
            """Serves the --video clip with Range support. `log_first(range)` runs once per GET from byte 0."""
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
                log_first(rng)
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

        # MARK: xtream

        def xtream_get(self, path, query):
            """`player_api.php` plus `/movie|series|live/<user>/<pass>/<id>.<ext>`. Never logs path or query."""
            if path == '/player_api.php':
                return self.xtream_api(query)
            m = re.fullmatch(r'/(movie|series|live)/([^/]+)/([^/]+)/([^/]+)\.([A-Za-z0-9]+)', path)
            if m:
                kind, user, password, item_id, ext = m.groups()
                if urllib.parse.unquote(user) != XTREAM_USER or urllib.parse.unquote(password) != XTREAM_PASSWORD:
                    state.log(f'xtream 401 stream kind={kind}')
                    return self.send_empty(401)
                if item_id not in state.xtream_ids[kind]:
                    state.log(f'xtream 404 stream kind={kind} id={item_id}')
                    return self.send_empty(404)
                return self.send_clip(lambda rng: state.log(
                    f'xtream stream kind={kind} id={item_id} ext={ext} range={rng or "-"}'))
            state.log('xtream 404 unknown path')
            self.send_empty(404)

        def xtream_api(self, query):
            def arg(name):
                return (query.get(name) or [None])[0]

            action = arg('action') or 'auth'
            if arg('username') != XTREAM_USER or arg('password') != XTREAM_PASSWORD:
                # Real panels answer 200 with auth 0 for a wrong account.
                state.log(f'xtream {action}: account rejected (auth 0)')
                return self.send_json(200, {'user_info': {'auth': 0}})
            fx = state.xtream
            if action == 'auth':
                state.log('xtream auth ok')
                now = int(time.time())
                return self.send_json(200, {
                    'user_info': {'username': XTREAM_USER, 'auth': 1, 'status': 'Active', 'message': '',
                                  'exp_date': str(now + 365 * 86400), 'is_trial': '0',
                                  'active_cons': '0', 'max_connections': '1',
                                  'allowed_output_formats': ['m3u8', 'ts']},
                    'server_info': {'url': '127.0.0.1', 'port': '8096', 'https_port': '8443',
                                    'server_protocol': 'http', 'timestamp_now': now}})
            listed = {'get_live_categories': fx['live_categories'], 'get_live_streams': fx['live_streams'],
                      'get_vod_categories': fx['vod_categories'],
                      'get_series_categories': fx['series_categories']}
            if action in listed:
                body = listed[action]
                state.log(f'xtream {action} count={len(body)}')
                return self.send_json(200, body)
            if action in ('get_vod_streams', 'get_series'):
                category = arg('category_id')
                if not category:
                    state.log(f'xtream 400 {action} without category_id (whole catalogue asked)')
                    return self.send_empty(400)
                table = fx['vod_streams'] if action == 'get_vod_streams' else fx['series']
                body = table.get(category, [])
                state.log(f'xtream {action} category={category} count={len(body)}')
                return self.send_json(200, body)
            if action == 'get_series_info':
                series_id = arg('series_id')
                info = fx['series_info'].get(series_id or '')
                if info is None:
                    state.log(f'xtream get_series_info series={series_id} unknown')
                    return self.send_json(200, [])
                order = ';'.join(f'S{k}:' + ','.join(str(e['episode_num']) for e in v)
                                 for k, v in info['episodes'].items())
                state.log(f'xtream get_series_info series={series_id} order=[{order}]')
                return self.send_json(200, info)
            state.log(f'xtream {action}: unknown action')
            return self.send_json(200, [])

        def do_POST(self):
            path = urllib.parse.urlsplit(self.path).path
            if state.kind == 'xtream':
                state.log('xtream 404 POST')
                return self.send_empty(404)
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
        run_xtream_selftest(tmp.name)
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


def run_xtream_selftest(video):
    state = State('xtream', video, expire_tokens=False)
    state.quiet = True
    server = serve(state, 0)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    base = f'http://127.0.0.1:{server.server_address[1]}'

    def get(path, headers=None, raw=False):
        req = urllib.request.Request(base + path, headers=dict(headers or {}))
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                ctype = resp.headers.get('Content-Type')
                return resp.status, (payload if raw else json.loads(payload)), ctype
        except urllib.error.HTTPError as e:
            return e.code, None, None

    def api(action=None, password=XTREAM_PASSWORD, **extra):
        q = {'username': XTREAM_USER, 'password': password}
        if action:
            q['action'] = action
        q.update(extra)
        code, body, ctype = get('/player_api.php?' + urllib.parse.urlencode(q))
        assert code != 200 or ctype == 'application/json', ctype
        return code, body

    try:
        code, auth = api()
        assert code == 200 and auth['user_info']['auth'] == 1 and auth['user_info']['status'] == 'Active', auth
        code, bad = api(password='wrong')
        assert code == 200 and bad['user_info']['auth'] == 0, bad
        code, bad = api('get_vod_categories', password='wrong')
        assert code == 200 and bad['user_info']['auth'] == 0, bad
        code, cats = api('get_live_categories')
        assert [c['category_name'] for c in cats] == ['Fake Live'], cats
        code, live = api('get_live_streams')
        assert len(live) == 1 and live[0]['stream_type'] == 'live', live
        code, vcats = api('get_vod_categories')
        assert [c['category_id'] for c in vcats] == [XT_VOD_CATEGORY], vcats
        assert api('get_vod_streams')[0] == 400  # never the whole catalogue
        code, movies = api('get_vod_streams', category_id=XT_VOD_CATEGORY)
        assert sorted(m['container_extension'] for m in movies) == ['mkv', 'mp4'], movies
        assert api('get_vod_streams', category_id='999')[1] == []
        code, scats = api('get_series_categories')
        assert [c['category_id'] for c in scats] == [XT_SERIES_CATEGORY], scats
        assert api('get_series')[0] == 400
        code, series = api('get_series', category_id=XT_SERIES_CATEGORY)
        assert [s['series_id'] for s in series] == [XT_SERIES], series
        code, info = api('get_series_info', series_id=str(XT_SERIES))
        assert [str(e['episode_num']) for e in info['episodes']['1']] == ['3', '1', '2'], info  # out of order
        assert len(info['episodes']['2']) == 1, info
        assert api('get_series_info', series_id='999')[1] == []
        cred = f'{XTREAM_USER}/{XTREAM_PASSWORD}'
        code, body, ctype = get(f'/movie/{cred}/201.mp4', raw=True)
        assert code == 200 and len(body) == 100 and ctype.startswith('video/'), code
        code, body, _ = get(f'/movie/{cred}/202.mkv', headers={'Range': 'bytes=10-19'}, raw=True)
        assert code == 206 and body == b'0123456789', (code, body)
        assert get(f'/series/{cred}/401.mp4', raw=True)[0] == 200
        assert get(f'/live/{cred}/{XT_LIVE_STREAM}.m3u8', raw=True)[0] == 200
        assert get(f'/movie/{XTREAM_USER}/wrong/201.mp4', raw=True)[0] == 401
        assert get(f'/series/{cred}/999.mp4', raw=True)[0] == 404
        assert get(f'/live/{cred}/201.m3u8', raw=True)[0] == 404  # a movie id is not a live id
        for secret in (XTREAM_USER, XTREAM_PASSWORD, 'player_api', '/movie/', '/series/', '/live/'):
            assert not any(secret in line for line in state.log_lines), f'{secret!r} leaked into the log'
    finally:
        server.shutdown()
        server.server_close()


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--kind', choices=('jellyfin', 'emby', 'xtream'), default='jellyfin')
    parser.add_argument('--video', default=None,
                        help=f'default {DEFAULT_VIDEO} ({DEFAULT_XTREAM_VIDEO} for xtream)')
    parser.add_argument('--port', type=int, default=8096)
    parser.add_argument('--expire-tokens', action='store_true')
    parser.add_argument('--selftest', action='store_true')
    args = parser.parse_args()
    if args.selftest:
        selftest()
        return
    if args.video is None:
        args.video = DEFAULT_XTREAM_VIDEO if args.kind == 'xtream' else DEFAULT_VIDEO
    if not Path(args.video).is_file():
        tool = 'make_av_sync_clip' if args.video == DEFAULT_XTREAM_VIDEO else 'make_subtitle_clip'
        sys.exit(f'video not found: {args.video} (run: swift tools/{tool}.swift)')
    state = State(args.kind, args.video, args.expire_tokens)
    server = serve(state, args.port)
    print(f'fake {args.kind} server on http://127.0.0.1:{args.port} expire_tokens={args.expire_tokens}', flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == '__main__':
    main()
