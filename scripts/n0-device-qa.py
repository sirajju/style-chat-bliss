#!/usr/bin/env python3
"""Isolated N0 device visual/IME QA and battery snapshots. No production data or package operations."""
import argparse
import json
import subprocess
import time
from pathlib import Path
from n0_device_metrics import device_focus, portrait_size, current_edge
from n0_qa_metrics import app_nodes,by_label,bounds,ime_top,telemetry,retained,battery_snapshot

CLIENTS={"capacitor":("app.bliss.messenger.benchmark","app.bliss.messenger.MainActivity"),
         "compose":("app.bliss.messenger.prototype","app.bliss.prototype.MainActivity")}
ACCENTS=("emerald","blue","violet","rose","amber","slate")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--serial",required=True)
    p.add_argument("--out",type=Path,required=True)
    p.add_argument("--battery-stage",choices=("before","after"),help="Snapshot only; do not start or modify apps")
    p.add_argument("--client",choices=CLIENTS,help="Required for battery snapshot")
    args=p.parse_args()
    if args.out.exists(): p.error("choose a new output path")
    def adb(*argv,binary=False):
        result=subprocess.run(["adb","-s",args.serial,*argv],check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
        return result.stdout if binary else result.stdout.decode("utf-8",errors="replace")
    def guard(pkg):
        state=device_focus(adb,pkg)
        if state!="focused":
            raise RuntimeError(f"isolated benchmark not focused ({state}); refusing input or screenshot")
    args.out.mkdir(parents=True)
    if args.battery_stage:
        if not args.client: p.error("--client required for battery")
        pkg,_=CLIENTS[args.client]
        guard(pkg)
        snapshot=battery_snapshot(adb("shell","dumpsys","battery"))
        snapshot.update(client=args.client,stage=args.battery_stage,device_uptime_seconds=float(adb("shell","cat","/proc/uptime").split()[0]))
        (args.out/"battery.json").write_text(json.dumps(snapshot,indent=2),encoding="utf-8")
        print(snapshot)
        return 0 if snapshot["unplugged"] and snapshot["charge_counter_uah"] is not None else 1
    width,height=portrait_size(adb("shell","wm","size"))
    for pkg,_ in CLIENTS.values():
        if not adb("shell","pm","path",pkg).strip().startswith("package:"):
            raise SystemExit("Missing isolated benchmark APK: "+pkg)
    report={"display":{"width":width,"height":height},"visual_review":"pending","clients":{}}
    def save():
        (args.out/"qa.json").write_text(json.dumps(report,indent=2),encoding="utf-8")
    def ui(pkg):
        guard(pkg)
        # /dev/tty avoids writing UI dumps into shared device storage.
        raw=adb("exec-out","uiautomator","dump","/dev/tty")
        return app_nodes(raw,pkg)
    def get(pkg,prefix):
        return by_label(ui(pkg),prefix)
    def tap(pkg,node):
        x1,y1,x2,y2=bounds(node)
        if not (0<=x1<x2<=width and 0<=y1<y2<=height): raise ValueError("node outside portrait display")
        guard(pkg)
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    def select(pkg,prefix,desired,limit):
        for _ in range(limit+1):
            node=get(pkg,prefix)
            if node["content-desc"]==prefix+" "+desired: return
            tap(pkg,node)
            time.sleep(.3)
        raise RuntimeError("could not select "+prefix+" "+desired)
    def shot(pkg,name):
        guard(pkg)
        png=adb("exec-out","screencap","-p",binary=True)
        guard(pkg)
        if not png.startswith(b"\x89PNG\r\n\x1a\n"): raise ValueError("invalid screenshot")
        (args.out/(name+".png")).write_bytes(png)
    for client,(pkg,activity) in CLIENTS.items():
        result={"screenshots":[],"keyboard":{}}
        report["clients"][client]=result
        save()
        try:
            adb("shell","am","force-stop",pkg)
            since=int(adb("shell","date","+%s").strip())
            launch=adb("shell","am","start","-W","-n",pkg+"/"+activity,"--es","n0_fault","none")
            result["launch"]=launch.strip()
            pid=adb("shell","pidof",pkg).strip()
            if not pid.isdigit(): raise RuntimeError("missing single benchmark PID")
            def logs():
                return adb("logcat","-d","-v","epoch","--pid",pid,"BlissN0:I","BlissN0Bench:I","*:S")
            deadline=time.monotonic()+30
            while True:
                current=current_edge(logs(),pid,since)
                if current and current[1]=="bottom": break
                if time.monotonic()>=deadline:
                    result["last_edge"]=current
                    result["foreground"]=device_focus(adb,pkg)
                    raise RuntimeError("benchmark readiness/bottom marker missing")
                time.sleep(1)
            result["initial_edge"]=current
            guard(pkg)
            select(pkg,"N0 pack","twemoji",3)
            for theme in ("light","dark"):
                select(pkg,"N0 theme",theme,2)
                for accent in ACCENTS:
                    select(pkg,"N0 accent",accent,6)
                    time.sleep(.8)
                    name=f"{client}-{theme}-{accent}"
                    shot(pkg,name)
                    result["screenshots"].append(name+".png")
                    save()
            # Synthetic composer check (not a live conversation).
            select(pkg,"N0 accent","emerald",6)
            select(pkg,"N0 theme","light",2)
            tap(pkg,get(pkg,"N0 composer"))
            time.sleep(1)
            guard(pkg)
            if get(pkg,"N0 composer").get("focused")!="true":
                raise RuntimeError("composer did not gain focus; refusing text input")
            token="N0QASynthetic"
            guard(pkg)
            adb("shell","input","text",token)
            time.sleep(.6)
            field=get(pkg,"N0 composer")
            send=get(pkg,"N0 send")
            top=ime_top(adb("shell","dumpsys","window","windows"))
            before=telemetry(logs(),pid,since)
            msg_in_field=token in field.get("text","")
            shot(pkg,client+"-ime-before-send")
            tap(pkg,send)
            time.sleep(1.2)
            nodes=ui(pkg)
            composer=by_label(nodes,"N0 composer")
            after=telemetry(logs(),pid,since)
            after_top=ime_top(adb("shell","dumpsys","window","windows"))
            sent=any(token in node.get("text","") for node in nodes if node is not composer and node.get("content-desc")!="N0 composer")
            passed=bool(msg_in_field and sent and retained(before,after) and composer.get("focused")=="true" and top is not None and after_top is not None and bounds(field)[3]<=top and bounds(send)[3]<=top and bounds(composer)[3]<=after_top)
            result["keyboard"]={"passed":passed,"synthetic_message_visible":sent,"input_cleared":token not in composer.get("text",""),"focus_retained_and_no_ime_hide":retained(before,after),"initial_ime_top":top,"after_ime_top":after_top,"before_field_bounds":bounds(field),"before_send_bounds":bounds(send),"after_field_bounds":bounds(composer),"telemetry":after}
            result["keyboard"]["passed"]=passed and result["keyboard"]["input_cleared"]
            shot(pkg,client+"-ime-after-send")
        except (ValueError,RuntimeError,subprocess.SubprocessError) as err:
            result["error"]=str(err)
        finally:
            save()
            adb("shell","am","force-stop",pkg)
    print("QA results:",args.out/"qa.json")
    return 0 if all(len(r["screenshots"])==12 and r["keyboard"].get("passed") for r in report["clients"].values()) else 1

if __name__=="__main__":
    raise SystemExit(main())
