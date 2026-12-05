"""A local Stremio addon for checking Interval's source picker on a TV without any real stream addon.

Every title gets the same few made-up release names, all but one (a dead link, for the error screen) playing clip.mp4 from this folder (a test
pattern; make one with
`ffmpeg -f lavfi -i testsrc2=size=1280x720:rate=24 -f lavfi -i sine -t 600 -c:v libx264 -preset ultrafast
-crf 38 -pix_fmt yuv420p -c:a aac -movflags +faststart clip.mp4`).
Run it, then `adb reverse tcp:7010 tcp:7010` and install http://127.0.0.1:7010/manifest.json in the app.
"""
import json
import os
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CLIP = os.path.join(os.path.dirname(os.path.abspath(__file__)), "clip.mp4")
SAMPLE = "http://127.0.0.1:7010/clip.mp4"
MANIFEST = {
    "id": "local.interval.testsources", "version": "1.0.0", "name": "Interval test sources",
    "description": "Made-up release names for checking the source picker and player. All but one play a local test clip.",
    "resources": ["stream"], "types": ["movie", "series"], "catalogs": [], "idPrefixes": ["tt"],
}
GB = 1024 ** 3
BROKEN = "http://127.0.0.1:7010/missing.mp4"  # 404, for the player's error screen
STREAMS = [
    ("Test\n1080p", "Broken.Link.Check.2024.1080p.WEB-DL.x264-GRP", 4.2, BROKEN),
    ("[RD+] Test\n4k DV | HDR", "Sample.Title.2024.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-GRP", 61.2, SAMPLE),
    ("[RD+] Test\n4k HDR", "Sample.Title.2024.2160p.WEB-DL.DDP5.1.Atmos.HDR10.H.265-GRP", 18.4, SAMPLE),
    ("Test\n1080p", "Sample.Title.2024.1080p.BluRay.DTS-HD.MA.5.1.x264-GRP", 12.9, SAMPLE),
    ("Test\n720p", "Sample.Title.2024.720p.WEBRip.AAC2.0.x264-GRP", 1.4, SAMPLE),
]


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/clip.mp4":
            return self.send_clip()
        if self.path.endswith("/manifest.json"):
            body = MANIFEST
        elif self.path.startswith("/stream/"):
            body = {"streams": [
                {"name": n, "title": t, "url": u, "behaviorHints": {"videoSize": int(g * GB), "filename": t + ".mkv"}}
                for n, t, g, u in STREAMS]}
        else:
            self.send_response(404); self.end_headers(); return
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def send_clip(self):
        """The clip with Range support, so the player can seek."""
        size = os.path.getsize(CLIP)
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        start = int(m.group(1)) if m else 0
        end = int(m.group(2)) if m and m.group(2) else size - 1
        self.send_response(206 if m else 200)
        self.send_header("Content-Type", "video/mp4")
        self.send_header("Accept-Ranges", "bytes")
        if m:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.send_header("Content-Length", str(end - start + 1))
        self.end_headers()
        with open(CLIP, "rb") as f:
            f.seek(start)
            left = end - start + 1
            try:
                while left > 0:
                    chunk = f.read(min(1 << 16, left))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    left -= len(chunk)
            except (BrokenPipeError, ConnectionResetError):
                pass  # the player moved on (a seek)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 7010), Handler).serve_forever()
