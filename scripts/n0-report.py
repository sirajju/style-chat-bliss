#!/usr/bin/env python3
"""Summarize N0 evidence. Missing/invalid observations never become a migration approval."""
import argparse
import json
import math
from statistics import median
from pathlib import Path

CLIENTS=("capacitor","compose")
FAULTS={"missing-row","missing-glyph","corrupt-media","corrupt-sheet","stall-decode"}

def number(v):
    return isinstance(v,(int,float)) and not isinstance(v,bool) and math.isfinite(v) and v>=0

def compare(runs,qa=None):
    controls={c:[r for r in runs if r.get("client")==c and r.get("fault")=="none"] for c in CLIENTS}
    def stats(extract):
        result={}
        for c,rows in controls.items():
            values=[extract(r) for r in rows]
            if len(values)<3 or len({r.get("run") for r in rows})!=len(rows) or not all(number(v) for v in values):
                return None
            result[c]={"median":median(values),"max":max(values),"runs":len(values)}
        return result if result["capacitor"]["runs"]==result["compose"]["runs"] else None
    def cold(r,key):
        return (r.get("launch",{}).get("TotalTime") if key=="ttid" else r.get("ttfd_ms")) if r.get("startup_passed") is True and r.get("launch",{}).get("LaunchState")=="COLD" else None
    def improvement(value,target):
        if not value or value["capacitor"]["median"]<=0: return {"status":"incomplete","values":value}
        pct=(1-value["compose"]["median"]/value["capacitor"]["median"])*100
        return {"status":"pass" if pct>=target else "below-target","values":value,"improvement_percent":round(pct,2),"target_percent":target}
    configurations=[r.get("scroll",{}).get("configuration") for rows in controls.values() for r in rows]
    same=bool(configurations) and all(c and c==configurations[0] for c in configurations)
    ttid=improvement(stats(lambda r:cold(r,"ttid")),25)
    ttfd=improvement(stats(lambda r:cold(r,"ttfd")),25)
    if not same:
        for result in (ttid,ttfd):
            if result["status"]!="incomplete": result["status"]="measured-config-unverified"
    # Only controlled equal-config scroll runs may feed comparative memory/jank.
    idle=improvement(stats(lambda r:r.get("idle_memory",{}).get("total_attributed_pss_kb") if r.get("startup_passed") is True else None) if same else None,20)
    peak=improvement(stats(lambda r:r.get("scroll",{}).get("sampled_peak_attributed_pss_kb") if r.get("startup_passed") is True else None) if same else None,20)
    jank=stats(lambda r:(r.get("scroll",{}).get("frame_metrics") or {}).get("jank_percent") if r.get("startup_passed") is True else None) if same else None
    jank_result={"status":"incomplete","values":jank}
    if jank:
        jank_result["status"]="pass" if jank["compose"]["median"]<5 else "above-target"
        jank_result["target_percent"]=5
    fault_rows=[r for r in runs if r.get("client")=="compose" and r.get("fault") in FAULTS]
    faults_pass={r["fault"] for r in fault_rows if r.get("passed") is True}==FAULTS and all(r.get("passed") is True for r in fault_rows)
    clients=(qa or {}).get("clients",{})
    keyboard=all(clients.get(c,{}).get("keyboard",{}).get("passed") is True for c in CLIENTS)
    visuals=all(len(set(clients.get(c,{}).get("screenshots",[])))==12 for c in CLIENTS)
    evidence={"ttid":ttid,"ttfd":ttfd,"idle_pss":idle,"sampled_peak_pss":peak,"jank":jank_result,
              "equal_scroll_configuration":same,"native_faults":"pass" if faults_pass else "incomplete-or-failed",
              "keyboard":"pass" if keyboard else "incomplete-or-failed",
              "visuals":"captured-needs-human-review" if visuals else "incomplete",
              "battery":"requires-unplugged-controlled-paired-measurements-and-review",
              "historical_recovery":"real-Android-recovery-and-migration-acceptance-pending",
              "navigation_and_visual_review":"manual review required",
              "decision":"NOT APPROVED — human gate review and remaining physical/security evidence required"}
    return evidence

def battery_pair(before,after):
    if before.get("stage")!="before" or after.get("stage")!="after" or before.get("client")!=after.get("client"): return None
    if before.get("unplugged") is not True or after.get("unplugged") is not True: return None
    keys=["device_uptime_seconds","charge_counter_uah"]
    if not all(number(d.get(k)) for d in (before,after) for k in keys):return None
    seconds=after["device_uptime_seconds"]-before["device_uptime_seconds"]
    charge=before["charge_counter_uah"]-after["charge_counter_uah"]
    if seconds<600 or charge<=0:return None
    return {"duration_seconds":seconds,"charge_used_uah":charge,"uah_per_minute":round(charge*60/seconds,2),"status":"diagnostic-only; verify uninterrupted unplugged controlled workload and counter resolution"}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("runs",type=Path,help="runs.json from n0-device-benchmark.py")
    p.add_argument("--qa",type=Path)
    p.add_argument("--battery",nargs=4,type=Path,metavar=("CAP_BEFORE","CAP_AFTER","COMPOSE_BEFORE","COMPOSE_AFTER"))
    a=p.parse_args()
    def read(path):return json.loads(path.read_text(encoding="utf-8"))
    result=compare(read(a.runs),read(a.qa) if a.qa else None)
    if a.battery:
        b=[read(path) for path in a.battery]
        cap,compose=battery_pair(*b[:2]),battery_pair(*b[2:])
        result["battery"]={"capacitor":cap,"compose":compose,"equal_duration_within_5_percent":bool(cap and compose and abs(cap["duration_seconds"]-compose["duration_seconds"])/cap["duration_seconds"]<=.05),"status":"review diagnostic snapshots; no automatic battery acceptance"}
    print(json.dumps(result,indent=2))

if __name__=="__main__":
    main()
