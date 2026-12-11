"""Offline unit tests for ext_ui_lib / ext-ui-check.py: python3 -m unittest scripts/test_ext_ui_check.py"""
import importlib.util
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ext_ui_lib as lib  # noqa: E402


def node(text="", desc="", cls="android.view.View", clickable=False, scrollable=False, b=(0, 0, 0, 0), kids=""):
    return (f'<node text="{text}" content-desc="{desc}" class="{cls}" clickable="{str(clickable).lower()}" '
            f'scrollable="{str(scrollable).lower()}" bounds="[{b[0]},{b[1]}][{b[2]},{b[3]}]">{kids}</node>')


def screen(*kids):
    return ('<?xml version="1.0"?><hierarchy rotation="0">' + node(b=(0, 0, 1080, 2424), kids="".join(kids))
            + "</hierarchy>UI hierchary dumped to: /dev/stdout")


TOOLBAR = node("Some Source", b=(100, 150, 600, 280)) + node("Popular", clickable=True, b=(0, 300, 300, 400))
CHIPS_OK = True
def card(title, x, y):
    return node(clickable=True, b=(x, y, x + 340, y + 520), kids=node(title, b=(x, y + 440, x + 340, y + 520)))


class Parse(unittest.TestCase):
    def test_real_dump_rows(self):
        # a real uiautomator dump of the extensions list: Compose rows are clickable Views with TextView children
        with open(os.path.join(HERE, "testdata", "real_extensions_list.xml")) as f:
            s = lib.parse_dump(f.read())
        self.assertIsNotNone(s.root)
        self.assertEqual((s.width, s.height), (1080, 2424))
        r = lib.browse_state(s)
        self.assertEqual(r["state"], "LOADING")  # no Popular/Latest chips: not a browse screen
        self.assertEqual(lib.grid_items(s)[0][1], "Aniyomi: 1MinDrama")

    def test_garbage(self):
        self.assertIsNone(lib.parse_dump("nope").root)
        self.assertEqual(lib.browse_state(lib.parse_dump("nope"))["state"], "UNKNOWN")


class Browse(unittest.TestCase):
    def test_items(self):
        s = lib.parse_dump(screen(TOOLBAR, card("One Piece", 20, 450), card("Naruto", 380, 450)))
        r = lib.browse_state(s)
        self.assertEqual((r["state"], r["count"], r["first"]), ("ITEMS", 2, "One Piece"))
        self.assertEqual(r["tap"], (190, 710))

    def test_error_with_retry(self):
        s = lib.parse_dump(screen(TOOLBAR, node("HTTP error 500", b=(100, 1000, 900, 1080)),
                                  node("Retry", clickable=True, b=(300, 1200, 780, 1320)),
                                  node("Open in WebView", clickable=True, b=(300, 1340, 780, 1460))))
        r = lib.browse_state(s)
        self.assertEqual((r["state"], r["message"]), ("ERROR", "HTTP error 500"))

    def test_cloudflare(self):
        s = lib.parse_dump(screen(TOOLBAR, node("Cloudflare: HTTP error 403, enable javascript", b=(100, 1000, 900, 1080)),
                                  node("Retry", clickable=True, b=(300, 1200, 780, 1320))))
        self.assertEqual(lib.browse_state(s)["state"], "CLOUDFLARE")

    def test_empty_and_loading(self):
        s = lib.parse_dump(screen(TOOLBAR, node("No results found", b=(100, 1000, 900, 1080))))
        self.assertEqual(lib.browse_state(s)["state"], "EMPTY")
        s = lib.parse_dump(screen(TOOLBAR, node(cls="android.widget.ProgressBar", b=(500, 1000, 580, 1080))))
        self.assertEqual(lib.browse_state(s)["state"], "LOADING")

    def test_items_with_error_snackbar_still_items(self):
        s = lib.parse_dump(screen(TOOLBAR, card("A", 20, 450), node("Timeout error", b=(50, 2200, 700, 2260)),
                                  node("Retry", clickable=True, b=(800, 2200, 1000, 2260))))
        r = lib.browse_state(s)
        self.assertEqual(r["state"], "ITEMS")
        self.assertTrue(r["snackbar_error"])

    def test_toolbar_chips_are_not_items(self):
        s = lib.parse_dump(screen(TOOLBAR, node("Latest", clickable=True, b=(300, 300, 600, 460))))
        self.assertNotEqual(lib.browse_state(s)["state"], "ITEMS")


class Details(unittest.TestCase):
    def test_chapters_and_fab(self):
        s = lib.parse_dump(screen(node("Title", b=(0, 150, 900, 250)), node("12 chapters", b=(30, 1200, 400, 1260)),
                                  node("Start", clickable=True, b=(700, 2100, 1040, 2230))))
        r = lib.details_state(s)
        self.assertEqual((r["state"], r["count"], r["fab"]), ("CHAPTERS", 12, (870, 2165)))

    def test_singular_and_anime(self):
        for t, n in (("1 chapter", 1), ("1,204 episodes", 1204)):
            self.assertEqual(lib.details_state(lib.parse_dump(screen(node(t, b=(0, 1000, 300, 1060)))))["count"], n)

    def test_empty_and_error(self):
        self.assertEqual(lib.details_state(lib.parse_dump(screen(node("No chapters found", b=(0, 1000, 300, 1060)))))["state"], "EMPTY")
        s = lib.parse_dump(screen(node("Failed to load: java.net.UnknownHostException", b=(0, 1000, 900, 1060))))
        self.assertEqual(lib.details_state(s)["state"], "ERROR")


class Reader(unittest.TestCase):
    def test_states(self):
        ok = lib.parse_dump(screen(node("3/20", b=(400, 2200, 700, 2260))))
        self.assertEqual(lib.reader_state(ok, "x/eu.kanade.tachiyomi.ui.reader.ReaderActivity")["state"], "READY")
        err = lib.parse_dump(screen(node("Page 1: Failed to load image", b=(0, 900, 900, 960)), node("Retry", clickable=True, b=(0, 1000, 300, 1100))))
        self.assertEqual(lib.reader_state(err, "x/.ReaderActivity")["state"], "ERROR")
        self.assertEqual(lib.reader_state(ok, "x/.MainActivity")["state"], "NOT_OPEN")
        pl = lib.parse_dump(screen(node("00:05", b=(0, 2000, 200, 2060)), node("24:10", b=(800, 2000, 1000, 2060))))
        self.assertEqual(lib.reader_state(pl, "x/.PlayerActivity")["state"], "READY")


class Logcat(unittest.TestCase):
    def test_fatal_and_exceptions(self):
        log = ("E/AndroidRuntime( 1): FATAL EXCEPTION: main\nE/x( 1): java.lang.AbstractMethodError: abstract method foo\n"
               "W/y( 1): kotlinx.coroutines.CancellationException: cancelled\n")
        r = lib.analyze_logcat(log)
        self.assertTrue(r["fatal"])
        self.assertEqual(len(r["exceptions"]), 1)
        self.assertIn("AbstractMethodError", r["exceptions"][0])


class Verdict(unittest.TestCase):
    ok = {"popular": {"state": "ITEMS"}, "details": {"state": "CHAPTERS"}, "reader": {"state": "READY"}}
    nolog = {"fatal": [], "exceptions": []}

    def test_working(self):
        self.assertEqual(lib.verdict(self.ok, self.nolog, False)[0], "WORKING")

    def test_broken_stage(self):
        steps = dict(self.ok, details={"state": "ERROR", "message": "boom"}, reader={"state": "SKIPPED"})
        self.assertEqual(lib.verdict(steps, self.nolog, False), ("BROKEN", "details", "boom"))

    def test_loading_uses_logcat_exception(self):
        steps = {"popular": {"state": "LOADING"}, "details": {"state": "SKIPPED"}, "reader": {"state": "SKIPPED"}}
        v = lib.verdict(steps, {"fatal": [], "exceptions": ["java.lang.AbstractMethodError: x"]}, False)
        self.assertEqual(v[:2], ("BROKEN", "popular"))
        self.assertIn("AbstractMethodError", v[2])

    def test_crash_wins(self):
        self.assertEqual(lib.verdict(self.ok, {"fatal": ["FATAL EXCEPTION"], "exceptions": []}, False)[0], "CRASH")
        self.assertEqual(lib.verdict(self.ok, self.nolog, True)[0], "CRASH")

    def test_cloudflare_empty(self):
        self.assertEqual(lib.verdict({"popular": {"state": "CLOUDFLARE", "message": "m"}}, self.nolog, False)[0], "CLOUDFLARE")
        self.assertEqual(lib.verdict({"popular": {"state": "ITEMS"}, "details": {"state": "EMPTY"}}, self.nolog, False)[:2], ("EMPTY", "details"))


class Driver(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        spec = importlib.util.spec_from_file_location("extui", os.path.join(HERE, "ext-ui-check.py"))
        cls.m = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.m)

    def test_board_and_summary(self):
        import tempfile
        r = {"a": {"kind": "manga", "pkg": "p.a", "name": "A", "group": "site-up", "verdict": "WORKING", "stage": None, "reason": None},
             "b": {"kind": "anime", "pkg": "p.b", "name": "B", "group": "control", "verdict": "BROKEN", "stage": "details", "reason": "boom"}}
        board = ("---\nkanban-plugin: board\n---\n\n## Working - Manga\n\n- x\n\n## Notes\n\n- keep me\n\n"
                 '%% kanban:settings\n```\n{"list-collapse":[false,false]}\n```\n%%\n')
        with tempfile.NamedTemporaryFile("w", suffix=".md", delete=False) as f:
            f.write(board)
        for _ in range(2):  # idempotent
            self.m.write_board(r, f.name)
        with open(f.name) as g:
            out = g.read()
        os.unlink(f.name)
        self.assertEqual(out.count("## UI - WORKING"), 1)
        self.assertIn("- keep me", out)
        self.assertIn("boom", out)
        self.assertLess(out.index("## UI - CRASH"), out.index("## Notes"))
        self.assertIn("Control group", self.m.summary_md(r))

    def test_selection(self):
        class A: pass
        a = A(); a.sites = "UP,UP_BLOCKED"; a.kinds = "manga,anime,movies"; a.control_only = False; a.control = 30
        a.health = self.m.HEALTH_JSON; a.only = ""; a.limit = 0; a.api_working = False; a.phase = "all"
        ts = self.m.load_targets(a)
        self.assertGreater(len(ts), 1000)
        self.assertEqual(sum(t["group"] == "control" for t in ts), 30)
        self.assertTrue(all(t["kind"] != "novels" for t in ts))


if __name__ == "__main__":
    unittest.main()
