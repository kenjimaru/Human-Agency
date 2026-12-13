import re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path

serial = "emulator-5580"
target = "app.personalsupervisor"
out = Path("docs/screenshots")
out.mkdir(exist_ok=True)

def adb(*args, binary=False):
    return subprocess.check_output(["adb","-s",serial,*args], text=not binary,
                                   encoding=None if binary else "utf-8", timeout=60)

def shell(*args): return adb("shell", *args).strip()
def tree():
    for _ in range(5):
        dump = shell("uiautomator", "dump", "/data/local/tmp/supervisor-007b.xml")
        if "dumped" in dump:
            return ET.fromstring(shell("cat","/data/local/tmp/supervisor-007b.xml"))
        time.sleep(1)
    raise RuntimeError("UI hierarchy unavailable")

def names(root): return [x.get("text") for x in root.iter("node") if x.get("text")]
def bounds(node): return list(map(int,re.findall(r"\d+",node.get("bounds"))))
def press(node):
    x,y,r,b=bounds(node)
    shell("input","tap",str((x+r)//2),str((y+b)//2))

def tap(label, prefix=False):
    for _ in range(5):
        root=tree()
        nodes=[n for n in root.iter("node") if (n.get("text","").startswith(label) if prefix else label in
                (n.get("text"),n.get("content-desc")))]
        if nodes:
            press(nodes[0])
            return
        _,_,w,h=bounds(root.find("node"))
        shell("input","swipe",str(w//2),str(h*4//5),str(w//2),str(h//3),"350")
    raise AssertionError((label,names(tree())))

def capture(name, wanted, forbidden=()):
    root=tree()
    text=" ".join(names(root)+[n.get("content-desc","") for n in root.iter("node")])
    assert all(x in text for x in wanted), (name,text)
    assert all(x not in text for x in forbidden), (name,text)
    data=adb("exec-out","screencap","-p",binary=True)
    assert data.startswith(b"\x89PNG")
    (out/f"007b-{name}.png").write_bytes(data)
    print("Verified",name,flush=True)

def launch():
    assert "Status: ok" in shell("am","start","-W","-n",target+"/.platform.MainActivity")
    if "Wait" in names(tree()): tap("Wait")

def toggle(label):
    root=tree()
    anchor=next(n for n in root.iter("node") if n.get("text")==label)
    _,top,_,bottom=bounds(anchor)
    y=(top+bottom)//2
    matching=[n for n in root.iter("node") if n.get("checkable")=="true" and n.get("clickable")=="true"
              and bounds(n)[1] <= y <= bounds(n)[3]]
    assert len(matching)==1
    press(matching[0])

if __name__=="__main__":
    assert shell("getprop","ro.kernel.qemu")=="1"
    shell("wm","size","1080x2400")
    shell("wm","density","360")
    shell("cmd","uimode","night","no")
    launch()
    tap("Open accountability")
    tap("Inspect commitments")
    tap("Synthetic reading assignment",prefix=True)
    capture("proposed-assignment",["Synthetic reading assignment","Proposed","Accept"])
    tap("Accept")
    capture("accepted-commitment",["Synthetic reading assignment","Accepted","Start commitment"])
    tap("Inspect commitments")
    tap("Synthetic mathematics exercise",prefix=True)
    tap("Awaiting Response",prefix=True)
    capture("due-checkpoint",["Checkpoint details","Awaiting Response","Respond now"])
    tap("Respond now")
    capture("progress-report",["Report progress","Submit report","Add optional details"])
    tap("Progressing")
    tap("Interrupted")
    shell("wm","size","2000x1080")
    capture("progress-report-landscape",["Report progress","Submit report","Interrupted"])
    shell("wm","size","1080x2400")
    tap("Cancel")
    tap("Awaiting Response",prefix=True)
    tap("Report an obstacle")
    capture("obstacle-report",["Report an obstacle","Blocked","Obstacle (optional)"])
    tap("Submit report")
    tap("Revise commitment")
    capture("commitment-revision",["Revise commitment","Save revision","Success criteria"])
    tap("Cancel")
    shell("am","force-stop",target)
    shell("wm","size","2560x1600")
    shell("wm","density","250")
    shell("cmd","uimode","night","yes")
    launch()
    capture("expanded-accountability",["Accountability","Open accountability"])
    tap("Settings")
    toggle("Enable dedicated dashboard mode")
    toggle("Simplify task titles and sensitive details")
    tap("Command Center")
    tap("Enter dedicated dashboard")
    capture("simplified-privacy",["Dedicated dashboard","Accountability details hidden in simplified mode"],
            ["Synthetic mathematics exercise","Synthetic reading assignment","Solve the next three problems",
             "Awaiting Response","Reported obstacle"])
