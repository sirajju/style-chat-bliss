import sys,unittest,runpy
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"scripts"))
from n0_qa_metrics import app_nodes,by_label,bounds,ime_top,telemetry,retained,battery_snapshot
report=runpy.run_path(str(ROOT/"scripts/n0-report.py"))
class TestQA(unittest.TestCase):
    def test_accessibility(self):
        xml='noise<hierarchy><node package="owned" content-desc="N0 composer" bounds="[10,20][100,80]"/><node package="other" content-desc="N0 composer"/></hierarchy>tail'
        self.assertEqual(bounds(by_label(app_nodes(xml,"owned"),"N0 composer")),(10,20,100,80))
        with self.assertRaises(ValueError): by_label(app_nodes(xml,"other"),"N0 send")
        self.assertEqual(ime_top("InsetsSource type=ime frame=[0,800][500,1000] visible=true"),800)
        self.assertIsNone(ime_top("InsetsSource type=ime frame=[0,800][500,1000] visible=false"))
    def test_ime(self):
        base=telemetry("100.0 42 43 I BlissN0: BLISS_N0_FOCUS=gained\n101.0 42 43 I BlissN0: BLISS_N0_IME=shown",42,100)
        self.assertTrue(retained(base,base))
        self.assertFalse(retained(base,base+[(102,"IME","hidden"),(103,"IME","shown")]))
        self.assertFalse(retained(base,base+[(102,"FOCUS","lost"),(103,"FOCUS","gained")]))
        self.assertFalse(retained(base,base[1:]))
    def test_battery_and_report(self):
        b=battery_snapshot("AC powered: false\nUSB powered: false\nWireless powered: false\nCharge counter: 500000\nlevel: 50\ntemperature: 310")
        self.assertTrue(b["unplugged"])
        self.assertFalse(battery_snapshot("AC powered: false\nUSB powered: true\nWireless powered: false")["unplugged"])
        before={**b,"client":"capacitor","stage":"before","device_uptime_seconds":10}
        after={**b,"client":"capacitor","stage":"after","device_uptime_seconds":610,"charge_counter_uah":490000}
        self.assertEqual(report["battery_pair"](before,after)["charge_used_uah"],10000)
        self.assertIsNone(report["battery_pair"](before,{**after,"unplugged":False}))
        self.assertEqual(report["compare"]([])["ttid"]["status"],"incomplete")
        rows=[]
        for client,ms in (("capacitor",1000),("compose",700)):
            for i in range(3):rows.append({"client":client,"fault":"none","run":i,"startup_passed":True,"launch":{"LaunchState":"COLD","TotalTime":ms},"ttfd_ms":ms,"scroll":{"configuration":{"pack":"twemoji","theme":"light","accent":"emerald"}}})
        result=report["compare"](rows)
        self.assertEqual(result["ttid"]["status"],"pass")
        self.assertEqual(result["idle_pss"]["status"],"incomplete")
        self.assertIn("NOT APPROVED",result["decision"])
if __name__=="__main__":unittest.main()
