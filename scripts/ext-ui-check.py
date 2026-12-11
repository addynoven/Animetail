#!/usr/bin/env python3
"""End-to-end UI check of extensions inside the real app, driven over adb on the emulator.

For every extension: open its Browse screen directly (debug-only intent `neonmanga.debug.OPEN_BROWSE`), read the screen
with `uiautomator dump`, tap the first entry, check the chapter/episode list, tap Start/Resume, check that the reader or
player opened without an error. logcat (cleared before each extension) is used to catch crashes and exceptions.

  scripts/ext-ui-check.py [--kinds manga,anime,movies] [--sites UP,UP_BLOCKED] [--limit N] [--only pkg,pkg]
                          [--control N] [--control-only] [--reset] [--retry-failed] [--out DIR] [--list] [--no-pull]

Input : /home/neon/vault/ext-site-check.json (rows with site UP / UP_BLOCKED) plus a sample of extensions the API
        harness marked WORKING (control group, from --health, to validate this script gives the same verdict).
Output: DIR/results.json (resumable, one entry per extension), DIR/summary.md, DIR/shots/<pkg>.png (failures only),
        and the "UI - *" columns of the Obsidian board (--board).
Needs the debug build installed and the app running; never installs, uninstalls or wipes anything, never uses adb root.
Verdicts: WORKING | BROKEN (stage + evidence) | CLOUDFLARE | EMPTY | CRASH | SKIPPED.
"""
import argparse
import json
import os
import random
import re
import subprocess
import sys
import time
from datetime import datetime, timezone
from urllib.parse import urlparse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ext_ui_lib as lib  # noqa: E402

SERIAL = "127.0.0.1:5556"
PKG = "com.neonmanga.app.dev"
MAIN = f"{PKG}/eu.kanade.tachiyomi.ui.main.MainActivity"
REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SITE_JSON = "/home/neon/vault/ext-site-check.json"
HEALTH_JSON = "/home/neon/orca/workspaces/Animetail/conger/build/ext-health/results.json"  # after the item-15 fix
BOARD = "/home/neon/vault/Extension Health.md"
REMOTE_SOURCES = f"/sdcard/Android/data/{PKG}/files/ext-ui/sources.json"

# per-step budgets in seconds (a whole extension stays around 20 s)
T_BROWSE, T_DETAILS, T_READER = 11.0, 10.0, 10.0
POLL = 0.6


# ---- adb -----------------------------------------------------------------------------------------------------------
def adb(*args, timeout=20, binary=False):
    try:
        p = subprocess.run(["adb", "-s", SERIAL, *args], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return b"" if binary else ""
    return p.stdout if binary else p.stdout.decode("utf-8", "replace")


def dump():
    for _ in range(2):
        x = adb("exec-out", "uiautomator", "dump", "/dev/stdout", timeout=15)
        if "<hierarchy" in x:
            return lib.parse_dump(x)
        time.sleep(0.3)
    return lib.Screen(None)


def top_activity():
    out = adb("shell", "dumpsys", "activity", "activities")
    m = re.search(r"topResumedActivity=ActivityRecord\{\S+ \S+ (\S+)", out)
    return m.group(1) if m else ""


def app_pid():
    return adb("shell", "pidof", PKG).strip().split(" ")[0]


def tap(xy):
    adb("shell", "input", "tap", str(xy[0]), str(xy[1]))


def start_app():
    adb("shell", "am", "start", "-n", MAIN)
    for _ in range(30):
        if app_pid():
            break
        time.sleep(0.5)
    time.sleep(2.0)


def restart_app():
    """Force-stop (never uninstall or clear data) and relaunch; used after a crash or ANR."""
    adb("shell", "am", "force-stop", PKG)
    time.sleep(1.0)
    start_app()


def ensure_clean_app():
    """Before each extension: the app must be alive with our MainActivity on top and no ANR dialog."""
    if not app_pid() or PKG not in top_activity() or lib.is_anr(dump()):
        restart_app()


def open_browse(source_id, anime):
    adb("shell", "am", "start", "-n", MAIN, "-a", "neonmanga.debug.OPEN_BROWSE", "--el", "sourceId", str(source_id),
        "--ez", "anime", "true" if anime else "false", "-f", "0x24000000")  # CLEAR_TOP | SINGLE_TOP


def screenshot(path):
    png = adb("exec-out", "screencap", "-p", binary=True)
    if png:
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(png)
        return True
    return False


def poll(classify, timeout, done_states):
    """Dump the screen until classify() returns a state in done_states or the time is up; returns (result, screen, ms)."""
    t0 = time.time()
    res, scr = {"state": "UNKNOWN"}, None
    while True:
        scr = dump()
        res = classify(scr)
        if res["state"] in done_states or time.time() - t0 > timeout:
            return res, scr, int((time.time() - t0) * 1000)
        if res["state"] == "DIALOG":
            tap(res["tap"])
        time.sleep(POLL)


# ---- targets -------------------------------------------------------------------------------------------------------
def host(urls):
    try:
        return urlparse(urls[0]).netloc if urls else ""
    except Exception:
        return ""


def load_targets(a):
    sites = set(a.sites.split(","))
    kinds = set(a.kinds.split(","))
    with open(SITE_JSON, encoding="utf-8") as f:
        rows = json.load(f)
    targets = {}
    if not a.control_only:
        for r in rows:
            if r["site"] in sites and r["kind"] in kinds and r["kind"] != "novels":
                targets[r["pkg"]] = {"kind": r["kind"], "pkg": r["pkg"], "name": r["name"], "group": "site-up",
                                     "site": r["site"], "host": host(r.get("urls")), "api": {"stage": r.get("stage"),
                                                                                            "error": r.get("error")}}
    if os.path.exists(a.health):
        with open(a.health, encoding="utf-8") as f:
            health = [r for r in json.load(f) if r["kind"] in kinds and r["kind"] != "novels"]
        working = [r for r in health if r["health"] == "WORKING"]
        random.Random(7).shuffle(working)
        # control sample: every kind represented (rare kinds first), tagged so the report can compare verdicts
        per_kind = {k: [r for r in working if r["kind"] == k] for k in ("manga", "anime", "movies")}
        sample = set()
        while len(sample) < a.control and any(per_kind.values()):
            for k in ("manga", "anime", "movies"):
                if per_kind[k] and len(sample) < a.control:
                    sample.add(per_kind[k].pop()["pkg"])
        for r in working if (a.api_working or a.control_only) else [x for x in working if x["pkg"] in sample]:
            if a.control_only and r["pkg"] not in sample:
                continue
            t = targets.setdefault(r["pkg"], {"kind": r["kind"], "pkg": r["pkg"], "name": r["name"], "site": "",
                                              "host": "", "api": {"stage": None, "error": None}})
            t["group"] = "control" if r["pkg"] in sample else "api-working"
            t["api"] = {"stage": None, "error": None, "health": "WORKING"}
        for t in targets.values():
            t.setdefault("group", "site-up")
    out = list(targets.values())
    if a.only:
        want = set(a.only.split(","))
        out = [t for t in out if t["pkg"] in want]
    # same site together (warm connections, one cloudflare wait at a time), controls first so problems show early
    order = {"control": 0, "api-working": 1, "site-up": 2}
    if a.phase == "first":
        out = [t for t in out if t["group"] != "site-up"]
    elif a.phase == "rest":
        out = [t for t in out if t["group"] == "site-up"]
    out.sort(key=lambda t: (order[t["group"]], t["kind"], t["host"], t["name"].lower()))
    if a.limit:
        out = out[:a.limit]
    return out


def load_sources(refresh):
    """pkg -> list of sources, from the app (debug receiver writes the file)."""
    if refresh:
        adb("shell", "am", "broadcast", "-n", f"{PKG}/neonmanga.debug.uicheck.UiCheckSourcesReceiver")
        time.sleep(2.0)
    raw = adb("exec-out", "cat", REMOTE_SOURCES)
    try:
        return {e["pkg"]: e for e in json.loads(raw)}
    except Exception:
        return {}


def pick_source(entry):
    srcs = entry["sources"]
    return next((s for s in srcs if s["lang"] == "en"), None) or next((s for s in srcs if s["lang"] == "all"), None) \
        or srcs[0]


# ---- one extension -------------------------------------------------------------------------------------------------
def check(t, src, shots_dir):
    anime = t["kind"] in ("anime", "movies")
    t0 = time.time()
    ensure_clean_app()
    adb("logcat", "-c")
    pid0 = app_pid()
    open_browse(src["id"], anime)
    steps, evidence, shot_screen = {}, [], None

    # 1. browse (popular)
    res, scr, ms = poll(lib.browse_state, T_BROWSE, {"ITEMS", "ERROR", "CLOUDFLARE", "EMPTY"})
    res["ms"] = ms
    steps["popular"] = res
    if res["state"] == "ITEMS":
        # 2. entry details
        tap(res["tap"])
        res, scr, ms = poll(lib.details_state, T_DETAILS, {"CHAPTERS", "EMPTY", "ERROR", "CLOUDFLARE"})
        res["ms"] = ms
        steps["details"] = res
        if res["state"] == "CHAPTERS" and res.get("seasons") and res.get("row"):
            tap(res["row"])
            res, scr, ms2 = poll(lib.details_state, T_DETAILS, {"CHAPTERS", "EMPTY", "ERROR", "CLOUDFLARE"})
            res["ms"] = ms + ms2
            res["via_season"] = True
            steps["details"] = res
        if res["state"] == "CHAPTERS" and not res.get("fab"):
            # the FAB fades in after the list; wait for it, else fall back to the first episode/chapter row
            for _ in range(4):
                time.sleep(0.5)
                again = lib.details_state(dump())
                if again.get("fab"):
                    res["fab"] = again["fab"]
                    break
                res["row"] = again.get("row") or res.get("row")
        target = res.get("fab") or res.get("row") if res["state"] == "CHAPTERS" else None
        if target:
            # 3. reader / player
            tap(target)
            time.sleep(1.0)
            act = [""]

            def classify(s):
                act[0] = top_activity()
                return lib.reader_state(s, act[0])

            res, scr, ms = poll(classify, T_READER, {"READY", "ERROR", "CLOUDFLARE"})
            res["ms"], res["activity"] = ms, act[0]
            steps["reader"] = res
        elif res["state"] == "CHAPTERS":
            steps["reader"] = {"state": "UNKNOWN", "why": "no Start/Resume button or episode row found", "ms": 0}
    else:
        steps["details"] = {"state": "SKIPPED"}
        steps["reader"] = {"state": "SKIPPED"}
    if steps["details"]["state"] in ("EMPTY", "ERROR", "CLOUDFLARE", "UNKNOWN", "LOADING"):
        steps.setdefault("reader", {"state": "SKIPPED"})
    shot_screen = scr

    time.sleep(0.3)
    pid1 = app_pid()
    anr = shot_screen is not None and lib.is_anr(shot_screen)
    crashed = (not pid1) or (pid0 != pid1) or anr
    log = lib.analyze_logcat(adb("logcat", "-d", "-v", "brief", *(["--pid=" + pid1] if pid1 else []), "*:W", timeout=30))
    if anr:
        log["fatal"] = ["ANR: app isn't responding"] + log["fatal"]
    v, stage, reason = lib.verdict(steps, log, crashed)

    r = {"kind": t["kind"], "pkg": t["pkg"], "name": t["name"], "group": t["group"], "site": t["site"],
         "source": {"id": src["id"], "name": src["name"], "lang": src["lang"]},
         "verdict": v, "stage": stage, "reason": reason, "steps": steps,
         "evidence": {"screen": (shot_screen.all_text()[:25] if shot_screen else []),
                      "logcat": log["fatal"] + log["exceptions"]},
         "api": t.get("api"), "ms": int((time.time() - t0) * 1000),
         "testedAt": datetime.now(timezone.utc).isoformat(timespec="seconds")}
    if v != "WORKING":
        path = os.path.join(shots_dir, f"{t['pkg']}.png")
        if screenshot(path):
            r["screenshot"] = os.path.relpath(path, os.path.dirname(shots_dir))
    if v == "CRASH" or not pid1 or anr:
        restart_app()
    else:
        # leave the reader/player and any dialog so the next extension starts from a clean state
        adb("shell", "am", "start", "-n", MAIN, "-f", "0x24000000")
    return r


# ---- results / reports ---------------------------------------------------------------------------------------------
def save(path, results):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(sorted(results.values(), key=lambda r: (r["kind"], r["name"].lower())), f, indent=1,
                  ensure_ascii=False)
    os.replace(tmp, path)


def summary_md(results):
    rs = list(results.values())
    by = {}
    for r in rs:
        by.setdefault(r["verdict"], []).append(r)
    L = ["# Extension UI check", "", f"Generated {datetime.now().isoformat(timespec='seconds')}, {len(rs)} extensions.", "",
         "| verdict | count |", "|---|---|"]
    L += [f"| {k} | {len(v)} |" for k, v in sorted(by.items(), key=lambda kv: -len(kv[1]))]
    ctl = [r for r in rs if r["group"] == "control"]
    if ctl:
        ok = [r for r in ctl if r["verdict"] == "WORKING"]
        L += ["", f"## Control group (API harness said WORKING): {len(ok)}/{len(ctl)} also work in the UI", ""]
        L += [f"- {r['name']} ({r['kind']}): {r['verdict']} at {r['stage']}: {r['reason']}" for r in ctl
              if r["verdict"] != "WORKING"]
    stages = {}
    for r in rs:
        if r["verdict"] not in ("WORKING", "SKIPPED"):
            stages[(r["verdict"], r["stage"])] = stages.get((r["verdict"], r["stage"]), 0) + 1
    L += ["", "## Failures by stage", "", "| verdict | stage | count |", "|---|---|---|"]
    L += [f"| {v} | {s} | {n} |" for (v, s), n in sorted(stages.items(), key=lambda kv: -kv[1])]
    reasons = {}
    for r in rs:
        if r["verdict"] == "BROKEN":
            k = re.sub(r"\d+", "N", (r["reason"] or "")[:90])
            reasons[k] = reasons.get(k, 0) + 1
    L += ["", "## Most common reasons (BROKEN)", ""]
    L += [f"- {n}x {k}" for k, n in sorted(reasons.items(), key=lambda kv: -kv[1])[:25]]
    for verdict in ("WORKING", "BROKEN", "CLOUDFLARE", "EMPTY", "CRASH"):
        group = sorted(by.get(verdict, []), key=lambda r: (r["kind"], r["name"].lower()))
        if not group:
            continue
        L += ["", f"## {verdict} ({len(group)})", ""]
        for r in group:
            extra = "" if verdict == "WORKING" else f" at {r['stage']}: {(r['reason'] or '')[:140]}"
            L.append(f"- **{r['name']}** ({r['kind']}, {r['pkg']}){extra}")
    return "\n".join(L) + "\n"


def write_board(results, path=BOARD):
    """Replace the `## UI - *` columns of the Obsidian kanban board; every other column is kept as written."""
    if not os.path.exists(path):
        return
    text = open(path, encoding="utf-8").read()
    head, sep, tail = text.partition("%% kanban:settings")
    cols = re.split(r"(?m)^(?=## )", head)
    keep = [c for c in cols if not c.startswith("## UI - ")]
    notes = [i for i, c in enumerate(keep) if c.startswith("## Notes")]
    new = []
    for verdict in ("WORKING", "BROKEN", "CLOUDFLARE", "EMPTY", "CRASH"):
        cards = []
        for r in sorted((x for x in results.values() if x["verdict"] == verdict), key=lambda x: x["name"].lower()):
            tail_txt = "" if verdict == "WORKING" else f": {r['stage']}: {(r['reason'] or '')[:100]}".replace("\n", " ")
            cards.append(f"- [{'x' if verdict == 'WORKING' else ' '}] **{r['name']}** ({r['pkg']}){tail_txt}")
        new.append(f"## UI - {verdict}\n\n" + "\n".join(cards) + "\n\n")
    pos = notes[0] if notes else len(keep)
    keep[pos:pos] = new
    n_cols = sum(1 for c in keep if c.startswith("## "))
    out = "".join(keep) + sep + re.sub(r'"list-collapse":\[[^\]]*\]', '"list-collapse":[' + ",".join(["false"] * n_cols) + "]", tail)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(out)
    os.replace(tmp, path)


# ---- main ----------------------------------------------------------------------------------------------------------
def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--kinds", default="manga,anime,movies")
    ap.add_argument("--sites", default="UP,UP_BLOCKED")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--only", default="")
    ap.add_argument("--control", type=int, default=30, help="sample of API-WORKING extensions to validate the script")
    ap.add_argument("--control-only", action="store_true")
    ap.add_argument("--api-working", action="store_true", help="also include every extension the API harness found WORKING")
    ap.add_argument("--phase", choices=["all", "first", "rest"], default="all",
                    help="first = control + API-working, rest = the other UP sites")
    ap.add_argument("--health", default=HEALTH_JSON)
    ap.add_argument("--reset", action="store_true", help="ignore earlier results")
    ap.add_argument("--retry-failed", action="store_true", help="re-run everything that is not WORKING")
    ap.add_argument("--out", default=os.path.join(REPO, "build", "ext-ui"))
    ap.add_argument("--board", default=BOARD, help="Obsidian board to update ('' to skip)")
    ap.add_argument("--list", action="store_true", help="only print the selected extensions")
    ap.add_argument("--no-refresh", action="store_true", help="reuse the pulled sources.json, do not ask the app")
    a = ap.parse_args()

    targets = load_targets(a)
    if a.list:
        for t in targets:
            print(f"{t['group']:8} {t['kind']:7} {t['pkg']}  {t['host']}")
        print(f"{len(targets)} extensions", file=sys.stderr)
        return 0

    os.makedirs(a.out, exist_ok=True)
    rpath, shots = os.path.join(a.out, "results.json"), os.path.join(a.out, "shots")
    results = {}
    if os.path.exists(rpath) and not a.reset:
        with open(rpath, encoding="utf-8") as f:
            results = {r["pkg"]: r for r in json.load(f)}
    if adb("get-state").strip() != "device":
        print(f"emulator {SERIAL} not reachable", file=sys.stderr)
        return 1
    if not app_pid():
        start_app()
    sources = load_sources(not a.no_refresh)
    if not sources:
        print("no sources.json from the app: install the debug build with the UiCheckSourcesReceiver first", file=sys.stderr)
        return 1

    todo = [t for t in targets if t["pkg"] not in results or (a.retry_failed and results[t["pkg"]]["verdict"] != "WORKING")]
    print(f"{len(targets)} selected, {len(targets) - len(todo)} already done, {len(todo)} to run", file=sys.stderr)
    for i, t in enumerate(todo, 1):
        entry = sources.get(t["pkg"])
        if not entry or not entry["sources"]:
            results[t["pkg"]] = {"kind": t["kind"], "pkg": t["pkg"], "name": t["name"], "group": t["group"],
                                 "site": t["site"], "verdict": "SKIPPED", "stage": "load",
                                 "reason": "extension not loaded / no catalogue source", "steps": {},
                                 "evidence": {}, "api": t.get("api"), "ms": 0,
                                 "testedAt": datetime.now(timezone.utc).isoformat(timespec="seconds")}
            continue
        try:
            r = check(t, pick_source(entry), shots)
        except Exception as e:  # never let one extension stop the run
            r = {"kind": t["kind"], "pkg": t["pkg"], "name": t["name"], "group": t["group"], "site": t["site"],
                 "verdict": "SKIPPED", "stage": "script", "reason": f"script error: {e}", "steps": {}, "evidence": {},
                 "api": t.get("api"), "ms": 0, "testedAt": datetime.now(timezone.utc).isoformat(timespec="seconds")}
        results[t["pkg"]] = r
        save(rpath, results)
        print(f"[{i}/{len(todo)}] {r['verdict']:10} {t['kind']:6} {t['name']} {r['stage'] or ''} {(r['reason'] or '')[:80]}",
              file=sys.stderr)
    save(rpath, results)
    with open(os.path.join(a.out, "summary.md"), "w", encoding="utf-8") as f:
        f.write(summary_md(results))
    if a.board:
        write_board(results, a.board)
    print(f"wrote {rpath} and summary.md", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
