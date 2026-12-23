"""Deterministic host parser tests; no ADB or real phone needed."""
import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"scripts"))
from n0_device_metrics import (parse_gfxinfo,gfx_delta,parse_pss,owned_processes,current_edge,focused,focus_state,device_focus,portrait_size)

PKG="app.bliss.messenger.benchmark"
RENDER="com.google.android.webview:sandboxed_process0:"+PKG
class MeterTest(unittest.TestCase):
    def test_frame_metrics(self):
        text=f"** Graphics info for pid 42 [{PKG}] **\nTotal frames rendered: 240\nJanky frames: 12 (5.00%)\nJanky frames (legacy): 45 (18.75%)\n"
        self.assertEqual(parse_gfxinfo(text,42,PKG),{"frames":240,"janky":12})
        self.assertIsNone(parse_gfxinfo(text,43,PKG))
        self.assertEqual(gfx_delta({"frames":40,"janky":2},parse_gfxinfo(text,42,PKG)),{"frames":200,"janky":10,"jank_percent":5.0})
        self.assertIsNone(gfx_delta({"frames":250,"janky":13},{"frames":240,"janky":12}))
        self.assertIsNone(gfx_delta({"frames":5,"janky":1},{"frames":5,"janky":1}))
    def test_pss(self):
        self.assertEqual(parse_pss(f"** MEMINFO in pid 42 [{PKG}] **\nTOTAL PSS: 1234 TOTAL RSS: 4321",42,PKG),1234)
        self.assertEqual(parse_pss(f"** MEMINFO in pid 42 [{PKG}] **\n TOTAL  2000  100  300",42,PKG),2000)
        self.assertIsNone(parse_pss(f"** MEMINFO in pid 43 [{PKG}] **\nTOTAL PSS: 1234",42,PKG))
        self.assertIsNone(parse_pss(f"** MEMINFO in pid 42 [unrelated] **\nTOTAL PSS: 1234",42,PKG))
    def test_process_ownership(self):
        ps=f"PID NAME\n42 {PKG}\n43 {PKG}:aux\n44 {RENDER}\n45 com.google.android.webview:sandboxed_process1:other.app\n46 {PKG}.other"
        scoped=f"Isolated #0: ProcessRecord{{aa 44:{RENDER}/u0i1}}\nIsolated #1: ProcessRecord{{bb 45:com.google.android.webview:sandboxed_process1:other.app/u0i2}}"
        found,complete=owned_processes(ps,scoped,PKG,42,True)
        self.assertEqual(set(found),{42,43,44})
        self.assertTrue(complete)
        found,complete=owned_processes(ps,"",PKG,42,True)
        self.assertEqual(set(found),{42,43})
        self.assertFalse(complete)
        self.assertEqual(owned_processes(ps,scoped,PKG,46,True),({},False))
    def test_oem_focus_fallback(self):
        calls=[]
        def adb(*args):
            calls.append(args)
            return "Window list only" if args[-1]=="windows" else f"mCurrentFocus=Window{{xyz u0 {PKG}/.MainActivity}}"
        self.assertEqual(device_focus(adb,PKG),"focused")
        self.assertEqual(len(calls),2)
        self.assertEqual(focus_state("mCurrentFocus=null",PKG),"other")
        self.assertEqual(focus_state("no focus field",PKG),"unavailable")
        conflicting=f"mCurrentFocus=Window{{xyz u0 {PKG}/.MainActivity}}\nmCurrentFocus=Window{{xyz u0 com.android.systemui/StatusBar}}"
        self.assertFalse(focused(conflicting,PKG))
        calls.clear()
        def other(*args):
            calls.append(args)
            return "mCurrentFocus=Window{xyz u0 com.android.systemui/StatusBar}"
        self.assertEqual(device_focus(other,PKG),"other")
        self.assertEqual(len(calls),1)  # Never override explicit non-app focus.
    def test_edge_and_foreground(self):
        lines="100.0 42 7 I BlissN0: BLISS_N0_SCROLL_EDGE=bottom pack=twemoji theme=dark accent=emerald\n101.2 43 7 I BlissN0: BLISS_N0_SCROLL_EDGE=top pack=twemoji theme=dark accent=emerald\n102.3 42 7 I BlissN0: BLISS_N0_SCROLL_EDGE=top pack=twemoji theme=dark accent=emerald"
        self.assertEqual(current_edge(lines,42,100),(102.3,"top",("twemoji","dark","emerald")))
        self.assertIsNone(current_edge(lines,42,103))
        self.assertTrue(focused(f"mCurrentFocus=Window{{xyz u0 {PKG}/.MainActivity}}",PKG))
        self.assertFalse(focused(f"mCurrentFocus=Window{{xyz u0 {PKG}.other/.MainActivity}}",PKG))
        self.assertFalse(focused("mCurrentFocus=Window{xyz u0 com.android.systemui/StatusBar}",PKG))
        self.assertEqual(portrait_size("Physical size: 1080x2400\nOverride size: 720x1600"),(720,1600))
        with self.assertRaises(ValueError): portrait_size("Physical size: 1920x1080")
if __name__=="__main__":
    unittest.main()
