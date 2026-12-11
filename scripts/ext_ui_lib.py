"""Pure helpers for scripts/ext-ui-check.py: parse uiautomator dumps, classify screens, classify logcat.

No adb here, so everything is unit-testable offline (scripts/test_ext_ui_check.py).
Thresholds are in the constants block and are meant to be calibrated against the real app on the emulator.
"""
import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field

# ---- constants (calibrate on the emulator) ------------------------------------------------------------------------
STATUS_BAR_PX = 142          # items must start below the status bar ...
CONTENT_TOP_PX = 300         # ... and below the toolbar/chips row to count as grid items
MIN_ITEM_W, MIN_ITEM_H = 150, 150
# Labels of app chrome that are clickable but are not entries.
CHROME = {
    "popular", "latest", "filter", "retry", "open in webview", "help", "search", "navigate up", "back", "more",
    "library", "updates", "history", "browse", "home", "anime", "manga", "reading", "downloads", "settings",
    "add to library", "in library", "start", "resume", "refresh", "sort", "display options", "ok", "cancel",
}
CF_RE = re.compile(r"cloudflare|just a moment|captcha|cf-|attention required|enable javascript|http error (403|503)|"
                   r"\b(403|503)\b.*(forbidden|unavailable)|bot (protection|check)|verify you are human", re.I)
COUNT_RE = re.compile(r"^(\d[\d,]*)\s+(chapters?|episodes?|seasons?)$", re.I)
NO_CHAPTERS_RE = re.compile(r"no (chapters|episodes) found", re.I)
EMPTY_RE = re.compile(r"no results found|nothing (found|here)|well, this is awkward|no (manga|anime|entries)", re.I)
ERRORISH_RE = re.compile(r"error|exception|failed|unable to|timeout|timed out|could not|couldn't|unexpected|"
                         r"http \d{3}|unknown host|unresolved|ssl|certificate|refused|no value|not found|cannot", re.I)
PAGE_IND_RE = re.compile(r"^\d+\s*/\s*\d+$")
FATAL_RE = re.compile(r"FATAL EXCEPTION|ANR in |OutOfMemoryError|Fatal signal|Process .* has died", re.I)
EXC_RE = re.compile(r"(\b[\w.$]+(?:Exception|Error)\b[^\n]{0,200})")
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


@dataclass
class Node:
    text: str
    desc: str
    cls: str
    clickable: bool
    scrollable: bool
    bounds: tuple  # l, t, r, b
    children: list = field(default_factory=list)

    @property
    def w(self): return self.bounds[2] - self.bounds[0]
    @property
    def h(self): return self.bounds[3] - self.bounds[1]
    @property
    def center(self): return ((self.bounds[0] + self.bounds[2]) // 2, (self.bounds[1] + self.bounds[3]) // 2)

    def label(self):
        return (self.text or self.desc or "").strip()

    def texts(self):
        out = [self.label()] if self.label() else []
        for c in self.children:
            out += c.texts()
        return out

    def walk(self):
        yield self
        for c in self.children:
            yield from c.walk()


@dataclass
class Screen:
    root: Node | None
    width: int = 1080
    height: int = 2424

    def nodes(self):
        return list(self.root.walk()) if self.root else []

    def all_text(self):
        return [t for n in self.nodes() if (t := n.label())]

    def find_text(self, pattern, flags=re.I):
        rx = re.compile(pattern, flags)
        return [n for n in self.nodes() if rx.search(n.label())]


def parse_dump(xml: str) -> Screen:
    """Parse `uiautomator dump` output (tolerates the trailing 'UI hierchary dumped to' line)."""
    i, j = xml.find("<?xml"), xml.rfind("</hierarchy>")
    if i < 0 or j < 0:
        return Screen(None)
    try:
        el = ET.fromstring(xml[i:j + len("</hierarchy>")])
    except ET.ParseError:
        return Screen(None)

    def conv(e):
        m = BOUNDS_RE.match(e.get("bounds", ""))
        b = tuple(int(x) for x in m.groups()) if m else (0, 0, 0, 0)
        n = Node(e.get("text", ""), e.get("content-desc", ""), e.get("class", ""), e.get("clickable") == "true",
                 e.get("scrollable") == "true", b)
        n.children = [conv(c) for c in e if c.tag == "node"]
        return n

    kids = [conv(c) for c in el if c.tag == "node"]
    root = kids[0] if len(kids) == 1 else Node("", "", "root", False, False, (0, 0, 0, 0), kids)
    # screen size from the biggest bounds
    w = max((n.bounds[2] for n in root.walk()), default=1080)
    h = max((n.bounds[3] for n in root.walk()), default=2424)
    return Screen(root, w, h)


# ---- browse screen -------------------------------------------------------------------------------------------------
def _is_chrome(label: str) -> bool:
    return label.strip().lower() in CHROME


def grid_items(s: Screen):
    """Clickable cards below the toolbar that carry a title (own text or a descendant's)."""
    items = []
    for n in s.nodes():
        if not n.clickable or n.w < MIN_ITEM_W or n.h < MIN_ITEM_H:
            continue
        if n.bounds[1] < CONTENT_TOP_PX or n.bounds[3] > s.height - 60 and n.h < 260:
            continue
        # a scrolling container is not an item
        if n.scrollable or n.w > s.width * 0.95 and n.h > s.height * 0.5:
            continue
        ts = [t for t in n.texts() if not _is_chrome(t)]
        if not ts:
            continue
        items.append((n, ts[0]))
    items.sort(key=lambda it: (it[0].bounds[1], it[0].bounds[0]))
    return items


def has_progress(s: Screen) -> bool:
    return any("ProgressBar" in n.cls or "progress" in n.desc.lower() for n in s.nodes())


def error_message(s: Screen) -> str:
    """The EmptyScreen message: longest content text that is not chrome."""
    cands = [n.label() for n in s.nodes() if n.label() and not _is_chrome(n.label()) and n.bounds[1] >= STATUS_BAR_PX]
    # drop the toolbar title / chips: take the longest text of the lower area
    low = [n.label() for n in s.nodes() if n.label() and not _is_chrome(n.label()) and n.bounds[1] >= CONTENT_TOP_PX]
    pool = low or cands
    return max(pool, key=len) if pool else ""


def browse_state(s: Screen) -> dict:
    """state: ITEMS | ERROR | CLOUDFLARE | EMPTY | LOADING | DIALOG | UNKNOWN."""
    if s.root is None:
        return {"state": "UNKNOWN", "why": "no dump"}
    items = grid_items(s)
    # the Popular/Latest chips only exist on a Browse screen: avoids reading the previous screen while it is still closing
    on_browse = bool(s.find_text(r"^(popular|latest)$"))
    if items and not on_browse:
        return {"state": "LOADING", "why": "not on the browse screen yet"}
    if items:
        snack = bool(s.find_text(r"^retry$")) and any(ERRORISH_RE.search(t) for t in s.all_text())
        return {"state": "ITEMS", "count": len(items), "first": items[0][1], "tap": items[0][0].center,
                "snackbar_error": snack}
    if s.find_text(r"^retry$"):
        msg = error_message(s)
        if EMPTY_RE.search(msg):
            return {"state": "EMPTY", "message": msg}
        return {"state": "CLOUDFLARE" if CF_RE.search(msg) else "ERROR", "message": msg}
    for t in s.all_text():
        if EMPTY_RE.search(t):
            return {"state": "EMPTY", "message": t}
    dlg = [n for n in s.nodes() if n.label().lower() in ("continue", "i understand", "proceed", "accept", "yes")
           and n.clickable]
    if dlg:
        return {"state": "DIALOG", "tap": dlg[0].center, "label": dlg[0].label()}
    if has_progress(s):
        return {"state": "LOADING"}
    return {"state": "UNKNOWN"}


# ---- entry (details) screen ----------------------------------------------------------------------------------------
def details_state(s: Screen) -> dict:
    """state: CHAPTERS (count) | EMPTY | ERROR | CLOUDFLARE | LOADING | UNKNOWN. Also finds the Start/Resume FAB."""
    if s.root is None:
        return {"state": "UNKNOWN", "why": "no dump"}
    count = None
    for t in s.all_text():
        m = COUNT_RE.match(t.strip())
        if m:
            count = int(m.group(1).replace(",", ""))
            break
    fab = [n for n in s.nodes() if re.match(r"^(start|resume)\b", n.label(), re.I) and n.bounds[1] > s.height * 0.6]
    if not fab:  # the real FAB is an unlabeled clickable View with a Button child, bottom right
        fab = [n for n in s.nodes() if n.clickable and not n.texts() and 200 <= n.w <= 500 and 100 <= n.h <= 260
               and n.bounds[0] > s.width * 0.45 and n.bounds[1] > s.height * 0.7]
    row = [n for n in s.nodes() if n.clickable and n.w > s.width * 0.8 and n.bounds[1] > CONTENT_TOP_PX
           and any(re.match(r"^(ep(isode)?|chapter|ch\.?|season|movie|part|vol(ume)?)\b", t, re.I) for t in n.texts())]
    row.sort(key=lambda n: n.bounds[1])
    out = {"count": count, "fab": fab[0].center if fab else None, "row": row[0].center if row else None}
    hdr = next((n for n in s.nodes() if re.match(r"^\d[\d,]*\s+seasons?$", n.label(), re.I)), None)
    if hdr is not None:  # an entry that lists seasons: the first season card leads to the real episode list
        cards = [n for n in s.nodes() if n.clickable and n.bounds[1] >= hdr.bounds[3] - 5 and n.w > 300]
        cards.sort(key=lambda n: (n.bounds[1], n.bounds[0]))
        out.update(seasons=True, fab=None, row=cards[0].center if cards else None)
    texts = s.all_text()
    cf = next((t for t in texts if CF_RE.search(t)), None)
    if count:
        out["state"] = "CHAPTERS"
    elif any(NO_CHAPTERS_RE.search(t) for t in texts):
        out["state"] = "EMPTY"
    elif cf:
        out.update(state="CLOUDFLARE", message=cf)
    elif has_progress(s) or count == 0:
        out["state"] = "LOADING"
        if count == 0:
            out["why"] = "list still empty (0 entries)"
    else:
        err = next((t for t in texts if ERRORISH_RE.search(t) and len(t) > 12), None)
        out.update(state="ERROR" if err else "UNKNOWN")
        if err:
            out["message"] = err
        else:
            out["why"] = "no chapter/episode list after timeout"
    return out


# ---- reader / player -----------------------------------------------------------------------------------------------
def reader_state(s: Screen, activity: str) -> dict:
    """state: READY | ERROR | CLOUDFLARE | LOADING | NOT_OPEN."""
    if "ReaderActivity" not in activity and "PlayerActivity" not in activity:
        return {"state": "NOT_OPEN", "activity": activity}
    texts = s.all_text()
    cf = next((t for t in texts if CF_RE.search(t)), None)
    if cf:
        return {"state": "CLOUDFLARE", "message": cf}
    retry = s.find_text(r"^retry\b")
    err = next((t for t in texts if ERRORISH_RE.search(t)), None)
    if retry or err:
        return {"state": "ERROR", "message": err or "Retry button shown"}
    if "PlayerActivity" in activity:
        # the player draws video on a surface; controls/time text appear once it has a stream
        timer = any(re.match(r"^-?\d+:\d{2}(:\d{2})?$", t.strip()) for t in texts)
        return {"state": "READY" if timer else "LOADING", "kind": "player"}
    if any(PAGE_IND_RE.match(t.strip()) for t in texts):
        return {"state": "READY", "kind": "reader"}
    return {"state": "LOADING", "kind": "reader"}


# ---- logcat --------------------------------------------------------------------------------------------------------
def analyze_logcat(text: str) -> dict:
    """fatal: a crash/ANR/OOM line; exceptions: distinct exception lines (most useful first)."""
    lines = text.splitlines()
    fatal = [l.strip() for l in lines if FATAL_RE.search(l)]
    excs, seen = [], set()
    for l in lines:
        m = EXC_RE.search(l)
        if not m:
            continue
        e = m.group(1).strip()
        key = e[:80]
        if key in seen:
            continue
        seen.add(key)
        excs.append(e)
    # app-level noise that is not an extension problem
    noise = ("CancellationException", "InterruptedIOException", "ProcessCameraProvider", "SocketException: Socket closed",
             "StandaloneCoroutine was cancelled", "JobCancellation", "Failed to load asset path",
             "ServiceNotFoundException", "Death link does not exist")
    excs = [e for e in excs if not any(n in e for n in noise)]
    return {"fatal": fatal[:3], "exceptions": excs[:5]}


def verdict(steps: dict, log: dict, crashed: bool) -> tuple:
    """steps: ordered dict stage -> result dict with 'state'. Returns (verdict, failing_stage, reason)."""
    if crashed or log.get("fatal"):
        return "CRASH", next((k for k, v in reversed(list(steps.items()))), "popular"), (log.get("fatal") or ["process died"])[0]
    for stage, r in steps.items():
        st = r["state"]
        if st in ("ITEMS", "CHAPTERS", "READY", "SKIPPED"):
            continue
        reason = r.get("message") or r.get("why") or st
        if st == "CLOUDFLARE":
            return "CLOUDFLARE", stage, reason
        if st == "EMPTY":
            return "EMPTY", stage, reason
        if st in ("LOADING", "UNKNOWN", "DIALOG") and log.get("exceptions"):
            return "BROKEN", stage, log["exceptions"][0]
        if st == "LOADING":
            return "BROKEN", stage, r.get("why") or "still loading after timeout"
        return "BROKEN", stage, reason
    return "WORKING", None, None


def is_anr(s: Screen) -> bool:
    """The system "<app> isn't responding" dialog."""
    return any(re.search(r"isn't responding|keeps stopping|has stopped", t) for t in s.all_text())
