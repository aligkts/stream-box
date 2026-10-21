#!/usr/bin/env python3
"""Owned loopback-only browser fixture. Never logs paths, headers, cookies or credentials."""
import argparse
import http.server
import pathlib
import threading
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
PAGE = '''<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{color:white;background:#111;font:18px sans-serif}a{color:#7ef}video,iframe{display:block;margin:12px 0}</style><title>Browser test</title><h1>Browser fixture</h1>
<a href="/second">Second page</a> <a href="/cookie">Cookie check</a>
<video controls width="280" src="/clip.mp4"></video>
<video src="/clip.mp4"></video><video><source src="clip.mp4"></video>
<iframe src="/frame"></iframe><iframe src="http://localhost:8766/frame"></iframe>
<button onclick="let v=document.createElement('video');v.src='/dynamic.mp4';document.body.append(v)">Add video</button>
<video src="blob:http://127.0.0.1:8766/unsupported"></video>
<video id="protected" src="/protected.mp4"></video>
<script>document.getElementById('protected').dispatchEvent(new Event('encrypted',{bubbles:true}));
document.cookie='fixture=temporary; SameSite=Lax';</script>'''

class Handler(http.server.BaseHTTPRequestHandler):
    clip = ROOT/'build/av-sync-clip.mp4'
    def log_message(self, *args): pass
    def do_GET(self):
        if self.path in ('/clip.mp4','/dynamic.mp4','/protected.mp4'):
            path = self.clip
            if not path.exists(): self.send_error(404); return
            # Small owned fixture supports byte ranges so AVPlayer can inspect and seek.
            total = path.stat().st_size
            start, end = 0, total-1
            ranged = self.headers.get('Range','')
            if ranged.startswith('bytes='):
                try:
                    first,last = ranged[6:].split('-',1)
                    start = int(first or 0); end = min(total-1,int(last)) if last else total-1
                    if not 0 <= start <= end < total: raise ValueError()
                except ValueError:
                    self.send_response(416); self.end_headers(); return
            self.send_response(206 if ranged else 200)
            self.send_header('Content-Type','video/mp4')
            self.send_header('Accept-Ranges','bytes')
            self.send_header('Content-Length',str(end-start+1))
            if ranged: self.send_header('Content-Range',f'bytes {start}-{end}/{total}')
            self.end_headers()
            try:
                with path.open('rb') as source:
                    source.seek(start)
                    remaining=end-start+1
                    while remaining:
                        data=source.read(min(65536,remaining))
                        if not data: break
                        self.wfile.write(data); remaining-=len(data)
            except (BrokenPipeError,ConnectionResetError): pass
            return
        if self.path=='/': body=PAGE
        elif self.path=='/frame': body='<title>Frame</title><video src="/frame-video.mp4"></video>'
        elif self.path=='/second': body='<title>Second</title><h1>Second page</h1><a href="/">Back</a>'
        elif self.path=='/cookie':
            body='<title>Cookie check</title><p id="cookie"></p><script>document.getElementById("cookie").textContent=document.cookie.includes("fixture=")?"Temporary cookie present":"No temporary cookie";</script>'
        else: self.send_error(404); return
        data=body.encode(); self.send_response(200)
        self.send_header('Content-Type','text/html; charset=utf-8')
        self.send_header('Content-Length',str(len(data))); self.end_headers(); self.wfile.write(data)

def main():
    parser=argparse.ArgumentParser(); parser.add_argument('--selftest',action='store_true')
    parser.add_argument('--clip',type=pathlib.Path,help='Owned visible fixture video; defaults to the A/V sync clip')
    args=parser.parse_args()
    if args.clip is not None:
        if not args.clip.is_file(): parser.error('fixture video does not exist')
        Handler.clip=args.clip.resolve()
    server=http.server.ThreadingHTTPServer(('127.0.0.1',0 if args.selftest else 8766),Handler)
    if args.selftest:
        threading.Thread(target=server.serve_forever,daemon=True).start()
        base=f'http://127.0.0.1:{server.server_port}'
        try:
            assert b'Browser fixture' in urllib.request.urlopen(base+'/').read()
            assert b'frame-video' in urllib.request.urlopen(base+'/frame').read()
            assert b'No temporary cookie' in urllib.request.urlopen(base+'/cookie').read()
            request=urllib.request.Request(base+'/clip.mp4',headers={'Range':'bytes=0-31'})
            with urllib.request.urlopen(request) as response:
                assert response.status==206 and len(response.read())==32
            print('browser fixture: 4 checks passed')
        finally: server.shutdown(); server.server_close()
    else:
        print('browser fixture ready on loopback port 8766',flush=True)
        try: server.serve_forever()
        except KeyboardInterrupt: pass
        finally: server.server_close()
if __name__=='__main__': main()
