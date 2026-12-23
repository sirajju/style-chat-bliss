#!/usr/bin/env python3
"""Isolated Bliss N0 cold-start, scroll/jank, attributed PSS and fault tests."""
import argparse
import json
import re
import subprocess
import time
from pathlib import Path
from statistics import median
from n0_device_metrics import parse_gfxinfo, gfx_delta, parse_pss, owned_processes, current_edge, device_focus, portrait_size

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
    parser.add_argument("--scroll",action="store_true",help="Full bottom→top→bottom frame and separate sampled-memory traversals after each healthy launch")
    parser.add_argument("--max-swipes",type=int,default=160,help="Bound each traversal leg (default 160)")
    parser.add_argument("--out",type=Path,default=Path("n0-results"))
    args=parser.parse_args()
    if args.runs < 3 or args.runs > 30:
        parser.error("runs must be between 3 and 30")
    if not 4 <= args.max_swipes <= 300:
        parser.error("max-swipes must be between 4 and 300")
    if args.out.exists():
        parser.error("output directory exists; use a new path")
    def adb(*argv, timeout=30):
        return subprocess.run(["adb","-s",args.serial,*argv],check=True,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout).stdout
    for pkg,_ in CLIENTS.values():
        if not adb("shell","pm","path",pkg).strip().startswith("package:"):
            raise SystemExit("Missing isolated benchmark APK: "+pkg)
    args.out.mkdir(parents=True)
    (args.out/"device.txt").write_text(adb("shell","getprop","ro.product.model")+adb("shell","getprop","ro.build.version.release")+adb("shell","wm","size")+adb("shell","wm","density"),encoding="utf-8")
    size=portrait_size(adb("shell","wm","size")) if args.scroll else None
    def capture_memory(client,package,pid,label):
        # Only exact app process names or explicitly owned isolated renderer
        # records may contribute to totals; never guess from generic WebView PIDs.
        ps=adb("shell","ps","-A","-o","PID,NAME")
        scoped=adb("shell","dumpsys","activity","processes",package) if client=="capacitor" else ""
        owned,attributed=owned_processes(ps,scoped,package,pid,client=="capacitor")
        records=[]
        for process_id,name in sorted(owned.items()):
            mem=adb("shell","dumpsys","meminfo",str(process_id))
            value=parse_pss(mem,process_id,name)
            records.append({"pid":process_id,"name":name,"pss_kb":value})
            # Save only verified, directly attributable process data.
            if value is not None:
                (args.out/(label+f"-pid{process_id}-meminfo.txt")).write_text(mem,encoding="utf-8")
        complete=bool(records) and attributed and all(x["pss_kb"] is not None for x in records)
        return {"processes":records,"renderer_attributed":attributed if client=="capacitor" else None,
                "total_attributed_pss_kb":sum(x["pss_kb"] for x in records) if complete else None,
                "main_process_pss_kb":next((x["pss_kb"] for x in records if x["pid"]==int(pid)),None)}
    def scroll_run(client,package,pid,since,label):
        width,height=size
        def edge():
            lines=adb("logcat","-d","-v","epoch","--pid",pid,"BlissN0Bench:I","BlissN0:I","*:S")
            return current_edge(lines,pid,since)
        def guard():
            state=device_focus(adb,package)
            if state!="focused":
                raise RuntimeError(f"benchmark not focused ({state}); refusing to swipe")
            if adb("shell","pidof",package).strip()!=pid:
                raise RuntimeError("benchmark process changed")
        def traverse(target,after,sampler=None):
            if after is None or after[1]==target:
                raise RuntimeError("starting scroll edge is unverified")
            y1,y2=(int(height*.30),int(height*.73)) if target=="top" else (int(height*.73),int(height*.30))
            start=time.monotonic()
            for count in range(1,args.max_swipes+1):
                guard()
                adb("shell","input","swipe",str(width//2),str(y1),str(width//2),str(y2),"300")
                time.sleep(.35)
                current=edge()
                if current and current[2]!=after[2]:
                    raise RuntimeError("benchmark pack/theme/accent changed during traversal")
                if sampler and (count%8==0 or (current and current[0]>after[0] and current[1]==target)):
                    sampler(f"{target}-{count}")
                if current and current[0]>after[0] and current[1]==target:
                    return current,{"target":target,"swipes":count,"seconds":round(time.monotonic()-start,3)}
            raise RuntimeError("did not reach "+target+" within swipe limit")
        guard()
        initial=edge()
        if not initial or initial[1]!="bottom":
            raise RuntimeError("initial bottom marker missing")
        if initial[2][0]!="twemoji" or initial[2][2]!="emerald":
            raise RuntimeError("set both benchmark clients to Twemoji and Emerald before running")
        adb("shell","dumpsys","gfxinfo",package,"reset")
        before=adb("shell","dumpsys","gfxinfo",package)
        top,up=traverse("top",initial)
        bottom,down=traverse("bottom",top)
        time.sleep(1)
        guard()
        after=adb("shell","dumpsys","gfxinfo",package)
        (args.out/(label+"-gfx-before.txt")).write_text(before,encoding="utf-8")
        (args.out/(label+"-gfx-after.txt")).write_text(after,encoding="utf-8")
        frames=gfx_delta(parse_gfxinfo(before,pid,package),parse_gfxinfo(after,pid,package))
        # Separate pass: dumpsys itself may add stalls, so never sample memory
        # during the frame-counting traversal.
        snapshots=[]
        def sample(phase):
            snapshots.append({"phase":phase,**capture_memory(client,package,pid,label+"-scroll-"+phase)})
        sample("start")
        top2,mem_up=traverse("top",bottom,sample)
        _,mem_down=traverse("bottom",top2,sample)
        values=[s["total_attributed_pss_kb"] for s in snapshots]
        peak=max(values) if values and all(v is not None for v in values) else None
        return {"configuration":dict(zip(("pack","theme","accent"),initial[2])),"frame_metrics":frames,"frame_legs":[up,down],"memory_legs":[mem_up,mem_down],
                "memory_snapshots":snapshots,"sampled_peak_attributed_pss_kb":peak,
                "passed":frames is not None and peak is not None}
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
        timing=parse_launch(launch)
        valid_cold=timing.get("LaunchState")=="COLD" and isinstance(timing.get("TotalTime"),int)
        passed=(valid_cold and verdict["ttfd_ms"] is not None and verdict["ready"] and not verdict["failed"]) if fault=="none" else (verdict["failed"] and not verdict["ready"] and verdict["ttfd_ms"] is None)
        row={"client":client,"fault":fault,"run":number,"launch":timing,**verdict,"startup_passed":passed,"passed":passed}
        if fault=="none" and passed:
            try:
                time.sleep(5)
                state=device_focus(adb,package)
                row["foreground_after_idle"]=state
                if state!="focused":
                    raise RuntimeError(f"benchmark lost foreground ({state})")
                row["idle_memory"]=capture_memory(client,package,pid[0],label+"-idle")
                if args.scroll:
                    row["scroll"]=scroll_run(client,package,pid[0],since,label)
            except (RuntimeError,subprocess.SubprocessError,ValueError) as err:
                row["measurement_error"]=str(err)
                row["passed"]=False
        if fault=="none" and passed:
            row["passed"]=row["passed"] and row.get("idle_memory",{}).get("total_attributed_pss_kb") is not None
            if args.scroll:
                row["passed"]=row["passed"] and row.get("scroll",{}).get("passed",False)
        rows.append(row)
        print(label, "PASS" if row["passed"] else "INVALID/FAIL", row, flush=True)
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
        valid=[r for r in rows if r["client"]==client and r["fault"]=="none" and r["startup_passed"]]
        if len(valid)==args.runs:
            summary[client]={"ttid_median_ms":median(r["launch"]["TotalTime"] for r in valid),"ttfd_median_ms":median(r["ttfd_ms"] for r in valid),"ttfd_max_ms":max(r["ttfd_ms"] for r in valid)}
            idle=[r.get("idle_memory",{}).get("total_attributed_pss_kb") for r in valid]
            if all(v is not None for v in idle):
                summary[client]["idle_attributed_pss_median_kb"]=median(idle)
            if args.scroll:
                scrolls=[r.get("scroll",{}) for r in valid]
                frames=[v.get("frame_metrics") for v in scrolls]
                peaks=[v.get("sampled_peak_attributed_pss_kb") for v in scrolls]
                if all(v is not None for v in frames):
                    summary[client]["jank_percent_median"]=median(v["jank_percent"] for v in frames)
                if all(v is not None for v in peaks):
                    summary[client]["sampled_peak_attributed_pss_median_kb"]=median(peaks)
    configs=[r.get("scroll",{}).get("configuration") for r in rows if r["fault"]=="none"]
    same_configuration=bool(configs) and all(c is not None and c==configs[0] for c in configs)
    summary["scroll_comparison_eligible"]=bool(args.scroll and same_configuration and all(r["passed"] for r in rows if r["fault"]=="none"))
    (args.out/"summary.json").write_text(json.dumps(summary,indent=2),encoding="utf-8")
    return 0 if all(r["passed"] for r in rows) and (not args.scroll or same_configuration) else 1

if __name__=="__main__":
    raise SystemExit(main())
