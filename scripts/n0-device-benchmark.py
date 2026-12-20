#!/usr/bin/env python3
"""Isolated Bliss N0 cold-start, PSS snapshot and native fault runs; no production package operations."""
import argparse
import json
import re
import subprocess
import time
from pathlib import Path
from statistics import median

CLIENTS = {
    "capacitor": ("app.bliss.messenger.benchmark", "app.bliss.messenger.MainActivity"),
    "compose": ("app.bliss.messenger.prototype", "app.bliss.prototype.MainActivity"),
}
FAULTS = ("missing-row", "missing-glyph", "corrupt-media", "corrupt-sheet", "stall-decode")

def duration_ms(text):
    parts = re.fullmatch(r"\+?(?:(\d+)m)?(?:(\d+)s)?(?:(\d+)ms)?", text)
    if not parts or not any(parts.groups()):
        return None
    m, s, ms = (int(x or 0) for x in parts.groups())
    return m * 60000 + s * 1000 + ms

def parse_launch(output):
    values = {}
    for key in ("TotalTime", "WaitTime", "LaunchState"):
        match = re.search(r"^"+key+r":\s*(.+)$",output,re.M)
        if match:
            values[key] = int(match[1]) if match[1].isdigit() else match[1].strip()
    return values

def inspect_logs(logs, package, pid, since):
    result = {"ttfd_ms":None, "ready":False, "failed":False}
    for line in logs.splitlines():
        match = re.match(r"\s*(\d+(?:\.\d+)?)\s+(\d+)\s+",line)
        if not match or float(match[1]) < since:
            continue
        if "Fully drawn" in line and package+"/" in line:
            timing = re.search(r"Fully drawn.*?:\s*(\+?[0-9ms]+)",line)
            if timing:
                result["ttfd_ms"] = duration_ms(timing[1])
        if match[2] == pid:
            if "BLISS_TTFD_FAILED" in line or "BLISS_N0_OS_FAILED" in line:
                result["failed"] = True
            if "BLISS_N0_OS_READY" in line or "BLISS_TTFD_MS=" in line:
                result["ready"] = True
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial",required=True,help="Exact ADB device serial from adb devices")
    parser.add_argument("--runs",type=int,default=5)
    parser.add_argument("--faults",action="store_true",help="Also run the five isolated Compose fault cases")
    parser.add_argument("--out",type=Path,default=Path("n0-results"))
    args=parser.parse_args()
    if args.runs < 3 or args.runs > 30:
        parser.error("runs must be between 3 and 30")
    if args.out.exists():
        parser.error("output directory exists; use a new path")
    def adb(*argv, timeout=30):
        return subprocess.run(["adb","-s",args.serial,*argv],check=True,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout).stdout
    for pkg,_ in CLIENTS.values():
        if not adb("shell","pm","path",pkg).strip().startswith("package:"):
            raise SystemExit("Missing isolated benchmark APK: "+pkg)
    args.out.mkdir(parents=True)
    (args.out/"device.txt").write_text(adb("shell","getprop","ro.product.model")+adb("shell","getprop","ro.build.version.release")+adb("shell","wm","size")+adb("shell","wm","density"),encoding="utf-8")
    rows=[]
    def run(client, fault, number):
        package,activity=CLIENTS[client]
        label=f"{client}-{fault}-{number}"
        adb("shell","am","force-stop",package)
        # Only read logcat, never erase the phone's existing logs.
        since=int(adb("shell","date","+%s").strip())
        launch=adb("shell","am","start","-W","-n",package+"/"+activity,"--es","n0_fault",fault)
        pid=adb("shell","pidof",package).strip().split()
        if len(pid)!=1:
            raise RuntimeError(f"{label}: expected a single main app pid, got {pid}")
        deadline=time.monotonic()+25
        logs=""
        while True:
            logs=adb("logcat","-d","-v","epoch","ActivityTaskManager:I","BlissN0Bench:I","BlissN0:I","Capacitor/Console:I","*:S")
            verdict=inspect_logs(logs,package,pid[0],since)
            # Faults must remain unsuccessful for the full observation window.
            if fault=="none" and verdict["ttfd_ms"] is not None and verdict["ready"]:
                break
            if time.monotonic()>=deadline:
                break
            time.sleep(1)
        # Exclude unrelated app logs from persisted results.
        relevant="\n".join(line for line in logs.splitlines() if package+"/" in line or re.match(r"\s*\d+(?:\.\d+)?\s+"+re.escape(pid[0])+r"\s+",line))
        (args.out/(label+".log")).write_text(launch+"\n"+relevant,encoding="utf-8")
        mem=adb("shell","dumpsys","meminfo",package)
        (args.out/(label+"-meminfo.txt")).write_text(mem,encoding="utf-8")
        pss=re.search(r"TOTAL PSS:\s*(\d+)",mem)
        timing=parse_launch(launch)
        valid_cold=timing.get("LaunchState")=="COLD" and isinstance(timing.get("TotalTime"),int)
        passed=(valid_cold and verdict["ttfd_ms"] is not None and verdict["ready"] and not verdict["failed"]) if fault=="none" else (verdict["failed"] and not verdict["ready"] and verdict["ttfd_ms"] is None)
        row={"client":client,"fault":fault,"run":number,"launch":timing,**verdict,"main_process_pss_kb":int(pss[1]) if pss else None,"passed":passed}
        rows.append(row)
        print(label, "PASS" if passed else "INVALID/FAIL", row, flush=True)
        (args.out/"runs.json").write_text(json.dumps(rows,indent=2),encoding="utf-8")
        adb("shell","am","force-stop",package)
        time.sleep(2)
    # Alternate clients to reduce ordering/thermal effects.
    for i in range(1,args.runs+1):
        for client in (CLIENTS if i%2 else reversed(CLIENTS)):
            run(client,"none",i)
    if args.faults:
        for fault in FAULTS:
            run("compose",fault,1)
    summary={}
    for client in CLIENTS:
        valid=[r for r in rows if r["client"]==client and r["fault"]=="none" and r["passed"]]
        if len(valid)==args.runs:
            summary[client]={"ttid_median_ms":median(r["launch"]["TotalTime"] for r in valid),"ttfd_median_ms":median(r["ttfd_ms"] for r in valid),"ttfd_max_ms":max(r["ttfd_ms"] for r in valid)}
    (args.out/"summary.json").write_text(json.dumps(summary,indent=2),encoding="utf-8")
    return 0 if all(r["passed"] for r in rows) else 1

if __name__=="__main__":
    raise SystemExit(main())
