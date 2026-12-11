#!/usr/bin/env python3
"""Check which BROKEN extensions point at sites that are actually up (curl-style, from this PC)."""
import json, sys, ssl, socket, urllib.request, urllib.error, collections, concurrent.futures as cf
RES = sys.argv[1]
OUT = sys.argv[2]
INDEXES = [
 "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
 "https://raw.githubusercontent.com/mojuru/cursed-manga-repo/repo/index.min.json",
 "https://raw.githubusercontent.com/FelipeGFA/extensoes/refs/heads/repo/index.min.json",
 "https://raw.githubusercontent.com/LittleSurvival/copymanga-copy20/repo/index.min.json",
 "https://raw.githubusercontent.com/Kareadita/tach-extension/repo/index.min.json",
 "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json",
 "https://raw.githubusercontent.com/salmanbappi/extensions-repo/repo/index.min.json",
 "https://raw.githubusercontent.com/Secozzi/aniyomi-extensions/repo/index.min.json",
]
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"
def get(u):
    return json.load(urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=30))
base = collections.defaultdict(set)
for u in INDEXES:
    try:
        for e in get(u):
            for s in e.get("sources", []) or []:
                b = s.get("baseUrl")
                if b and b.startswith("http"): base[e["pkg"]].add(b.rstrip("/"))
    except Exception as ex:
        print("index fail", u, ex, file=sys.stderr)

import subprocess, gzip, re as _re
PB = ["keiyoushi/extensions","mojuru/cursed-manga-repo","FelipeGFA/extensoes"]
for n in PB:
    try:
        raw = urllib.request.urlopen(urllib.request.Request(f"https://raw.githubusercontent.com/{n}/refs/heads/repo/index.pb", headers={"User-Agent": UA}), timeout=60).read()
        try: raw = gzip.decompress(raw)
        except Exception: pass
        txt = subprocess.run(["protoc","--decode_raw"], input=raw, capture_output=True).stdout.decode("utf8","replace")
        cur = None
        for ln in txt.splitlines():
            m = _re.match(r'\s*2: "(eu\.kanade[^"]+)"', ln)
            if m: cur = m.group(1); continue
            m = _re.match(r'\s*4: "(https?://[^"]+)"', ln)
            if m and cur: base[cur].add(m.group(1).rstrip("/"))
    except Exception as ex:
        print("pb fail", n, ex, file=sys.stderr)
print("pkgs with base urls:", len(base), file=sys.stderr)
res = json.load(open(RES))
ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
def check(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "text/html,*/*"})
    try:
        r = urllib.request.urlopen(req, timeout=12, context=ctx)
        return "UP", r.status
    except urllib.error.HTTPError as e:
        h = {k.lower(): v for k, v in e.headers.items()}
        cfm = h.get("cf-mitigated") == "challenge" or ("cloudflare" in h.get("server", "").lower() and e.code in (403, 503))
        if cfm: return "CLOUDFLARE", e.code
        if e.code in (401, 403, 405, 429): return "UP_BLOCKED", e.code   # server answers, just not to a bot
        if e.code >= 500: return "DOWN", e.code
        if e.code == 404: return "UP_404", e.code
        return "UP", e.code
    except Exception as ex:
        m = str(ex).lower()
        if "name or service" in m or "getaddrinfo" in m or "nodename" in m: return "DOWN_DNS", 0
        if "timed out" in m or isinstance(ex, socket.timeout): return "DOWN_TIMEOUT", 0
        if "refused" in m: return "DOWN_REFUSED", 0
        return "DOWN_OTHER", 0
urls = sorted({u for r in res if r["health"] == "BROKEN" for u in base.get(r["pkg"], ())})
print("urls to check:", len(urls), file=sys.stderr)
status = {}
with cf.ThreadPoolExecutor(48) as ex:
    for u, s in zip(urls, ex.map(check, urls)): status[u] = s
rows = []
for r in res:
    if r["health"] != "BROKEN": continue
    us = base.get(r["pkg"])
    if not us: site = "NO_URL"
    else:
        st = [status[u][0] for u in us]
        site = "UP" if any(x in ("UP",) for x in st) else "UP_BLOCKED" if any(x == "UP_BLOCKED" for x in st) else "CLOUDFLARE" if any(x == "CLOUDFLARE" for x in st) else "UP_404" if any(x == "UP_404" for x in st) else sorted(st)[0]
    rows.append({"kind": r["kind"], "name": r["name"], "pkg": r["pkg"], "stage": r.get("failingStage"), "error": (r.get("error") or "")[:90], "site": site, "urls": sorted(us or [])})
json.dump(rows, open(OUT, "w"), indent=1)
c = collections.Counter((x["kind"], x["site"]) for x in rows)
for k in sorted(c): print(k, c[k])
print("TOTAL by site:", dict(collections.Counter(x["site"] for x in rows)))
