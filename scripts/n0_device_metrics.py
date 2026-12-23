"""Fail-closed parsers for isolated N0 ADB measurements (no device access)."""
import re

def parse_gfxinfo(text, pid, package):
    headers = list(re.finditer(r"^\s*\*\* Graphics info for pid (\d+) \[([^\]]+)\] \*\*", text, re.M))
    matches = [i for i,h in enumerate(headers) if h[1] == str(pid) and h[2] == package]
    if len(matches) != 1:
        return None
    i=matches[0]
    block=text[headers[i].end():headers[i+1].start() if i+1<len(headers) else len(text)]
    frames=re.search(r"^\s*Total frames rendered:\s*(\d+)\s*$",block,re.M)
    jank=re.search(r"^\s*Janky frames:\s*(\d+)(?:\s*\([^\n]*\))?\s*$",block,re.M)
    if not frames or not jank:
        return None
    total,bad=int(frames[1]),int(jank[1])
    return {"frames":total,"janky":bad} if 0<=bad<=total else None

def gfx_delta(before,after):
    if not before or not after:
        return None
    frames=after["frames"]-before["frames"]
    janky=after["janky"]-before["janky"]
    if not 0<=janky<=frames or frames<=0:
        return None
    return {"frames":frames,"janky":janky,"jank_percent":round(100*janky/frames,3)}

def parse_pss(text,pid,name):
    header=re.search(r"^\s*\*\* MEMINFO in pid (\d+) \[([^\]]+)\] \*\*",text,re.M)
    if not header or header[1]!=str(pid) or header[2]!=name:
        return None
    total=re.search(r"^\s*TOTAL PSS:\s*(\d+)\b",text,re.M)
    if not total:
        total=re.search(r"^\s*TOTAL\s+(\d+)\s+\d+",text,re.M)
    return int(total[1]) if total else None

def owned_processes(ps_text,scoped_activity,package,main_pid,webview):
    """Never count a generic WebView sandbox just because it exists.
    Process record must explicitly include the exact benchmark package,
    and correspond to the currently running PID/name from ps.
    """
    ps={}
    for line in ps_text.splitlines():
        parts=line.strip().split(maxsplit=1)
        if len(parts)==2 and parts[0].isdigit():
            ps[int(parts[0])]=parts[1]
    main_pid=int(main_pid)
    if ps.get(main_pid)!=package:
        return {},False
    owned={pid:name for pid,name in ps.items() if name==package or name.startswith(package+":")}
    renderer_ids=set()
    if webview:
        owner=re.compile(r"(?<![A-Za-z0-9_.])"+re.escape(package)+r"(?![A-Za-z0-9_.])")
        for line in scoped_activity.splitlines():
            if not re.search(r"\bIsolated\s+#\d+:",line) or not owner.search(line):
                continue
            record=re.search(r"ProcessRecord\{\S+\s+(\d+):([^\s/}]+)",line)
            if not record:
                continue
            pid,name=int(record[1]),record[2]
            if ("sandboxed_process" in name.lower() or "SandboxedProcessService" in line) and ps.get(pid)==name:
                owned[pid]=name
                renderer_ids.add(pid)
    return owned, (not webview or bool(renderer_ids))

def current_edge(logs,pid,since=0):
    edge=None
    for line in logs.splitlines():
        m=re.match(r"\s*(\d+(?:\.\d+)?)\s+(\d+)\s+.*?\bBLISS_N0_SCROLL_EDGE=(top|bottom)\s+pack=(twemoji|noto|system)\s+theme=(light|dark)\s+accent=(emerald|blue|violet|rose|amber|slate)",line)
        if m and int(m[2])==int(pid) and float(m[1])>=since:
            timestamp=float(m[1])
            if edge is None or timestamp>=edge[0]:
                edge=timestamp,m[3],(m[4],m[5],m[6])
    return edge

def focus_state(window,package):
    """Return focused, other, or unavailable; never infer focus from resumed activity."""
    records=[line.split("mCurrentFocus=",1)[1].strip()
             for line in window.splitlines() if "mCurrentFocus=" in line]
    if not records:
        return "unavailable"
    # Multiple conflicting display records, null focus, and unknown formats
    # are not safe permission to inject input or capture screenshots.
    target=re.compile(r"\bu\d+\s+"+re.escape(package)+r"/")
    if all(target.search(record) for record in records):
        return "focused"
    return "other"

def focused(window,package):
    return focus_state(window,package)=="focused"

def device_focus(adb,package):
    # Some OEM/Android versions omit mCurrentFocus from the windows subdump.
    # Consult the full WindowManager dump only if the first has no focus field.
    state=focus_state(adb("shell","dumpsys","window","windows"),package)
    if state=="unavailable":
        state=focus_state(adb("shell","dumpsys","window"),package)
    return state

def portrait_size(text):
    sizes=re.findall(r"(?:Physical|Override) size:\s*(\d+)x(\d+)",text)
    if not sizes:
        raise ValueError("unknown wm size")
    width,height=map(int,sizes[-1])
    if width>=height or width<240 or height<480:
        raise ValueError("portrait benchmark display required")
    return width,height
