"""The few words of ntfy that the apps use, for tests on this machine only. Remembers every message, to check that nothing is readable."""
import json, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

seen, lock, up, read = [], threading.Condition(), [True], set()


class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get('Content-Length', 0))) if self.headers.get('Content-Length') else self.chunks()
        if not up[0]: self.send_error(503); return
        with lock:
            seen.append({'id': f'm{len(seen) + 1}', 'time': int(time.time()), 'event': 'message', 'topic': self.path[1:], 'message': body.decode()})
            lock.notify_all()
        self.send_response(200); self.send_header('Content-Length', '2'); self.end_headers(); self.wfile.write(b'{}')
    def chunks(self):
        out = b''
        while True:
            n = int(self.rfile.readline().strip() or b'0', 16)
            if not n: self.rfile.readline(); return out
            out += self.rfile.read(n); self.rfile.readline()
    def do_GET(self):
        boxes = self.path[1:].split('/')[0].split(','); since = self.path.split('since=')[-1]; read.update(boxes)
        if not up[0]: self.send_error(503); return
        self.send_response(200); self.send_header('Content-Type', 'application/x-ndjson'); self.send_header('Connection', 'close'); self.end_headers()
        with lock: at = int(since[1:]) if since.startswith('m') else len(seen)
        self.say({'id': 'o', 'time': int(time.time()), 'event': 'open', 'topic': ','.join(boxes)})
        while up[0]:
            with lock:
                if at >= len(seen): lock.wait(5)
                new, at = seen[at:], len(seen)
            for m in new:
                if m['topic'] in boxes: self.say(m)
            if not new: self.say({'id': 'k', 'time': int(time.time()), 'event': 'keepalive', 'topic': ','.join(boxes)})
        self.close_connection = True
    def say(self, j): self.wfile.write((json.dumps(j) + '\n').encode()); self.wfile.flush()


class Quiet(ThreadingHTTPServer):
    daemon_threads = True
    def handle_error(self, *a): pass


def start(): threading.Thread(target=Quiet(('0.0.0.0', 8099), H).serve_forever, daemon=True).start()
