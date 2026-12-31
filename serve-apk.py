"""Lets a phone on the same Wi-Fi download the latest debug APK. Stop with Ctrl+C."""
import http.server, pathlib, shutil, socket, time

APK = pathlib.Path(__file__).resolve().parent / "app/build/outputs/apk/debug/app-debug.apk"
PORT = 8000

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if not APK.exists():
            self.send_error(404, "No APK yet. Build the app first.")
        elif self.path == "/":
            built = time.strftime("%d %b %H:%M", time.localtime(APK.stat().st_mtime))
            page = ('<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
                    f'<h1>Nocturne</h1><p>Built {built}, {APK.stat().st_size / 1e6:.0f} MB</p>'
                    '<p><a href="/nocturne.apk">Download APK</a></p>').encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(page)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(page)
        elif self.path == "/nocturne.apk":
            with APK.open("rb") as file:
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.android.package-archive")
                self.send_header("Content-Length", str(APK.stat().st_size))
                self.send_header("Content-Disposition", 'attachment; filename="nocturne.apk"')
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                shutil.copyfileobj(file, self.wfile)
        else:
            self.send_error(404)

def local_ip():
    # Picks the address used for outgoing traffic. Nothing is actually sent.
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        probe.connect(("10.255.255.255", 1))
        return probe.getsockname()[0]

ip = local_ip()
print(f"On your phone, open  http://{ip}:{PORT}", flush=True)
http.server.ThreadingHTTPServer((ip, PORT), Handler).serve_forever()
