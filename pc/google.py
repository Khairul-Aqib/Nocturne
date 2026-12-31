"""Google sign-in for the PC upload page. The client file and token stay outside the project folder."""
import base64, hashlib, json, os, pathlib, secrets, time, urllib.parse, urllib.request, webbrowser
from http.server import BaseHTTPRequestHandler, HTTPServer

HOME = pathlib.Path(os.environ["LOCALAPPDATA"]) / "NocturnePC"
CLIENT, TOKEN = HOME / "client.json", HOME / "token.json"
SCOPE = "https://www.googleapis.com/auth/drive.file"


def client():
    return json.loads(CLIENT.read_text(encoding="utf-8"))["installed"]


def post(url, fields):
    request = urllib.request.Request(url, urllib.parse.urlencode(fields).encode())
    with urllib.request.urlopen(request, timeout=30) as reply:
        return json.load(reply)


def sign_in(wait=600):
    """Asks in the browser. Google sends the answer back to a port that only this computer can reach."""
    c, state, verifier, got = client(), secrets.token_urlsafe(16), secrets.token_urlsafe(64), {}

    class Back(BaseHTTPRequestHandler):
        def do_GET(self):
            query = dict(urllib.parse.parse_qsl(urllib.parse.urlparse(self.path).query))
            if query.get("state") == state:
                got.update(query)
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write(b"Done. You can close this tab.")

        def log_message(self, *args):
            pass

    server = HTTPServer(("127.0.0.1", 0), Back)
    server.timeout = 5
    redirect = f"http://127.0.0.1:{server.server_port}"
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    webbrowser.open(c["auth_uri"] + "?" + urllib.parse.urlencode({
        "client_id": c["client_id"], "redirect_uri": redirect, "response_type": "code", "scope": SCOPE, "state": state,
        "code_challenge": challenge, "code_challenge_method": "S256", "access_type": "offline", "prompt": "select_account consent"}))
    until = time.time() + wait
    while not got and time.time() < until:
        server.handle_request()
    server.server_close()
    if "code" not in got:
        raise RuntimeError(got.get("error", "Sign-in was not finished"))
    reply = post(c["token_uri"], {"client_id": c["client_id"], "client_secret": c["client_secret"], "code": got["code"],
                                  "code_verifier": verifier, "grant_type": "authorization_code", "redirect_uri": redirect})
    TOKEN.write_text(json.dumps({"refresh_token": reply["refresh_token"]}), encoding="utf-8")


def access_token():
    c = client()
    saved = json.loads(TOKEN.read_text(encoding="utf-8"))
    return post(c["token_uri"], {"client_id": c["client_id"], "client_secret": c["client_secret"],
                                 "refresh_token": saved["refresh_token"], "grant_type": "refresh_token"})["access_token"]
