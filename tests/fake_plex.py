"""Fake Plex Media Server for testing the launcher's Continue watching row.

Local only. Serves the endpoints the launcher calls, with made-up data:
  GET /hubs/continueWatching        -> JSON MediaContainer with the list inside a Hub
  GET /photo/:/transcode?url=...    -> the picture named in url
  GET /library/onDeck               -> an old item that must not show up
  GET /library/fake/thumb{N}.jpg    -> the still on the tile
  GET /library/fake/art{N}.jpg      -> the artwork behind the home screen (only with an art folder)
The token must arrive in the X-Plex-Token header; a token in the URL is answered with 400.

Default port 32499 (not the real Plex port 32400, so it cannot be confused with a real server).
The emulator reaches this PC at 10.0.2.2:32499.

Usage:
  python -I fake_plex.py [port] [folder with art1.jpg, art2.jpg, ...]
Stop with Ctrl+C. Any token value is accepted.
"""
import json
import os
import struct
import sys
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

HOST = "127.0.0.1"
DEFAULT_PORT = 32499
ART_DIR = sys.argv[2] if len(sys.argv) > 2 else None

# (show, episode or film, season, episode, minutes in, minutes long)
TITLES = [
    ("The Long Way Home", "Lanterns on the River", 2, 5, 31, 49),
    ("Northern Kitchen", "Bread, Butter, Smoke", 1, 3, 12, 28),
    ("Small Hours", "The Night Ferry", 3, 1, 0, 52),
    (None, "A House by the Sea", None, None, 70, 114),
    ("Fieldnotes", "What the Fox Knows", 1, 8, 40, 44),
    ("The Long Way Home", "A very long episode title that cannot possibly fit on one line", 2, 6, 3, 50),
]
COLOURS = [(200, 110, 60), (60, 140, 200), (80, 160, 90), (150, 100, 180), (190, 150, 70), (90, 90, 110)]


def make_png(rgb, w=320, h=180):
    """A solid-colour PNG with a lighter band, built by hand (no PIL needed)."""
    raw = bytearray()
    for y in range(h):
        raw.append(0)  # filter type: none
        band = h // 3 < y < 2 * h // 3
        raw.extend(bytes(min(255, v + 60) if band else v for v in rgb) * w)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)  # 8-bit RGB
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")


def art_file(n):
    path = os.path.join(ART_DIR, "art%d.jpg" % n) if ART_DIR else ""
    return path if os.path.isfile(path) else None


def item(n, show, title, season, episode, at, length):
    m = {"ratingKey": str(100 + n), "title": title, "type": "episode" if show else "movie", "grandparentTitle": show,
         "thumb": "/library/fake/thumb%d.jpg" % n, "duration": length * 60000, "viewOffset": at * 60000}
    if show:
        m.update(parentIndex=season, index=episode)
    else:
        m["year"] = 2024
    if art_file(n):
        m["grandparentArt" if show else "art"] = "/library/fake/art%d.jpg" % n
    return m


ITEMS = [item(i + 1, *t) for i, t in enumerate(TITLES)]
PICTURES = {}
for _n in range(1, len(TITLES) + 1):
    if art_file(_n):
        with open(art_file(_n), "rb") as _f:
            PICTURES["/library/fake/art%d.jpg" % _n] = PICTURES["/library/fake/thumb%d.jpg" % _n] = _f.read()
    else:
        PICTURES["/library/fake/thumb%d.jpg" % _n] = make_png(COLOURS[_n - 1])


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"  # keep connections open like a real server; closing early cut pictures short

    def log_message(self, fmt, *args):
        # log the path only; never the query string (it could carry a token)
        sys.stdout.write("%s %s\n" % (self.command, urlparse(self.path).path))
        sys.stdout.flush()

    def _send(self, code, ctype, body):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/photo/:/transcode":  # a real server resizes; the original will do here
            path = parse_qs(urlparse(self.path).query).get("url", [""])[0]
        if "X-Plex-Token" in self.path or not self.headers.get("X-Plex-Token"):
            self._send(400, "text/plain", b"send the token in the X-Plex-Token header")
        elif path == "/hubs/continueWatching":
            hub = {"title": "Continue Watching", "size": len(ITEMS), "Metadata": ITEMS}  # the shape a real server uses
            body = json.dumps({"MediaContainer": {"size": 1, "Hub": [hub]}}).encode("utf-8")
            self._send(200, "application/json", body)
        elif path == "/library/onDeck":  # long-forgotten items: the launcher must not show these
            old = [dict(ITEMS[1], ratingKey="901", title="OLD ON DECK ITEM", grandparentTitle="OLD ON DECK ITEM")]
            self._send(200, "application/json", json.dumps({"MediaContainer": {"size": 1, "Metadata": old}}).encode("utf-8"))
        elif path in PICTURES:
            data = PICTURES[path]
            self._send(200, "image/png" if data.startswith(b"\x89PNG") else "image/jpeg", data)
        else:
            self._send(404, "text/plain", b"not found")


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_PORT
    server = ThreadingHTTPServer((HOST, port), Handler)
    print("fake plex on http://%s:%d (emulator: http://10.0.2.2:%d)" % (HOST, port, port), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
