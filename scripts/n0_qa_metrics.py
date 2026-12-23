"""Parsing only: isolated N0 QA accessibility snapshots, IME telemetry and battery."""
import re
import xml.etree.ElementTree as ET

def app_nodes(raw,package):
    start=raw.find("<hierarchy")
    end=raw.rfind("</hierarchy>")
    if start<0 or end<start: raise ValueError("UI hierarchy unavailable")
    root=ET.fromstring(raw[start:end+len("</hierarchy>")])
    return [dict(n.attrib) for n in root.iter("node") if n.get("package")==package]

def by_label(nodes,prefix):
    matches=[n for n in nodes if n.get("content-desc","")==prefix or n.get("content-desc","").startswith(prefix+" ")]
    if len(matches)!=1: raise ValueError(f"expected one {prefix} accessibility node, got {len(matches)}")
    return matches[0]

def bounds(node):
    m=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",node.get("bounds",""))
    if not m: raise ValueError("invalid accessibility bounds")
    x1,y1,x2,y2=map(int,m.groups())
    if not (x2>x1 and y2>y1): raise ValueError("empty accessibility bounds")
    return x1,y1,x2,y2

def ime_top(windows):
    # Only accept explicitly visible IME source with a nonempty rectangle.
    tops=set()
    for line in windows.splitlines():
        if not re.search(r"\b(?:mType|type)[=:]\s*ime\b",line,re.I): continue
        if not re.search(r"\b(?:mVisible|visible)[=:]\s*true\b",line,re.I): continue
        frame=re.search(r"(?:mFrame|frame)[=:]\s*\[(\d+)\s*,\s*(\d+)\]\[(\d+)\s*,\s*(\d+)\]",line,re.I)
        if frame:
            x1,y1,x2,y2=map(int,frame.groups())
            if x2>x1 and y2>y1 and y1>0: tops.add(y1)
    return next(iter(tops)) if len(tops)==1 else None

def telemetry(logs,pid,since):
    events=[]
    for line in logs.splitlines():
        m=re.match(r"\s*(\d+(?:\.\d+)?)\s+(\d+)\s+.*?BLISS_N0_(IME|FOCUS)=(shown|hidden|gained|lost)\b",line)
        if m and int(m[2])==int(pid) and float(m[1])>=since:
            events.append((float(m[1]),m[3],m[4]))
    return events

def retained(before,after):
    # A truncated log is incomplete, never a pass.
    if not before or after[:len(before)]!=before: return False
    latest={kind:value for _,kind,value in before}
    if latest.get("IME")!="shown" or latest.get("FOCUS")!="gained": return False
    return not any((kind,value) in {("IME","hidden"),("FOCUS","lost")} for _,kind,value in after[len(before):])

def battery_snapshot(text):
    fields={}
    for line in text.splitlines():
        m=re.match(r"\s*(AC powered|USB powered|Wireless powered|Dock powered|Charge counter|level|temperature):\s*(.+?)\s*$",line,re.I)
        if m: fields[m[1].lower()]=m[2].lower()
    power=[fields.get(k) for k in ("ac powered","usb powered","wireless powered")]
    unplugged=all(x=="false" for x in power) and fields.get("dock powered","false")=="false"
    def number(key):
        value=fields.get(key,"")
        return int(value) if re.fullmatch(r"-?\d+",value) else None
    charge=number("charge counter")
    return {"unplugged":unplugged,"charge_counter_uah":charge if charge is not None and charge>0 else None,
            "level_percent":number("level"),"temperature_tenths_c":number("temperature")}
