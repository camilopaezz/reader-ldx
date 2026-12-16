#!/usr/bin/env python3
"""Render-cost comparison for glass (docs/performance, step 3).

Installs one preview APK, compiles it fully, opens Settings, and records N scripted scrolls from the top with
`dumpsys gfxinfo framestats`. With --blur-off it first switches Settings > Glass blur off (build C).

    tools/perf/glass_frames.py --serial emulator-5554 --apk app-preview.apk --label B --runs 6 [--blur-off]

Prints one JSON line per capture and a summary line with the medians.
"""
import argparse, json, re, statistics, subprocess, time, xml.etree.ElementTree as ET

PKG = "co.camilo.readerldx.preview"
ACTIVITY = "co.camilo.readerldx.MainActivity"


def adb(args, serial, check=True):
    return subprocess.run(["adb", "-s", serial, *args], capture_output=True, text=True, check=check).stdout


def shell(cmd, serial):
    return adb(["shell", cmd], serial)


def find(serial, desc=None, text=None):
    """Center of the first node whose content-desc or text matches, from a uiautomator dump."""
    for _ in range(5):
        shell("uiautomator dump /sdcard/ui.xml >/dev/null", serial)
        xml = shell("cat /sdcard/ui.xml", serial)
        try:
            root = ET.fromstring(xml)
        except ET.ParseError:
            time.sleep(1); continue
        for node in root.iter("node"):
            if (desc and node.get("content-desc") == desc) or (text and node.get("text") == text):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1)
    raise SystemExit(f"not found: {desc or text}")


def glass_blur_row(serial):
    """The Glass blur row's center and whether it is on: the checkable node holding that label, or None."""
    shell("uiautomator dump /sdcard/ui.xml >/dev/null", serial)
    root = ET.fromstring(shell("cat /sdcard/ui.xml", serial))
    for node in root.iter("node"):
        if node.get("checkable") == "true" and any(n.get("text") == "Glass blur" for n in node.iter("node")):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            return ((x1 + x2) // 2, (y1 + y2) // 2), node.get("checked") == "true"
    return None


def size(serial):
    w, h = map(int, re.search(r"(\d+)x(\d+)", shell("wm size", serial)).groups())
    return w, h


def to_top(serial, w, h):
    for _ in range(3):
        shell(f"input swipe {w // 2} {h * 3 // 10} {w // 2} {h * 9 // 10} 120", serial)
    time.sleep(1)


def capture(serial, w, h):
    shell(f"dumpsys gfxinfo {PKG} reset", serial)
    shell(f"input swipe {w // 2} {h * 8 // 10} {w // 2} {h * 3 // 10} 650", serial)
    time.sleep(1)
    out = shell(f"dumpsys gfxinfo {PKG} framestats", serial)
    slow_issue = int(re.search(r"Slow issue draw commands: (\d+)", out).group(1))
    slow_ui = int(re.search(r"Slow UI thread: (\d+)", out).group(1))
    block = out.split("---PROFILEDATA---")[1].strip().splitlines()
    header = block[0].rstrip(",").split(",")
    col = {name: i for i, name in enumerate(header)}
    frames, render, ui = [], [], []
    missed = 0
    for line in block[1:]:
        cells = line.rstrip(",").split(",")
        if len(cells) < len(header) or cells[col["Flags"]] != "0":
            continue
        v = lambda name: int(cells[col[name]])
        total = (v("FrameCompleted") - v("IntendedVsync")) / 1e6
        frames.append(total)
        render.append((v("FrameCompleted") - v("IssueDrawCommandsStart")) / 1e6)
        ui.append((v("SyncQueued") - v("IntendedVsync")) / 1e6)
        deadline = v("FrameDeadline") if "FrameDeadline" in col else v("IntendedVsync") + 16_666_667
        if v("FrameCompleted") > deadline:
            missed += 1
    frames.sort()
    p95 = frames[min(len(frames) - 1, int(len(frames) * .95))] if frames else 0
    return {
        "frames": len(frames), "missed": missed, "p95_ms": round(p95, 2),
        "render_median_ms": round(statistics.median(render), 2) if render else 0,
        "ui_median_ms": round(statistics.median(ui), 2) if ui else 0,
        "slow_issue_draw": slow_issue, "slow_ui": slow_ui,
    }


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial", required=True)
    p.add_argument("--apk")
    p.add_argument("--label", required=True)
    p.add_argument("--runs", type=int, default=6)
    p.add_argument("--blur-off", action="store_true")
    a = p.parse_args()
    s = a.serial
    if a.apk:
        adb(["install", "-r", a.apk], s)
        shell(f"cmd package compile -m speed -f {PKG}", s)
    shell(f"am force-stop {PKG}", s)
    shell(f"am start -W -n {PKG}/{ACTIVITY}", s)
    time.sleep(2)
    w, h = size(s)
    x, y = find(s, desc="Settings")
    shell(f"input tap {x} {y}", s)
    time.sleep(2)
    # Glass blur is on by default; build C turns it off for this run, the others make sure it is on.
    toggle = glass_blur_row(s)
    if toggle is None and a.blur_off:
        raise SystemExit("this build has no Glass blur setting")
    if toggle is not None:
        (gx, gy), checked = toggle
        if checked == a.blur_off:
            shell(f"input tap {gx} {gy}", s)
            time.sleep(1)
    to_top(s, w, h)
    capture(s, w, h)  # warm-up, excluded
    results = []
    for i in range(a.runs):
        to_top(s, w, h)
        r = capture(s, w, h)
        r.update(label=a.label, run=i + 1)
        results.append(r)
        print(json.dumps(r), flush=True)
    med = lambda k: round(statistics.median(r[k] for r in results), 2)
    span = lambda k: [min(r[k] for r in results), max(r[k] for r in results)]
    print(json.dumps({"label": a.label, "summary": True, "render_median_ms": med("render_median_ms"), "render_spread": span("render_median_ms"),
                      "p95_ms": med("p95_ms"), "ui_median_ms": med("ui_median_ms"), "missed": sum(r["missed"] for r in results),
                      "frames": sum(r["frames"] for r in results), "slow_issue_draw": sum(r["slow_issue_draw"] for r in results)}), flush=True)


if __name__ == "__main__":
    main()
