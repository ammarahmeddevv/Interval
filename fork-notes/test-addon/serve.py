"""A local Stremio addon for checking Interval's source picker on a TV without any real stream addon.

Every title gets the same few made-up release names, all pointing at Google's public Big Buck Bunny
sample video. Run it, then `adb reverse tcp:7010 tcp:7010` and install
http://127.0.0.1:7010/manifest.json in the app.
"""
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SAMPLE = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
MANIFEST = {
    "id": "local.interval.testsources", "version": "1.0.0", "name": "Interval test sources",
    "description": "Made-up release names for checking the source picker. Every one plays a public sample video.",
    "resources": ["stream"], "types": ["movie", "series"], "catalogs": [], "idPrefixes": ["tt"],
}
GB = 1024 ** 3
STREAMS = [
    ("[RD+] Test\n4k DV | HDR", "Sample.Title.2024.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-GRP", 61.2),
    ("[RD+] Test\n4k HDR", "Sample.Title.2024.2160p.WEB-DL.DDP5.1.Atmos.HDR10.H.265-GRP", 18.4),
    ("Test\n1080p", "Sample.Title.2024.1080p.BluRay.DTS-HD.MA.5.1.x264-GRP", 12.9),
    ("Test\n720p", "Sample.Title.2024.720p.WEBRip.AAC2.0.x264-GRP", 1.4),
]


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path.endswith("/manifest.json"):
            body = MANIFEST
        elif self.path.startswith("/stream/"):
            body = {"streams": [
                {"name": n, "title": t, "url": SAMPLE, "behaviorHints": {"videoSize": int(g * GB), "filename": t + ".mkv"}}
                for n, t, g in STREAMS]}
        else:
            self.send_response(404); self.end_headers(); return
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 7010), Handler).serve_forever()
