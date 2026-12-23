"""Passes requests on to FreeAI and adds the key, so that nobody has to type a key into a test phone.

1. Put your key into the file .sdk/freeai.key. Git ignores that folder.
2. python tools/relay.py
3. In Tara on an emulator: Connect FreeAI, Use another service, address http://10.0.2.2:8788/api/v1, no key.

The trials in engine/src/test (Trial.kt, Bench.kt, Seen.kt) use it too. It can be reached from this computer only, and
it never prints the key.
"""
import http.client
import os
import ssl
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEY = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '.sdk', 'freeai.key')
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8788


class Relay(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def forward(self):
        body = self.rfile.read(int(self.headers.get('Content-Length', 0)))
        with open(KEY, encoding='utf-8-sig') as f:
            head = {'Authorization': 'Bearer ' + f.read().strip(), 'Accept': self.headers.get('Accept', '*/*')}
        if body:
            head['Content-Type'] = 'application/json'
        there = http.client.HTTPSConnection('www.freeai.com', timeout=90, context=ssl.create_default_context())
        try:
            there.request(self.command, self.path, body or None, head)
            answer = there.getresponse()
            self.send_response(answer.status)
            self.send_header('Content-Type', answer.getheader('Content-Type', 'application/json'))
            self.send_header('Transfer-Encoding', 'chunked')
            self.end_headers()
            # Passed on piece by piece, so the first words arrive as soon as there are any.
            while piece := answer.read1(65536):
                self.wfile.write(b'%x\r\n%s\r\n' % (len(piece), piece))
                self.wfile.flush()
            self.wfile.write(b'0\r\n\r\n')
        except OSError as e:
            self.close_connection = True
            print('stopped:', type(e).__name__)
        finally:
            there.close()

    do_GET = do_POST = forward


if __name__ == '__main__':
    print(f'Listening on http://127.0.0.1:{PORT}/api/v1')
    ThreadingHTTPServer(('127.0.0.1', PORT), Relay).serve_forever()
