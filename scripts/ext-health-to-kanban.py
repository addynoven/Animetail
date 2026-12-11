#!/usr/bin/env python3
"""Turn the extension health JSON (results.json, installs.json) into an Obsidian kanban board.

Usage: ext-health-to-kanban.py <results.json> [--installs installs.json] [--out "/home/neon/vault/Extension Health.md"]

Format follows /home/neon/vault/TODO.md: `kanban-plugin: board` frontmatter, `## ` columns, `- [ ]` cards and a trailing
`%% kanban:settings` block. The board is regenerated every run; cards under the `Notes` column are kept as written.
"""
import argparse
import json
import os
import re
import sys

COLUMNS = [
    "Working - Manga", "Working - Anime", "Working - Movies", "Working - Novels",
    "Slow", "Cloudflare", "Not working", "Not loadable", "Untested", "Notes",
]


def column_for(r):
    h, kind = r["health"], r["kind"]
    if h in ("WORKING",):
        return "Working - " + {"manga": "Manga", "anime": "Anime", "movies": "Movies", "novels": "Novels"}.get(kind, kind.title())
    return {"SLOW": "Slow", "CLOUDFLARE": "Cloudflare", "BROKEN": "Not working", "NOT_LOADABLE": "Not loadable", "SKIPPED": "Skipped"}.get(h, "Not working")


def card(r):
    day = (r.get("testedAt") or "")[:10]
    if r["health"] == "WORKING":
        detail = "ok"
    elif r["health"] == "SLOW":
        slow = max((st for s in r.get("sources", []) for st in s.get("stages", [])), key=lambda st: st["ms"], default=None)
        detail = f'slow at {slow["stage"]} ({slow["ms"]} ms)' if slow else "slow"
    else:
        detail = f'{r.get("failingStage") or "?"}: {(r.get("error") or "").strip()}'
    detail = re.sub(r"\s+", " ", detail)[:160]
    nsfw = " 🔞" if r.get("nsfw") else ""
    check = "x" if r["health"] == "WORKING" else " "
    return f'- [{check}] **{r["name"]}**{nsfw} ({r["pkg"]}, {r.get("lang") or "?"}): {detail}, {r.get("totalMs", 0)} ms, {day}'


def read_notes(path):
    """Cards of an existing Notes column, kept verbatim."""
    if not os.path.exists(path):
        return []
    lines, inside = [], False
    for line in open(path, encoding="utf-8").read().splitlines():
        if line.startswith("## "):
            inside = line.strip() == "## Notes"
            continue
        if line.startswith("%% kanban:settings"):
            break
        if inside and line.strip():
            lines.append(line)
    return lines


def read_ui_columns(path):
    """`## UI - *` columns written by scripts/ext-ui-check.py, kept verbatim so a regeneration does not drop them."""
    if not os.path.exists(path):
        return []
    out, inside = [], False
    for line in open(path, encoding="utf-8").read().splitlines():
        if line.startswith("%% kanban:settings"):
            break
        if line.startswith("## "):
            inside = line.startswith("## UI - ")
        if inside:
            out.append(line)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("results")
    ap.add_argument("--installs")
    ap.add_argument("--out", default="/home/neon/vault/Extension Health.md")
    a = ap.parse_args()

    results = json.load(open(a.results, encoding="utf-8"))
    tested = {(r["kind"], r["pkg"]) for r in results}
    cols = {c: [] for c in COLUMNS}
    for r in sorted(results, key=lambda r: r["name"].lower()):
        cols[column_for(r)].append(card(r))
    if a.installs and os.path.exists(a.installs):
        for i in json.load(open(a.installs, encoding="utf-8")):
            if (i["kind"], i["pkg"]) not in tested:
                cols["Untested"].append(f'- [ ] **{i["name"]}** ({i["pkg"]}, {i.get("lang") or "?"}): installed, not tested yet')
    cols["Notes"] = read_notes(a.out)

    counts = {}
    for r in results:
        counts[r["health"]] = counts.get(r["health"], 0) + 1
    summary = ", ".join(f"{k.lower()} {v}" for k, v in sorted(counts.items())) or "no results"

    ui_cols = read_ui_columns(a.out)
    out = ["---", "kanban-plugin: board", "---", ""]
    for name in COLUMNS:
        if name == "Notes" and ui_cols:
            out.extend(ui_cols)
            out.append("")
        out.append(f"## {name}")
        out.append("")
        out.extend(cols[name])
        out.append("")
    out.append("%% kanban:settings")
    out.append("```")
    out.append(json.dumps({
        "kanban-plugin": "board",
        "list-collapse": [False] * (len(COLUMNS) + sum(1 for l in ui_cols if l.startswith("## "))),
        "tag-sort": [],
        "date-format": "YYYY-MM-DD",
        "archive-with-date": True,
        "show-relative-date": True,
    }, separators=(",", ":")))
    out.append("```")
    out.append("%%")
    tmp = a.out + ".tmp"
    open(tmp, "w", encoding="utf-8").write("\n".join(out) + "\n")
    os.replace(tmp, a.out)
    print(f"wrote {a.out}: {len(results)} results ({summary})")


if __name__ == "__main__":
    sys.exit(main())
