#!/usr/bin/env python3
"""Optional desktop Chromium regression tests for the actual Kotlin-embedded DOM code.

Run from the repository root with Python Playwright installed:
    python -m playwright install chromium
    python scripts/test_html5_reader_browser.py
Set CHROMIUM_EXECUTABLE to use an installed Chromium instead.
Android popup-window delivery, WebView compositing and fling physics still need device tests.
"""
import os
import re
import unittest
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
EPUB = ROOT / "app/src/main/kotlin/org/koitharu/kotatsu/reader/ui/epub"

def script(file, constant):
    text = (EPUB / file).read_text(encoding="utf-8")
    marker = constant + ' = """'
    return text.split(marker, 1)[1].split('"""', 1)[0]

class ReaderBrowserTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.playwright = sync_playwright().start()
        options = {"headless": True}
        if os.environ.get("CHROMIUM_EXECUTABLE"):
            options["executable_path"] = os.environ["CHROMIUM_EXECUTABLE"]
        cls.browser = cls.playwright.chromium.launch(**options)
        cls.position = script("PublisherReadingPosition.kt", "PUBLISHER_TEXT_POSITION_SCRIPT")

    @classmethod
    def tearDownClass(cls):
        cls.browser.close()
        cls.playwright.stop()

    def setUp(self):
        self.page = self.browser.new_page(viewport={"width": 360, "height": 280})
        self.page.set_content(
            "<!doctype html><style>html,body{margin:0;padding:0}"
            "body{width:360px;height:280px;column-count:1;column-gap:0;column-fill:auto;"
            "font:16px/24px serif}p{margin:0 12px;height:24px;white-space:nowrap}</style>"
            + "".join(f"<p>Line {i:02d} unique phrase here.</p>" for i in range(32))
        )
        self.page.evaluate("window.p = " + self.position)

    def tearDown(self):
        self.page.close()

    def evaluate(self, code):
        return self.page.evaluate(code)

    def test_selection_inside_page_and_multiline(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[2].firstChild,0,a[4].firstChild,7);
            if(!p.lockPage(document,0))return false;
            const before=s.toString(),r=p.selection(document);
            return !!r && r.text===before.trim() && r.start.anchor<r.end.anchor;
        }""")
        self.assertTrue(result)

    def test_margin_teleport_rejects_distant_page_start(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[7].firstChild,4,a[7].firstChild,15);
            if(!p.lockPage(document,0))return null;
            const initial=s.toString();
            s.setBaseAndExtent(a[0].firstChild,0,a[7].firstChild,15);
            p.selection(document);
            return {initial,actual:s.toString(),stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertEqual(result["initial"], result["actual"])
        self.assertGreaterEqual(result["stats"]["edgeRejects"], 1)

    def test_reverse_selection_cannot_cross_page(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[17].firstChild,10,a[7].firstChild,2);
            if(!p.lockPage(document,0))return false;
            p.selection(document);
            const r=s.getRangeAt(0);
            return Array.from(r.getClientRects()).every(b=>b.left<360.5)
                && s.anchorNode===r.endContainer;
        }""")
        self.assertTrue(result)

    def test_unlock_releases_page_lock(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[3].firstChild,1,a[4].firstChild,8);
            p.lockPage(document,0);p.unlockPage(document);
            s.setBaseAndExtent(a[3].firstChild,1,a[17].firstChild,8);
            const r=p.selection(document);
            return r && r.text.includes('Line 16') && p.selectionDiagnostics(document)===null;
        }""")
        self.assertTrue(result)

    def test_style_only_change_keeps_text_anchor(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[3].firstChild,1,a[3].firstChild,8);
            const before=p.selection(document);
            document.body.style.fontSize='20px';
            p.invalidateGeometry(document);
            const after=p.selection(document);
            return before && after && before.start.anchor===after.start.anchor
                && before.end.anchor===after.end.anchor;
        }""")
        self.assertTrue(result)

    def test_highlights_do_not_change_layout(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[3].firstChild,0,a[4].firstChild,8);
            const selected=p.selection(document),root=document.documentElement;
            const before=[root.scrollWidth,root.scrollHeight,document.body.textContent];
            if(!p.decorate(document,[selected],null))return false;
            const count=CSS.highlights.get('dropsauce-bookmark')?.size;
            const same=before[0]===root.scrollWidth && before[1]===root.scrollHeight
                && before[2]===document.body.textContent;
            p.decorate(document,[],null);
            return count===1 && same && !CSS.highlights.has('dropsauce-bookmark');
        }""")
        self.assertTrue(result)

    def test_non_edge_paragraph_teleport_is_rejected(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[8].firstChild,4,a[8].firstChild,15);
            if(!p.lockPage(document,0))return null;
            const initial=s.toString();
            s.setBaseAndExtent(a[2].firstChild,0,a[8].firstChild,15);
            p.selection(document);
            return {initial,actual:s.toString(),stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertEqual(result["initial"], result["actual"])
        self.assertGreaterEqual(result["stats"]["edgeRejects"], 1)

    def test_speech_follows_second_page_within_sentence(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[8].firstChild,0,a[14].firstChild,10);
            const sentence=p.selection(document);
            if(!sentence)return null;
            return [p.followAnchor(document,sentence.start.anchor,sentence.start.quote,0,0,360,280,true),
                    p.followAnchor(document,sentence.end.anchor,sentence.end.quote,0,0,360,280,true)];
        }""")
        self.assertEqual(result, [{"page": 0}, {"page": 1}])

    def test_bookmark_range_identity_retained_during_speech(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[3].firstChild,0,a[3].firstChild,7);
            const saved=p.selection(document);
            p.decorate(document,[saved],null);
            const before=CSS.highlights.get('dropsauce-bookmark');
            s.setBaseAndExtent(a[4].firstChild,0,a[4].firstChild,7);
            p.decorate(document,[saved],p.selection(document));
            return before && before===CSS.highlights.get('dropsauce-bookmark')
                && CSS.highlights.get('dropsauce-spoken')?.size===1;
        }""")
        self.assertTrue(result)


    def test_side_margin_maps_to_same_line(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection();
            s.setBaseAndExtent(a[7].firstChild,4,a[7].firstChild,15);
            if(!p.lockPage(document,0))return null;
            const rect=a[7].getBoundingClientRect();
            document.dispatchEvent(new PointerEvent('pointermove',{clientX:1,clientY:(rect.top+rect.bottom)/2,bubbles:true}));
            s.setBaseAndExtent(a[2].firstChild,0,a[7].firstChild,15);
            p.selection(document);
            return {sameLine:s.getRangeAt(0).startContainer===a[7].firstChild,stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertTrue(result["sameLine"])
        self.assertGreaterEqual(result["stats"]["geometry"], 1)


    def test_equivalent_dom_boundary_does_not_hide_moving_endpoint(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection(),n=a[7].firstChild;
            s.setBaseAndExtent(n,4,n,n.length);
            if(!p.lockPage(document,0))return null;
            const initial=s.toString();
            // Chromium may express the end as the containing paragraph's
            // child boundary instead of the last offset in its text node.
            s.setBaseAndExtent(a[1].firstChild,0,a[7],1);
            p.selection(document);
            return {initial,actual:s.toString(),stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertEqual(result["initial"], result["actual"])
        self.assertGreaterEqual(result["stats"]["equivalent"], 1)
        self.assertGreaterEqual(result["stats"]["edgeRejects"], 1)

    def test_both_endpoint_changes_preserve_stationary_handle(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection(),n=a[7].firstChild;
            s.setBaseAndExtent(n,4,n,15);
            if(!p.lockPage(document,0))return null;
            const initial=s.toString();
            // The stationary handle shifted by one meaningful character.
            // The moving handle unexpectedly jumped six paragraphs upward.
            s.setBaseAndExtent(a[1].firstChild,0,n,16);
            p.selection(document);
            return {initial,actual:s.toString(),stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertEqual(result["initial"], result["actual"])
        self.assertGreaterEqual(result["stats"]["bothMoved"], 1)
        self.assertGreaterEqual(result["stats"]["classified"], 1)

    def test_both_endpoints_teleport_outward_without_pointer(self):
        result = self.evaluate("""() => {
            const a=document.querySelectorAll('p'),s=getSelection(),n=a[6].firstChild;
            s.setBaseAndExtent(n,4,n,15);
            if(!p.lockPage(document,0))return null;
            const initial=s.toString();
            s.setBaseAndExtent(a[1].firstChild,0,a[9].firstChild,20);
            p.selection(document);
            return {initial,actual:s.toString(),stats:p.selectionDiagnostics(document)};
        }""")
        self.assertIsNotNone(result)
        self.assertEqual(result["initial"], result["actual"])
        self.assertGreaterEqual(result["stats"]["rejectedBoth"], 1)


if __name__ == "__main__":
    unittest.main(verbosity=2)
