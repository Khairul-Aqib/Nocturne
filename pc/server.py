"""The "Add to Nocturne" page: drop EPUBs on it, merge parts, and send them to your Drive. Only this computer can reach it."""
import base64, difflib, hashlib, html, json, posixpath, re, secrets, shutil, subprocess, sys, threading, time, urllib.parse, urllib.request, webbrowser, zipfile
import xml.etree.ElementTree as XML
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import google

HERE = Path(__file__).resolve().parent
TEMP = google.HOME / "tmp"
PORT = 8766
ADDRESS = f"127.0.0.1:{PORT}"
API = "https://www.googleapis.com/drive/v3/files"
UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
FOLDER = "application/vnd.google-apps.folder"
TOKEN = secrets.token_urlsafe(24)  # Only the page served here knows it, so no other website can give orders.

files = {}  # key -> what was dropped in
jobs = {}   # key of a book's first file -> how its upload is going
account = {"email": None, "signing": False, "problem": None}
seen = time.time()
sending = threading.Lock()


# ---- Drive ----

access = {"token": None, "until": 0}


def token():
    """Asked of Google at most every 50 minutes."""
    if time.time() > access["until"]:
        access.update(token=google.access_token(), until=time.time() + 3000)
    return access["token"]


def call(url, method="GET", body=None, headers=None, want_header=None):
    headers = dict(headers or {}, Authorization="Bearer " + token())
    if isinstance(body, dict):
        body, headers["Content-Type"] = json.dumps(body).encode(), "application/json; charset=UTF-8"
    request = urllib.request.Request(url, body, headers, method=method)
    with urllib.request.urlopen(request, timeout=120) as reply:
        if want_header:
            return reply.headers[want_header]
        data = reply.read()
        return json.loads(data) if data and "json" in reply.headers.get("Content-Type", "") else data


def listing():
    """Name -> details of every file Nocturne made, and the Nocturne folder's id."""
    found, folder, page = [], None, ""
    while True:
        reply = call(f"{API}?q=trashed%3Dfalse&pageSize=1000&fields=nextPageToken,files(id,name,size,modifiedTime,mimeType)" + (f"&pageToken={page}" if page else ""))
        for f in reply.get("files", []):
            if f.get("mimeType") == FOLDER:
                folder = f["id"] if f["name"] == "Nocturne" else folder
            else:
                found.append(f)
        page = reply.get("nextPageToken")
        if not page:
            break
    return {f["name"]: f for f in sorted(found, key=lambda f: f.get("modifiedTime", ""))}, folder


def drive_files():
    """Name -> id of every file Nocturne made, and the Nocturne folder's id."""
    found, folder = listing()
    return {name: f["id"] for name, f in found.items()}, folder


def put(name, source, size, existing, folder, progress=lambda done: None):
    """Sends an open file, or bytes, as [name], over the file [existing] if there is one."""
    details = {} if existing else {"name": name, "parents": [folder]}
    where = call(f"{UPLOAD}/{existing}?uploadType=resumable" if existing else f"{UPLOAD}?uploadType=resumable",
                 "PATCH" if existing else "POST", details, want_header="Location")

    class Counted:
        done = 0

        def read(self, n=-1):
            data = source.read(n)
            self.done += len(data)
            progress(self.done / size if size else 1)
            return data

    call(where, "PUT", source if isinstance(source, bytes) else Counted(), {"Content-Length": str(size)})


# ---- Books ----

NUMBER = re.compile(r"^ch[a-z]*r\s*(\d+)", re.I)
HEADING = re.compile(r"<h[1-3][^>]*>(.*?)</h[1-3]>", re.I | re.S)


def plain(text):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", text or ""))).strip()


def drop_strays(numbers):
    """Forgets a heading that falls far back and is not the start of a new count, such as a last page calling itself chapter 11."""
    last = None
    for at, number in enumerate(numbers):
        if number is None:
            continue
        after = next((n for n in numbers[at + 1:] if n is not None), None)
        if last is not None and number < last - 20 and (after is None or after >= last):
            numbers[at] = None
        else:
            last = number
    return numbers


def read_book(path):
    """What the page shows about an EPUB, and what the phone wants to know about it."""
    with zipfile.ZipFile(path) as z:
        def xml(name):
            return XML.fromstring(z.read(name))

        def local(e):
            return e.tag.rsplit("}", 1)[-1]

        opf = next(e for e in xml("META-INF/container.xml").iter() if local(e) == "rootfile").get("full-path")
        root = xml(opf)
        items = {e.get("id"): e for e in root.iter() if local(e) == "item"}
        spine = [items[e.get("idref")] for e in root.iter() if local(e) == "itemref" and e.get("linear") != "no" and e.get("idref") in items]
        if not spine:
            raise ValueError("That EPUB has no pages")

        def said(name):
            return [plain("".join(e.itertext())) for e in root.iter() if e.tag == "{http://purl.org/dc/elements/1.1/}" + name]

        def inside(item):
            return posixpath.normpath(posixpath.join(posixpath.dirname(opf), urllib.parse.unquote(item.get("href"))))

        numbers = [None] * len(spine)  # the chapter each page starts, where its heading says
        for at, item in enumerate(spine):
            try:
                heading = HEADING.search(z.read(inside(item)).decode("utf-8", "replace"))
            except KeyError:
                continue
            found = heading and NUMBER.search(plain(heading.group(1)).strip(" #"))
            if found:
                numbers[at] = int(found.group(1))
        drop_strays(numbers)

        cover = next((i for i in items.values() if "cover-image" in (i.get("properties") or "").split()), None)
        if cover is None:
            wanted = next((e.get("content") for e in root.iter() if local(e) == "meta" and e.get("name") == "cover"), None)
            cover = items.get(wanted)
        picture = None
        if cover is not None and (cover.get("media-type") or "").startswith("image/") and "svg" not in cover.get("media-type"):
            picture = inside(cover)
            picture = picture if picture in z.namelist() else None
        return {"title": (said("title") or ["Untitled"])[0] or "Untitled", "author": ", ".join(said("creator")),
                "about": (said("description") or [""])[0], "pages": len(spine), "cover": picture,
                "numbers": numbers, "first": min(filter(None, numbers), default=None), "last": max(filter(None, numbers), default=None)}


def file_hash(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()[:32]


def java():
    return shutil.which("java") or str(Path(__import__("os").environ["JAVA_HOME"]) / "bin" / "java.exe")


def tool(*args):
    """The merging code, shared with the app."""
    run = subprocess.run([java(), "-cp", str(HERE / "build" / "lib" / "*"), "MergeKt", *map(str, args)],
                         capture_output=True, text=True, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    if run.returncode:
        raise RuntimeError("Could not merge: " + run.stderr.strip().splitlines()[0])
    return run.stdout.split()


def merge(parts, book_id):
    out = TEMP / f"{book_id}.epub"
    return out, [int(n) for n in tool("merge", out, book_id, *[p["path"] for p in parts])]


# ---- Matching a dropped book with one in Drive ----

def plain_name(title):
    """A title with what doesn't tell books apart taken out: case, punctuation, brackets, "web novel", chapter ranges."""
    t = re.sub(r"\([^)]*\)|\[[^\]]*\]", " ", title.lower().replace("’", "").replace("'", ""))
    t = re.sub(r"\b(web ?novel|light ?novel|wn|ln|epub)\b", " ", t)
    t = re.sub(r"\b(c|ch|chapters?|vol|volume|book|part)?[ ._-]*\d+([ ._]*(-|–|to)[ ._]*(c|ch)?[ ._]*\d+)?\s*$", " ", t)
    words = [w for w in re.split(r"[^\w]+|_", t) if w and w not in ("the", "a", "an", "of")]
    return "".join(words)


def likeness(one, other):
    a, b = plain_name(one), plain_name(other)
    return difflib.SequenceMatcher(None, a, b).ratio() if a and b else 0


ranges_file = google.HOME / "chapters.json"  # book id -> the chapters its file in Drive holds, worked out once


def chapter_range(book_id, meta, record):
    try:
        ranges = json.loads(ranges_file.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        ranges = {}
    known = ranges.get(book_id)
    if known and known["at"] == record["modifiedTime"]:
        return known["first"], known["last"]
    if meta.get("chapters"):
        first, last = meta["chapters"]
    elif meta.get("titles"):
        numbers = list(filter(None, drop_strays([int(m.group(1)) if m else None for m in map(NUMBER.search, meta["titles"])])))
        first, last = min(numbers, default=None), max(numbers, default=None)
    else:
        path = TEMP / f"{book_id}.look"
        path.write_bytes(call(f"{API}/{record['id']}?alt=media"))
        try:
            info = read_book(path)
            first, last = info["first"], info["last"]
        finally:
            path.unlink(missing_ok=True)
    ranges[book_id] = {"at": record["modifiedTime"], "first": first, "last": last}
    ranges_file.write_text(json.dumps(ranges), encoding="utf-8")
    return first, last


def match(info, name, book_id):
    """The book in Drive that this one most likely belongs to, or None."""
    found, _ = listing()
    best, score = None, 0
    for file, record in found.items():
        other = file[:-5]
        if not file.endswith(".epub") or not ID.match(other) or f"{other}.json" not in found:
            continue
        meta = meta_of(other, found[f"{other}.json"])
        same = other == book_id or meta.get("content") == book_id
        names = [meta.get("title", ""), meta.get("fileTitle", "")]
        near = 2 if same else max(likeness(mine, theirs) for mine in (info["title"], Path(name).stem) for theirs in names)
        if near > score:
            best, score = (other, meta, record, same), near
    if score < 0.86:
        return None
    return matched(found, *best, info)


def matched(found, other, meta, record, same, info):
    """What the page needs to know about the book in Drive that a file would go into."""
    first, last = chapter_range(other, meta, record)
    cover = found.get(f"{other}.png")
    return {"id": other, "title": meta.get("title", "Untitled"), "first": first, "last": last, "identical": same,
            "similar": not same and info["title"].strip().lower() != meta.get("title", "").strip().lower(),
            "cover": cover and cover["modifiedTime"]}


def choices(added):
    """Every book in Drive, the closest in name first."""
    mine = (added["title"], Path(added["name"]).stem)
    books = library()
    for b in books:
        b["near"] = max(likeness(m, b["title"]) for m in mine)
    books.sort(key=lambda b: -b["near"])
    if books and books[0]["near"] >= 0.5:
        found, _ = listing()
        top = books[0]
        top["first"], top["last"] = chapter_range(top["id"], meta_of(top["id"], found[top["id"] + ".json"]), found[top["id"] + ".epub"])
    return books


def picked(added, book_id):
    found, _ = listing()
    record = found[f"{book_id}.epub"]
    return matched(found, book_id, meta_of(book_id, found[f"{book_id}.json"]), record, False, added)


def extend(book, parts):
    """Adds the new chapters to a book already in Drive, or replaces its file. It stays the same book to the phone."""
    target, job = book["target"], jobs[book["keys"][0]]
    found, folder = listing()
    record = found.get(f"{target}.epub")
    if not record:
        raise RuntimeError("That book is no longer in Drive")
    meta = dict(meta_of(target, found[f"{target}.json"]))
    out = TEMP / f"{target}.new.epub"
    if book["action"] == "replace":
        if len(parts) != 1:
            raise RuntimeError("Only a single file can replace a book")
        path, total, sizes = parts[0]["path"], parts[0]["pages"], []
        first, last = parts[0]["first"], parts[0]["last"]
    else:
        job["state"] = "Fetching the book"
        base = TEMP / f"{target}.base.epub"
        base.write_bytes(call(f"{API}/{record['id']}?alt=media"))
        before = read_book(base)
        first, last = before["first"], before["last"]
        args, added = [], []
        for part in parts:
            keep, taking = [], False
            for at, number in enumerate(part["numbers"]):
                # From the first chapter that is new; pages without a number go with the one before.
                if number is not None:
                    taking = last is None or number > last
                if taking or (part["first"] is None):
                    keep.append(at)
            if not keep:
                continue
            args += [part["path"], ",".join(map(str, keep))]
            added.append(len(keep))
            numbered = [part["numbers"][i] for i in keep if part["numbers"][i] is not None]
            if numbered:
                first, last = first or min(numbered), max(numbered)
        if not args:
            raise RuntimeError("There are no new chapters in that file")
        job["state"] = "Adding chapters"
        total = int(tool("append", out, base, *args)[0])
        # Checked before it takes the place of what is in Drive.
        if total != before["pages"] + sum(added) or read_book(out)["pages"] != total:
            raise RuntimeError("The new file didn't come out right, so nothing was changed")
        path, sizes = out, (meta.get("sizes") or [before["pages"]]) + added
        base.unlink()
    content = file_hash(path)
    job["state"] = "Uploading"
    with open(path, "rb") as f:
        put(f"{target}.epub", f, path.stat().st_size, record["id"], folder, lambda done: job.update(done=done))
    now = int(time.time() * 1000)
    meta.update(chapterCount=total, sizes=sizes, titles=[], chapters=[first, last] if last is not None else [], content=content,
                updated=now, edited=now)
    data = json.dumps(meta).encode()
    put(f"{target}.json", data, len(data), found[f"{target}.json"]["id"], folder)
    out.unlink(missing_ok=True)


def upload(book):
    """One book as the phone keeps it: cover, description, then the EPUB, which is what makes it count."""
    keys, job = book["keys"], jobs[book["keys"][0]]
    parts = [files[k] for k in keys]
    if book.get("action") in ("append", "replace") and ID.match(book.get("target") or ""):
        return extend(book, parts)
    job["state"] = "Merging" if len(parts) > 1 else "Uploading"
    if len(parts) > 1:
        ids = [p["id"] for p in parts]
        book_id = hashlib.sha256("+".join(ids).encode()).hexdigest()[:32]
        path, sizes = merge(parts, book_id)
    else:
        ids, sizes, book_id, path = [], [], parts[0]["id"], parts[0]["path"]
    first = parts[0]
    title = (book.get("title") or "").strip() or first["title"]
    have, folder = drive_files()
    if not folder:
        folder = call(API, "POST", {"name": "Nocturne", "mimeType": FOLDER})["id"]
    job["state"] = "Uploading"
    if first["cover"]:
        with zipfile.ZipFile(first["path"]) as z:
            picture = z.read(first["cover"])
        put(f"{book_id}.png", picture, len(picture), have.get(f"{book_id}.png"), folder)
    old = load_json(have[f"{book_id}.json"]) if f"{book_id}.json" in have else {}
    numbers = [n for p in parts for n in p["numbers"] if n is not None]
    meta = {"chapters": [min(numbers), max(numbers)] if numbers else [], "fileAbout": first["about"], "title": title, "chapterCount": sum(sizes) if ids else first["pages"], "parts": ids, "sizes": sizes, "titles": [], "hidden": [],
            "fileAuthor": first["author"]}
    # Sending a book again mustn't undo what was typed for it.
    meta.update({k: old[k] for k in ("title", "author", "about", "edited") if old.get(k) and not (k == "title" and book.get("title"))})
    data = json.dumps(meta).encode()
    put(f"{book_id}.json", data, len(data), have.get(f"{book_id}.json"), folder)
    with open(path, "rb") as f:
        put(f"{book_id}.epub", f, path.stat().st_size, have.get(f"{book_id}.epub"), folder, lambda done: job.update(done=done))

    # As the phone does: the parts inside a series needn't be there, and a book sent on purpose is wanted again.
    have, folder = drive_files()
    for part in ids:
        for kind in ("epub", "json", "png"):
            if f"{part}.{kind}" in have:
                call(f"{API}/{have[f'{part}.{kind}']}", "PATCH", {"trashed": True})
    if "progress.json" in have:
        progress = load_json(have["progress.json"])
        if book_id in progress.get("removed", []):
            progress["removed"].remove(book_id)
            data = json.dumps(progress).encode()
            put("progress.json", data, len(data), have["progress.json"], folder)
    if ids:
        path.unlink(missing_ok=True)


# ---- The library ----

ID = re.compile(r"^[0-9a-f]{32}$")
metas = {}  # book id -> (modified, description), so each is fetched once
abouts = {}  # book id -> what its EPUB says, for books whose description doesn't carry it


def load_json(file_id):
    raw = call(f"{API}/{file_id}?alt=media")
    return raw if isinstance(raw, dict) else json.loads(raw)


def meta_of(book_id, record):
    if metas.get(book_id, ("",))[0] != record["modifiedTime"]:
        metas[book_id] = (record["modifiedTime"], load_json(record["id"]))
    return metas[book_id][1]


def library():
    found, _ = listing()
    books = []
    for name, record in found.items():
        book_id = name[:-5]
        if not name.endswith(".epub") or not ID.match(book_id) or f"{book_id}.json" not in found:
            continue
        meta = meta_of(book_id, found[f"{book_id}.json"])
        cover = found.get(f"{book_id}.png")
        books.append({"id": book_id, "title": meta.get("title", "Untitled"), "author": meta.get("author") or meta.get("fileAuthor", ""),
                      "pages": meta.get("chapterCount", 0), "size": int(record.get("size", 0)), "cover": cover and cover["modifiedTime"]})
    return sorted(books, key=lambda b: b["title"].lower())


def from_file(book_id, meta, found):
    """The author and description the EPUB itself states. Read from the EPUB only if Drive doesn't say."""
    if "fileAbout" in meta:
        return meta.get("fileAuthor", ""), meta["fileAbout"]
    if book_id not in abouts:
        path = TEMP / f"{book_id}.look"
        path.write_bytes(call(f"{API}/{found[book_id + '.epub']['id']}?alt=media"))
        try:
            info = read_book(path)
            abouts[book_id] = (info["author"], info["about"])
        finally:
            path.unlink(missing_ok=True)
    return abouts[book_id]


def book(book_id):
    found, _ = listing()
    meta = meta_of(book_id, found[f"{book_id}.json"])
    author, about = from_file(book_id, meta, found)
    return {"id": book_id, "title": meta.get("title", ""), "author": meta.get("author") or author, "about": meta.get("about") or about}


def save(book_id, change):
    found, folder = listing()
    meta = dict(meta_of(book_id, found[f"{book_id}.json"]))
    author, about = from_file(book_id, meta, found)
    meta.update(fileAbout=about, fileAuthor=author)
    title = change["title"].strip() or meta.get("title", "Untitled")
    if title != meta.get("title"):
        meta.setdefault("fileTitle", meta.get("title"))
    meta["title"] = title
    # Only what differs from the file is kept, so clearing a box goes back to the file's words.
    for key, said in (("author", author), ("about", about)):
        value = change[key].strip().replace("\r\n", "\n")
        if value and value != said.strip():
            meta[key] = value
        else:
            meta.pop(key, None)
    if change.get("cover"):
        picture = base64.b64decode(change["cover"])
        record = found.get(f"{book_id}.png")
        put(f"{book_id}.png", picture, len(picture), record and record["id"], folder)
    meta["edited"] = int(time.time() * 1000)
    data = json.dumps(meta).encode()
    # Written last: its new date is what tells the phone to look.
    put(f"{book_id}.json", data, len(data), found[f"{book_id}.json"]["id"], folder)


def remove(book_id):
    """To the Drive bin. It is noted, so that a phone still holding it doesn't send it back."""
    found, folder = listing()
    for kind in ("epub", "json", "png"):
        if f"{book_id}.{kind}" in found:
            call(f"{API}/{found[f'{book_id}.{kind}']['id']}", "PATCH", {"trashed": True})
    record = found.get("progress.json")
    progress = load_json(record["id"]) if record else {"books": {}}
    progress["removed"] = sorted(set(progress.get("removed", [])) | {book_id})
    data = json.dumps(progress).encode()
    put("progress.json", data, len(data), record and record["id"], folder)


def upload_all(books):
    with sending:
        for book in books:
            job = jobs[book["keys"][0]]
            try:
                upload(book)
                job.update(state="In Drive", done=1)
            except Exception as e:
                job.update(state="Failed", problem=why(e))


def why(e):
    if isinstance(e, urllib.error.HTTPError):
        try:
            return "Google: " + json.load(e)["error"]["message"]
        except Exception:
            return f"Google: error {e.code}"
    return str(e)


# ---- Signing in ----

def who():
    if account["email"] or not google.TOKEN.exists():
        return
    try:
        account["email"] = call("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)")["user"]["emailAddress"]
        account["problem"] = None
    except Exception as e:
        account["problem"] = why(e)


def sign_in():
    try:
        google.sign_in()
        account.update(email=None, problem=None)
        who()
    except Exception as e:
        account["problem"] = why(e)
    finally:
        account["signing"] = False


# ---- The page ----

class Handler(BaseHTTPRequestHandler):
    def reply(self, code, body, kind="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def allowed(self):
        global seen
        seen = time.time()
        # The Host check stops another website reaching this by pointing its own name here.
        return self.headers.get("Host") == ADDRESS

    def wanted(self, url):
        book_id = urllib.parse.parse_qs(url.query).get("id", [""])[0]
        if not ID.match(book_id):
            raise ValueError("No such book")
        return book_id

    def read(self, url):
        try:
            if url.path == "/library":
                return self.reply(200, {"books": library()})
            if url.path == "/book":
                return self.reply(200, book(self.wanted(url)))
            found, _ = listing()
            return self.reply(200, call(f"{API}/{found[self.wanted(url) + '.png']['id']}?alt=media"), "image/png")
        except Exception as e:
            self.reply(400, {"problem": why(e)})

    def do_GET(self):
        if not self.allowed():
            return self.reply(403, {})
        if self.path == "/":
            page = (HERE / "page.html").read_text(encoding="utf-8").replace("__TOKEN__", TOKEN)
            return self.reply(200, page.encode(), "text/html; charset=utf-8")
        if self.path == "/state" and self.headers.get("X-Nocturne") == TOKEN:
            who()
            return self.reply(200, {"account": account, "jobs": jobs})
        url = urllib.parse.urlparse(self.path)
        if url.path == "/added" and self.headers.get("X-Nocturne") == TOKEN:
            added = files.get(urllib.parse.parse_qs(url.query).get("key", [""])[0])
            if added and added["cover"]:
                with zipfile.ZipFile(added["path"]) as z:
                    return self.reply(200, z.read(added["cover"]), "image/*")
        if url.path in ("/choices", "/pick") and self.headers.get("X-Nocturne") == TOKEN:
            try:
                added = files[urllib.parse.parse_qs(url.query)["key"][0]]
                return self.reply(200, {"books": choices(added)} if url.path == "/choices" else picked(added, self.wanted(url)))
            except Exception as e:
                return self.reply(400, {"problem": why(e)})
        if url.path in ("/library", "/book", "/cover") and self.headers.get("X-Nocturne") == TOKEN:
            return self.read(url)
        self.reply(404, {})

    def do_POST(self):
        if not self.allowed() or self.headers.get("X-Nocturne") != TOKEN:
            return self.reply(403, {})
        url = urllib.parse.urlparse(self.path)
        length = int(self.headers.get("Content-Length") or 0)
        try:
            if url.path == "/add":
                key, name = secrets.token_hex(8), urllib.parse.parse_qs(url.query)["name"][0]
                path = TEMP / f"{key}.epub"
                with open(path, "wb") as out:
                    while length:
                        chunk = self.rfile.read(min(length, 1 << 20))
                        if not chunk:
                            raise ValueError("The file was cut short")
                        out.write(chunk)
                        length -= len(chunk)
                try:
                    info = read_book(path)
                except Exception:
                    path.unlink(missing_ok=True)
                    raise ValueError("That is not a readable EPUB")
                book_id = file_hash(path)
                files[key] = dict(info, id=book_id, path=path, name=name)
                matched = match(info, name, book_id) if account["email"] else None
                return self.reply(200, dict({k: v for k, v in info.items() if k not in ("cover", "numbers")}, pictured=bool(info["cover"]),
                                            key=key, id=book_id, name=name, size=path.stat().st_size, match=matched))
            body = json.loads(self.rfile.read(length) or b"{}")
            if url.path == "/save":
                save(self.wanted(url), body)
            elif url.path == "/remove":
                remove(self.wanted(url))
            elif url.path == "/signin" and not account["signing"]:
                account.update(signing=True, problem=None)
                threading.Thread(target=sign_in, daemon=True).start()
            elif url.path == "/upload":
                books = [b for b in body["books"] if b["keys"] and all(k in files for k in b["keys"])]
                for book in books:
                    jobs[book["keys"][0]] = {"state": "Waiting", "done": 0}
                threading.Thread(target=upload_all, args=(books,), daemon=True).start()
            self.reply(200, {})
        except Exception as e:
            self.reply(400, {"problem": why(e)})

    def log_message(self, *args):
        pass


def close_when_left(server):
    """Stops once the page has been closed for a while, so nothing is left running."""
    while True:
        time.sleep(30)
        if time.time() - seen > 600 and not sending.locked():
            server.shutdown()
            return


if __name__ == "__main__":
    quiet = "--no-browser" in sys.argv
    ThreadingHTTPServer.allow_reuse_address = False
    try:
        server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    except OSError:
        webbrowser.open(f"http://{ADDRESS}/")  # Already running.
        sys.exit()
    shutil.rmtree(TEMP, ignore_errors=True)
    TEMP.mkdir(parents=True, exist_ok=True)
    threading.Thread(target=close_when_left, args=(server,), daemon=True).start()
    if not quiet:
        webbrowser.open(f"http://{ADDRESS}/")
    server.serve_forever()
    shutil.rmtree(TEMP, ignore_errors=True)
