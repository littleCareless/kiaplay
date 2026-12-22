#!/usr/bin/env python3
"""Capture a read-only parked snapshot from the t3113c head unit via adb."""
import argparse
from collections import Counter
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import subprocess
import sys

TARGET = "dl3n_t3113c"
# Read the verified vendor and standard RX properties. Each value comes from the requested area.
PROPERTIES = {
    "ac": (354419973, (117,)),
    "recirculation": (354419976, (117,)), "auto": (354419978, (117,)),
    "sync_raw": (557850646, (0,)), "fan": (356517120, (117,)),
    "setpoint_c_raw": (624959489, (1, 4)), "seat_heat_vent_raw": (624959512, (1, 4)),
    "outside_c_raw": (557850627, (0,)), "engine_rpm": (291504901, (0,)),
    "odometer_km": (291504644, (0,)), "gear": (289408000, (0,)), "speed_mps": (291504647, (0,)),
}
VALUE = re.compile(r"prop\s*=\s*\[(-?\d+)\].*?area\s*=\s*\[(-?\d+)\].*?value\s*=\s*\[\s*(-?\d+(?:\.\d+)?)\s*\]")
EVENT = re.compile(
    r"Kia VSP (?:configured=(?:true|false) offered=(?:true|false) negotiated=(?:true|false)"
    r"|SETUP streamID=\d+ lane=[\dA-F-]{36}"
    r"|(?:config|read|register|unregister|write|control)Request tx=-?\d+ errors=(?:none|\{[\d=, \-]*\})"
    r"|(?:channel ended|update stopped): [a-zA-Z]+)"
    r"|themeAssets=(?:true|false|unknown)"
)


def run(serial, *args):
    try:
        cmd = ["adb", "-s", serial, *args]
        result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True,
                                encoding="utf-8", errors="replace", timeout=12)
        return result.returncode, result.stdout
    except FileNotFoundError:
        sys.exit("找不到 adb，请将 Android platform-tools 加入 PATH。")
    except subprocess.TimeoutExpired:
        return 124, ""


def display_summary(raw):
    # Retain dimensions, type and logical IDs, omit display names/addresses and package window titles.
    displays = []
    for line in raw.splitlines():
        if "DisplayDeviceInfo{" not in line:
            continue
        size = re.search(r"(\d+)\s*x\s*(\d+)", line)
        kind = re.search(r"\btype[= ]+([A-Z_]+)", line)
        displays.append({"size": list(map(int, size.groups())) if size else None,
                         "type": kind[1] if kind else None,
                         "cluster_hint": bool(re.search(r"cluster|instrument|仪表", line, re.I))})
    ids = sorted(set(re.findall(r"\bmDisplayId\s*=\s*(\d+)", raw)))
    return {"devices": displays, "logical_ids": ids}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="目标车机的 ADB 序列号")
    parser.add_argument("--out", required=True, type=Path, help="新的 JSON 文件路径")
    args = parser.parse_args()
    if args.out.exists():
        parser.error("输出文件已存在，请给本次快照一个新文件名。")
    code, device = run(args.serial, "shell", "getprop", "ro.product.device")
    if code != 0 or device.strip() != TARGET:
        sys.exit("未识别到 dl3n_t3113c 车机，停止采集。请核对 adb devices 和序列号。")
    report = {"device": TARGET, "utc": datetime.now(timezone.utc).isoformat(),
              "observations": [], "properties": {}}
    for name, (prop, areas) in PROPERTIES.items():
        entries = []
        for area in areas:
            code, raw = run(args.serial, "shell", "/vendor/bin/vhal_prop_get", str(prop), str(area))
            match = next((m for m in VALUE.finditer(raw)
                          if int(m[1]) == prop and int(m[2]) == area), None)
            entries.append({"area": area, "exit": code, "value": float(match[3]) if code == 0 and match else None})
        report["properties"][name] = {"id": prop, "readings": entries}
    code, raw = run(args.serial, "shell", "dumpsys", "display")
    report["display"] = {"exit": code, **display_summary(raw)}
    code, raw = run(args.serial, "shell", "dumpsys", "SurfaceFlinger", "--list")
    terms = ("cluster", "instrument", "hud", "svm", "kiaplay", "carplay")
    hint = Counter(term for line in raw.splitlines() for term in terms if term in line.lower())
    report["layers"] = {"exit": code, "matching_counts": dict(hint)}
    code, raw = run(args.serial, "logcat", "-d", "-t", "12000", "-v", "time")
    report["logcat_exit"] = code
    for line in raw.splitlines():
        match = EVENT.search(line)
        if match:
            timestamp = re.match(r"\d\d-\d\d \d\d:\d\d:\d\d\.\d+", line)
            report["observations"].append({"time": timestamp[0] if timestamp else None, "event": match[0]})
    with args.out.open("x", encoding="utf-8") as output:
        json.dump(report, output, indent=2, ensure_ascii=False)
        output.write("\n")
    print(args.out)


if __name__ == "__main__":
    main()
