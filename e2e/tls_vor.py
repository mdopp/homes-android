#!/usr/bin/env python3
"""TLS in front of a plain-HTTP Homes (cmd/homesdemo) for the emulator: the app speaks only
HTTPS, to the throwaway CA's server certificate for 10.0.2.2 (e2e/make_ca.sh). Every request
is passed on as it came, its answer back as it came; a live stream (text/event-stream) line by line. For e2e/namen_weg.sh only."""
import argparse
import http.client
import http.server
import ssl

HOP = {"connection", "keep-alive", "transfer-encoding", "te", "trailer", "upgrade", "proxy-authorization", "proxy-authenticate"}


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--port", type=int, default=8443)
    a.add_argument("--ziel", default="127.0.0.1:8651")
    a.add_argument("--cert", required=True)
    a.add_argument("--key", required=True)
    o = a.parse_args()
    host, port = o.ziel.split(":")

    class Vor(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def weiter(self):
            n = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(n) if n else None
            c = http.client.HTTPConnection(host, int(port), timeout=120)
            kopf = {k: v for k, v in self.headers.items() if k.lower() not in HOP and k.lower() != "host"}
            kopf["Host"] = o.ziel
            c.request(self.command, self.path, body=body, headers=kopf)
            r = c.getresponse()
            if (r.getheader("Content-Type") or "").startswith("text/event-stream"):
                return self.strom(r, c)
            daten = r.read()
            self.send_response(r.status, r.reason)
            for k, v in r.getheaders():
                if k.lower() not in HOP and k.lower() != "content-length":
                    self.send_header(k, v)
            self.send_header("Content-Length", str(len(daten)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(daten)
            c.close()

        def strom(self, r, c):
            """A live stream (homes' /napi/portal/events): passed on line by line as it comes, until either side ends it."""
            self.send_response(r.status, r.reason)
            for k, v in r.getheaders():
                if k.lower() not in HOP and k.lower() != "content-length":
                    self.send_header(k, v)
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
            try:
                for zeile in iter(r.readline, b""):
                    self.wfile.write(zeile)
                    self.wfile.flush()
            except OSError:
                pass
            finally:
                c.close()

        do_GET = do_POST = do_PUT = do_DELETE = do_PATCH = do_HEAD = weiter

        def log_message(self, fmt, *args):
            print("tls_vor:", self.command, self.path, fmt % args, flush=True)

    s = http.server.ThreadingHTTPServer(("0.0.0.0", o.port), Vor)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(o.cert, o.key)
    s.socket = ctx.wrap_socket(s.socket, server_side=True)
    s.serve_forever()


if __name__ == "__main__":
    main()
